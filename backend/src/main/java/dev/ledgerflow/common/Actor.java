package dev.ledgerflow.common;

/**
 * Who is making the request. Controllers receive it as a method parameter (resolved from the JWT),
 * so business modules never depend on Spring Security types.
 */
public record Actor(String username, Role role) {

    public static final Actor SYSTEM = new Actor("system", Role.OPERATOR);

    public boolean isOperator() {
        return role == Role.OPERATOR;
    }

    public boolean owns(String ownerRef) {
        return username.equals(ownerRef);
    }
}
