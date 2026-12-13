package com.helpdesk.core.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
    name = "technician_skills",
    uniqueConstraints = {
        @UniqueConstraint(name = "uk_technician_category", columnNames = {"technician_id", "category_id"})
    }
)
public class TechnicianSkill {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "technician_id", nullable = false)
    private User technician;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(name = "proficiency_level", nullable = false)
    private int proficiencyLevel = 3;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public TechnicianSkill() {
    }

    public TechnicianSkill(User technician, Category category, int proficiencyLevel) {
        this.technician = technician;
        this.category = category;
        this.proficiencyLevel = proficiencyLevel;
    }

    @PrePersist
    void onCreate() {
        this.createdAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public User getTechnician() {
        return technician;
    }

    public Category getCategory() {
        return category;
    }

    public int getProficiencyLevel() {
        return proficiencyLevel;
    }

    public void setProficiencyLevel(int proficiencyLevel) {
        this.proficiencyLevel = proficiencyLevel;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
