package dev.ledgerflow.account;

import dev.ledgerflow.common.DomainException;
import java.util.UUID;
import org.springframework.http.HttpStatus;

public class AccountNotActiveException extends DomainException {
    public AccountNotActiveException(UUID accountId, AccountStatus status) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "account_not_active",
                "account %s is %s".formatted(accountId, status));
    }
}
