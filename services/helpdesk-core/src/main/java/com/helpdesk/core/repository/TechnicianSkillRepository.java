package com.helpdesk.core.repository;

import com.helpdesk.core.domain.entity.TechnicianSkill;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TechnicianSkillRepository extends JpaRepository<TechnicianSkill, UUID> {
    List<TechnicianSkill> findByTechnicianId(UUID technicianId);

    Optional<TechnicianSkill> findByTechnicianIdAndCategoryId(UUID technicianId, UUID categoryId);

    void deleteByTechnicianIdAndCategoryId(UUID technicianId, UUID categoryId);
}
