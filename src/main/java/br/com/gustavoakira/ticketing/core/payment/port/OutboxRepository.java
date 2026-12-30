package br.com.gustavoakira.ticketing.core.payment.port;


import br.com.gustavoakira.ticketing.core.payment.application.ClaimOutboxMessage;

import java.time.Instant;
import java.util.UUID;

public interface OutboxRepository {
    void enqueuePayment(UUID paymentId, Instant occurredAt);

    /** Claims the oldest available payment or returns null if none are due and unlocked. */
    ClaimOutboxMessage claimPayment(Instant claimedUntil);

    int markSent(Long outboxId, Integer claimVersion);

    void reschedule(Long outboxId, Instant rescheduledAt, Integer claimVersion);
}
