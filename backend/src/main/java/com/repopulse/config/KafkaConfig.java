package com.repopulse.config;

import com.repopulse.dto.AnalysisJob;
import com.repopulse.dto.PullRequestAnalysisJob;
import com.repopulse.understanding.job.UnderstandingJobMessage;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.kafka.AnalysisDeadLetterRecoverer;
import com.repopulse.kafka.PullRequestDeadLetterRecoverer;
import com.repopulse.service.AnalysisPersistenceService;
import com.repopulse.service.PullRequestPersistenceService;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.Serializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonSerializer;
import org.springframework.messaging.converter.MessageConversionException;

import java.util.HashMap;
import java.util.Map;

@EnableKafka
@Configuration
public class KafkaConfig {

    private static final Logger logger =
            LoggerFactory.getLogger(KafkaConfig.class);

    public static final String ANALYSIS_TOPIC = "analysis-jobs";
    public static final String ANALYSIS_DLT_TOPIC = "analysis-jobs.DLT";
    public static final String PR_ANALYSIS_TOPIC = "pr-analysis-jobs";
    public static final String PR_ANALYSIS_DLT_TOPIC = "pr-analysis-jobs.DLT";
    public static final String UNDERSTANDING_TOPIC = "repopulse.understanding.requested";
    public static final String UNDERSTANDING_DLT_TOPIC = "repopulse.understanding.requested.DLT";

    @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
    private String bootstrapServers;

    @Value("${repopulse.kafka.analysis-topic:" + ANALYSIS_TOPIC + "}")
    private String analysisTopic;

    @Value("${repopulse.kafka.analysis-dlt-topic:" + ANALYSIS_DLT_TOPIC + "}")
    private String analysisDltTopic;

    @Value("${repopulse.kafka.pr-analysis-topic:" + PR_ANALYSIS_TOPIC + "}")
    private String prAnalysisTopic;

    @Value("${repopulse.kafka.pr-analysis-dlt-topic:" + PR_ANALYSIS_DLT_TOPIC + "}")
    private String prAnalysisDltTopic;

    @Value("${repopulse.kafka.understanding-topic:" + UNDERSTANDING_TOPIC + "}")
    private String understandingTopic;

    @Value("${repopulse.kafka.understanding-dlt-topic:" + UNDERSTANDING_DLT_TOPIC + "}")
    private String understandingDltTopic;

    @Value("${repopulse.kafka.partitions:3}")
    private int partitions;

    @Value("${repopulse.kafka.replication-factor:1}")
    private int replicationFactor;

    @Value("${spring.kafka.consumer.group-id:repopulse-analysis-workers}")
    private String groupId;

    @Value("${spring.kafka.consumer.auto-offset-reset:earliest}")
    private String autoOffsetReset;

    @Value("${spring.kafka.consumer.max-poll-records:1}")
    private int maxPollRecords;

    @Value("${spring.kafka.consumer.properties.spring.json.trusted.packages:com.repopulse.dto}")
    private String trustedPackages;

    @Value("${repopulse.kafka.consumer.concurrency:3}")
    private int consumerConcurrency;

    @Value("${repopulse.kafka.retry.max-attempts:3}")
    private int retryMaxAttempts;

    @Value("${repopulse.kafka.retry.initial-interval-ms:2000}")
    private long retryInitialIntervalMs;

    @Value("${repopulse.kafka.retry.multiplier:2.0}")
    private double retryMultiplier;

    @Value("${repopulse.kafka.retry.max-interval-ms:10000}")
    private long retryMaxIntervalMs;

    @Bean
    public KafkaAdmin kafkaAdmin() {
        return new KafkaAdmin(Map.of(
                AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers
        ));
    }

