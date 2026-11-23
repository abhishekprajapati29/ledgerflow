package dev.ledgerflow.transfer;

import dev.ledgerflow.common.DomainException;
import org.springframework.http.HttpStatus;

public class SameAccountException extends DomainException {
    public SameAccountException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "same_account", "source and destination accounts must differ");
    }
}
