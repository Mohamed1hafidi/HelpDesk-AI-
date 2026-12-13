package com.helpdesk.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.helpdesk.core.config.RabbitMqConfig;
import com.helpdesk.core.domain.entity.OutboxEvent;
import com.helpdesk.core.domain.enums.OutboxStatus;
import com.helpdesk.core.repository.OutboxEventRepository;
import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

@ExtendWith(MockitoExtension.class)
class OutboxRelaySchedulerTest {

    @Mock
    private OutboxEventRepository outboxRepository;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @Test
    void publishesPendingEventAndMarksPublished() throws Exception {
        OutboxEvent event = new OutboxEvent("TICKET", "t-1", "TicketCreated", "ticket.created", "{}");
        setId(event, UUID.randomUUID());

        when(outboxRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
            .thenReturn(List.of(event));

        OutboxRelayScheduler scheduler = new OutboxRelayScheduler(outboxRepository, rabbitTemplate);
        scheduler.relayPendingEvents();

        verify(rabbitTemplate).send(eq(RabbitMqConfig.EVENTS_EXCHANGE), eq("ticket.created"), any(Message.class));
        assertEquals(OutboxStatus.PUBLISHED, event.getStatus());
        assertNotNull(event.getPublishedAt());
    }

    @Test
    void marksEventFailedAfterMaxRetriesWhenBrokerUnavailable() throws Exception {
        OutboxEvent event = new OutboxEvent("TICKET", "t-2", "TicketCreated", "ticket.created", "{}");
        setId(event, UUID.randomUUID());
        event.setRetryCount(4);

        when(outboxRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
            .thenReturn(List.of(event));
        doThrow(new AmqpConnectException(new RuntimeException("RabbitMQ down")))
            .when(rabbitTemplate).send(any(), any(), any(Message.class));

        OutboxRelayScheduler scheduler = new OutboxRelayScheduler(outboxRepository, rabbitTemplate);
        scheduler.relayPendingEvents();

        assertEquals(5, event.getRetryCount());
        assertEquals(OutboxStatus.FAILED, event.getStatus());
    }

    private void setId(OutboxEvent event, UUID id) throws Exception {
        Field field = OutboxEvent.class.getDeclaredField("id");
        field.setAccessible(true);
        field.set(event, id);
    }
}
