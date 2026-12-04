import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { TransferForm } from "./MoneyForms";
import { ToastProvider } from "../../components/Toasts";
import { configureAuth } from "../../lib/api";
import type { Account } from "../../lib/types";

const account: Account = {
  id: "11111111-1111-4111-8111-111111111111", ownerRef: "alice", type: "CUSTOMER", currency: "USD",
  balance: "100.00", status: "ACTIVE", createdAt: "2026-12-01T00:00:00Z",
};
const destination = "22222222-2222-4222-8222-222222222222";

function renderForm() {
  return render(
    <QueryClientProvider client={new QueryClient()}>
      <ToastProvider><TransferForm account={account} ownAccounts={[account]} /></ToastProvider>
    </QueryClientProvider>,
  );
}

describe("TransferForm", () => {
  beforeEach(() => configureAuth({ getToken: () => "token", refresh: async () => null, onSessionExpired: vi.fn() }));
  afterEach(() => vi.restoreAllMocks());

  it("validates before calling the API", async () => {
    const fetchMock = vi.spyOn(globalThis, "fetch");
    renderForm();
    await userEvent.type(screen.getByLabelText(/To account/), account.id);
    await userEvent.type(screen.getByLabelText(/Amount/), "1.234");
    await userEvent.click(screen.getByRole("button", { name: "Send money" }));

    expect(screen.getByText("Choose a different account")).toBeInTheDocument();
    expect(screen.getByText(/at most two decimals/)).toBeInTheDocument();
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("reuses the same idempotency key when the user retries after a failure", async () => {
    const keys: string[] = [];
    vi.spyOn(globalThis, "fetch").mockImplementation(async (_url, init) => {
      keys.push(new Headers(init?.headers).get("Idempotency-Key")!);
      return keys.length === 1
        ? new Response(JSON.stringify({ code: "http_503", detail: "temporarily unavailable" }), { status: 503 })
        : new Response(JSON.stringify({ id: "t1", amount: "5.00", currency: "USD" }), { status: 201 });
    });
    renderForm();
    await userEvent.type(screen.getByLabelText(/To account/), destination);
    await userEvent.type(screen.getByLabelText(/Amount/), "5");
    await userEvent.click(screen.getByRole("button", { name: "Send money" }));
    await screen.findByRole("alert");
    await userEvent.click(screen.getByRole("button", { name: "Send money" }));

    await waitFor(() => expect(keys).toHaveLength(2));
    expect(keys[0]).toBe(keys[1]);
    await screen.findByText("Sent $5.00");
  });
});
