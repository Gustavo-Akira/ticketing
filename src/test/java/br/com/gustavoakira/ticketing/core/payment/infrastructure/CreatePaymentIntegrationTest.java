package br.com.gustavoakira.ticketing.core.payment.infrastructure;

import br.com.gustavoakira.ticketing.core.payment.application.CreatePaymentCommand;
import br.com.gustavoakira.ticketing.core.payment.application.CreatePaymentUseCase;
import br.com.gustavoakira.ticketing.core.payment.domain.Payment;
import br.com.gustavoakira.ticketing.core.payment.domain.PaymentType;
import br.com.gustavoakira.ticketing.core.payment.port.OutboxRepository;
import br.com.gustavoakira.ticketing.core.payment.port.PaymentRepository;
import br.com.gustavoakira.ticketing.core.reservation.application.ReservationInvalidException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

// No test transaction: observe actual service commits and rollbacks.
@SpringBootTest
@Testcontainers
class CreatePaymentIntegrationTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @Autowired CreatePaymentUseCase createPayment;
    @Autowired PaymentRepository payments;
    @Autowired OutboxRepository outbox;
    @Autowired JdbcTemplate jdbc;
    private UUID reservationId;
    private UUID customerId;

    @BeforeEach
    void seed() {
        jdbc.update("delete from payment_outbox");
        customerId = UUID.randomUUID();
        reservationId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        jdbc.update("insert into users(id, name, email) values (?, 'Customer', ?)",
                customerId, customerId + "@example.com");
        jdbc.update("insert into events(id, name, starts_at, status) values (?, 'Concert', statement_timestamp() + interval '1 day', 'AVAILABLE')", eventId);
        jdbc.update("insert into reservations(id, event_id, customer_id, status, expires_at) values (?, ?, ?, 'ON_HOLD', statement_timestamp() + interval '10 minutes')",
                reservationId, eventId, customerId);
        insertSeat(eventId, "1", "100.25");
        insertSeat(eventId, "2", "50.50");
    }

    @Test
    void claimsOldestDueMessageOnceUntilItsLeaseExpires() {
        var paymentId = createPayment.execute(command("checkout")).getId();
        var deadline = Instant.now().plusSeconds(300).truncatedTo(ChronoUnit.SECONDS);
        var oldest = jdbc.queryForObject("""
                insert into payment_outbox(payment_id, next_attempt_at, created_at)
                values (?, now(), now() - interval '1 hour') returning id
                """, Long.class, paymentId);

        var claim = outbox.claimPayment(deadline);
        assertThat(claim.outboxId()).isEqualTo(oldest);
        assertThat(claim.paymentId()).isEqualTo(paymentId);
        assertThat(claim.claimedUntil()).isEqualTo(deadline);
        assertThat(claim.claimVersion()).isOne();
        assertThat(attemptsCount(oldest)).isOne();
        assertThat(jdbc.queryForObject("select claimed_until from payment_outbox where id = ?",
                java.sql.Timestamp.class, oldest).toInstant()).isEqualTo(deadline);
        assertThat(outbox.claimPayment(deadline).outboxId()).isNotEqualTo(oldest);
        assertThat(outbox.claimPayment(deadline)).isNull();
        assertThat(attemptsCount(oldest)).isOne();

        jdbc.update("update payment_outbox set claimed_until = now() - interval '1 second' where id = ?", oldest);
        var reclaimed = outbox.claimPayment(deadline);
        assertThat(reclaimed.outboxId()).isEqualTo(oldest);
        assertThat(reclaimed.claimVersion()).isEqualTo(2);
        assertThat(attemptsCount(oldest)).isEqualTo(2);
    }

    @Test
    void rescheduledMessageCanOnlyBeReclaimedWhenDue() {
        createPayment.execute(command("checkout"));
        var deadline = Instant.now().plusSeconds(300);
        var first = outbox.claimPayment(deadline);
        var id = first.outboxId();
        var retryAt = Instant.now().plusSeconds(60).truncatedTo(ChronoUnit.SECONDS);

        outbox.reschedule(id, retryAt, first.claimVersion());

        var row = jdbc.queryForMap("""
                select claimed_until, next_attempt_at, status, attempts_count, claim_version
                from payment_outbox where id = ?
                """, id);
        assertThat(row).containsEntry("claimed_until", null)
                .containsEntry("next_attempt_at", java.sql.Timestamp.from(retryAt))
                .containsEntry("status", "PENDING")
                .containsEntry("attempts_count", 1)
                .containsEntry("claim_version", first.claimVersion());
        assertThat(outbox.markSent(id, first.claimVersion())).isZero();
        assertThatThrownBy(() -> outbox.reschedule(id, deadline, first.claimVersion()))
                .hasMessageContaining("Claim is no longer active");
        assertThat(outbox.claimPayment(deadline)).isNull();

        jdbc.update("update payment_outbox set next_attempt_at = now() where id = ?", id);
        var retry = outbox.claimPayment(deadline);
        assertThat(retry.outboxId()).isEqualTo(id);
        assertThat(retry.claimVersion()).isEqualTo(first.claimVersion() + 1);
        assertThat(attemptsCount(id)).isEqualTo(2);
        assertThat(outbox.markSent(id, first.claimVersion())).isZero();
        assertThat(outbox.markSent(id, retry.claimVersion())).isOne();
    }

    @Test
    void staleWorkerCannotRescheduleOrReleaseAnotherWorkersClaim() {
        createPayment.execute(command("checkout"));
        var deadline = Instant.now().plusSeconds(300);
        var first = outbox.claimPayment(deadline);
        var id = first.outboxId();
        jdbc.update("update payment_outbox set claimed_until = now() - interval '1 second' where id = ?", id);
        var current = outbox.claimPayment(deadline);
        assertThat(current.claimVersion()).isGreaterThan(first.claimVersion());
        var query = "select next_attempt_at, claimed_until, claim_version, attempts_count, status from payment_outbox where id = ?";
        var before = jdbc.queryForMap(query, id);

        assertThatThrownBy(() -> outbox.reschedule(id, deadline, first.claimVersion()))
                .hasMessageContaining("Claim is no longer active");

        assertThat(jdbc.queryForMap(query, id)).isEqualTo(before);
        assertThat(outbox.markSent(id, current.claimVersion())).isOne();
    }

    @Test
    void rescheduleRechecksVersionAfterWaitingForAConcurrentClaim() throws Exception {
        createPayment.execute(command("checkout"));
        var deadline = Instant.now().plusSeconds(300);
        var first = outbox.claimPayment(deadline);
        var id = first.outboxId();
        // Keep the original lease visible until the competing transaction commits.
        try (var executor = Executors.newSingleThreadExecutor();
             var worker = jdbc.getDataSource().getConnection();
             var update = worker.prepareStatement("""
                     update payment_outbox set claim_version = claim_version + 1,
                         attempts_count = attempts_count + 1, claimed_until = now() + interval '5 minutes'
                     where id = ? returning pg_backend_pid(), claim_version
                     """)) {
            worker.setAutoCommit(false);
            update.setLong(1, id);
            try (var row = update.executeQuery()) {
                assertThat(row.next()).isTrue();
                int pid = row.getInt(1);
                int version = row.getInt(2);
                var stale = executor.submit(() -> catchThrowable(
                        () -> outbox.reschedule(id, deadline, first.claimVersion())));
                await().atMost(10, TimeUnit.SECONDS).until(() -> jdbc.queryForObject("""
                        select exists (select 1 from pg_stat_activity
                        where ? = any(pg_blocking_pids(pid)))
                        """, Boolean.class, pid));
                worker.commit();

                assertThat(stale.get(10, TimeUnit.SECONDS)).hasMessageContaining("Claim is no longer active");
                assertThat(outbox.markSent(id, version)).isOne();
            }
        }
    }

    @Test
    void rescheduleRejectsExpiredClaimsAndSentMessages() {
        createPayment.execute(command("checkout"));
        var deadline = Instant.now().plusSeconds(300);
        var first = outbox.claimPayment(deadline);
        var id = first.outboxId();
        jdbc.update("update payment_outbox set claimed_until = now() - interval '1 second' where id = ?", id);
        assertThatThrownBy(() -> outbox.reschedule(id, deadline, first.claimVersion()))
                .hasMessageContaining("Claim is no longer active");

        var current = outbox.claimPayment(deadline);
        assertThat(outbox.markSent(id, current.claimVersion())).isOne();
        assertThatThrownBy(() -> outbox.reschedule(id, deadline, current.claimVersion()))
                .hasMessageContaining("Claim is no longer active");
    }

    @Test
    void onlyCurrentClaimCanMarkMessageSentOnce() {
        createPayment.execute(command("checkout"));
        var deadline = Instant.now().plusSeconds(300);
        var id = jdbc.queryForObject("select id from payment_outbox", Long.class);
        assertThat(outbox.markSent(id, 0)).isZero();

        var first = outbox.claimPayment(deadline);
        assertThat(outbox.markSent(id, first.claimVersion() + 1)).isZero();
        jdbc.update("update payment_outbox set claimed_until = now() - interval '1 second' where id = ?", id);
        assertThat(outbox.markSent(id, first.claimVersion())).isZero();

        var current = outbox.claimPayment(deadline);
        assertThat(current.outboxId()).isEqualTo(id);
        assertThat(outbox.markSent(id, first.claimVersion())).isZero();
        assertThat(outbox.markSent(id, current.claimVersion())).isOne();
        assertThat(outbox.markSent(id, current.claimVersion())).isZero();
        assertThat(jdbc.queryForObject("select status from payment_outbox where id = ?", String.class, id))
                .isEqualTo("SENT");
    }

    private int attemptsCount(long outboxId) {
        return jdbc.queryForObject("select attempts_count from payment_outbox where id = ?", Integer.class, outboxId);
    }

    @Test
    void skipsSentAndDeferredMessages() {
        createPayment.execute(command("checkout"));
        var deadline = Instant.now().plusSeconds(300);
        jdbc.update("update payment_outbox set next_attempt_at = now() + interval '1 hour'");
        assertThat(outbox.claimPayment(deadline)).isNull();
        jdbc.update("update payment_outbox set status = 'SENT', next_attempt_at = now()");
        assertThat(outbox.claimPayment(deadline)).isNull();
    }

    @Test
    void skipsMessageLockedByAnotherWorker() throws SQLException {
        createPayment.execute(command("checkout"));
        var deadline = Instant.now().plusSeconds(300);
        try (var worker = jdbc.getDataSource().getConnection();
             var statement = worker.createStatement()) {
            worker.setAutoCommit(false);
            statement.execute("select id from payment_outbox for update");
            assertThat(outbox.claimPayment(deadline)).isNull();
            worker.rollback();
        }
        assertThat(outbox.claimPayment(deadline)).isNotNull();
    }

    @Test
    void commitsPaymentSnapshotAndReservationTransitionTogether() {
        var result = createPayment.execute(command("checkout"));

        assertThat(payments.findPaymentById(result.getId())).isPresent();
        var row = jdbc.queryForMap("select amount, customer_id, currency, status, type, idempotency_key from payment where id = ?", result.getId());
        assertThat((BigDecimal) row.get("amount")).isEqualByComparingTo("150.75");
        assertThat(row).containsEntry("customer_id", customerId).containsEntry("currency", "BRL")
                .containsEntry("status", "PENDING").containsEntry("type", "CREDIT")
                .containsEntry("idempotency_key", "checkout");
        assertReservationStatus("PAYMENT_PROCESSING");
        assertPaymentCount(1);
        assertThat(jdbc.queryForObject("select count(*) from payment_outbox where payment_id = ? and status = 'PENDING' and attempts_count = 0", Integer.class, result.getId()))
                .isEqualTo(1);
    }

    @Test
    void retryReturnsSamePaymentAfterReservationHasStartedProcessing() {
        var original = createPayment.execute(command("checkout"));

        var retry = createPayment.execute(command("checkout"));

        assertSamePayment(retry, original);
        assertThat(jdbc.queryForObject("select count(*) from payment_outbox where payment_id = ?", Integer.class, original.getId()))
                .isEqualTo(1);
        assertPaymentCount(1);
        assertReservationStatus("PAYMENT_PROCESSING");
    }

    @Test
    void failedPaymentInsertRollsBackReservationTransition() {
        // The database's 255-character limit fails during persistence, after the status update.
        assertThatThrownBy(() -> createPayment.execute(command("x".repeat(256))))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertPaymentCount(0);
        assertReservationStatus("ON_HOLD");
        assertThat(createPayment.execute(command("valid-retry"))).isNotNull();
        assertPaymentCount(1);
    }

    @Test
    void failedOutboxInsertRollsBackPaymentAndReservationTransition() {
        var outboxCountBefore = jdbc.queryForObject("select count(*) from payment_outbox", Long.class);
        jdbc.execute("alter table payment_outbox add constraint ck_test_reject_outbox CHECK (false) NOT VALID");
        try {
            var failure = catchThrowable(() -> createPayment.execute(command("checkout")));

            assertThat(failure).isInstanceOf(DataIntegrityViolationException.class);
            var cause = ((DataIntegrityViolationException) failure).getMostSpecificCause();
            assertThat(cause).isInstanceOf(SQLException.class)
                    .hasMessageContaining("ck_test_reject_outbox");
            assertThat(((SQLException) cause).getSQLState()).isEqualTo("23514");

            assertPaymentCount(0);
            assertThat(jdbc.queryForObject("select count(*) from payment_outbox", Long.class))
                    .isEqualTo(outboxCountBefore);
            assertReservationStatus("ON_HOLD");
        } finally {
            jdbc.execute("alter table payment_outbox drop constraint ck_test_reject_outbox");
        }
    }

    @Test
    void expiredReservationCannotCreatePayment() {
        jdbc.update("update reservations set created_at = statement_timestamp() - interval '20 minutes', expires_at = statement_timestamp() - interval '10 minutes' where id = ?", reservationId);

        assertThatThrownBy(() -> createPayment.execute(command("checkout")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Expired reservation");

        assertPaymentCount(0);
        assertReservationStatus("ON_HOLD");
    }

    @Test
    void differentKeyCannotCreateAnotherPaymentWhileReservationIsProcessing() {
        var first = createPayment.execute(command("first"));

        assertThatThrownBy(() -> createPayment.execute(command("second")))
                .isInstanceOf(IllegalStateException.class);

        assertPaymentCount(1);
        assertThat(payments.findPaymentByIdempotencyKeyAndReservationId("first", reservationId))
                .get().extracting(Payment::getId).isEqualTo(first.getId());
        assertReservationStatus("PAYMENT_PROCESSING");
    }

    @Test
    void concurrentIdenticalRequestsReturnOneCommittedPayment() throws Exception {
        var start = new CyclicBarrier(2);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return createPayment.execute(command("concurrent"));
            });
            var second = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return createPayment.execute(command("concurrent"));
            });
            var firstResult = first.get(30, TimeUnit.SECONDS);
            var secondResult = second.get(30, TimeUnit.SECONDS);
            assertSamePayment(secondResult, firstResult);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertPaymentCount(1);
        assertReservationStatus("PAYMENT_PROCESSING");
    }

    @Test
    void anotherActorCannotCreatePaymentForReservation() {
        var unauthorized = new CreatePaymentCommand(reservationId, "checkout", PaymentType.CREDIT, UUID.randomUUID());

        assertThatThrownBy(() -> createPayment.execute(unauthorized)).isInstanceOf(ReservationInvalidException.class);

        assertPaymentCount(0);
        assertReservationStatus("ON_HOLD");
    }

    @Test
    void anotherActorCannotRetrieveExistingPaymentByRetrying() {
        createPayment.execute(command("checkout"));
        var unauthorized = new CreatePaymentCommand(reservationId, "checkout", PaymentType.CREDIT, UUID.randomUUID());

        assertThatThrownBy(() -> createPayment.execute(unauthorized)).isInstanceOf(ReservationInvalidException.class);

        assertPaymentCount(1);
        assertReservationStatus("PAYMENT_PROCESSING");
    }

    @Test
    void missingActorCannotCreatePaymentForReservation() {
        var unauthorized = new CreatePaymentCommand(reservationId, "checkout", PaymentType.CREDIT, null);

        assertThatThrownBy(() -> createPayment.execute(unauthorized)).isInstanceOf(ReservationInvalidException.class);

        assertPaymentCount(0);
        assertReservationStatus("ON_HOLD");
    }

    @Test
    void missingActorCannotRetrieveExistingPaymentByRetrying() {
        createPayment.execute(command("checkout"));
        var unauthorized = new CreatePaymentCommand(reservationId, "checkout", PaymentType.CREDIT, null);

        assertThatThrownBy(() -> createPayment.execute(unauthorized)).isInstanceOf(ReservationInvalidException.class);

        assertPaymentCount(1);
        assertReservationStatus("PAYMENT_PROCESSING");
    }

    private CreatePaymentCommand command(String key) {
        return new CreatePaymentCommand(reservationId, key, PaymentType.CREDIT, customerId);
    }

    private void assertSamePayment(Payment actual, Payment expected) {
        assertThat(actual).usingRecursiveComparison().ignoringFields("createdAt", "expiresAt")
                .isEqualTo(expected);
        // PostgreSQL stores timestamps at microsecond precision; Instant can retain nanoseconds.
        assertThat(actual.getCreatedAt()).isCloseTo(expected.getCreatedAt(), within(1, ChronoUnit.MICROS));
        assertThat(actual.getExpiresAt()).isCloseTo(expected.getExpiresAt(), within(1, ChronoUnit.MICROS));
    }

    private void insertSeat(UUID eventId, String number, String price) {
        var seatId = UUID.randomUUID();
        jdbc.update("insert into seats(id, event_id, section, seat_row, seat_number, price, currency, status) values (?, ?, 'Floor', 'A', ?, ?, 'BRL', 'RESERVED')",
                seatId, eventId, number, new BigDecimal(price));
        jdbc.update("insert into reserved_seats(id, seat_id, price, currency, reservation_id) values (?, ?, ?, 'BRL', ?)",
                UUID.randomUUID(), seatId, new BigDecimal(price), reservationId);
    }

    private void assertReservationStatus(String expected) {
        assertThat(jdbc.queryForObject("select status from reservations where id = ?", String.class, reservationId))
                .isEqualTo(expected);
    }

    private void assertPaymentCount(int expected) {
        assertThat(jdbc.queryForObject("select count(*) from payment where reservation_id = ?", Integer.class, reservationId))
                .isEqualTo(expected);
    }
}
