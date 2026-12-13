package com.helpdesk.core.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

public final class CategoryDtos {

    private CategoryDtos() {
    }

    public record CategoryRequest(
        @NotBlank(message = "Category code is required")
        @Pattern(regexp = "^[A-Z0-9_]{2,40}$", message = "Category code must be uppercase alphanumeric with underscores")
        String code,

        @NotBlank(message = "Category name is required")
        @Size(min = 2, max = 100, message = "Category name must be between 2 and 100 characters")
        String name,

        @Size(max = 500)
        String description,

        Boolean active
    ) {
    }

    public record CategoryResponse(
        UUID id,
        String code,
        String name,
        String description,
        boolean active,
        Instant createdAt,
        Instant updatedAt
    ) implements Serializable {

        private static final long serialVersionUID = 1L;
    }
}
