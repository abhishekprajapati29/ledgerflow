package dev.ledgerflow.account;

import dev.ledgerflow.common.DomainException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public class InsufficientFundsException extends DomainException {
    public InsufficientFundsException(UUID accountId) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "insufficient_funds",
                "account %s has insufficient funds".formatted(accountId));
    }
}
