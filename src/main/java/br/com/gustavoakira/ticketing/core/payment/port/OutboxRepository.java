package br.com.gustavoakira.ticketing.core.payment.port;


import java.time.Instant;
import java.util.UUID;

public interface OutboxRepository {
    void enqueuePayment(UUID paymentId, Instant occurredAt);
}
