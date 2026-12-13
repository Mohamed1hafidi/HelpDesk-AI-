package com.helpdesk.core.service;

import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.domain.enums.TicketStatus;
import com.helpdesk.core.dto.TicketDtos.DashboardStatsResponse;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DashboardService {

    private final TicketRepository ticketRepository;
    private final UserRepository userRepository;

    public DashboardService(TicketRepository ticketRepository, UserRepository userRepository) {
        this.ticketRepository = ticketRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public DashboardStatsResponse getStats() {
        Map<TicketStatus, Long> byStatus = new EnumMap<>(TicketStatus.class);
        for (TicketStatus status : TicketStatus.values()) {
            byStatus.put(status, ticketRepository.countByStatus(status));
        }

        Map<Priority, Long> byPriority = new EnumMap<>(Priority.class);
        for (Priority priority : Priority.values()) {
            byPriority.put(priority, ticketRepository.countByPriority(priority));
        }

        long availableTechnicians = userRepository.findByRoleAndAvailableTrue(Role.TECHNICIAN).size();
        return new DashboardStatsResponse(
            ticketRepository.count(),
            byStatus,
            byPriority,
            availableTechnicians
        );
    }
}
