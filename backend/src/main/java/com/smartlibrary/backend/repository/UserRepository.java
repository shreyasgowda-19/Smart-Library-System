package com.smartlibrary.backend.repository;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository for {@link User} entities.
 */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    Optional<User> findByUsnIgnoreCase(String usn);

    boolean existsByUsnIgnoreCase(String usn);

    boolean existsByRole(UserRole role);

    List<User> findAllByRole(UserRole role);
}
