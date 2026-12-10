package com.helpdesk.notification.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.helpdesk.notification.domain.Notification;
import com.helpdesk.notification.domain.ProcessedEvent;
import com.helpdesk.notification.repository.NotificationRepository;
import com.helpdesk.notification.repository.ProcessedEventRepository;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationDispatchService {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatchService.class);

    private final NotificationRepository notificationRepository;
    private final ProcessedEventRepository processedEventRepository;
    private final ObjectMapper objectMapper;
    private final JavaMailSender mailSender;
    private final boolean mailEnabled;
    private final String fromAddress;

    public NotificationDispatchService(
        NotificationRepository notificationRepository,
        ProcessedEventRepository processedEventRepository,
        ObjectMapper objectMapper,
        JavaMailSender mailSender,
        @Value("${app.mail.enabled:true}") boolean mailEnabled,
        @Value("${app.mail.from:no-reply@helpdesk.local}") String fromAddress
    ) {
        this.notificationRepository = notificationRepository;
        this.processedEventRepository = processedEventRepository;
        this.objectMapper = objectMapper;
        this.mailSender = mailSender;
        this.mailEnabled = mailEnabled;
        this.fromAddress = fromAddress;
    }

    @Transactional
    public boolean handleEvent(String eventId, String routingKey, String rawPayload) {
        if (eventId != null && !eventId.isBlank() && processedEventRepository.existsById(eventId)) {
            log.info("Skipping duplicate event {} ({})", eventId, routingKey);
            return false;
        }

        JsonNode json;
        try {
            json = objectMapper.readTree(rawPayload);
        } catch (Exception ex) {
            throw new AmqpRejectAndDontRequeueException("Malformed JSON payload sent to DLQ", ex);
        }

        if (!json.hasNonNull("ticketId") || !json.hasNonNull("reference")) {
            throw new AmqpRejectAndDontRequeueException("Missing required ticketId or reference field");
        }

        UUID ticketId = UUID.fromString(json.get("ticketId").asText());
        String reference = json.get("reference").asText();
        String title = json.path("title").asText("Incident");

        Target target = resolveTarget(routingKey, json);
        if (target == null) {
            markProcessed(eventId, routingKey);
            return false;
        }

        String subject = buildSubject(routingKey, reference);
        String body = buildBody(routingKey, reference, title, json.path("status").asText(""));

        Notification notification = new Notification();
        notification.setRecipientId(target.recipientId());
        notification.setRecipientEmail(target.recipientEmail());
        notification.setTicketId(ticketId);
        notification.setEventType(routingKey);
        notification.setChannel(mailEnabled ? "EMAIL_SIMULATED" : "IN_APP");
        notification.setSubject(subject);
        notification.setBody(body);

        deliverLocally(notification);
        notificationRepository.save(notification);
        markProcessed(eventId, routingKey);
        return true;
    }

    private void deliverLocally(Notification notification) {
        if (!mailEnabled || notification.getRecipientEmail() == null || notification.getRecipientEmail().isBlank()) {
            notification.setStatus("SENT");
            notification.setSentAt(Instant.now());
            return;
        }

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(notification.getRecipientEmail());
            message.setSubject(notification.getSubject());
            message.setText(notification.getBody());
            mailSender.send(message);
            notification.setStatus("SENT");
            notification.setSentAt(Instant.now());
        } catch (Exception ex) {
            // Keep notification recorded as FAILED instead of losing audit visibility
            notification.setStatus("FAILED");
            notification.setRetryCount(notification.getRetryCount() + 1);
            notification.setErrorMessage(ex.getMessage());
            log.warn("Local SMTP delivery failed for {}: {}", notification.getRecipientEmail(), ex.getMessage());
        }
    }

    private void markProcessed(String eventId, String routingKey) {
        if (eventId != null && !eventId.isBlank()) {
            processedEventRepository.save(new ProcessedEvent(eventId, routingKey));
        }
    }

    private Target resolveTarget(String routingKey, JsonNode json) {
        if ("ticket.assigned".equals(routingKey)) {
            String techId = json.path("technicianId").asText("");
            if (techId.isBlank()) {
                return null;
            }
            return new Target(UUID.fromString(techId), json.path("technicianEmail").asText(""));
        }
        String creatorId = json.path("creatorId").asText("");
        if (creatorId.isBlank()) {
            return null;
        }
        return new Target(UUID.fromString(creatorId), json.path("creatorEmail").asText(""));
    }

    private String buildSubject(String routingKey, String reference) {
        return switch (routingKey) {
            case "ticket.assigned" -> "[HelpDesk AI] Ticket assigné : " + reference;
            case "ticket.resolved" -> "[HelpDesk AI] Ticket résolu : " + reference;
            default -> "[HelpDesk AI] Ticket enregistré : " + reference;
        };
    }

    private String buildBody(String routingKey, String reference, String title, String status) {
        return "Référence : " + reference + "\n"
            + "Titre : " + title + "\n"
            + "Événement : " + routingKey + "\n"
            + "Statut : " + status + "\n";
    }

    private record Target(UUID recipientId, String recipientEmail) {
    }
}
