export type Role = "CUSTOMER" | "OPERATOR";

export type Session = { accessToken: string; expiresAt: string; username: string; role: Role };

export type Account = {
  id: string;
  ownerRef: string;
  type: "CUSTOMER" | "SYSTEM";
  currency: string;
  balance: string;
  status: "ACTIVE" | "FROZEN" | "CLOSED";
  createdAt: string;
};

export type Transfer = {
  id: string;
  type: "DEPOSIT" | "TRANSFER";
  sourceAccountId: string;
  destinationAccountId: string;
  amount: string;
  currency: string;
  status: string;
  initiatedBy: string;
  createdAt: string;
};

export type LedgerEntry = {
  id: number;
  transferId: string;
  direction: "DEBIT" | "CREDIT";
  amount: string;
  currency: string;
  balanceAfter: string;
  createdAt: string;
};

export type StatementPage = { entries: LedgerEntry[]; nextCursor: number | null };

export type Citation = {
  ref: string;
  entryId: number;
  transferId: string;
  direction: "DEBIT" | "CREDIT";
  type: string;
  amount: string;
  currency: string;
  counterparty: string;
  createdAt: string;
};

export type Explanation = {
  answer: string;
  citations: Citation[];
  source: string;
  grounded: boolean;
  removedCitations: number;
  entriesConsidered: number;
  days: number;
};

export type AuditEntry = {
  id: number;
  actor: string;
  action: string;
  targetType: string | null;
  targetId: string | null;
  details: string | null;
  createdAt: string;
};

export type ReconciliationRun = {
  id: string;
  startedAt: string;
  finishedAt: string;
  triggeredBy: string;
  accountsChecked: number;
  mismatched: number;
  imbalanceMinor: number;
  status: "OK" | "MISMATCH";
};

export type WebhookEndpoint = { id: string; url: string; createdAt: string; secret?: string };

export type WebhookDelivery = {
  id: string;
  eventId: string;
  eventType: string;
  endpointId: string;
  status: "PENDING" | "DELIVERED" | "FAILED" | "DEAD";
  attempts: number;
  responseCode: number | null;
  lastError: string | null;
  createdAt: string;
  updatedAt: string;
};

export type TransferEvent = {
  transferId: string;
  type: "DEPOSIT" | "TRANSFER";
  sourceAccountId: string;
  destinationAccountId: string;
  amount: string | number;
  currency: string;
  completedAt: string;
};
