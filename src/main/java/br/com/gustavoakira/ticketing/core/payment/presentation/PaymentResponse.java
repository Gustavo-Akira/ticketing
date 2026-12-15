package br.com.gustavoakira.ticketing.core.payment.presentation;

import br.com.gustavoakira.ticketing.core.payment.domain.Payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        String idempotencyKey,
        String paymentType,
        String paymentStatus,
        BigDecimal amount,
        String currency,
        Instant createdAt,
        Instant expiresAt
) {
    public static PaymentResponse fromPayment(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getIdempotencyKey(),
                payment.getType().name(),
                payment.getStatus().name(),
                payment.getReservationSnapshot().getAmount(),
                payment.getReservationSnapshot().getCurrency(),
                payment.getCreatedAt(),
                payment.getExpiresAt()
        );
    }
}
