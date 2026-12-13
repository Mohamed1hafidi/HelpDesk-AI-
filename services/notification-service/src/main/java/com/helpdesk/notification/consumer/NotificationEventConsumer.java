package com.helpdesk.notification.consumer;

import com.helpdesk.notification.config.RabbitMqTopologyConfig;
import com.helpdesk.notification.service.NotificationDispatchService;
import java.nio.charset.StandardCharsets;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class NotificationEventConsumer {

    private final NotificationDispatchService dispatchService;

    public NotificationEventConsumer(NotificationDispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @RabbitListener(queues = RabbitMqTopologyConfig.NOTIFICATION_QUEUE)
    public void onMessage(Message message) {
        String eventId = message.getMessageProperties().getMessageId();
        String routingKey = message.getMessageProperties().getReceivedRoutingKey();
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        dispatchService.handleEvent(eventId, routingKey, body);
    }
}
