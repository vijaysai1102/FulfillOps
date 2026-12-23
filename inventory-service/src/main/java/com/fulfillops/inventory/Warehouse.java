package com.fulfillops.inventory;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.UUID;

@Entity
@Table(name = "warehouses")
public class Warehouse {

    @Id
    private UUID id;
    private String code;
    private String name;
    private String city;
    private String region;
    private boolean active;
    @Version
    private Long version;

    protected Warehouse() {
    }

    public Warehouse(String code, String name, String city, String region) {
        this.id = UUID.randomUUID();
        this.code = code.trim().toUpperCase();
        update(name, city, region, true);
    }

    public final void update(String newName, String newCity, String newRegion, boolean newActive) {
        name = newName.trim();
        city = newCity.trim();
        region = newRegion.trim();
        active = newActive;
    }

    public UUID getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getCity() {
        return city;
    }

    public String getRegion() {
        return region;
    }

    public boolean isActive() {
        return active;
    }
}
