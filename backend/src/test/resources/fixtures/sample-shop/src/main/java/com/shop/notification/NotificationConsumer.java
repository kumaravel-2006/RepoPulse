package com.shop.notification;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class NotificationConsumer {

    private final EmailSender emailSender;

    public NotificationConsumer(EmailSender emailSender) {
        this.emailSender = emailSender;
    }

    @KafkaListener(topics = "order-created")
    public void onOrderCreated(String payload) {
        emailSender.send(payload);
    }
}
