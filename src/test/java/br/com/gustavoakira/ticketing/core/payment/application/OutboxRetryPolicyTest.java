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
            "3, 15",
            "59, 295",
            "60, 300",
            "61, 300",
            "2147483647, 300"
    })
    void delaysNextAttemptByFiveSecondsPerAttemptUpToFiveMinutes(int attemptsCount, long expectedDelaySeconds) {
        var occurredAt = Instant.parse("2026-12-15T23:59:58.123Z");

        var nextAttemptAt = policy.getNextAttemptAt(occurredAt, attemptsCount);

        assertThat(nextAttemptAt).isEqualTo(occurredAt.plusSeconds(expectedDelaySeconds));
    }
}
