package com.fulfillops.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fulfillops.common.error.ApiException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class IdempotencyStore {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public IdempotencyStore(JdbcTemplate jdbcTemplate, ObjectMapper objectMapper) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
    }

    /** Returns the earlier order for this key, or refuses if the key was used for a different request. */
    public Optional<UUID> findOrder(UUID customerId, String key, String requestHash) {
        return jdbcTemplate.query("""
                SELECT order_id, request_hash FROM idempotency_records WHERE customer_id = ? AND idempotency_key = ?
                """, (row, index) -> {
                    if (!requestHash.equals(row.getString("request_hash"))) {
                        throw ApiException.unprocessable("IDEMPOTENCY_KEY_REUSED",
                                "This idempotency key was already used for a different order");
                    }
                    return row.getObject("order_id", UUID.class);
                }, customerId, key).stream().findFirst();
    }

    /** Claims the key. A concurrent claim blocks here until the other transaction ends. */
    public boolean claim(UUID customerId, String key, String requestHash, UUID orderId) {
        return jdbcTemplate.update("""
                INSERT INTO idempotency_records (customer_id, idempotency_key, request_hash, order_id)
                VALUES (?, ?, ?, ?) ON CONFLICT (customer_id, idempotency_key) DO NOTHING
                """, customerId, key, requestHash, orderId) == 1;
    }

    public String hash(Object request) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writeValueAsBytes(request)));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The request cannot be hashed", exception);
        }
    }
}
