package com.helpdesk.core.service;

import com.helpdesk.core.domain.entity.Category;
import com.helpdesk.core.domain.entity.TechnicianSkill;
import com.helpdesk.core.domain.entity.User;
import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.domain.enums.TicketStatus;
import com.helpdesk.core.dto.AuthDtos.UserSummary;
import com.helpdesk.core.dto.UserDtos.CreateUserRequest;
import com.helpdesk.core.dto.UserDtos.SkillResponse;
import com.helpdesk.core.dto.UserDtos.TechnicianWorkloadResponse;
import com.helpdesk.core.dto.UserDtos.UpdateAvailabilityRequest;
import com.helpdesk.core.dto.UserDtos.UpsertSkillRequest;
import com.helpdesk.core.exception.BadRequestException;
import com.helpdesk.core.exception.ConflictException;
import com.helpdesk.core.exception.ResourceNotFoundException;
import com.helpdesk.core.repository.CategoryRepository;
import com.helpdesk.core.repository.TechnicianSkillRepository;
import com.helpdesk.core.repository.TicketRepository;
import com.helpdesk.core.repository.UserRepository;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    public static final Set<TicketStatus> ACTIVE_WORKLOAD_STATUSES = EnumSet.of(
        TicketStatus.ASSIGNED,
        TicketStatus.IN_PROGRESS,
        TicketStatus.WAITING_FOR_USER
    );

    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final TechnicianSkillRepository skillRepository;
    private final TicketRepository ticketRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(
        UserRepository userRepository,
        CategoryRepository categoryRepository,
        TechnicianSkillRepository skillRepository,
        TicketRepository ticketRepository,
        PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.skillRepository = skillRepository;
        this.ticketRepository = ticketRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserSummary createUser(CreateUserRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("Email is already registered");
        }
        User user = new User(
            email,
            passwordEncoder.encode(request.password()),
            request.fullName().trim(),
            request.role()
        );
        if (request.available() != null) {
            user.setAvailable(request.available());
        }
        if (request.maxConcurrentTickets() != null) {
            user.setMaxConcurrentTickets(request.maxConcurrentTickets());
        }
        return AuthService.toUserSummary(userRepository.save(user));
    }

    @Transactional(readOnly = true)
    public List<UserSummary> listUsers() {
        return userRepository.findAll().stream()
            .map(AuthService::toUserSummary)
            .toList();
    }

    @Transactional(readOnly = true)
    public UserSummary getUser(UUID id) {
        User user = findUserOrThrow(id);
        return AuthService.toUserSummary(user);
    }

    @Transactional
    public UserSummary updateAvailability(UUID technicianId, UpdateAvailabilityRequest request) {
        User user = findUserOrThrow(technicianId);
        if (user.getRole() != Role.TECHNICIAN) {
            throw new BadRequestException("Availability applies only to TECHNICIAN accounts");
        }
        user.setAvailable(request.available());
        if (request.maxConcurrentTickets() != null) {
            user.setMaxConcurrentTickets(request.maxConcurrentTickets());
        }
        return AuthService.toUserSummary(userRepository.save(user));
    }

    @Transactional
    public SkillResponse upsertSkill(UUID technicianId, UpsertSkillRequest request) {
        User technician = findUserOrThrow(technicianId);
        if (technician.getRole() != Role.TECHNICIAN) {
            throw new BadRequestException("Skills can only be assigned to TECHNICIAN accounts");
        }
        Category category = categoryRepository.findById(request.categoryId())
            .orElseThrow(() -> new ResourceNotFoundException("Category not found"));

        TechnicianSkill skill = skillRepository.findByTechnicianIdAndCategoryId(technicianId, category.getId())
            .orElseGet(() -> new TechnicianSkill(technician, category, request.proficiencyLevel()));
        skill.setProficiencyLevel(request.proficiencyLevel());
        return toSkillResponse(skillRepository.save(skill));
    }

    @Transactional(readOnly = true)
    public List<SkillResponse> getTechnicianSkills(UUID technicianId) {
        findUserOrThrow(technicianId);
        return skillRepository.findByTechnicianId(technicianId).stream()
            .map(this::toSkillResponse)
            .toList();
    }

    @Transactional
    public void deleteSkill(UUID technicianId, UUID categoryId) {
        findUserOrThrow(technicianId);
        skillRepository.deleteByTechnicianIdAndCategoryId(technicianId, categoryId);
    }

    /**
     * Deterministic workload calculation used by admins and later by the AI Assignment Agent.
     */
    @Transactional(readOnly = true)
    public List<TechnicianWorkloadResponse> getTechnicianWorkloads() {
        return userRepository.findByRole(Role.TECHNICIAN).stream()
            .map(tech -> {
                long activeTickets = ticketRepository.countByTechnicianIdAndStatusIn(
                    tech.getId(),
                    ACTIVE_WORKLOAD_STATUSES
                );
                boolean eligible = tech.isAvailable() && activeTickets < tech.getMaxConcurrentTickets();
                List<SkillResponse> skills = skillRepository.findByTechnicianId(tech.getId()).stream()
                    .map(this::toSkillResponse)
                    .toList();
                return new TechnicianWorkloadResponse(
                    tech.getId(),
                    tech.getEmail(),
                    tech.getFullName(),
                    tech.isAvailable(),
                    activeTickets,
                    tech.getMaxConcurrentTickets(),
                    eligible,
                    skills
                );
            })
            .toList();
    }

    public User findUserOrThrow(UUID id) {
        return userRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    private SkillResponse toSkillResponse(TechnicianSkill skill) {
        return new SkillResponse(
            skill.getId(),
            skill.getCategory().getId(),
            skill.getCategory().getCode(),
            skill.getCategory().getName(),
            skill.getProficiencyLevel()
        );
    }
}
