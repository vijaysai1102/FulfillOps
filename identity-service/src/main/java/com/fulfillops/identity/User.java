package com.fulfillops.identity;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "users")
public class User {

    @Id
    private UUID id;
    private String email;
    private String passwordHash;
    private String fullName;
    private boolean enabled;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private Long version;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_name"))
    private Set<Role> roles = new HashSet<>();

    protected User() {
    }

    public User(String email, String passwordHash, String fullName, Collection<Role> roles) {
        this.id = UUID.randomUUID();
        this.email = email;
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.enabled = true;
        this.createdAt = Instant.now();
        this.updatedAt = createdAt;
        this.roles.addAll(roles);
    }

    public void rename(String newFullName) {
        fullName = newFullName;
        updatedAt = Instant.now();
    }

    public void changePasswordHash(String newPasswordHash) {
        passwordHash = newPasswordHash;
        updatedAt = Instant.now();
    }

    public void changeEnabled(boolean newEnabled) {
        enabled = newEnabled;
        updatedAt = Instant.now();
    }

    public void replaceRoles(Collection<Role> newRoles) {
        roles.clear();
        roles.addAll(newRoles);
        updatedAt = Instant.now();
    }

    public List<String> roleNames() {
        return roles.stream().map(Role::getName).sorted().toList();
    }

    public List<String> permissions() {
        return roles.stream().flatMap(role -> role.getPermissions().stream()).distinct().sorted().toList();
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public String getFullName() {
        return fullName;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
