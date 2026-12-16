package br.com.gustavoakira.ticketing.core.payment.infraestructured.persistence;

import br.com.gustavoakira.ticketing.core.payment.port.OutboxRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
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
}
