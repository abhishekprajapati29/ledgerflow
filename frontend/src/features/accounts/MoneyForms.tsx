import { useRef, useState, type FormEvent } from "react";
import { newIdempotencyKey } from "../../lib/api";
import { normaliseAmount, validateAmount, formatMoney } from "../../lib/money";
import { ErrorMessage } from "../../components/ui";
import { useToast } from "../../components/Toasts";
import { useDeposit, useTransfer } from "./queries";
import type { Account } from "../../lib/types";

/**
 * One idempotency key per intended payment. A retry after a timeout or network error reuses it, so
 * the server returns the original transfer instead of paying twice. Editing the form starts a new key.
 */
function useIdempotencyKey() {
  const key = useRef(newIdempotencyKey());
  return { current: () => key.current, reset: () => { key.current = newIdempotencyKey(); } };
}

export function DepositForm({ account }: { account: Account }) {
  const deposit = useDeposit(account.id);
  const key = useIdempotencyKey();
  const toast = useToast();
  const [amount, setAmount] = useState("");
  const [touched, setTouched] = useState(false);
  const validation = validateAmount(amount);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setTouched(true);
    if (validation) return;
    deposit.mutate({ idempotencyKey: key.current(), amount: normaliseAmount(amount), currency: account.currency }, {
      onSuccess: () => {
        toast.show(`Deposited ${formatMoney(normaliseAmount(amount), account.currency)}`, "success");
        setAmount("");
        setTouched(false);
        key.reset();
      },
    });
  };

  return (
    <form onSubmit={submit} className="form" noValidate>
      <label>
        Amount ({account.currency})
        <input inputMode="decimal" placeholder="0.00" value={amount}
               onChange={(e) => { setAmount(e.target.value); key.reset(); }} aria-invalid={touched && !!validation} />
      </label>
      {touched && validation && <p className="error">{validation}</p>}
      <ErrorMessage error={deposit.error} />
      <button className="button" disabled={deposit.isPending || account.status !== "ACTIVE"}>
        {deposit.isPending ? "Depositing…" : "Deposit"}
      </button>
    </form>
  );
}

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function TransferForm({ account, ownAccounts }: { account: Account; ownAccounts: Account[] }) {
  const transfer = useTransfer(account.id);
  const key = useIdempotencyKey();
  const toast = useToast();
  const [destination, setDestination] = useState("");
  const [amount, setAmount] = useState("");
  const [touched, setTouched] = useState(false);
  const sameCurrency = ownAccounts.filter((a) => a.id !== account.id && a.currency === account.currency);

  const destinationError = !UUID_PATTERN.test(destination.trim())
    ? "Enter the recipient's account id"
    : destination.trim() === account.id ? "Choose a different account" : null;
  const amountError = validateAmount(amount);

  const submit = (event: FormEvent) => {
    event.preventDefault();
    setTouched(true);
    if (destinationError || amountError) return;
    const normalised = normaliseAmount(amount);
    transfer.mutate({ idempotencyKey: key.current(), amount: normalised, currency: account.currency,
      destinationAccountId: destination.trim() }, {
      onSuccess: () => {
        toast.show(`Sent ${formatMoney(normalised, account.currency)}`, "success");
        setAmount("");
        setTouched(false);
        key.reset();
      },
    });
  };

  return (
    <form onSubmit={submit} className="form" noValidate>
      <label>
        To account
        <input list="own-accounts" placeholder="Recipient account id" value={destination} className="mono"
               onChange={(e) => { setDestination(e.target.value); key.reset(); }} aria-invalid={touched && !!destinationError} />
        <datalist id="own-accounts">
          {sameCurrency.map((a) => <option key={a.id} value={a.id}>Your {a.currency} account …{a.id.slice(-8)}</option>)}
        </datalist>
      </label>
      {touched && destinationError && <p className="error">{destinationError}</p>}
      <label>
        Amount ({account.currency})
        <input inputMode="decimal" placeholder="0.00" value={amount}
               onChange={(e) => { setAmount(e.target.value); key.reset(); }} aria-invalid={touched && !!amountError} />
      </label>
      {touched && amountError && <p className="error">{amountError}</p>}
      <ErrorMessage error={transfer.error} />
      <button className="button primary" disabled={transfer.isPending || account.status !== "ACTIVE"}>
        {transfer.isPending ? "Sending…" : "Send money"}
      </button>
    </form>
  );
}
