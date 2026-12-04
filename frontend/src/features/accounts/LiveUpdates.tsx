import { createContext, useContext, useEffect, useState, type ReactNode } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { openEventStream } from "../../lib/sse";
import { formatMoney } from "../../lib/money";
import type { Account, TransferEvent } from "../../lib/types";
import { useAuth } from "../auth/AuthContext";
import { useToast } from "../../components/Toasts";

const LiveContext = createContext(false);

/** Subscribes to /api/v1/stream while signed in and refreshes affected queries on each transfer. */
export function LiveUpdatesProvider({ children }: { children: ReactNode }) {
  const { session, freshToken } = useAuth();
  const queryClient = useQueryClient();
  const toast = useToast();
  const [connected, setConnected] = useState(false);
  const username = session?.username;

  useEffect(() => {
    if (!username) return;
    return openEventStream("/api/v1/stream", freshToken, (event) => {
      if (event.event !== "transfer") return;
      const transfer = JSON.parse(event.data) as TransferEvent;
      const accounts = queryClient.getQueryData<Account[]>(["accounts"]) ?? [];
      const incoming = accounts.find((a) => a.id === transfer.destinationAccountId);
      const outgoing = accounts.find((a) => a.id === transfer.sourceAccountId);
      void queryClient.invalidateQueries({ queryKey: ["accounts"] });
      void queryClient.invalidateQueries({ queryKey: ["account"] });
      void queryClient.invalidateQueries({ queryKey: ["statement"] });
      void queryClient.invalidateQueries({ queryKey: ["ops"] });
      if (incoming && !outgoing && transfer.type === "TRANSFER") {
        toast.show(`Received ${formatMoney(String(transfer.amount), transfer.currency)}`, "success");
      }
    }, setConnected);
  }, [username, freshToken, queryClient, toast]);

  return <LiveContext.Provider value={connected}>{children}</LiveContext.Provider>;
}

export const useLiveConnected = () => useContext(LiveContext);
