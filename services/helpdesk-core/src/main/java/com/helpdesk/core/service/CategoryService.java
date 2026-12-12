package com.helpdesk.core.service;

import com.helpdesk.core.config.CacheConfig;
import com.helpdesk.core.domain.entity.Category;
import com.helpdesk.core.dto.CategoryDtos.CategoryRequest;
import com.helpdesk.core.dto.CategoryDtos.CategoryResponse;
import com.helpdesk.core.exception.ConflictException;
import com.helpdesk.core.exception.ResourceNotFoundException;
import com.helpdesk.core.repository.CategoryRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CategoryService {

    private final CategoryRepository categoryRepository;

    public CategoryService(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Cacheable(cacheNames = CacheConfig.CATEGORIES_CACHE, key = "#activeOnly")
    @Transactional(readOnly = true)
    public List<CategoryResponse> listCategories(boolean activeOnly) {
        List<Category> categories = activeOnly
            ? categoryRepository.findByActiveTrueOrderByCodeAsc()
            : categoryRepository.findAll();
        return categories.stream().map(this::toResponse).toList();
    }

    @CacheEvict(cacheNames = CacheConfig.CATEGORIES_CACHE, allEntries = true)
    @Transactional
    public CategoryResponse createCategory(CategoryRequest request) {
        String code = request.code().trim().toUpperCase();
        if (categoryRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("Category code already exists: " + code);
        }
        Category category = new Category(code, request.name().trim(), request.description());
        if (request.active() != null) {
            category.setActive(request.active());
        }
        return toResponse(categoryRepository.save(category));
    }

    @CacheEvict(cacheNames = CacheConfig.CATEGORIES_CACHE, allEntries = true)
    @Transactional
    public CategoryResponse updateCategory(UUID id, CategoryRequest request) {
        Category category = categoryRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Category not found"));
        String code = request.code().trim().toUpperCase();
        categoryRepository.findByCodeIgnoreCase(code)
            .filter(existing -> !existing.getId().equals(id))
            .ifPresent(existing -> {
                throw new ConflictException("Category code already exists: " + code);
            });

        category.setCode(code);
        category.setName(request.name().trim());
        category.setDescription(request.description());
        if (request.active() != null) {
            category.setActive(request.active());
        }
        return toResponse(categoryRepository.save(category));
    }

    private CategoryResponse toResponse(Category category) {
        return new CategoryResponse(
            category.getId(),
            category.getCode(),
            category.getName(),
            category.getDescription(),
            category.isActive(),
            category.getCreatedAt(),
            category.getUpdatedAt()
        );
    }
}
