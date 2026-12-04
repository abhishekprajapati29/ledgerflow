import { useEffect, useState } from "react";
import { Link, useParams } from "react-router";
import { useAccount, useAccounts, useStatement } from "./queries";
import { DepositForm, TransferForm } from "./MoneyForms";
import { ExplainPanel } from "../insight/ExplainPanel";
import { Card, ErrorMessage, StatusBadge, formatDate, shortId } from "../../components/ui";
import { formatMoney } from "../../lib/money";
import { useToast } from "../../components/Toasts";

export function AccountPage() {
  const { id = "" } = useParams();
  const account = useAccount(id);
  const accounts = useAccounts();
  const statement = useStatement(id);
  const toast = useToast();
  const [highlight, setHighlight] = useState<number | null>(null);

  useEffect(() => {
    if (highlight == null) return;
    document.getElementById(`entry-${highlight}`)?.scrollIntoView({ behavior: "smooth", block: "center" });
    const timer = setTimeout(() => setHighlight(null), 2500);
    return () => clearTimeout(timer);
  }, [highlight]);

  if (account.error) return <ErrorMessage error={account.error} />;
  if (!account.data) return <p className="muted">Loading…</p>;
  const a = account.data;
  const entries = statement.data?.pages.flatMap((p) => p.entries) ?? [];

  return (
    <div className="stack">
      <Link to="/" className="muted">← All accounts</Link>
      <div className="account-hero">
        <div>
          <div className="muted">{a.currency} account <StatusBadge status={a.status} /></div>
          <div className="hero-balance">{formatMoney(a.balance, a.currency)}</div>
          <button className="copy mono" onClick={() => { void navigator.clipboard?.writeText(a.id); toast.show("Account id copied"); }}
                  title="Copy account id">{a.id}</button>
        </div>
      </div>
      {a.status === "FROZEN" && <p className="notice">This account is frozen by an operator. Money cannot move in or out.</p>}

      <div className="two-col">
        <Card title="Send money"><TransferForm account={a} ownAccounts={accounts.data ?? []} /></Card>
        <Card title="Add money"><DepositForm account={a} /></Card>
      </div>

      <Card title="Explain this account">
        <ExplainPanel accountId={a.id} onCite={setHighlight} />
      </Card>

      <Card title="Statement">
        {entries.length === 0 && !statement.isPending && <p className="muted">No activity yet.</p>}
        {entries.length > 0 && (
          <table className="table">
            <thead>
              <tr><th>Ref</th><th>Date</th><th>Transfer</th><th className="right">Amount</th><th className="right">Balance</th></tr>
            </thead>
            <tbody>
              {entries.map((e) => (
                <tr key={e.id} id={`entry-${e.id}`} className={highlight === e.id ? "highlight" : ""}>
                  <td className="mono muted">E{e.id}</td>
                  <td>{formatDate(e.createdAt)}</td>
                  <td className="mono muted">…{shortId(e.transferId)}</td>
                  <td className={`right ${e.direction === "CREDIT" ? "credit" : "debit"}`}>
                    {e.direction === "CREDIT" ? "+" : "−"}{formatMoney(e.amount, e.currency)}
                  </td>
                  <td className="right">{formatMoney(e.balanceAfter, e.currency)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
        {statement.hasNextPage && (
          <button className="button ghost" onClick={() => void statement.fetchNextPage()} disabled={statement.isFetchingNextPage}>
            {statement.isFetchingNextPage ? "Loading…" : "Load older entries"}
          </button>
        )}
      </Card>
    </div>
  );
}
