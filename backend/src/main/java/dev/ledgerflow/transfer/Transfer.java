package dev.ledgerflow.transfer;

import dev.ledgerflow.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

@Entity
@Table(name = "transfers")
public class Transfer {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransferType type;

    @Column(name = "source_account_id", nullable = false)
    private UUID sourceAccountId;

    @Column(name = "destination_account_id", nullable = false)
    private UUID destinationAccountId;

    @Column(name = "amount_minor", nullable = false)
    private long amountMinor;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TransferStatus status;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private String idempotencyKey;

    @Column(name = "initiated_by", nullable = false, updatable = false)
    private String initiatedBy;

    @Column(name = "request_hash", nullable = false, updatable = false)
    private String requestHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Transfer() {
        // for JPA
    }

    static Transfer completed(TransferType type, UUID source, UUID destination, Money amount,
                              String initiatedBy, String idempotencyKey, String requestHash, Instant now) {
        Transfer t = new Transfer();
        t.type = type;
        t.sourceAccountId = source;
        t.destinationAccountId = destination;
        t.amountMinor = amount.minorUnits();
        t.currency = amount.currency().getCurrencyCode();
        t.status = TransferStatus.COMPLETED;
        t.initiatedBy = initiatedBy;
        t.idempotencyKey = idempotencyKey;
        t.requestHash = requestHash;
        t.createdAt = now;
        return t;
    }

    public UUID getId() { return id; }
    public TransferType getType() { return type; }
    public UUID getSourceAccountId() { return sourceAccountId; }
    public UUID getDestinationAccountId() { return destinationAccountId; }
    public Money getAmount() { return new Money(amountMinor, Currency.getInstance(currency)); }
    public TransferStatus getStatus() { return status; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getInitiatedBy() { return initiatedBy; }
    public String getRequestHash() { return requestHash; }
    public Instant getCreatedAt() { return createdAt; }
}
