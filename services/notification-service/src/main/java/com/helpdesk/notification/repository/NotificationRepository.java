package com.helpdesk.notification.repository;

import com.helpdesk.notification.domain.Notification;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {
    List<Notification> findByRecipientIdOrderByCreatedAtDesc(UUID recipientId);

    List<Notification> findByTicketIdOrderByCreatedAtDesc(UUID ticketId);

    long countByStatus(String status);
}
