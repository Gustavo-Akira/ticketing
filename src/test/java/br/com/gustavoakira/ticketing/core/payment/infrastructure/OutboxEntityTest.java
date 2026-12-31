package br.com.gustavoakira.ticketing.core.payment.infrastructure;

import br.com.gustavoakira.ticketing.core.payment.infraestructured.persistence.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class OutboxEntityTest {
    @Test
    void newMessageIsPendingAndImmediatelyEligible() {
        var id = UUID.randomUUID();
        var now = Instant.parse("2026-12-15T12:00:00Z");
        var message = new OutboxEntity(id, now);
        assertThat(message.getPaymentId()).isEqualTo(id);
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(message.getAttemptsCount()).isZero();
        assertThat(message.getClaimVersion()).isZero();
        assertThat(message.getClaimedUntil()).isNull();
        assertThat(message.getCreatedAt()).isEqualTo(now);
        assertThat(message.getNextAttemptAt()).isEqualTo(now);
    }

    @Test
    void rejectsMissingAndExpiredClaimDeadlines() {
        var message = new OutboxEntity(UUID.randomUUID(), Instant.now());
        assertThatIllegalArgumentException().isThrownBy(() -> message.setClaimedUntil(null));
        assertThatIllegalArgumentException().isThrownBy(() -> message.setClaimedUntil(Instant.EPOCH));
        assertThat(message.getClaimedUntil()).isNull();
    }

    @Test
    void requiresPaymentAndOccurrenceTime() {
        assertThatNullPointerException().isThrownBy(() -> new OutboxEntity(null, Instant.now()));
        assertThatNullPointerException().isThrownBy(() -> new OutboxEntity(UUID.randomUUID(), null));
    }

    @Test
    void tracksRetriesAndDeliveryWithoutChangingCreationTime() {
        var now = Instant.parse("2026-12-15T12:00:00Z");
        var message = new OutboxEntity(UUID.randomUUID(), now);
        message.addAttemptsCount();
        message.addAttemptsCount();
        message.setNextAttemptAt(now.plusSeconds(60));
        assertThat(message.getAttemptsCount()).isEqualTo(2);
        assertThat(message.getNextAttemptAt()).isEqualTo(now.plusSeconds(60));
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.PENDING);
        message.changeToSent();
        assertThat(message.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(message.getCreatedAt()).isEqualTo(now);
    }

    @Test
    void eachClaimAdvancesTheVersionIndependentlyOfPastAttempts() {
        var repository = mock(SpringDataJpaOutboxRepository.class);
        var message = new OutboxEntity(UUID.randomUUID(), Instant.now());
        message.addAttemptsCount();
        when(repository.lockOldestDuePayment()).thenReturn(Optional.of(message));

        var claim = new JpaOutboxRepository(repository).claimPayment(Instant.now().plusSeconds(300));

        assertThat(claim.claimVersion()).isOne();
        assertThat(claim.attemptsCount()).isEqualTo(2);
        assertThat(message.getClaimVersion()).isEqualTo(claim.claimVersion());
        assertThat(message.getAttemptsCount()).isEqualTo(2);
    }

    @Test
    void rescheduleReturnsTheNumberOfUpdatedRowsWithoutAnotherLookup() {
        var repository = mock(SpringDataJpaOutboxRepository.class);
        var retryAt = Instant.now().plusSeconds(60);
        when(repository.reschedule(42L, retryAt, 3)).thenReturn(1, 0);
        var adapter = new JpaOutboxRepository(repository);

        assertThat(adapter.reschedule(42L, retryAt, 3)).isOne();
        assertThat(adapter.reschedule(42L, retryAt, 3)).isZero();
        verify(repository, times(2)).reschedule(42L, retryAt, 3);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void reschedulePropagatesDatabaseFailures() {
        var repository = mock(SpringDataJpaOutboxRepository.class);
        var retryAt = Instant.now().plusSeconds(60);
        var failure = new org.springframework.dao.DataAccessResourceFailureException("Connection lost");
        when(repository.reschedule(42L, retryAt, 1)).thenThrow(failure);
        var adapter = new JpaOutboxRepository(repository);

        assertThatThrownBy(() -> adapter.reschedule(42L, retryAt, 1))
                .isSameAs(failure);
    }

    @Test
    void markSentReturnsTheNumberOfUpdatedRows() {
        var repository = mock(SpringDataJpaOutboxRepository.class);
        when(repository.markAsSent(42L, 3)).thenReturn(1, 0);
        var adapter = new JpaOutboxRepository(repository);
        assertThat(adapter.markSent(42L, 3)).isOne();
        assertThat(adapter.markSent(42L, 3)).isZero();
    }

    @Test
    void adapterPersistsMessageForRequestedPayment() {
        var repository = mock(SpringDataJpaOutboxRepository.class);
        var id = UUID.randomUUID();
        var now = Instant.now();
        new JpaOutboxRepository(repository).enqueuePayment(id, now);
        var message = org.mockito.ArgumentCaptor.forClass(OutboxEntity.class);
        verify(repository).save(message.capture());
        assertThat(message.getValue().getPaymentId()).isEqualTo(id);
        assertThat(message.getValue().getCreatedAt()).isEqualTo(now);
        assertThat(message.getValue().getStatus()).isEqualTo(OutboxStatus.PENDING);
    }
}
