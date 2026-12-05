package com.smartlibrary.backend.security;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * Authenticated principal wrapping canonical email identity alongside password-rotation state.
 */
public class LibraryUserDetails implements UserDetails {

    private final Long id;
    private final String canonicalEmail;
    private final String usn;
    private final String password;
    private final UserRole role;
    private final boolean mustChangePassword;
    private final Collection<? extends GrantedAuthority> authorities;

    public LibraryUserDetails(User user) {
        this.id = user.getId();
        this.canonicalEmail = user.getEmail();
        this.usn = user.getUsn();
        this.password = user.getPassword();
        this.role = user.getRole();
        this.mustChangePassword = user.isMustChangePassword();
        this.authorities = List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
    }

    public Long getId() {
        return id;
    }

    public String getUsn() {
        return usn;
    }

    public UserRole getRole() {
        return role;
    }

    public boolean isMustChangePassword() {
        return mustChangePassword;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public String getUsername() {
        return canonicalEmail;
    }
}
