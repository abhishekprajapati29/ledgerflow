package dev.ledgerflow.insight;

import dev.ledgerflow.ledger.ActivityQuery.ActivityItem;
import java.util.List;

/**
 * @param answer    plain-language explanation; claims carry citations like [E42]
 * @param citations the ledger entries the answer relies on, all verified to belong to the account
 * @param source    "rules" or "llm:&lt;model&gt;"
 * @param grounded  true when every citation in the answer was verified
 * @param removedCitations citations the model made up (ids that were not in the retrieved data), removed before returning
 */
record Explanation(String answer, List<ActivityItem> citations, String source, boolean grounded,
                   int removedCitations, int entriesConsidered) {
}
