package br.com.gustavoakira.ticketing.core.payment.infraestructured.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;


public interface SpringDataJpaOutboxRepository extends JpaRepository<OutboxEntity, Long> {
    @Query(value = """
            SELECT * FROM payment_outbox
            WHERE status = 'PENDING'
              AND next_attempt_at <= NOW()
              AND (claimed_until IS NULL OR claimed_until <= NOW())
            ORDER BY created_at, id
            LIMIT 1 FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<OutboxEntity> lockOldestDuePayment();

    @Query(value = """
            UPDATE payment_outbox
            SET status = 'SENT'
            WHERE id = ?1 AND claim_version = ?2
              AND status = 'PENDING'
              AND claimed_until > clock_timestamp()
            """, nativeQuery = true)
    @Modifying
    int markAsSent(Long id, Integer claimVersion);

    @Query(value = """
            UPDATE payment_outbox
            SET claimed_until = NULL, next_attempt_at = ?2
            WHERE id = ?1 AND claim_version = ?3
              AND status = 'PENDING'
              AND claimed_until > clock_timestamp()
            """, nativeQuery = true)
    @Modifying
    int reschedule(Long id, Instant nextAttemptAt, Integer claimVersion);
}
