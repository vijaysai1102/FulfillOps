package com.fulfillops.fulfillment;

import jakarta.persistence.Embeddable;

@Embeddable
public record TaskItem(String sku, String name, int quantity) {
}
