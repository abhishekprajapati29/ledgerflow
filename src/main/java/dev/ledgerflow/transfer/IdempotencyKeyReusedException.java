package dev.ledgerflow.transfer;

import dev.ledgerflow.common.DomainException;
import org.springframework.http.HttpStatus;

public class IdempotencyKeyReusedException extends DomainException {
    public IdempotencyKeyReusedException(String key) {
        super(HttpStatus.UNPROCESSABLE_CONTENT, "idempotency_key_reused",
                "Idempotency-Key '%s' was already used with a different request body".formatted(key));
    }
}
