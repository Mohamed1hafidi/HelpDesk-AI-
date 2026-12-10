package com.helpdesk.core.domain.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helpdesk.core.domain.enums.TicketStatus;
import org.junit.jupiter.api.Test;

class TicketStateMachineTest {

    private final TicketStateMachine stateMachine = new TicketStateMachine();

    @Test
    void allowsValidWorkflowTransitions() {
        assertTrue(stateMachine.canTransition(TicketStatus.OPEN, TicketStatus.AI_PENDING));
        assertTrue(stateMachine.canTransition(TicketStatus.AI_PENDING, TicketStatus.TRIAGED));
        assertTrue(stateMachine.canTransition(TicketStatus.TRIAGED, TicketStatus.ASSIGNED));
        assertTrue(stateMachine.canTransition(TicketStatus.ASSIGNED, TicketStatus.IN_PROGRESS));
        assertTrue(stateMachine.canTransition(TicketStatus.IN_PROGRESS, TicketStatus.WAITING_FOR_USER));
        assertTrue(stateMachine.canTransition(TicketStatus.WAITING_FOR_USER, TicketStatus.IN_PROGRESS));
        assertTrue(stateMachine.canTransition(TicketStatus.IN_PROGRESS, TicketStatus.RESOLVED));
        assertTrue(stateMachine.canTransition(TicketStatus.RESOLVED, TicketStatus.CLOSED));
    }

    @Test
    void rejectsInvalidAndSelfTransitions() {
        assertFalse(stateMachine.canTransition(TicketStatus.OPEN, TicketStatus.OPEN));
        assertFalse(stateMachine.canTransition(TicketStatus.OPEN, TicketStatus.CLOSED));
        assertFalse(stateMachine.canTransition(TicketStatus.AI_PENDING, TicketStatus.RESOLVED));
    }

    @Test
    void preventsOrdinaryReopeningOfClosedTickets() {
        for (TicketStatus target : TicketStatus.values()) {
            assertFalse(stateMachine.canTransition(TicketStatus.CLOSED, target));
        }
        assertTrue(stateMachine.canReopen(TicketStatus.CLOSED));
        assertFalse(stateMachine.canReopen(TicketStatus.RESOLVED));
    }
}
