package dev.ledgerflow.common;

import org.springframework.http.HttpStatus;

public class NotFoundException extends DomainException {
    public NotFoundException(String resource, Object id) {
        super(HttpStatus.NOT_FOUND, resource + "_not_found", "%s %s was not found".formatted(resource, id));
    }
}
