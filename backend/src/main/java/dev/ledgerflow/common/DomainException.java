package dev.ledgerflow.common;

import org.springframework.http.HttpStatus;

/**
 * Base type for business-rule failures. Each subtype maps to one HTTP status and one
 * stable error code that clients can switch on; messages are for humans only.
 */
public abstract class DomainException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    protected DomainException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
