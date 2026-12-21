package br.com.gustavoakira.ticketing.core.payment.infraestructured.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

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
}
