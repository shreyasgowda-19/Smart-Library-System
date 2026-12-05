package com.smartlibrary.backend.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;

/**
 * Spring Security configuration for stateless REST API endpoints and role-based access control.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/auth/change-password").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/users").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/users/*/password").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/users", "/api/users/**").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.POST, "/api/books").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.PUT, "/api/books/**").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.DELETE, "/api/books/**").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.GET, "/api/books", "/api/books/**").hasAnyRole("ADMIN", "LIBRARIAN", "STUDENT")
                        .requestMatchers(HttpMethod.POST, "/api/borrowings/issue", "/api/borrowings/*/return").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.POST, "/api/borrowings/*/request-return").hasRole("STUDENT")
                        .requestMatchers(HttpMethod.POST, "/api/borrowings/*/approve-return").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/borrowings", "/api/borrowings/overdue", "/api/borrowings/return-requests").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.GET, "/api/borrowings/student/*", "/api/borrowings/*").hasAnyRole("ADMIN", "LIBRARIAN", "STUDENT")
                        .requestMatchers(HttpMethod.POST, "/api/reservations").hasRole("STUDENT")
                        .requestMatchers(HttpMethod.PUT, "/api/reservations/*/fulfill").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.PUT, "/api/reservations/*/cancel").hasAnyRole("ADMIN", "LIBRARIAN", "STUDENT")
                        .requestMatchers(HttpMethod.GET, "/api/reservations", "/api/reservations/pending").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.GET, "/api/reservations/student/*", "/api/reservations/*").hasAnyRole("ADMIN", "LIBRARIAN", "STUDENT")
                        .requestMatchers(HttpMethod.GET, "/api/fines/summary").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/fines").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.PUT, "/api/fines/*/pay").hasAnyRole("ADMIN", "LIBRARIAN")
                        .requestMatchers(HttpMethod.GET, "/api/fines/student/*").hasAnyRole("ADMIN", "LIBRARIAN", "STUDENT")
                        .requestMatchers(HttpMethod.POST, "/api/payments/razorpay/webhook").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/payments/razorpay/order", "/api/payments/razorpay/verify").hasRole("STUDENT")
                        .requestMatchers(HttpMethod.GET, "/api/payments/reconciliations").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.PUT, "/api/payments/reconciliations/*/resolve").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/notifications/trigger").hasRole("ADMIN")
                        .anyRequest().authenticated()
                )
                .addFilterAfter(new PasswordChangeRequiredFilter(), BasicAuthenticationFilter.class)
                .build();
    }
}
