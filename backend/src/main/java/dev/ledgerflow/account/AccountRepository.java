package dev.ledgerflow.account;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

public interface AccountRepository extends JpaRepository<Account, UUID> {

    /** SELECT ... FOR UPDATE. Waits at most 3 s for the lock, so a stuck transaction cannot hang requests. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("select a from Account a where a.id = :id")
    Optional<Account> findByIdForUpdate(UUID id);

    @Query("select a from Account a where a.type = dev.ledgerflow.account.AccountType.SYSTEM and a.currency = :currency")
    Optional<Account> findSystemAccount(String currency);

    List<Account> findByTypeOrderByCreatedAtDesc(AccountType type, Limit limit);

    List<Account> findByOwnerRefAndTypeOrderByCreatedAtDesc(String ownerRef, AccountType type, Limit limit);
}
