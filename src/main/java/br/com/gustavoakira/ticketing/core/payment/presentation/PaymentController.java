package br.com.gustavoakira.ticketing.core.payment.presentation;

import br.com.gustavoakira.ticketing.core.payment.application.CreatePaymentUseCase;
import br.com.gustavoakira.ticketing.core.payment.domain.Payment;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("api/v1/payments")
public class PaymentController {

    private final CreatePaymentUseCase createPaymentUseCase;

    public PaymentController(CreatePaymentUseCase useCase){
        this.createPaymentUseCase = useCase;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> createPayment(@RequestBody @Valid PaymentCreationRequest request, @AuthenticationPrincipal Jwt jwt){
        Payment payment = createPaymentUseCase.execute(request.createPaymentCommand(UUID.fromString(jwt.getSubject())));
        return new ResponseEntity<>(PaymentResponse.fromPayment(payment), HttpStatus.CREATED);
    }
}
