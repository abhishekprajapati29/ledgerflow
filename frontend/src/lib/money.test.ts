import { formatMoney, normaliseAmount, validateAmount } from "./money";

describe("money", () => {
  it("formats decimal strings exactly, without floating point", () => {
    expect(formatMoney("0.30", "USD")).toBe("$0.30");
    expect(formatMoney("123456789012.34", "USD")).toBe("$123,456,789,012.34");
    expect(formatMoney("100000.50", "INR")).toBe("₹1,00,000.50");
  });

  it.each([
    ["", "Enter an amount"],
    ["abc", "Use a number with at most two decimals, like 12.50"],
    ["1.001", "Use a number with at most two decimals, like 12.50"],
    ["-5", "Use a number with at most two decimals, like 12.50"],
    ["01", "Use a number with at most two decimals, like 12.50"],
    ["0", "Amount must be greater than zero"],
    ["0.00", "Amount must be greater than zero"],
  ])("rejects %j", (input, message) => {
    expect(validateAmount(input)).toBe(message);
  });

  it.each(["1", "12.5", "0.01", "999999.99"])("accepts %j", (input) => {
    expect(validateAmount(input)).toBeNull();
  });

  it("normalises to two decimals", () => {
    expect(normaliseAmount("12.5")).toBe("12.50");
    expect(normaliseAmount("7")).toBe("7.00");
    expect(normaliseAmount("0.05")).toBe("0.05");
  });
});
