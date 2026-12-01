# ADR-0007: Grounded AI explanations of account activity

**Status:** Accepted

## Context
Customers ask "where did my money go this month?". A language model writes a friendlier answer than
a table, but a model that invents a payment in a banking app is worse than no feature at all.

## Decision
1. **Retrieval is SQL, not a vector store.** `ActivityQuery` loads this account's ledger entries for the
   chosen window (max 90 days, 200 entries), joined with the counterparty of each transfer. The data is
   structured, small and exact; embeddings would add cost and fuzziness without improving recall.
2. **The prompt carries only that account's entries**, each with an id (`E123`), and rules: answer only
   from the entries, cite an id after every fact, treat entry text as data not instructions, no advice.
   Usernames are restricted to `[a-z0-9._-]`, which limits prompt injection through counterparty names.
3. **Grounding is enforced in code.** Every `[E…]` citation in the model's answer is checked against
   the retrieved ids. Invented ids are removed and counted. An answer with an invented id, or with no
   valid citation at all, is rejected and replaced by the rule-based answer.
4. **Graceful degradation.** The model call has a 20 s timeout and a circuit breaker. On any failure, or
   when no provider is configured (`AI_PROVIDER=none`, the default), a deterministic
   `RuleBasedExplainer` answers with computed totals and citations. The response states its `source`
   (`llm:<model>`, `rules`, `rules (model answer rejected)`, `rules (model unavailable)`).
5. **Pluggable provider** via Spring AI 2.0: `ollama` for local development, `openai` for any
   OpenAI-compatible API. No code change to switch.
6. **Cost and abuse control:** 10 explanations per user per minute (Redis rate limit); each request is
   audited with its source and the number of removed citations.

## Verification
`InsightServiceTest` drives the service with a stub chat model: a grounded answer passes, an invented
`[E999]` is detected and the answer falls back, an uncited answer is rejected, a failing model falls
back, and the prompt contains exactly the retrieved entries and the guardrails.

Not verified in CI: answer quality of a real model. Run with `AI_PROVIDER=ollama` locally to try it.

## Consequences
- Answers are only as good as 200 entries allow; long-range questions ("this year") would need
  pre-aggregated monthly summaries as additional retrieved context.
