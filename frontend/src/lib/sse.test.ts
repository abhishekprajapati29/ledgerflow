import { SseParser } from "./sse";

describe("SseParser", () => {
  it("parses events split across chunks", () => {
    const parser = new SseParser();
    expect(parser.push("id: 1\nevent: transfer\ndata: {\"a\"")).toEqual([]);
    expect(parser.push(":1}\n\n")).toEqual([{ id: "1", event: "transfer", data: "{\"a\":1}" }]);
  });

  it("ignores heartbeat comments and handles CRLF and multi-line data", () => {
    const parser = new SseParser();
    const events = parser.push(":ping\r\n\r\nevent:ready\r\ndata:{}\r\n\r\ndata: line1\ndata: line2\n\n");
    expect(events).toEqual([
      { event: "ready", data: "{}", id: undefined },
      { event: "message", data: "line1\nline2", id: undefined },
    ]);
  });
});
