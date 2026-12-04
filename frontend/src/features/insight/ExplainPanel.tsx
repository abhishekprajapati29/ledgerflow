import { Fragment, useState, type FormEvent } from "react";
import { useExplain } from "../accounts/queries";
import { ErrorMessage } from "../../components/ui";
import { formatMoney } from "../../lib/money";
import type { Citation } from "../../lib/types";

/** Splits the answer on [E123] markers and renders each as a chip that highlights the cited entry. */
export function AnswerText({ answer, citations, onCite }: { answer: string; citations: Citation[]; onCite: (entryId: number) => void }) {
  const byRef = new Map(citations.map((c) => [c.ref, c]));
  const parts = answer.split(/(\[E\d+])/g);
  return (
    <p className="answer">
      {parts.map((part, i) => {
        const match = /^\[(E\d+)]$/.exec(part);
        const citation = match ? byRef.get(match[1]!) : undefined;
        if (!citation) return <Fragment key={i}>{part}</Fragment>;
        return (
          <button key={i} type="button" className="cite" onClick={() => onCite(citation.entryId)}
                  title={`${citation.direction === "CREDIT" ? "In" : "Out"} ${formatMoney(citation.amount, citation.currency)} · ${citation.counterparty}`}>
            {citation.ref}
          </button>
        );
      })}
    </p>
  );
}

export function ExplainPanel({ accountId, onCite }: { accountId: string; onCite: (entryId: number) => void }) {
  const explain = useExplain(accountId);
  const [question, setQuestion] = useState("");
  const [days, setDays] = useState(30);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    explain.mutate({ question: question.trim() || undefined, days });
  };

  const result = explain.data;
  return (
    <div className="stack-sm">
      <form className="explain-form" onSubmit={submit}>
        <input placeholder="Ask about this account, e.g. “Where did my money go?”" value={question}
               maxLength={300} onChange={(e) => setQuestion(e.target.value)} />
        <select aria-label="Period" value={days} onChange={(e) => setDays(Number(e.target.value))}>
          <option value={7}>7 days</option>
          <option value={30}>30 days</option>
          <option value={90}>90 days</option>
        </select>
        <button className="button primary" disabled={explain.isPending}>{explain.isPending ? "Thinking…" : "Explain"}</button>
      </form>
      <ErrorMessage error={explain.error} />
      {result && (
        <div className="explanation">
          <AnswerText answer={result.answer} citations={result.citations} onCite={onCite} />
          <p className="muted small">
            {result.source.startsWith("llm") ? `Written by ${result.source.slice(4)}` : "Computed from your ledger"}
            {" · "}{result.entriesConsidered} entries considered · every [E…] reference is a real entry on this account
            {result.removedCitations > 0 && ` · ${result.removedCitations} unsupported reference(s) were rejected`}
          </p>
        </div>
      )}
    </div>
  );
}
