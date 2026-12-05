package com.smartlibrary.backend.security;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.repository.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Loads user credentials and roles from PostgreSQL for Spring Security authentication.
 * Supports login by either email address or student USN while preserving canonical email as principal name.
 */
@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (username == null || username.isBlank()) {
            throw new UsernameNotFoundException("Login identifier must not be blank");
        }

        String trimmed = username.trim();
        String normalizedEmail = trimmed.toLowerCase(Locale.ROOT);
        String normalizedUsn = trimmed.toUpperCase(Locale.ROOT);

        User user = userRepository.findByEmailIgnoreCase(normalizedEmail)
                .or(() -> userRepository.findByUsnIgnoreCase(normalizedUsn))
                .orElseThrow(() -> new UsernameNotFoundException(
                        "User not found for login identifier: " + normalizedEmail));

        return new LibraryUserDetails(user);
    }
}
