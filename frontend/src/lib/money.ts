/**
 * Amounts travel as decimal strings ("12.50") end to end. They are never converted to a JS number,
 * because 0.1 + 0.2 !== 0.3 and a ledger UI must show exactly what the server stored.
 */

export const CURRENCIES = ["USD", "EUR", "GBP", "INR"] as const;
export type CurrencyCode = (typeof CURRENCIES)[number];

const LOCALE_BY_CURRENCY: Record<string, string> = { USD: "en-US", EUR: "de-DE", GBP: "en-GB", INR: "en-IN" };

/** Formats a decimal string exactly (Intl.NumberFormat accepts strings without float conversion). */
export function formatMoney(amount: string, currency: string): string {
  const formatter = new Intl.NumberFormat(LOCALE_BY_CURRENCY[currency] ?? "en-US", {
    style: "currency",
    currency,
  });
  return formatter.format(amount as unknown as number);
}

const AMOUNT_PATTERN = /^(0|[1-9]\d{0,14})(\.\d{1,2})?$/;

/** Validates user input for a positive amount with at most two decimals. Returns an error message or null. */
export function validateAmount(input: string): string | null {
  const value = input.trim();
  if (value === "") return "Enter an amount";
  if (!AMOUNT_PATTERN.test(value)) return "Use a number with at most two decimals, like 12.50";
  if (/^0(\.0{1,2})?$/.test(value)) return "Amount must be greater than zero";
  return null;
}

/** Normalises "12.5" to "12.50" for display in confirmations, without floating point. */
export function normaliseAmount(input: string): string {
  const [whole = "0", fraction = ""] = input.trim().split(".");
  return `${whole}.${fraction.padEnd(2, "0").slice(0, 2)}`;
}
