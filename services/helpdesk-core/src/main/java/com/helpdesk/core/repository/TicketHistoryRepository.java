package com.helpdesk.core.repository;

import com.helpdesk.core.domain.entity.TicketHistory;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TicketHistoryRepository extends JpaRepository<TicketHistory, UUID> {
    List<TicketHistory> findByTicketIdOrderByCreatedAtDesc(UUID ticketId);
}
