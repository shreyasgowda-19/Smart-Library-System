package com.smartlibrary.backend.config;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Bootstraps the initial ADMIN account at startup when no ADMIN exists in the database.
 */
@Component
public class AdminBootstrapInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String initialAdminName;
    private final String initialAdminEmail;
    private final String initialAdminPassword;

    public AdminBootstrapInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.bootstrap.admin.name:}") String initialAdminName,
            @Value("${app.bootstrap.admin.email:}") String initialAdminEmail,
            @Value("${app.bootstrap.admin.password:}") String initialAdminPassword
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.initialAdminName = initialAdminName;
        this.initialAdminEmail = initialAdminEmail;
        this.initialAdminPassword = initialAdminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        bootstrapInitialAdmin();
    }

    public void bootstrapInitialAdmin() {
        if (userRepository.existsByRole(UserRole.ADMIN)) {
            log.info("Initial ADMIN bootstrap skipped: an ADMIN account already exists.");
            return;
        }

        if (isBlank(initialAdminName) || isBlank(initialAdminEmail) || isBlank(initialAdminPassword)) {
            log.warn("Initial ADMIN bootstrap skipped: INITIAL_ADMIN_NAME, INITIAL_ADMIN_EMAIL, and INITIAL_ADMIN_PASSWORD must all be configured.");
            return;
        }

        String normalizedEmail = initialAdminEmail.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            log.warn("Initial ADMIN bootstrap skipped: an account with the configured email already exists.");
            return;
        }

        String encodedPassword = passwordEncoder.encode(initialAdminPassword);
        User admin = new User(
                initialAdminName.trim(),
                normalizedEmail,
                encodedPassword,
                UserRole.ADMIN
        );
        userRepository.save(admin);
        log.info("Initial ADMIN account bootstrapped successfully.");
    }

    private boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
