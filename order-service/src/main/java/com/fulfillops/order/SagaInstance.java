package com.fulfillops.order;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Durable workflow position. After a restart the watchdog continues from here. */
@Entity
@Table(name = "saga_instances")
public class SagaInstance {

    public enum Step {
        AWAITING_RESERVATION,
        AWAITING_FULFILLMENT,
        AWAITING_FULFILLMENT_CANCELLATION,
        AWAITING_RELEASE,
        COMPLETED
    }

    @Id
    private UUID orderId;
    @Enumerated(EnumType.STRING)
    private Step step;
    private int attempts;
    private Instant deadline;
    private String lastError;
    private Instant createdAt;
    private Instant updatedAt;

    protected SagaInstance() {
    }

    public SagaInstance(UUID orderId) {
        this.orderId = orderId;
        this.createdAt = Instant.now();
    }

    /** Waits for a reply that must arrive within the timeout. */
    public void awaitReply(Step newStep, Duration timeout) {
        step = newStep;
        attempts = 1;
        deadline = Instant.now().plus(timeout);
        updatedAt = Instant.now();
    }

    /** Waits for people in the warehouse, which has no fixed time limit. */
    public void awaitFulfillment() {
        step = Step.AWAITING_FULFILLMENT;
        attempts = 0;
        deadline = null;
        updatedAt = Instant.now();
    }

    public void recordRetry(Duration timeout) {
        attempts++;
        deadline = Instant.now().plus(timeout);
        lastError = "No reply in step " + step + "; attempt " + attempts;
        updatedAt = Instant.now();
    }

    public void complete() {
        step = Step.COMPLETED;
        deadline = null;
        updatedAt = Instant.now();
    }

    public boolean isOverdue() {
        return deadline != null && deadline.isBefore(Instant.now());
    }

    public UUID getOrderId() {
        return orderId;
    }

    public Step getStep() {
        return step;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getDeadline() {
        return deadline;
    }

    public String getLastError() {
        return lastError;
    }
}
