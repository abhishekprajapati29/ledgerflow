import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api } from "../../lib/api";
import type { Account, AuditEntry, ReconciliationRun, WebhookDelivery } from "../../lib/types";
import { Card, ErrorMessage, StatusBadge, formatDate, shortId } from "../../components/ui";
import { formatMoney } from "../../lib/money";
import { useToast } from "../../components/Toasts";

export function OpsPage() {
  return (
    <div className="stack">
      <div className="page-header"><h1>Operations</h1></div>
      <Reconciliation />
      <AccountsTable />
      <FailedDeliveries />
      <AuditLog />
    </div>
  );
}

function Reconciliation() {
  const client = useQueryClient();
  const runs = useQuery({ queryKey: ["ops", "reconciliation"], queryFn: () => api<ReconciliationRun[]>("/api/v1/ops/reconciliation/runs") });
  const run = useMutation({
    mutationFn: () => api<ReconciliationRun>("/api/v1/ops/reconciliation/runs", { method: "POST" }),
    onSuccess: () => client.invalidateQueries({ queryKey: ["ops", "reconciliation"] }),
  });
  const latest = runs.data?.[0];
  return (
    <Card title="Reconciliation" actions={<button className="button primary" onClick={() => run.mutate()} disabled={run.isPending}>
      {run.isPending ? "Running…" : "Run now"}</button>}>
      <p className="muted">Checks that every account balance equals the sum of its ledger entries and that all
        debits and credits sum to zero. Runs nightly.</p>
      <ErrorMessage error={run.error} />
      {latest && (
        <div className="kpis">
          <div><span className="muted">Last run</span><strong><StatusBadge status={latest.status} /></strong></div>
          <div><span className="muted">Accounts checked</span><strong>{latest.accountsChecked}</strong></div>
          <div><span className="muted">Mismatched</span><strong>{latest.mismatched}</strong></div>
          <div><span className="muted">Ledger imbalance</span><strong>{latest.imbalanceMinor}</strong></div>
          <div><span className="muted">When</span><strong>{formatDate(latest.finishedAt)}</strong></div>
        </div>
      )}
    </Card>
  );
}

function AccountsTable() {
  const client = useQueryClient();
  const toast = useToast();
  const [owner, setOwner] = useState("");
  const accounts = useQuery({
    queryKey: ["ops", "accounts", owner],
    queryFn: () => api<Account[]>(`/api/v1/accounts?limit=100${owner ? `&ownerRef=${encodeURIComponent(owner)}` : ""}`),
  });
  const change = useMutation({
    mutationFn: ({ id, action, reason }: { id: string; action: "freeze" | "unfreeze"; reason: string }) =>
      api<Account>(`/api/v1/ops/accounts/${id}/${action}`, { method: "POST", body: { reason } }),
    onSuccess: (account) => {
      toast.show(`Account …${shortId(account.id)} is now ${account.status.toLowerCase()}`, "success");
      void client.invalidateQueries({ queryKey: ["ops"] });
    },
  });
  const act = (id: string, action: "freeze" | "unfreeze") => {
    const reason = window.prompt(`Reason to ${action} this account (recorded in the audit log):`);
    if (reason?.trim()) change.mutate({ id, action, reason: reason.trim() });
  };
  return (
    <Card title="Customer accounts" actions={
      <input className="search" placeholder="Filter by owner" value={owner} onChange={(e) => setOwner(e.target.value.trim())} />}>
      <ErrorMessage error={change.error} />
      <table className="table">
        <thead><tr><th>Account</th><th>Owner</th><th className="right">Balance</th><th>Status</th><th>Opened</th><th /></tr></thead>
        <tbody>
          {accounts.data?.map((a) => (
            <tr key={a.id}>
              <td className="mono">…{shortId(a.id)}</td>
              <td>{a.ownerRef}</td>
              <td className="right">{formatMoney(a.balance, a.currency)}</td>
              <td><StatusBadge status={a.status} /></td>
              <td>{formatDate(a.createdAt)}</td>
              <td className="right">
                {a.status === "ACTIVE"
                  ? <button className="button ghost danger" onClick={() => act(a.id, "freeze")}>Freeze</button>
                  : <button className="button ghost" onClick={() => act(a.id, "unfreeze")}>Unfreeze</button>}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}

function FailedDeliveries() {
  const client = useQueryClient();
  const failed = useQuery({ queryKey: ["ops", "deliveries"], queryFn: () => api<WebhookDelivery[]>("/api/v1/ops/webhook-deliveries/failed") });
  const redeliver = useMutation({
    mutationFn: (id: string) => api<WebhookDelivery>(`/api/v1/ops/webhook-deliveries/${id}/redeliver`, { method: "POST" }),
    onSettled: () => client.invalidateQueries({ queryKey: ["ops", "deliveries"] }),
  });
  return (
    <Card title="Failed webhook deliveries">
      {!failed.data?.length ? <p className="muted">No failed deliveries.</p> : (
        <table className="table">
          <thead><tr><th>Event</th><th>Endpoint</th><th>Status</th><th>Attempts</th><th>Last error</th><th /></tr></thead>
          <tbody>
            {failed.data.map((d) => (
              <tr key={d.id}>
                <td className="mono">…{shortId(d.eventId)}</td>
                <td className="mono">…{shortId(d.endpointId)}</td>
                <td><StatusBadge status={d.status} /></td>
                <td>{d.attempts}</td>
                <td className="muted">{d.lastError ?? "—"}</td>
                <td className="right"><button className="button ghost" onClick={() => redeliver.mutate(d.id)}>Redeliver</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Card>
  );
}

function AuditLog() {
  const audit = useQuery({ queryKey: ["ops", "audit"], queryFn: () => api<AuditEntry[]>("/api/v1/ops/audit?limit=30") });
  return (
    <Card title="Audit log">
      <table className="table">
        <thead><tr><th>When</th><th>Actor</th><th>Action</th><th>Target</th></tr></thead>
        <tbody>
          {audit.data?.map((e) => (
            <tr key={e.id}>
              <td>{formatDate(e.createdAt)}</td>
              <td>{e.actor}</td>
              <td className="mono">{e.action}</td>
              <td className="mono muted">{e.targetType ? `${e.targetType} …${shortId(e.targetId ?? "")}` : "—"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </Card>
  );
}
