package dev.ledgerflow.transfer;

/**
 * Transfers inside one ledger complete synchronously. PENDING and FAILED are reserved for
 * transfers to external rails (card networks, bank payouts) planned for a later milestone.
 */
public enum TransferStatus {
    COMPLETED
}
