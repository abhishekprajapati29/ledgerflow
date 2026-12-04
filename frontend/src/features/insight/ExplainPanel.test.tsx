import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { AnswerText } from "./ExplainPanel";
import type { Citation } from "../../lib/types";

const citation = (entryId: number): Citation => ({
  ref: `E${entryId}`, entryId, transferId: "t", direction: "DEBIT", type: "TRANSFER",
  amount: "40.00", currency: "USD", counterparty: "bob", createdAt: "2026-12-01T00:00:00Z",
});

describe("AnswerText", () => {
  it("renders verified citations as buttons that highlight the entry", async () => {
    const onCite = vi.fn();
    render(<AnswerText answer="You sent 40.00 USD to bob [E12]." citations={[citation(12)]} onCite={onCite} />);

    await userEvent.click(screen.getByRole("button", { name: "E12" }));
    expect(onCite).toHaveBeenCalledWith(12);
  });

  it("leaves an unknown reference as plain text instead of a link", () => {
    render(<AnswerText answer="Something [E99]." citations={[citation(12)]} onCite={vi.fn()} />);
    expect(screen.queryByRole("button")).toBeNull();
    expect(screen.getByText("Something [E99].")).toBeInTheDocument();
  });
});
