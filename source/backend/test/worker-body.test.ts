import { describe, expect, it } from "vitest";
import { readBoundedBody } from "../src/worker/body.js";

describe("Streaming Worker body limits", () => {
  it("rejects an oversized declared body before reading it", async () => {
    const request = new Request("https://test", { method: "POST", headers: { "content-length": "100" }, body: "body" });
    await expect(readBoundedBody(request, 8)).rejects.toMatchObject({ status: 413 });
    expect(request.bodyUsed).toBe(false);
  });
  it("bounds a chunked body without trusting Content-Length and cancels it", async () => {
    let cancelled = false;
    const body = new ReadableStream<Uint8Array>({
      start(controller) { controller.enqueue(new Uint8Array(5)); controller.enqueue(new Uint8Array(5)); },
      cancel() { cancelled = true; },
    });
    const request = new Request("https://test", { method: "POST", body, duplex: "half" } as RequestInit);
    await expect(readBoundedBody(request, 8)).rejects.toMatchObject({ status: 413 });
    expect(cancelled).toBe(true);
  });
  it("accepts the exact byte boundary and empty bodies", async () => {
    expect(new TextDecoder().decode(await readBoundedBody(new Request("https://test", { method: "POST", body: "12345678" }), 8))).toBe("12345678");
    expect((await readBoundedBody(new Request("https://test"), 8)).length).toBe(0);
  });
});
