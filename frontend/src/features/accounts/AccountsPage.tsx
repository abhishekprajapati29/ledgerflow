import { useState } from "react";
import { Link } from "react-router";
import { useAccounts, useOpenAccount } from "./queries";
import { CURRENCIES, formatMoney } from "../../lib/money";
import { Card, ErrorMessage, StatusBadge, shortId } from "../../components/ui";

export function AccountsPage() {
  const accounts = useAccounts();
  const open = useOpenAccount();
  const [currency, setCurrency] = useState<string>("INR");

  return (
    <div className="stack">
      <div className="page-header">
        <h1>Your accounts</h1>
        <form className="inline-form" onSubmit={(e) => { e.preventDefault(); open.mutate(currency); }}>
          <select aria-label="Currency" value={currency} onChange={(e) => setCurrency(e.target.value)}>
            {CURRENCIES.map((c) => <option key={c}>{c}</option>)}
          </select>
          <button className="button primary" disabled={open.isPending}>Open account</button>
        </form>
      </div>
      <ErrorMessage error={open.error ?? accounts.error} />
      {accounts.isPending && <p className="muted">Loading…</p>}
      {accounts.data?.length === 0 && (
        <Card><p className="muted">You have no accounts yet. Open one in any currency to get started.</p></Card>
      )}
      <div className="grid">
        {accounts.data?.map((account) => (
          <Link key={account.id} to={`/accounts/${account.id}`} className="account-card">
            <div className="row space-between">
              <span className="currency-tag">{account.currency}</span>
              <StatusBadge status={account.status} />
            </div>
            <div className="balance">{formatMoney(account.balance, account.currency)}</div>
            <div className="muted mono">…{shortId(account.id)}</div>
          </Link>
        ))}
      </div>
    </div>
  );
}
