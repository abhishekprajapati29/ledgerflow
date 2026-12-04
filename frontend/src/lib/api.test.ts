import { ApiError, api, configureAuth } from "./api";

function jsonResponse(status: number, body: unknown, headers: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });
}

describe("api", () => {
  afterEach(() => vi.restoreAllMocks());

  it("refreshes the token once on 401 and retries with the new token", async () => {
    let token = "expired";
    const refresh = vi.fn(async () => { token = "fresh"; return token; });
    configureAuth({ getToken: () => token, refresh, onSessionExpired: vi.fn() });
    const fetchMock = vi.spyOn(globalThis, "fetch").mockImplementation(async (_url, init) => {
      const auth = new Headers(init?.headers).get("Authorization");
      return auth === "Bearer fresh" ? jsonResponse(200, { ok: true }) : jsonResponse(401, { code: "unauthenticated" });
    });

    await expect(api("/api/v1/accounts")).resolves.toEqual({ ok: true });
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("shares a single refresh between concurrent 401s", async () => {
    let token = "expired";
    const refresh = vi.fn(async () => { await new Promise((r) => setTimeout(r, 10)); token = "fresh"; return token; });
    configureAuth({ getToken: () => token, refresh, onSessionExpired: vi.fn() });
    vi.spyOn(globalThis, "fetch").mockImplementation(async (_url, init) =>
      new Headers(init?.headers).get("Authorization") === "Bearer fresh" ? jsonResponse(200, {}) : jsonResponse(401, {}));

    await Promise.all([api("/a"), api("/b"), api("/c")]);
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("ends the session when refresh fails", async () => {
    const onSessionExpired = vi.fn();
    configureAuth({ getToken: () => "expired", refresh: async () => null, onSessionExpired });
    vi.spyOn(globalThis, "fetch").mockResolvedValue(jsonResponse(401, { code: "unauthenticated", detail: "nope" }));

    await expect(api("/api/v1/accounts")).rejects.toMatchObject({ status: 401, code: "unauthenticated" });
    expect(onSessionExpired).toHaveBeenCalled();
  });

  it("turns problem+json into ApiError with code and Retry-After", async () => {
    configureAuth({ getToken: () => "t", refresh: async () => null, onSessionExpired: vi.fn() });
    vi.spyOn(globalThis, "fetch").mockResolvedValue(
      jsonResponse(429, { code: "rate_limited", detail: "too many requests" }, { "Retry-After": "42" }));

    const error = await api("/api/v1/transfers", { method: "POST", body: {} }).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect(error).toMatchObject({ status: 429, code: "rate_limited", retryAfterSeconds: 42 });
  });
});
