package dev.ledgerflow.account;

/** CUSTOMER accounts can never go negative. SYSTEM accounts represent money entering or leaving the platform. */
public enum AccountType {
    CUSTOMER,
    SYSTEM
}
