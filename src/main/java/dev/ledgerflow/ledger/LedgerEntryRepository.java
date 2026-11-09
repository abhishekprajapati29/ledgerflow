package dev.ledgerflow.ledger;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    /** Newest first. Keyset pagination: pass the smallest id of the previous page as {@code beforeId}. */
    List<LedgerEntry> findByAccountIdAndIdLessThanOrderByIdDesc(UUID accountId, long beforeId, Limit limit);

    List<LedgerEntry> findByTransferIdOrderById(UUID transferId);
}
