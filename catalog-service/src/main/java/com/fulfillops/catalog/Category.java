package com.fulfillops.catalog;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "categories")
public class Category {

    @Id
    private UUID id;
    private String name;
    private String description;
    private Instant createdAt;
    @Version
    private Long version;

    protected Category() {
    }

    public Category(String name, String description) {
        this.id = UUID.randomUUID();
        this.createdAt = Instant.now();
        update(name, description);
    }

    public final void update(String newName, String newDescription) {
        name = newName.trim();
        description = newDescription == null ? "" : newDescription.trim();
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }
}
