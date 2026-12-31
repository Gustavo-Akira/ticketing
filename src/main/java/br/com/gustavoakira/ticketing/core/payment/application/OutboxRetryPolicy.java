package br.com.gustavoakira.ticketing.core.payment.application;

import java.time.Instant;

public class OutboxRetryPolicy {
    public Instant getNextAttemptAt(Instant occurredAt, Integer attemptsCount){
        long backoff = 5L *attemptsCount;
        if(backoff > 300){
            backoff = 300L;
        }
        return occurredAt.plusSeconds(backoff);
    }
}
