import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { api, configureAuth, refreshOnce } from "../../lib/api";
import type { Role, Session } from "../../lib/types";

type AuthState = {
  status: "loading" | "ready";
  session: Session | null;
  login: (username: string, password: string) => Promise<void>;
  register: (username: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  /** A token valid for at least 30 more seconds, refreshing first if needed. */
  freshToken: () => Promise<string | null>;
};

const AuthContext = createContext<AuthState | null>(null);

/**
 * The access token lives only in memory (never localStorage, which any XSS could read). On page
 * load the session is restored from the HttpOnly refresh cookie.
 */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSession] = useState<Session | null>(null);
  const [status, setStatus] = useState<"loading" | "ready">("loading");
  const sessionRef = useRef<Session | null>(null);

  const apply = useCallback((next: Session | null) => {
    sessionRef.current = next;
    setSession(next);
  }, []);

  const refresh = useCallback(async (): Promise<string | null> => {
    try {
      const next = await api<Session>("/api/v1/auth/refresh", { method: "POST" });
      apply(next);
      return next.accessToken;
    } catch {
      apply(null);
      return null;
    }
  }, [apply]);

  useEffect(() => {
    configureAuth({
      getToken: () => sessionRef.current?.accessToken ?? null,
      refresh,
      onSessionExpired: () => apply(null),
    });
    void refreshOnce().finally(() => setStatus("ready"));
  }, [refresh, apply]);

  const value = useMemo<AuthState>(() => ({
    status,
    session,
    login: async (username, password) => {
      apply(await api<Session>("/api/v1/auth/login", { method: "POST", body: { username, password } }));
    },
    register: async (username, password) => {
      apply(await api<Session>("/api/v1/auth/register", { method: "POST", body: { username, password } }));
    },
    logout: async () => {
      await api<void>("/api/v1/auth/logout", { method: "POST" }).catch(() => undefined);
      apply(null);
    },
    freshToken: async () => {
      const current = sessionRef.current;
      if (current && new Date(current.expiresAt).getTime() - Date.now() > 30_000) return current.accessToken;
      return refreshOnce();
    },
  }), [status, session, apply]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthState {
  const context = useContext(AuthContext);
  if (!context) throw new Error("useAuth must be used inside AuthProvider");
  return context;
}

export function hasRole(session: Session | null, role: Role): boolean {
  return session?.role === role;
}
