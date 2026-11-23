package dev.ledgerflow.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void convertsDecimalToMinorUnitsUsingCurrencyPrecision() {
        assertThat(Money.of("12.50", "USD").minorUnits()).isEqualTo(1250);
        assertThat(Money.of("12.5", "INR").minorUnits()).isEqualTo(1250);
        assertThat(Money.of("7", "EUR").minorUnits()).isEqualTo(700);
    }

    @Test
    void acceptsTrailingZerosBeyondPrecision() {
        assertThat(Money.of("1.000", "USD").minorUnits()).isEqualTo(100);
    }

    @Test
    void rejectsFractionsOfAMinorUnit() {
        assertThatThrownBy(() -> Money.of("0.001", "USD"))
                .isInstanceOf(InvalidAmountException.class)
                .hasMessageContaining("at most 2 decimal places");
    }

    @Test
    void rejectsAmountsThatOverflowALong() {
        assertThatThrownBy(() -> Money.of("999999999999999999999", "USD"))
                .isInstanceOf(InvalidAmountException.class);
    }

    @Test
    void rejectsZeroWhenPositiveRequired() {
        assertThatThrownBy(() -> Money.of("0.00", "USD").requirePositive())
                .isInstanceOf(InvalidAmountException.class);
    }

    @Test
    void roundTripsToDecimal() {
        assertThat(Money.of("10.05", "GBP").toDecimal()).isEqualByComparingTo("10.05");
        assertThat(Money.of("10.05", "GBP").toString()).isEqualTo("10.05 GBP");
    }
}
