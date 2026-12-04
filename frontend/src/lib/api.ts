/** Error shape for RFC 9457 problem responses. `code` is stable and safe to switch on. */
export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly retryAfterSeconds?: number,
  ) {
    super(message);
  }
}

type TokenSource = {
  getToken: () => string | null;
  /** Tries to get a new access token using the refresh cookie. Returns null if the session is over. */
  refresh: () => Promise<string | null>;
  onSessionExpired: () => void;
};

let tokens: TokenSource = {
  getToken: () => null,
  refresh: async () => null,
  onSessionExpired: () => {},
};

export function configureAuth(source: TokenSource) {
  tokens = source;
}

type RequestOptions = {
  method?: string;
  body?: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal;
};

/**
 * fetch wrapper: adds the bearer token, parses problem+json into ApiError, and on a 401 refreshes
 * the access token once and retries. Concurrent 401s share a single refresh call.
 */
export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  let response = await send(path, options, tokens.getToken());
  if (response.status === 401 && !path.startsWith("/api/v1/auth/")) {
    const fresh = await refreshOnce();
    if (fresh) {
      response = await send(path, options, fresh);
    }
    if (response.status === 401) {
      tokens.onSessionExpired();
    }
  }
  if (!response.ok) {
    throw await toApiError(response);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  return (await response.json()) as T;
}

let inFlightRefresh: Promise<string | null> | null = null;

export function refreshOnce(): Promise<string | null> {
  inFlightRefresh ??= tokens.refresh().finally(() => {
    inFlightRefresh = null;
  });
  return inFlightRefresh;
}

function send(path: string, options: RequestOptions, token: string | null): Promise<Response> {
  const headers: Record<string, string> = { Accept: "application/json", ...options.headers };
  if (options.body !== undefined) headers["Content-Type"] = "application/json";
  if (token) headers["Authorization"] = `Bearer ${token}`;
  return fetch(path, {
    method: options.method ?? "GET",
    headers,
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
    credentials: "same-origin",
    signal: options.signal,
  });
}

async function toApiError(response: Response): Promise<ApiError> {
  const retryAfter = Number(response.headers.get("Retry-After")) || undefined;
  try {
    const problem = (await response.json()) as { code?: string; detail?: string; title?: string };
    return new ApiError(response.status, problem.code ?? "http_" + response.status,
      problem.detail ?? problem.title ?? response.statusText, retryAfter);
  } catch {
    return new ApiError(response.status, "http_" + response.status, response.statusText || "Request failed", retryAfter);
  }
}

/** A new key per logical operation; keep it across retries of that same operation. */
export function newIdempotencyKey(): string {
  return crypto.randomUUID();
}
