package dev.ledgerflow.account;

import dev.ledgerflow.common.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Currency;
import java.util.UUID;
import jakarta.persistence.GeneratedValue;
import org.hibernate.annotations.UuidGenerator;

/**
 * An account with a cached balance. Balance changes only through {@link #debit} and
 * {@link #credit}, which the transfer service calls while holding a row lock.
 */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(name = "owner_ref", nullable = false)
    private String ownerRef;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountType type;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "balance_minor", nullable = false)
    private long balanceMinor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status;

    /** Safety net: any lost update that slips past the row lock fails loudly instead of silently. */
    @Version
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Account() {
        // for JPA
    }

    public static Account openCustomerAccount(String ownerRef, Currency currency, Instant now) {
        Account account = new Account();
        account.ownerRef = ownerRef;
        account.type = AccountType.CUSTOMER;
        account.currency = currency.getCurrencyCode();
        account.status = AccountStatus.ACTIVE;
        account.createdAt = now;
        account.updatedAt = now;
        return account;
    }

    public void debit(Money amount, Instant now) {
        requireUsable(amount);
        if (type == AccountType.CUSTOMER && balanceMinor < amount.minorUnits()) {
            throw new InsufficientFundsException(id);
        }
        balanceMinor = Math.subtractExact(balanceMinor, amount.minorUnits());
        updatedAt = now;
    }

    public void credit(Money amount, Instant now) {
        requireUsable(amount);
        balanceMinor = Math.addExact(balanceMinor, amount.minorUnits());
        updatedAt = now;
    }

    public void freeze(Instant now) {
        if (type == AccountType.SYSTEM) {
            throw new IllegalArgumentException("system accounts cannot be frozen");
        }
        status = AccountStatus.FROZEN;
        updatedAt = now;
    }

    public void unfreeze(Instant now) {
        if (status == AccountStatus.FROZEN) {
            status = AccountStatus.ACTIVE;
            updatedAt = now;
        }
    }

    private void requireUsable(Money amount) {
        if (status != AccountStatus.ACTIVE) {
            throw new AccountNotActiveException(id, status);
        }
        if (!currency.equals(amount.currency().getCurrencyCode())) {
            throw new CurrencyMismatchException(id, currency, amount.currency().getCurrencyCode());
        }
    }

    public UUID getId() { return id; }
    public String getOwnerRef() { return ownerRef; }
    public AccountType getType() { return type; }
    public Currency getCurrency() { return Currency.getInstance(currency); }
    public Money getBalance() { return new Money(balanceMinor, getCurrency()); }
    public AccountStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
