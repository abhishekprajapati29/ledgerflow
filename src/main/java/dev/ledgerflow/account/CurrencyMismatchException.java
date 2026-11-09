package dev.ledgerflow.account;

import dev.ledgerflow.common.DomainException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public class CurrencyMismatchException extends DomainException {
    public CurrencyMismatchException(UUID accountId, String accountCurrency, String requested) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "currency_mismatch",
                "account %s holds %s, not %s".formatted(accountId, accountCurrency, requested));
    }
}
