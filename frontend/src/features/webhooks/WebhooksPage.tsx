import { useState, type FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api } from "../../lib/api";
import type { WebhookDelivery, WebhookEndpoint } from "../../lib/types";
import { Card, ErrorMessage, StatusBadge, formatDate, shortId } from "../../components/ui";

export function WebhooksPage() {
  const client = useQueryClient();
  const endpoints = useQuery({ queryKey: ["webhooks"], queryFn: () => api<WebhookEndpoint[]>("/api/v1/webhooks") });
  const [url, setUrl] = useState("");
  const [created, setCreated] = useState<WebhookEndpoint | null>(null);
  const register = useMutation({
    mutationFn: (target: string) => api<WebhookEndpoint>("/api/v1/webhooks", { method: "POST", body: { url: target } }),
    onSuccess: (endpoint) => { setCreated(endpoint); setUrl(""); void client.invalidateQueries({ queryKey: ["webhooks"] }); },
  });
  const remove = useMutation({
    mutationFn: (id: string) => api<void>(`/api/v1/webhooks/${id}`, { method: "DELETE" }),
    onSuccess: () => client.invalidateQueries({ queryKey: ["webhooks"] }),
  });

  const submit = (event: FormEvent) => { event.preventDefault(); register.mutate(url.trim()); };

  return (
    <div className="stack">
      <div className="page-header"><h1>Webhooks</h1></div>
      <Card title="Add an endpoint">
        <p className="muted">We POST every transfer on your accounts to this URL, signed with
          <code> X-LedgerFlow-Signature: t=…,v1=HMAC-SHA256(secret, t.body)</code>. Failed deliveries are retried with backoff.</p>
        <form className="inline-form" onSubmit={submit}>
          <input type="url" required placeholder="https://example.com/ledgerflow" value={url} onChange={(e) => setUrl(e.target.value)} />
          <button className="button primary" disabled={register.isPending}>Add endpoint</button>
        </form>
        <ErrorMessage error={register.error} />
        {created?.secret && (
          <div className="notice">
            Signing secret for {created.url} — copy it now, it is shown only once:
            <div className="mono secret">{created.secret}</div>
          </div>
        )}
      </Card>
      {endpoints.data?.map((endpoint) => (
        <Card key={endpoint.id} title={<span className="mono">{endpoint.url}</span>}
              actions={<button className="button ghost" onClick={() => remove.mutate(endpoint.id)}>Remove</button>}>
          <Deliveries endpointId={endpoint.id} />
        </Card>
      ))}
    </div>
  );
}

function Deliveries({ endpointId }: { endpointId: string }) {
  const deliveries = useQuery({
    queryKey: ["webhooks", endpointId, "deliveries"],
    queryFn: () => api<WebhookDelivery[]>(`/api/v1/webhooks/${endpointId}/deliveries`),
    refetchInterval: 5000,
  });
  if (!deliveries.data?.length) return <p className="muted">No deliveries yet.</p>;
  return (
    <table className="table">
      <thead><tr><th>Event</th><th>Status</th><th>Attempts</th><th>Response</th><th>Updated</th></tr></thead>
      <tbody>
        {deliveries.data.map((d) => (
          <tr key={d.id}>
            <td className="mono">…{shortId(d.eventId)}</td>
            <td><StatusBadge status={d.status} /></td>
            <td>{d.attempts}</td>
            <td className="muted">{d.responseCode ?? d.lastError ?? "—"}</td>
            <td>{formatDate(d.updatedAt)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}
