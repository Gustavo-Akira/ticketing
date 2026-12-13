package br.com.gustavoakira.ticketing.core.event.domain;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class SeatDomainTest {
    private static final UUID EVENT = UUID.randomUUID();

    @Test
    void draftAllowsCurrencyChange() {
        var seat = new Seat(EVENT, "Floor", "A", "15", new BigDecimal("120.50"), "BRL");

        seat.updateDetails(new SeatDetails("Floor", "A", "15", new BigDecimal("150.00"), "USD"), EventStatus.DRAFT);

        assertThat(seat.getCurrency()).isEqualTo("USD");
        assertThat(seat.getPrice()).isEqualByComparingTo("150.00");
    }

    @ParameterizedTest
    @EnumSource(value = EventStatus.class, names = "DRAFT", mode = EnumSource.Mode.EXCLUDE)
    void nonDraftRejectsCurrencyChangeWithoutMutatingSeat(EventStatus status) {
        var id = UUID.randomUUID();
        var seat = Seat.restore(id, EVENT, "Floor", "A", "15", new BigDecimal("120.50"),
                "BRL", SeatStatus.RESERVED, 3L);

        assertThatThrownBy(() -> seat.updateDetails(
                new SeatDetails("Floor", "A", "15", new BigDecimal("150.00"), "USD"), status))
                .isInstanceOf(SeatLocationChangeException.class);

        assertThat(seat).usingRecursiveComparison().isEqualTo(Seat.restore(id, EVENT, "Floor", "A", "15",
                new BigDecimal("120.50"), "BRL", SeatStatus.RESERVED, 3L));
    }

    @ParameterizedTest
    @EnumSource(EventStatus.class)
    void unchangedCurrencyAllowsPriceUpdateAndNoOp(EventStatus status) {
        var id = UUID.randomUUID();
        var seat = Seat.restore(id, EVENT, "Floor", "A", "15", new BigDecimal("120.50"),
                "BRL", SeatStatus.RESERVED, 3L);
        var details = new SeatDetails("Floor", "A", "15", new BigDecimal("150.00"), "BRL");

        seat.updateDetails(details, status);
        seat.updateDetails(details, status);

        assertThat(seat).usingRecursiveComparison().isEqualTo(Seat.restore(id, EVENT, "Floor", "A", "15",
                new BigDecimal("150.00"), "BRL", SeatStatus.RESERVED, 3L));
    }

    @Test
    void newSeatIsAvailableAndPreservesItsLocationAndPrice() {
        var seat = new Seat(EVENT, "Floor", "A", "15", new BigDecimal("120.50"), "BRL");
        assertThat(seat.getId()).isNotNull();
        assertThat(seat.getId().version()).isEqualTo(7);
        assertThat(seat.getId().variant()).isEqualTo(2);
        assertThat(seat.getEventId()).isEqualTo(EVENT);
        assertThat(seat.getSection()).isEqualTo("Floor");
        assertThat(seat.getRow()).isEqualTo("A");
        assertThat(seat.getNumber()).isEqualTo("15");
        assertThat(seat.getPrice()).isEqualByComparingTo("120.50");
        assertThat(seat.getCurrency()).isEqualTo("BRL");
        assertThat(seat.getStatus()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(seat.getVersion()).isNull();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "brl", "ZZZ", "US", "USDD"})
    void rejectsMissingOrInvalidIsoCurrency(String currency) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "S", "A", "1", BigDecimal.ONE, currency));
    }

    @ParameterizedTest
    @ValueSource(strings = {"BRL", "USD", "EUR"})
    void preservesExplicitCurrency(String currency) {
        assertThat(new Seat(EVENT, "S", "A", "1", BigDecimal.ONE, currency).getCurrency()).isEqualTo(currency);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t"})
    void rejectsMissingLocation(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, value, "A", "1", BigDecimal.ONE, "BRL"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "Floor", value, "1", BigDecimal.ONE, "BRL"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "Floor", "A", value, BigDecimal.ONE, "BRL"));
    }

    @Test
    void enforcesLocationLength() {
        assertThat(new Seat(EVENT, "s".repeat(100), "r".repeat(50), "n".repeat(20), BigDecimal.ZERO, "BRL").getPrice()).isZero();
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "s".repeat(101), "A", "1", BigDecimal.ONE, "BRL"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "S", "r".repeat(51), "1", BigDecimal.ONE, "BRL"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "S", "A", "n".repeat(21), BigDecimal.ONE, "BRL"));
    }

    @Test
    void requiresEventAndPrice() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(null, "S", "A", "1", BigDecimal.ONE, "BRL"));
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "S", "A", "1", null, "BRL"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "1.001", "10000000000.00"})
    void rejectsInvalidMoneyWithoutSilentlyRounding(String price) {
        assertThatIllegalArgumentException().isThrownBy(() -> new Seat(EVENT, "S", "A", "1", new BigDecimal(price), "BRL"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "9999999999.99", "1.000"})
    void acceptsExactMoneyWithinDatabaseRange(String price) {
        assertThat(new Seat(EVENT, "S", "A", "1", new BigDecimal(price), "BRL").getPrice()).isEqualByComparingTo(price);
    }
}
