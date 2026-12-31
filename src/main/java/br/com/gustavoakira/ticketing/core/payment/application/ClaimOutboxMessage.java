package br.com.gustavoakira.ticketing.core.payment.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record ClaimOutboxMessage(Long outboxId, UUID paymentId, Instant claimedUntil, Integer claimVersion, Integer attemptsCount) {

}
