package com.helpdesk.core.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.helpdesk.core.domain.entity.Category;
import com.helpdesk.core.domain.entity.Ticket;
import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Priority;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.domain.enums.TicketStatus;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

@DataJpaTest
@ActiveProfiles("test")
class TicketRepositoryTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TicketRepository ticketRepository;

    @Test
    void persistsTicketAndCountsTechnicianActiveWorkload() {
        User employee = userRepository.save(new User("emp@univ.ma", "hash", "Sara Employee", Role.EMPLOYEE));
        User technician = userRepository.save(new User("tech@univ.ma", "hash", "Karim Tech", Role.TECHNICIAN));
        Category category = categoryRepository.save(new Category("NETWORK", "Network", "Network issues"));

        Ticket ticket = new Ticket();
        ticket.setReference("TKT-2026-000001");
        ticket.setTitle("Wi-Fi unreachable in building B");
        ticket.setDescription("No DHCP lease since 09:00");
        ticket.setCategory(category);
        ticket.setPriority(Priority.HIGH);
        ticket.setStatus(TicketStatus.IN_PROGRESS);
        ticket.setCreator(employee);
        ticket.setTechnician(technician);

        Ticket saved = ticketRepository.saveAndFlush(ticket);
        assertNotNull(saved.getId());
        assertEquals(1L, ticketRepository.countByTechnicianIdAndStatusIn(
            technician.getId(),
            Set.of(TicketStatus.ASSIGNED, TicketStatus.IN_PROGRESS, TicketStatus.WAITING_FOR_USER)
        ));
    }

    @Test
    void rejectsDuplicateUserEmail() {
        userRepository.saveAndFlush(new User("dup@univ.ma", "hash", "User One", Role.EMPLOYEE));
        assertThrows(
            DataIntegrityViolationException.class,
            () -> userRepository.saveAndFlush(new User("dup@univ.ma", "hash", "User Two", Role.EMPLOYEE))
        );
    }
}
