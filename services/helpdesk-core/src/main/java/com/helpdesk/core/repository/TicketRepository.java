package com.helpdesk.core.repository;

import com.helpdesk.core.domain.entity.Ticket;
import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.TicketStatus;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface TicketRepository extends JpaRepository<Ticket, UUID>, JpaSpecificationExecutor<Ticket> {
    Optional<Ticket> findByReference(String reference);

    long countByTechnicianIdAndStatusIn(UUID technicianId, Collection<TicketStatus> statuses);

    long countByStatus(TicketStatus status);

    long countByPriority(Priority priority);
}
