package dev.ledgerflow.insight;

import dev.ledgerflow.ledger.ActivityQuery.ActivityItem;
import java.util.List;

interface Explainer {

    /** @param entries newest first, already filtered to the caller's account and time window */
    Explanation explain(String question, List<ActivityItem> entries, int days);
}