    @Bean
    public NewTopic analysisJobsTopic() {
        return TopicBuilder.name(analysisTopic)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public NewTopic analysisJobsDltTopic() {
        return TopicBuilder.name(analysisDltTopic)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public ProducerFactory<String, AnalysisJob> analysisProducerFactory() {
        Map<String, Object> props = baseProducerProps();
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
        return new DefaultKafkaProducerFactory<>(props);
    }

    @Bean
    public KafkaTemplate<String, AnalysisJob> kafkaTemplate(
            ProducerFactory<String, AnalysisJob> analysisProducerFactory) {

        return new KafkaTemplate<>(analysisProducerFactory);
    }

    @Bean
    public ProducerFactory<Object, Object> dltProducerFactory() {
        Map<String, Object> props = baseProducerProps();
        Map<Class<?>, Serializer<?>> delegates = new HashMap<>();
        delegates.put(byte[].class, new ByteArraySerializer());
        delegates.put(String.class, new StringSerializer());
        delegates.put(AnalysisJob.class, new JacksonJsonSerializer<>());
        delegates.put(PullRequestAnalysisJob.class, new JacksonJsonSerializer<>());
        delegates.put(UnderstandingJobMessage.class, new JacksonJsonSerializer<>());

        DelegatingByTypeSerializer valueSerializer =
                new DelegatingByTypeSerializer(delegates, true);

        return new DefaultKafkaProducerFactory<>(
                props,
                new DelegatingByTypeSerializer(Map.of(
                        byte[].class, new ByteArraySerializer(),
                        String.class, new StringSerializer()
                ), true),
                valueSerializer
        );
    }

    @Bean
    public KafkaTemplate<Object, Object> dltKafkaTemplate(
            ProducerFactory<Object, Object> dltProducerFactory) {

        return new KafkaTemplate<>(dltProducerFactory);
    }

    @Bean
    public ConsumerFactory<String, AnalysisJob> analysisConsumerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, autoOffsetReset);
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, maxPollRecords);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JacksonJsonDeserializer.class.getName());
        props.put(JacksonJsonDeserializer.TRUSTED_PACKAGES, trustedPackages);
        props.put(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, AnalysisJob.class.getName());
        props.put(JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS, false);

        return new DefaultKafkaConsumerFactory<>(props);
    }

    @Bean
    public DeadLetterPublishingRecoverer deadLetterPublishingRecoverer(
            @Qualifier("dltKafkaTemplate") KafkaTemplate<Object, Object> dltKafkaTemplate) {

        return new DeadLetterPublishingRecoverer(
                dltKafkaTemplate,
                (record, ex) -> new TopicPartition(analysisDltTopic, record.partition())
        );
    }

    @Bean
    public AnalysisDeadLetterRecoverer analysisDeadLetterRecoverer(
            DeadLetterPublishingRecoverer deadLetterPublishingRecoverer,
            AnalysisPersistenceService analysisPersistenceService) {

        return new AnalysisDeadLetterRecoverer(
                deadLetterPublishingRecoverer,
                analysisPersistenceService
        );
    }

    @Bean
    public DefaultErrorHandler analysisKafkaErrorHandler(
            AnalysisDeadLetterRecoverer analysisDeadLetterRecoverer) {

        ExponentialBackOffWithMaxRetries backOff =
                new ExponentialBackOffWithMaxRetries(retryMaxAttempts);
        backOff.setInitialInterval(retryInitialIntervalMs);
        backOff.setMultiplier(retryMultiplier);
        backOff.setMaxInterval(retryMaxIntervalMs);

        DefaultErrorHandler errorHandler =
                new DefaultErrorHandler(analysisDeadLetterRecoverer, backOff);

        errorHandler.addNotRetryableExceptions(
                NonRetryableAnalysisException.class,
                IllegalArgumentException.class,
                DeserializationException.class,
                MessageConversionException.class
        );
        errorHandler.setCommitRecovered(true);
        errorHandler.setRetryListeners(new RetryListener() {
            @Override
            public void failedDelivery(
                    ConsumerRecord<?, ?> record,
                    Exception ex,
                    int deliveryAttempt) {

                logger.warn(
                        "Analysis job delivery attempt {} failed for topic={}, partition={}, offset={}, key={}: {}",
                        deliveryAttempt,
                        record.topic(),
                        record.partition(),
                        record.offset(),
                        record.key(),
                        ex.getMessage()
                );
            }
        });

        return errorHandler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, AnalysisJob> kafkaListenerContainerFactory(
            ConsumerFactory<String, AnalysisJob> analysisConsumerFactory,
            DefaultErrorHandler analysisKafkaErrorHandler) {

        ConcurrentKafkaListenerContainerFactory<String, AnalysisJob> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(analysisConsumerFactory);
        factory.setConcurrency(consumerConcurrency);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(analysisKafkaErrorHandler);
        return factory;
    }

    @Bean
    public NewTopic prAnalysisJobsTopic() {
        return TopicBuilder.name(prAnalysisTopic)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public NewTopic prAnalysisJobsDltTopic() {
        return TopicBuilder.name(prAnalysisDltTopic)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public ProducerFactory<String, PullRequestAnalysisJob> prAnalysisProducerFactory() {
        Map<String, Object> props = baseProducerProps();
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
        return new DefaultKafkaProducerFactory<>(props);
    }

    @Bean
    public KafkaTemplate<String, PullRequestAnalysisJob> prAnalysisKafkaTemplate(
            ProducerFactory<String, PullRequestAnalysisJob> prAnalysisProducerFactory) {

        return new KafkaTemplate<>(prAnalysisProducerFactory);
    }

    @Bean
    public ConsumerFactory<String, PullRequestAnalysisJob> prAnalysisConsumerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, autoOffsetReset);
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, maxPollRecords);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JacksonJsonDeserializer.class.getName());
        props.put(JacksonJsonDeserializer.TRUSTED_PACKAGES, trustedPackages);
        props.put(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, PullRequestAnalysisJob.class.getName());
        props.put(JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS, false);

        return new DefaultKafkaConsumerFactory<>(props);
    }

    @Bean
    public PullRequestDeadLetterRecoverer pullRequestDeadLetterRecoverer(
            @Qualifier("dltKafkaTemplate") KafkaTemplate<Object, Object> dltKafkaTemplate,
            PullRequestPersistenceService pullRequestPersistenceService) {

        DeadLetterPublishingRecoverer delegate = new DeadLetterPublishingRecoverer(
                dltKafkaTemplate,
                (record, ex) -> new TopicPartition(prAnalysisDltTopic, record.partition())
        );
        return new PullRequestDeadLetterRecoverer(delegate, pullRequestPersistenceService);
    }

    @Bean
    public DefaultErrorHandler prAnalysisKafkaErrorHandler(
            PullRequestDeadLetterRecoverer pullRequestDeadLetterRecoverer) {

        ExponentialBackOffWithMaxRetries backOff =
                new ExponentialBackOffWithMaxRetries(retryMaxAttempts);
        backOff.setInitialInterval(retryInitialIntervalMs);
        backOff.setMultiplier(retryMultiplier);
        backOff.setMaxInterval(retryMaxIntervalMs);

        DefaultErrorHandler errorHandler =
                new DefaultErrorHandler(pullRequestDeadLetterRecoverer, backOff);
        errorHandler.addNotRetryableExceptions(
                NonRetryableAnalysisException.class,
                IllegalArgumentException.class,
                DeserializationException.class,
                MessageConversionException.class
        );
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, PullRequestAnalysisJob> prKafkaListenerContainerFactory(
            ConsumerFactory<String, PullRequestAnalysisJob> prAnalysisConsumerFactory,
            DefaultErrorHandler prAnalysisKafkaErrorHandler) {

        ConcurrentKafkaListenerContainerFactory<String, PullRequestAnalysisJob> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(prAnalysisConsumerFactory);
        factory.setConcurrency(consumerConcurrency);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(prAnalysisKafkaErrorHandler);
        return factory;
    }

    @Bean
    public NewTopic understandingJobsTopic() {
        return TopicBuilder.name(understandingTopic)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public NewTopic understandingJobsDltTopic() {
        return TopicBuilder.name(understandingDltTopic)
                .partitions(partitions)
                .replicas(replicationFactor)
                .build();
    }

    @Bean
    public ProducerFactory<String, UnderstandingJobMessage> understandingProducerFactory() {
        Map<String, Object> props = baseProducerProps();
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JacksonJsonSerializer.class);
        return new DefaultKafkaProducerFactory<>(props);
    }

    @Bean
    public KafkaTemplate<String, UnderstandingJobMessage> understandingKafkaTemplate(
            ProducerFactory<String, UnderstandingJobMessage> understandingProducerFactory) {
        return new KafkaTemplate<>(understandingProducerFactory);
    }

    @Bean
    public ConsumerFactory<String, UnderstandingJobMessage> understandingConsumerFactory() {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, autoOffsetReset);
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, maxPollRecords);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ErrorHandlingDeserializer.class);
        props.put(ErrorHandlingDeserializer.VALUE_DESERIALIZER_CLASS, JacksonJsonDeserializer.class.getName());
        props.put(JacksonJsonDeserializer.TRUSTED_PACKAGES, "com.repopulse.dto,com.repopulse.understanding.job");
        props.put(JacksonJsonDeserializer.VALUE_DEFAULT_TYPE, UnderstandingJobMessage.class.getName());
        props.put(JacksonJsonDeserializer.USE_TYPE_INFO_HEADERS, false);
        return new DefaultKafkaConsumerFactory<>(props);
    }

    @Bean
    public DefaultErrorHandler understandingKafkaErrorHandler(
            @Qualifier("dltKafkaTemplate") KafkaTemplate<Object, Object> dltKafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                dltKafkaTemplate,
                (record, ex) -> new TopicPartition(understandingDltTopic, record.partition())
        );
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(retryMaxAttempts);
        backOff.setInitialInterval(retryInitialIntervalMs);
        backOff.setMultiplier(retryMultiplier);
        backOff.setMaxInterval(retryMaxIntervalMs);
        DefaultErrorHandler errorHandler = new DefaultErrorHandler(recoverer, backOff);
        errorHandler.addNotRetryableExceptions(
                NonRetryableAnalysisException.class,
                IllegalArgumentException.class,
                DeserializationException.class,
                MessageConversionException.class
        );
        errorHandler.setCommitRecovered(true);
        return errorHandler;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, UnderstandingJobMessage> understandingKafkaListenerContainerFactory(
            ConsumerFactory<String, UnderstandingJobMessage> understandingConsumerFactory,
            DefaultErrorHandler understandingKafkaErrorHandler) {
        ConcurrentKafkaListenerContainerFactory<String, UnderstandingJobMessage> factory =
                new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(understandingConsumerFactory);
        factory.setConcurrency(consumerConcurrency);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(understandingKafkaErrorHandler);
        return factory;
    }

    private Map<String, Object> baseProducerProps() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.RETRIES_CONFIG, 3);
        props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        return props;
    }
}