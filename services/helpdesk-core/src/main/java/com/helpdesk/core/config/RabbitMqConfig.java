package com.helpdesk.core.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMqConfig {

    public static final String EVENTS_EXCHANGE = "helpdesk.events";
    public static final String DLX_EXCHANGE = "helpdesk.dlx";

    public static final String AI_TRIAGE_QUEUE = "ai.triage.queue";
    public static final String AI_DIAGNOSTIC_QUEUE = "ai.diagnostic.queue";
    public static final String NOTIFICATION_QUEUE = "notification.queue";

    public static final String AI_TRIAGE_DLQ = "ai.triage.dlq";
    public static final String NOTIFICATION_DLQ = "notification.dlq";

    @Bean
    public TopicExchange helpdeskEventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange helpdeskDlxExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    @Bean
    public Queue aiTriageQueue() {
        return QueueBuilder.durable(AI_TRIAGE_QUEUE)
            .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
            .withArgument("x-dead-letter-routing-key", AI_TRIAGE_DLQ)
            .build();
    }

    @Bean
    public Queue aiDiagnosticQueue() {
        return QueueBuilder.durable(AI_DIAGNOSTIC_QUEUE)
            .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
            .withArgument("x-dead-letter-routing-key", AI_TRIAGE_DLQ)
            .build();
    }

    @Bean
    public Queue notificationQueue() {
        return QueueBuilder.durable(NOTIFICATION_QUEUE)
            .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
            .withArgument("x-dead-letter-routing-key", NOTIFICATION_DLQ)
            .build();
    }

    @Bean
    public Queue aiTriageDlq() {
        return QueueBuilder.durable(AI_TRIAGE_DLQ).build();
    }

    @Bean
    public Queue notificationDlq() {
        return QueueBuilder.durable(NOTIFICATION_DLQ).build();
    }

    @Bean
    public Binding bindAiTriage() {
        return BindingBuilder.bind(aiTriageQueue()).to(helpdeskEventsExchange()).with("ticket.created");
    }

    @Bean
    public Binding bindAiDiagnostic() {
        return BindingBuilder.bind(aiDiagnosticQueue()).to(helpdeskEventsExchange()).with("ai.diagnostic.requested");
    }

    @Bean
    public Binding bindNotifications() {
        return BindingBuilder.bind(notificationQueue()).to(helpdeskEventsExchange()).with("ticket.*");
    }

    @Bean
    public Binding bindAiTriageDlq() {
        return BindingBuilder.bind(aiTriageDlq()).to(helpdeskDlxExchange()).with(AI_TRIAGE_DLQ);
    }

    @Bean
    public Binding bindNotificationDlq() {
        return BindingBuilder.bind(notificationDlq()).to(helpdeskDlxExchange()).with(NOTIFICATION_DLQ);
    }
}
