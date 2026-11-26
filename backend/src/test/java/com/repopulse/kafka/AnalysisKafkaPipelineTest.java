package com.repopulse.kafka;

import com.repopulse.config.KafkaConfig;
import com.repopulse.dto.AnalysisJob;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.exception.TransientAnalysisException;
import com.repopulse.service.AnalysisPersistenceService;
import com.repopulse.service.AnalysisWorkerService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalysisKafkaPipelineTest {

    @Mock
    private KafkaTemplate<String, AnalysisJob> kafkaTemplate;

    @Mock
    private AnalysisWorkerService workerService;

    @Mock
    private AnalysisPersistenceService persistenceService;

    @Mock
    private DeadLetterPublishingRecoverer deadLetterPublishingRecoverer;

    @Test
    void producerShouldSendKeyedAnalysisJobAndPropagateFailures() {
        AnalysisKafkaProducer producer = new AnalysisKafkaProducer(kafkaTemplate, KafkaConfig.ANALYSIS_TOPIC);
        AnalysisJob job = new AnalysisJob(42L, 5L);

        when(kafkaTemplate.send(KafkaConfig.ANALYSIS_TOPIC, "42", job))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        producer.sendAnalysisJob(job);

        verify(kafkaTemplate).send(KafkaConfig.ANALYSIS_TOPIC, "42", job);

        CompletableFuture<SendResult<String, AnalysisJob>> failedFuture = new CompletableFuture<>();
        failedFuture.completeExceptionally(new RuntimeException("Broker down"));
        when(kafkaTemplate.send(KafkaConfig.ANALYSIS_TOPIC, "42", job)).thenReturn(failedFuture);

        assertThatThrownBy(() -> producer.sendAnalysisJob(job))
                .isInstanceOf(KafkaException.class);
    }

    @Test
    void consumerShouldDelegateToWorkerService() {
        AnalysisKafkaConsumer consumer = new AnalysisKafkaConsumer(workerService);
        AnalysisJob job = new AnalysisJob(42L, 5L);

        consumer.consume(job);

        verify(workerService).process(job);
    }

    @Test
    void deadLetterRecovererShouldMarkFailedAndForwardToDlt() {
        AnalysisDeadLetterRecoverer recoverer = new AnalysisDeadLetterRecoverer(
                deadLetterPublishingRecoverer,
                persistenceService
        );

        ConsumerRecord<String, AnalysisJob> record = new ConsumerRecord<>(
                KafkaConfig.ANALYSIS_TOPIC,
                0,
                10L,
                "42",
                new AnalysisJob(42L, 5L)
        );
        Consumer<?, ?> consumer = mock(Consumer.class);
        Exception failure = new TransientAnalysisException("Transient failure", new RuntimeException("Timeout"));

        recoverer.accept(record, consumer, failure);

        verify(persistenceService).markFailedIfNotTerminal(42L, "RuntimeException: Timeout");
        verify(deadLetterPublishingRecoverer).accept(record, consumer, failure);
    }

    @Test
    void deadLetterRecovererShouldExtractAnalysisIdFromRecordKeyForDeserializationPoisonPills() {
        AnalysisDeadLetterRecoverer recoverer = new AnalysisDeadLetterRecoverer(
                deadLetterPublishingRecoverer,
                persistenceService
        );

        ConsumerRecord<String, Object> poisonRecord = new ConsumerRecord<>(
                KafkaConfig.ANALYSIS_TOPIC,
                1,
                5L,
                "99",
                null
        );
        Consumer<?, ?> consumer = mock(Consumer.class);
        Exception deserializationFailure = new IllegalArgumentException("Corrupt JSON payload");

        recoverer.accept(poisonRecord, consumer, deserializationFailure);

        verify(persistenceService).markFailedIfNotTerminal(99L, "IllegalArgumentException: Corrupt JSON payload");
        verify(deadLetterPublishingRecoverer).accept(poisonRecord, consumer, deserializationFailure);
    }

    @Test
    void errorHandlerShouldRetryTransientFailuresUpToMaxAttemptsThenRecoverToDlt() {
        KafkaConfig config = new KafkaConfig();
        ReflectionTestUtils.setField(config, "retryMaxAttempts", 2);
        ReflectionTestUtils.setField(config, "retryInitialIntervalMs", 1L);
        ReflectionTestUtils.setField(config, "retryMultiplier", 1.0);
        ReflectionTestUtils.setField(config, "retryMaxIntervalMs", 5L);
        ReflectionTestUtils.setField(config, "consumerConcurrency", 3);
        ReflectionTestUtils.setField(config, "partitions", 3);
        ReflectionTestUtils.setField(config, "replicationFactor", 1);
        ReflectionTestUtils.setField(config, "analysisTopic", KafkaConfig.ANALYSIS_TOPIC);
        ReflectionTestUtils.setField(config, "analysisDltTopic", KafkaConfig.ANALYSIS_DLT_TOPIC);

        AnalysisDeadLetterRecoverer recoverer = new AnalysisDeadLetterRecoverer(
                deadLetterPublishingRecoverer,
                persistenceService
        );
        DefaultErrorHandler errorHandler = config.analysisKafkaErrorHandler(recoverer);

        ConsumerRecord<String, AnalysisJob> record = new ConsumerRecord<>(
                KafkaConfig.ANALYSIS_TOPIC,
                0,
                0L,
                "42",
                new AnalysisJob(42L, 5L)
        );
        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        Exception transientEx = new TransientAnalysisException("Temporary glitch", new RuntimeException("IO reset"));

        AtomicInteger attempts = new AtomicInteger();
        // Initial delivery + 2 retries = 3 calls before recovery
        for (int i = 0; i < 3; i++) {
            attempts.incrementAndGet();
            try {
                errorHandler.handleOne(transientEx, record, consumer, container);
            } catch (Exception ignored) {
                // DefaultErrorHandler throws while retries remain, then recovers on exhaustion
            }
        }

        assertThat(attempts.get()).isEqualTo(3);
        verify(persistenceService, times(1)).markFailedIfNotTerminal(eq(42L), any());
        verify(deadLetterPublishingRecoverer, times(1)).accept(eq(record), eq(consumer), eq(transientEx));
    }

    @Test
    void errorHandlerShouldNotRetryNonRetryableException() {
        KafkaConfig config = new KafkaConfig();
        ReflectionTestUtils.setField(config, "retryMaxAttempts", 3);
        ReflectionTestUtils.setField(config, "retryInitialIntervalMs", 1L);
        ReflectionTestUtils.setField(config, "retryMultiplier", 1.0);
        ReflectionTestUtils.setField(config, "retryMaxIntervalMs", 5L);

        AnalysisDeadLetterRecoverer recoverer = new AnalysisDeadLetterRecoverer(
                deadLetterPublishingRecoverer,
                persistenceService
        );
        DefaultErrorHandler errorHandler = config.analysisKafkaErrorHandler(recoverer);

        ConsumerRecord<String, AnalysisJob> record = new ConsumerRecord<>(
                KafkaConfig.ANALYSIS_TOPIC,
                0,
                0L,
                "42",
                new AnalysisJob(42L, 5L)
        );
        Consumer<?, ?> consumer = mock(Consumer.class);
        MessageListenerContainer container = mock(MessageListenerContainer.class);
        Exception nonRetryable = new NonRetryableAnalysisException("Invalid repository");

        boolean handled = errorHandler.handleOne(nonRetryable, record, consumer, container);

        assertThat(handled).isTrue();
        verify(persistenceService, times(1)).markFailedIfNotTerminal(eq(42L), any());
        verify(deadLetterPublishingRecoverer, times(1)).accept(eq(record), eq(consumer), eq(nonRetryable));
    }

    @Test
    @SuppressWarnings("unchecked")
    void kafkaConfigShouldConfigureConcurrentConsumersAndPartitionedTopics() {
        KafkaConfig config = new KafkaConfig();
        ReflectionTestUtils.setField(config, "analysisTopic", KafkaConfig.ANALYSIS_TOPIC);
        ReflectionTestUtils.setField(config, "analysisDltTopic", KafkaConfig.ANALYSIS_DLT_TOPIC);
        ReflectionTestUtils.setField(config, "partitions", 3);
        ReflectionTestUtils.setField(config, "replicationFactor", 1);
        ReflectionTestUtils.setField(config, "consumerConcurrency", 3);

        assertThat(config.analysisJobsTopic().numPartitions()).isEqualTo(3);
        assertThat(config.analysisJobsDltTopic().numPartitions()).isEqualTo(3);

        ConsumerFactory<String, AnalysisJob> consumerFactory = mock(ConsumerFactory.class);
        DefaultErrorHandler errorHandler = mock(DefaultErrorHandler.class);
        ConcurrentKafkaListenerContainerFactory<String, AnalysisJob> factory =
                config.kafkaListenerContainerFactory(consumerFactory, errorHandler);

        assertThat(ReflectionTestUtils.getField(factory, "concurrency")).isEqualTo(3);
    }
}
