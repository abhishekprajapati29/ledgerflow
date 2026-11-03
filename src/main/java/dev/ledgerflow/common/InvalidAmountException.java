package dev.ledgerflow.common;

import org.springframework.http.HttpStatus;

public class InvalidAmountException extends DomainException {
    public InvalidAmountException(String message) {
        super(HttpStatus.BAD_REQUEST, "invalid_amount", message);
    }
}
