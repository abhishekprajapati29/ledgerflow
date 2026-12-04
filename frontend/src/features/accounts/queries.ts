import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { api } from "../../lib/api";
import type { Account, Explanation, StatementPage, Transfer } from "../../lib/types";

export const useAccounts = () => useQuery({ queryKey: ["accounts"], queryFn: () => api<Account[]>("/api/v1/accounts") });

export const useAccount = (id: string) =>
  useQuery({ queryKey: ["account", id], queryFn: () => api<Account>(`/api/v1/accounts/${id}`) });

export const useStatement = (id: string) =>
  useInfiniteQuery({
    queryKey: ["statement", id],
    initialPageParam: null as number | null,
    queryFn: ({ pageParam }) =>
      api<StatementPage>(`/api/v1/accounts/${id}/entries?limit=20${pageParam ? `&before=${pageParam}` : ""}`),
    getNextPageParam: (last) => last.nextCursor,
  });

function useInvalidateMoney() {
  const client = useQueryClient();
  return () => Promise.all(["accounts", "account", "statement"].map((key) => client.invalidateQueries({ queryKey: [key] })));
}

export function useOpenAccount() {
  const invalidate = useInvalidateMoney();
  return useMutation({
    mutationFn: (currency: string) => api<Account>("/api/v1/accounts", { method: "POST", body: { currency } }),
    onSuccess: invalidate,
  });
}

type MoneyRequest = { idempotencyKey: string; amount: string; currency: string };

export function useDeposit(accountId: string) {
  const invalidate = useInvalidateMoney();
  return useMutation({
    mutationFn: ({ idempotencyKey, amount, currency }: MoneyRequest) =>
      api<Transfer>(`/api/v1/accounts/${accountId}/deposits`, {
        method: "POST", headers: { "Idempotency-Key": idempotencyKey }, body: { amount, currency },
      }),
    onSuccess: invalidate,
  });
}

export function useTransfer(sourceAccountId: string) {
  const invalidate = useInvalidateMoney();
  return useMutation({
    mutationFn: ({ idempotencyKey, amount, currency, destinationAccountId }: MoneyRequest & { destinationAccountId: string }) =>
      api<Transfer>("/api/v1/transfers", {
        method: "POST",
        headers: { "Idempotency-Key": idempotencyKey },
        body: { sourceAccountId, destinationAccountId, amount, currency },
      }),
    onSuccess: invalidate,
  });
}

export function useExplain(accountId: string) {
  return useMutation({
    mutationFn: (body: { question?: string; days: number }) =>
      api<Explanation>(`/api/v1/accounts/${accountId}/explain`, { method: "POST", body }),
  });
}
