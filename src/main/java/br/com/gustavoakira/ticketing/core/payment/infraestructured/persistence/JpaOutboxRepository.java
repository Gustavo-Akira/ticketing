package br.com.gustavoakira.ticketing.core.payment.infraestructured.persistence;

import br.com.gustavoakira.ticketing.core.payment.application.ClaimOutboxMessage;
import br.com.gustavoakira.ticketing.core.payment.port.OutboxRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.UUID;

@Repository
public class JpaOutboxRepository implements OutboxRepository {

    private final SpringDataJpaOutboxRepository springDataJpaOutboxRepository;

    public JpaOutboxRepository(SpringDataJpaOutboxRepository springDataJpaOutboxRepository) {
        this.springDataJpaOutboxRepository = springDataJpaOutboxRepository;
    }

    @Override
    public void enqueuePayment(UUID paymentId, Instant occurredAt) {
        springDataJpaOutboxRepository.save(new OutboxEntity(paymentId, occurredAt));
    }

    @Override
    @Transactional
    public ClaimOutboxMessage claimPayment(Instant claimedUntil) {
        var candidate = springDataJpaOutboxRepository.lockOldestDuePayment();
        if (candidate.isEmpty()) {
            return null;
        }
        var message = candidate.get();
        message.setClaimedUntil(claimedUntil);
        message.addAttemptsCount();
        message.setClaimVersion(message.getClaimVersion() + 1);
        return new ClaimOutboxMessage(message.getId(), message.getPaymentId(), message.getClaimedUntil(), message.getClaimVersion());
    }

    @Override
    @Transactional
    public int markSent(Long outboxId, Integer claimVersion) {
        return springDataJpaOutboxRepository.markAsSent(outboxId, claimVersion);
    }

    @Override
    @Transactional
    public void reschedule(Long outboxId, Instant rescheduledAt, Integer claimVersion) {
        if (springDataJpaOutboxRepository.reschedule(outboxId, rescheduledAt, claimVersion) == 0) {
            if (!springDataJpaOutboxRepository.existsById(outboxId)) {
                throw new NoSuchElementException("Outbox message not found");
            }
            throw new IllegalStateException("Claim is no longer active or version does not match");
        }
    }
}
