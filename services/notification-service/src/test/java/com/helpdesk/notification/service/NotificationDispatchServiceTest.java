package com.helpdesk.notification.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helpdesk.notification.repository.NotificationRepository;
import com.helpdesk.notification.repository.ProcessedEventRepository;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class NotificationDispatchServiceTest {

    @Autowired
    private NotificationDispatchService dispatchService;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @BeforeEach
    void clean() {
        notificationRepository.deleteAll();
        processedEventRepository.deleteAll();
    }

    @Test
    void processesTicketAssignedEventIdempotently() {
        String eventId = UUID.randomUUID().toString();
        String ticketId = UUID.randomUUID().toString();
        String techId = UUID.randomUUID().toString();
        String payload = """
            {
              "ticketId": "%s",
              "reference": "TKT-2026-1001",
              "title": "PostgreSQL replication lag",
              "status": "ASSIGNED",
              "technicianId": "%s",
              "technicianEmail": "tech@helpdesk.local"
            }
            """.formatted(ticketId, techId);

        boolean first = dispatchService.handleEvent(eventId, "ticket.assigned", payload);
        boolean duplicate = dispatchService.handleEvent(eventId, "ticket.assigned", payload);

        assertTrue(first);
        assertFalse(duplicate);
        assertEquals(1L, notificationRepository.count());
        assertEquals(1L, processedEventRepository.count());
    }

    @Test
    void routesMalformedPayloadToDeadLetterQueue() {
        assertThrows(
            AmqpRejectAndDontRequeueException.class,
            () -> dispatchService.handleEvent("bad-evt-1", "ticket.created", "{invalid-json")
        );
        assertEquals(0L, notificationRepository.count());
    }
}
