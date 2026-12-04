import type { ReactNode } from "react";
import { ApiError } from "../lib/api";

export function ErrorMessage({ error }: { error: unknown }) {
  if (!error) return null;
  const message = error instanceof ApiError
    ? error.code === "rate_limited"
      ? `Too many requests. Try again in ${error.retryAfterSeconds ?? 60} s.`
      : error.message
    : "Something went wrong. Please try again.";
  return <p className="error" role="alert">{message}</p>;
}

export function Card({ title, actions, children }: { title?: ReactNode; actions?: ReactNode; children: ReactNode }) {
  return (
    <section className="card">
      {(title || actions) && (
        <div className="card-header">
          {title && <h2>{title}</h2>}
          {actions}
        </div>
      )}
      {children}
    </section>
  );
}

export function StatusBadge({ status }: { status: string }) {
  const tone = ["ACTIVE", "OK", "DELIVERED", "CREDIT"].includes(status)
    ? "good"
    : ["FROZEN", "PENDING", "FAILED"].includes(status) ? "warn" : ["DEAD", "MISMATCH", "CLOSED"].includes(status) ? "bad" : "neutral";
  return <span className={`badge badge-${tone}`}>{status.toLowerCase()}</span>;
}

export function formatDate(iso: string): string {
  return new Intl.DateTimeFormat(undefined, { dateStyle: "medium", timeStyle: "short" }).format(new Date(iso));
}

export function shortId(id: string): string {
  return id.slice(-8);
}
