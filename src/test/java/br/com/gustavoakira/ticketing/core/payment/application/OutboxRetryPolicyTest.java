package br.com.gustavoakira.ticketing.core.payment.application;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxRetryPolicyTest {
    private final OutboxRetryPolicy policy = new OutboxRetryPolicy();

    @ParameterizedTest
    @CsvSource({
            "0, 0",
            "1, 5",
            "2, 10",
            "3, 20",
            "4, 40",
            "5, 80",
            "6, 160",
            "7, 300",
            "8, 300",
            "65, 300",
            "2147483647, 300"
    })
    void doublesRetryDelayStartingAtFiveSecondsAndCapsItAtFiveMinutes(int attemptsCount, long expectedDelaySeconds) {
        var occurredAt = Instant.parse("2026-12-15T23:59:58.123Z");

        var nextAttemptAt = policy.getNextAttemptAt(occurredAt, attemptsCount);

        assertThat(nextAttemptAt).isEqualTo(occurredAt.plusSeconds(expectedDelaySeconds));
    }
}
