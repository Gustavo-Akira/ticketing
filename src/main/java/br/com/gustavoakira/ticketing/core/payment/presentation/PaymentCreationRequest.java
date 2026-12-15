package br.com.gustavoakira.ticketing.core.payment.presentation;

import br.com.gustavoakira.ticketing.core.payment.application.CreatePaymentCommand;
import br.com.gustavoakira.ticketing.core.payment.domain.PaymentType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record PaymentCreationRequest(
        @NotNull UUID reservationId,
        @NotBlank String idempotencyKey,
        @NotNull PaymentType paymentType
){
    public CreatePaymentCommand createPaymentCommand(UUID actorId){
        return new CreatePaymentCommand(reservationId,idempotencyKey,paymentType,actorId);
    }
}
