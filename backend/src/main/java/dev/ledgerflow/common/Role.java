package dev.ledgerflow.common;

public enum Role {
    /** Owns accounts and moves their own money. */
    CUSTOMER,
    /** Back-office staff: sees every account, can freeze accounts, reads the audit log. Cannot move customer money. */
    OPERATOR
}
