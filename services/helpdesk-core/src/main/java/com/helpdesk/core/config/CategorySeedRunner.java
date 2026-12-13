package com.helpdesk.core.config;

import com.helpdesk.core.domain.entity.Category;
import com.helpdesk.core.repository.CategoryRepository;
import java.util.List;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Ensures default categories exist even when Flyway is disabled (e.g., H2 test profile).
 */
@Component
public class CategorySeedRunner implements CommandLineRunner {

    private static final List<Category> DEFAULT_CATEGORIES = List.of(
        new Category("NETWORK", "Network & Connectivity", "VPN, DNS, Wi-Fi, switches, and network latency issues"),
        new Category("DATABASE", "Database Systems", "PostgreSQL, connection pools, slow queries, and backups"),
        new Category("ACCESS", "Access & Identity", "Accounts, SSO, permissions, and password resets"),
        new Category("HARDWARE", "Hardware & Devices", "Laptops, monitors, docking stations, and peripherals"),
        new Category("SOFTWARE", "Software & Applications", "IDE, office suites, internal tools, and crashes"),
        new Category("SECURITY", "Security Incidents", "Phishing, suspicious activity, and vulnerability alerts"),
        new Category("OTHER", "Other", "General IT support requests")
    );

    private final CategoryRepository categoryRepository;

    public CategorySeedRunner(CategoryRepository categoryRepository) {
        this.categoryRepository = categoryRepository;
    }

    @Override
    public void run(String... args) {
        for (Category defaultCat : DEFAULT_CATEGORIES) {
            if (!categoryRepository.existsByCodeIgnoreCase(defaultCat.getCode())) {
                categoryRepository.save(new Category(
                    defaultCat.getCode(),
                    defaultCat.getName(),
                    defaultCat.getDescription()
                ));
            }
        }
    }
}
