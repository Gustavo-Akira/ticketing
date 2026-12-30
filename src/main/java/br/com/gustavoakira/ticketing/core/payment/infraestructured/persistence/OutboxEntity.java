package br.com.gustavoakira.ticketing.core.payment.infraestructured.persistence;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "payment_outbox")
public class OutboxEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private UUID paymentId;
    @Enumerated(EnumType.STRING)
    private OutboxStatus status= OutboxStatus.PENDING;

    private Integer claimVersion=0;

    private Integer attemptsCount=0;

    private Instant nextAttemptAt;

    private Instant createdAt;

    private Instant claimedUntil;

    protected OutboxEntity() {}

    public OutboxEntity(UUID paymentId, Instant now) {
        this.paymentId = Objects.requireNonNull(paymentId);
        this.createdAt = Objects.requireNonNull(now);
        this.nextAttemptAt = now;
    }

    public Long getId() {
        return id;
    }


    public UUID getPaymentId() {
        return paymentId;
    }

    public OutboxStatus getStatus() {
        return status;
    }
    public void changeToSent() {
        this.status = OutboxStatus.SENT;
    }

    public Integer getAttemptsCount() {
        return attemptsCount;
    }

    public void addAttemptsCount() {
        this.attemptsCount += 1;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public void setNextAttemptAt(Instant nextAttemptAt) {
        this.nextAttemptAt = nextAttemptAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setClaimedUntil(Instant claimedUntil) {
        if (claimedUntil == null || !claimedUntil.isAfter(Instant.now())) {
            throw new IllegalArgumentException("claimedUntil must be in the future");
        }
        this.claimedUntil = claimedUntil;
    }

    public void releaseClaimedUntil() {
        this.claimedUntil = null;
    }

    public Instant getClaimedUntil() {
        return claimedUntil;
    }

    public Integer getClaimVersion() {
        return claimVersion;
    }

    public void setClaimVersion(Integer claimVersion) {
        this.claimVersion = claimVersion;
    }
}

