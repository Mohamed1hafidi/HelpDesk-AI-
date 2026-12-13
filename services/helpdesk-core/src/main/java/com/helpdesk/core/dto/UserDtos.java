package com.helpdesk.core.dto;

import com.helpdesk.core.domain.enums.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

public final class UserDtos {

    private UserDtos() {
    }

    public record CreateUserRequest(
        @NotBlank(message = "Email is required")
        @Email(message = "Email must be valid")
        String email,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 100, message = "Password must be between 8 and 100 characters")
        String password,

        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 120, message = "Full name must be between 2 and 120 characters")
        String fullName,

        @NotNull(message = "Role is required")
        Role role,

        Boolean available,

        @Min(1) @Max(50)
        Integer maxConcurrentTickets
    ) {
    }

    public record UpdateAvailabilityRequest(
        @NotNull(message = "Available flag is required")
        Boolean available,

        @Min(1) @Max(50)
        Integer maxConcurrentTickets
    ) {
    }

    public record UpsertSkillRequest(
        @NotNull(message = "Category ID is required")
        UUID categoryId,

        @Min(value = 1, message = "Proficiency level must be between 1 and 5")
        @Max(value = 5, message = "Proficiency level must be between 1 and 5")
        int proficiencyLevel
    ) {
    }

    public record SkillResponse(
        UUID id,
        UUID categoryId,
        String categoryCode,
        String categoryName,
        int proficiencyLevel
    ) {
    }

    public record TechnicianWorkloadResponse(
        UUID technicianId,
        String email,
        String fullName,
        boolean available,
        long activeTickets,
        int maxConcurrentTickets,
        boolean eligibleForAssignment,
        List<SkillResponse> skills
    ) {
    }
}
