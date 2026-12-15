package br.com.gustavoakira.ticketing.core.payment.presentation;

import br.com.gustavoakira.ticketing.core.identity.infrastructure.security.SecurityConfiguration;
import br.com.gustavoakira.ticketing.core.identity.infrastructure.security.SecurityProblemHandler;
import br.com.gustavoakira.ticketing.core.payment.application.CreatePaymentCommand;
import br.com.gustavoakira.ticketing.core.payment.application.CreatePaymentUseCase;
import br.com.gustavoakira.ticketing.core.payment.domain.Payment;
import br.com.gustavoakira.ticketing.core.payment.domain.PaymentType;
import br.com.gustavoakira.ticketing.core.payment.domain.ReservationSnapshot;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(PaymentController.class)
@Import({SecurityConfiguration.class, SecurityProblemHandler.class})
class PaymentApiTest {
    private static final String PATH = "/api/v1/payments";
    private static final UUID CUSTOMER = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID RESERVATION = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String BODY = """
            {"reservationId":"%s","idempotencyKey":"checkout","paymentType":"CREDIT"}
            """.formatted(RESERVATION);

    @Autowired MockMvc mvc;
    @MockitoBean CreatePaymentUseCase create;
    @MockitoBean JwtDecoder decoder;

    @ParameterizedTest
    @EnumSource(PaymentType.class)
    void createsPaymentWithAuthenticatedActorAndCompleteResponse(PaymentType type) throws Exception {
        var payment = givenPayment(type);
        mvc.perform(post(PATH).with(customer()).contentType(MediaType.APPLICATION_JSON)
                        .content(BODY.replace("CREDIT", type.name())))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(payment.getId().toString()))
                .andExpect(jsonPath("$.idempotencyKey").value("checkout"))
                .andExpect(jsonPath("$.paymentType").value(type.name()))
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                .andExpect(jsonPath("$.amount").value(150.75))
                .andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-14T12:00:00Z"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-14T12:10:00Z"));
        verify(create).execute(new CreatePaymentCommand(RESERVATION, "checkout", type, CUSTOMER));
    }

    @Test
    void bodyCannotOverrideAuthenticatedActor() throws Exception {
        givenPayment(PaymentType.CREDIT);
        var body = BODY.replace("{", "{\"actorId\":\"" + UUID.randomUUID() + "\",");
        mvc.perform(post(PATH).with(customer()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        verify(create).execute(new CreatePaymentCommand(RESERVATION, "checkout", PaymentType.CREDIT, CUSTOMER));
    }

    @Test
    void returnsExistingPaymentProvidedByUseCaseOnRetry() throws Exception {
        var payment = givenPayment(PaymentType.DEBIT);
        payment.cancel();
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post(PATH).with(customer()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(payment.getId().toString()))
                    .andExpect(jsonPath("$.paymentType").value("DEBIT"))
                    .andExpect(jsonPath("$.paymentStatus").value("CANCELLED"));
        }
        verify(create, times(2)).execute(new CreatePaymentCommand(RESERVATION, "checkout", PaymentType.CREDIT, CUSTOMER));
    }

    @Test
    void anonymousRequestIsRejectedBeforeCallingUseCase() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        verifyNoInteractions(create);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "ORGANIZER", "USER"})
    void roleWithoutCustomerCannotCreatePayment(String role) throws Exception {
        mvc.perform(post(PATH).with(jwt().jwt(j -> j.subject(CUSTOMER.toString()))
                        .authorities(new SimpleGrantedAuthority("ROLE_" + role)))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
        verifyNoInteractions(create);
    }

    @ParameterizedTest
    @MethodSource("invalidBodies")
    void invalidInputReturns400WithoutCallingUseCase(String body) throws Exception {
        mvc.perform(post(PATH).with(customer()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(create);
    }

    static Stream<String> invalidBodies() {
        return Stream.of("", "null", "{", "{}",
                BODY.replace("\"reservationId\":\"" + RESERVATION + "\",", ""),
                BODY.replace("\"" + RESERVATION + "\"", "null"),
                BODY.replace(RESERVATION.toString(), "not-a-uuid"),
                BODY.replace("\"idempotencyKey\":\"checkout\",", ""),
                BODY.replace("\"checkout\"", "null"),
                BODY.replace("checkout", ""),
                BODY.replace("checkout", "   "),
                BODY.replace(",\"paymentType\":\"CREDIT\"", ""),
                BODY.replace("\"CREDIT\"", "null"),
                BODY.replace("CREDIT", "UNKNOWN"));
    }

    private Payment givenPayment(PaymentType type) {
        var snapshot = new ReservationSnapshot(RESERVATION, new BigDecimal("150.75"), CUSTOMER, "BRL");
        var payment = new Payment(snapshot, type, "checkout", Instant.parse("2026-12-14T12:00:00Z"));
        when(create.execute(any())).thenReturn(payment);
        return payment;
    }

    private RequestPostProcessor customer() {
        return jwt().jwt(j -> j.subject(CUSTOMER.toString()))
                .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }
}
