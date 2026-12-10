package com.helpdesk.notification.controller;

import com.helpdesk.notification.domain.Notification;
import com.helpdesk.notification.repository.NotificationRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationRepository notificationRepository;

    public NotificationController(NotificationRepository notificationRepository) {
        this.notificationRepository = notificationRepository;
    }

    @GetMapping
    public ResponseEntity<List<Notification>> listByRecipient(@RequestParam UUID recipientId) {
        return ResponseEntity.ok(notificationRepository.findByRecipientIdOrderByCreatedAtDesc(recipientId));
    }

    @GetMapping("/ticket/{ticketId}")
    public ResponseEntity<List<Notification>> listByTicket(@PathVariable UUID ticketId) {
        return ResponseEntity.ok(notificationRepository.findByTicketIdOrderByCreatedAtDesc(ticketId));
    }

    @GetMapping("/summary")
    public ResponseEntity<Map<String, Long>> summary() {
        return ResponseEntity.ok(Map.of(
            "total", notificationRepository.count(),
            "sent", notificationRepository.countByStatus("SENT"),
            "failed", notificationRepository.countByStatus("FAILED")
        ));
    }
}
