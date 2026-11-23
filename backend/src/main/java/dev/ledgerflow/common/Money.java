package dev.ledgerflow.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.Objects;

/**
 * An amount of money stored as a whole number of minor units (cents, paise) to avoid
 * floating-point rounding errors. The API speaks decimal strings; storage speaks longs.
 */
public record Money(long minorUnits, Currency currency) {

    public Money {
        Objects.requireNonNull(currency, "currency");
    }

    /** Parses an API amount such as "12.50". Rejects more decimals than the currency allows. */
    public static Money of(BigDecimal amount, Currency currency) {
        Objects.requireNonNull(amount, "amount");
        int digits = currency.getDefaultFractionDigits();
        if (amount.stripTrailingZeros().scale() > digits) {
            throw new InvalidAmountException(
                    "%s supports at most %d decimal places".formatted(currency.getCurrencyCode(), digits));
        }
        try {
            long minor = amount.movePointRight(digits).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
            return new Money(minor, currency);
        } catch (ArithmeticException e) {
            throw new InvalidAmountException("amount is out of range");
        }
    }

    public static Money of(String amount, String currencyCode) {
        return of(new BigDecimal(amount), Currency.getInstance(currencyCode));
    }

    public Money requirePositive() {
        if (minorUnits <= 0) {
            throw new InvalidAmountException("amount must be greater than zero");
        }
        return this;
    }

    public BigDecimal toDecimal() {
        return BigDecimal.valueOf(minorUnits, currency.getDefaultFractionDigits());
    }

    @Override
    public String toString() {
        return toDecimal().toPlainString() + " " + currency.getCurrencyCode();
    }
}
