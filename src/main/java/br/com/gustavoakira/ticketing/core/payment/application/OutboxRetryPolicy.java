package br.com.gustavoakira.ticketing.core.payment.application;

import java.time.Instant;

public class OutboxRetryPolicy {
    private static final long INITIAL_DELAY_SECONDS = 5;
    private static final long MAX_DELAY_SECONDS = 300;

    public Instant getNextAttemptAt(Instant occurredAt, Integer attemptsCount) {
        if (attemptsCount <= 0) {
            return occurredAt;
        }

        long delaySeconds = INITIAL_DELAY_SECONDS;
        for (int attempt = 1; attempt < attemptsCount && delaySeconds < MAX_DELAY_SECONDS; attempt++) {
            delaySeconds = Math.min(delaySeconds * 2, MAX_DELAY_SECONDS);
        }
        return occurredAt.plusSeconds(delaySeconds);
    }
}
