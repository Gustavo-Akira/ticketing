package br.com.gustavoakira.ticketing.core.payment.infraestructured.persistence;

import org.springframework.data.jpa.repository.JpaRepository;


public interface SpringDataJpaOutboxRepository extends JpaRepository<OutboxEntity, Long> {
}
