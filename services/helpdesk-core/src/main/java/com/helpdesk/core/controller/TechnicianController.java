package com.helpdesk.core.controller;

import com.helpdesk.core.domain.enums.Role;
import com.helpdesk.core.dto.AuthDtos.UserSummary;
import com.helpdesk.core.dto.UserDtos.SkillResponse;
import com.helpdesk.core.dto.UserDtos.TechnicianWorkloadResponse;
import com.helpdesk.core.dto.UserDtos.UpdateAvailabilityRequest;
import com.helpdesk.core.dto.UserDtos.UpsertSkillRequest;
import com.helpdesk.core.exception.ForbiddenOperationException;
import com.helpdesk.core.security.UserPrincipal;
import com.helpdesk.core.service.UserService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/technicians")
public class TechnicianController {

    private final UserService userService;

    public TechnicianController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/workloads")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<TechnicianWorkloadResponse>> workloads() {
        return ResponseEntity.ok(userService.getTechnicianWorkloads());
    }

    @PatchMapping("/{technicianId}/availability")
    @PreAuthorize("hasAnyRole('ADMIN', 'TECHNICIAN')")
    public ResponseEntity<UserSummary> updateAvailability(
        @PathVariable UUID technicianId,
        @Valid @RequestBody UpdateAvailabilityRequest request,
        @AuthenticationPrincipal UserPrincipal principal
    ) {
        if (principal.getRole() == Role.TECHNICIAN && !principal.getId().equals(technicianId)) {
            throw new ForbiddenOperationException("Technicians can only update their own availability");
        }
        return ResponseEntity.ok(userService.updateAvailability(technicianId, request));
    }

    @GetMapping("/{technicianId}/skills")
    @PreAuthorize("hasAnyRole('ADMIN', 'TECHNICIAN')")
    public ResponseEntity<List<SkillResponse>> listSkills(@PathVariable UUID technicianId) {
        return ResponseEntity.ok(userService.getTechnicianSkills(technicianId));
    }

    @PutMapping("/{technicianId}/skills")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<SkillResponse> upsertSkill(
        @PathVariable UUID technicianId,
        @Valid @RequestBody UpsertSkillRequest request
    ) {
        return ResponseEntity.ok(userService.upsertSkill(technicianId, request));
    }

    @DeleteMapping("/{technicianId}/skills/{categoryId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Void> deleteSkill(
        @PathVariable UUID technicianId,
        @PathVariable UUID categoryId
    ) {
        userService.deleteSkill(technicianId, categoryId);
        return ResponseEntity.noContent().build();
    }
}
