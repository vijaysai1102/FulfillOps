package com.fulfillops.fulfillment;

import jakarta.persistence.Embeddable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Embeddable
public record ShippingAddress(String recipient, String addressLine, String city, String region, String postalCode,
                              @JdbcTypeCode(SqlTypes.CHAR) String country) {
}
