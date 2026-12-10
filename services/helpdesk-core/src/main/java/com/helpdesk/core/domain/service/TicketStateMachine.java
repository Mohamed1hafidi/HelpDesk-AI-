package com.helpdesk.core.domain.service;

import com.helpdesk.core.domain.enums.TicketStatus;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Enforces allowed ticket status transitions and protects CLOSED tickets from
 * ordinary status updates.
 */
@Component
public class TicketStateMachine {

    private static final Map<TicketStatus, Set<TicketStatus>> ALLOWED_TRANSITIONS =
        new EnumMap<>(TicketStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(TicketStatus.OPEN, EnumSet.of(
            TicketStatus.AI_PENDING,
            TicketStatus.TRIAGED,
            TicketStatus.ASSIGNED,
            TicketStatus.IN_PROGRESS,
            TicketStatus.AI_FAILED
        ));
        ALLOWED_TRANSITIONS.put(TicketStatus.AI_PENDING, EnumSet.of(
            TicketStatus.TRIAGED,
            TicketStatus.ASSIGNED,
            TicketStatus.AI_FAILED
        ));
        ALLOWED_TRANSITIONS.put(TicketStatus.AI_FAILED, EnumSet.of(
            TicketStatus.AI_PENDING,
            TicketStatus.TRIAGED,
            TicketStatus.ASSIGNED
        ));
        ALLOWED_TRANSITIONS.put(TicketStatus.TRIAGED, EnumSet.of(
            TicketStatus.ASSIGNED,
            TicketStatus.IN_PROGRESS
        ));
        ALLOWED_TRANSITIONS.put(TicketStatus.ASSIGNED, EnumSet.of(
            TicketStatus.IN_PROGRESS,
            TicketStatus.WAITING_FOR_USER,
            TicketStatus.TRIAGED
        ));
        ALLOWED_TRANSITIONS.put(TicketStatus.IN_PROGRESS, EnumSet.of(
            TicketStatus.WAITING_FOR_USER,
            TicketStatus.RESOLVED,
            TicketStatus.ASSIGNED
        ));
        ALLOWED_TRANSITIONS.put(TicketStatus.WAITING_FOR_USER, EnumSet.of(
            TicketStatus.IN_PROGRESS,
            TicketStatus.RESOLVED
        ));
        ALLOWED_TRANSITIONS.put(TicketStatus.RESOLVED, EnumSet.of(
            TicketStatus.CLOSED,
            TicketStatus.IN_PROGRESS
        ));
        // Closed tickets cannot be reopened via ordinary status update.
        ALLOWED_TRANSITIONS.put(TicketStatus.CLOSED, EnumSet.noneOf(TicketStatus.class));
    }

    public boolean canTransition(TicketStatus from, TicketStatus to) {
        if (from == null || to == null || from == to) {
            return false;
        }
        return ALLOWED_TRANSITIONS.getOrDefault(from, EnumSet.noneOf(TicketStatus.class)).contains(to);
    }

    public boolean canReopen(TicketStatus current) {
        return current == TicketStatus.CLOSED;
    }
}
