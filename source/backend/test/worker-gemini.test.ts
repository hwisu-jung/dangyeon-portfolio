import { afterEach, describe, expect, it, vi } from "vitest";
import { GeminiServiceError } from "../src/services/gemini.js";
import { classifyGeminiError, WorkerGeminiService } from "../src/worker/gemini.js";

describe("WorkerGeminiService", () => {
  afterEach(() => vi.unstubAllGlobals());

  it("keeps upstream credentials and arbitrary error details out of diagnostics", () => {
    expect(classifyGeminiError(400, JSON.stringify({ error: {
      status: "INVALID_ARGUMENT", message: "secret-key and private-health-content",
      details: [{ reason: "API_KEY_INVALID", metadata: { key: "secret-key" } }],
    } }))).toEqual({ httpStatus: 400, status: "INVALID_ARGUMENT", reason: "API_KEY_INVALID" });
    expect(classifyGeminiError(400, '{"error":{"status":"private-health","details":[{"reason":"secret-key"}]}}')).toEqual({ httpStatus: 400 });
    expect(classifyGeminiError(502, 'private-non-json')).toEqual({ httpStatus: 502 });
  });

  it("treats a structured location policy rejection as non-retryable configuration failure", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    try {
      vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ error: {
        status: "FAILED_PRECONDITION", message: "private-upstream-detail",
        details: [{ reason: "LOCATION_POLICY_VIOLATED" }],
      } }, { status: 400 })));
      const service = new WorkerGeminiService({ apiKey: "test-key", model: "test-model", timeoutMs: 1_000 });
      await expect(service.generateStructured({ prompt: "test", responseJsonSchema: {} }))
        .rejects.toMatchObject({ kind: "NOT_CONFIGURED" });
      expect(JSON.stringify(warn.mock.calls)).not.toContain("private-upstream-detail");
    } finally { warn.mockRestore(); }
  });

  it("parses a structured Gemini response", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({
      candidates: [{ content: { parts: [{ text: '{"result":"ok"}' }] } }],
    })));
    const service = new WorkerGeminiService({
      apiKey: "test-key",
      model: "test-model",
      timeoutMs: 1_000,
    });

    await expect(service.generateStructured({
      prompt: "test",
      responseJsonSchema: { type: "object" },
      maxOutputTokens: 32,
    })).resolves.toEqual({ result: "ok" });
  });

  it("encodes only the selected image view, excluding adjacent backing-buffer bytes", async () => {
    const upstream = vi.fn().mockResolvedValue(Response.json({ candidates: [{ content: { parts: [{ text: '{"ok":true}' }] } }] }));
    vi.stubGlobal("fetch", upstream);
    const service = new WorkerGeminiService({ apiKey: "test-key", model: "test-model", timeoutMs: 1_000 });
    const image = new Uint8Array([99, 1, 2, 3, 88]).subarray(1, 4);
    await service.generateStructured({ prompt: "test", responseJsonSchema: {}, images: [{ data: image, mimeType: "image/png" }] });
    const sent = JSON.parse(upstream.mock.calls[0]![1].body as string);
    expect(sent.contents[0].parts[1].inlineData).toEqual({ mimeType: "image/png", data: "AQID" });
  });

  it.each(["API_KEY_INVALID", "API_KEY_EXPIRED"])("classifies Google's HTTP 400 %s as a permanent credential failure", async (reason) => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    try {
      vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ error: {
        status: "INVALID_ARGUMENT", message: "private-key-detail", details: [{ reason }],
      } }, { status: 400 })));
      const service = new WorkerGeminiService({ apiKey: "test-key", model: "test-model", timeoutMs: 1_000 });
      const error = await service.generateStructured({ prompt: "test", responseJsonSchema: { type: "object" } }).catch((error: unknown) => error);
      expect(error).toMatchObject({ kind: "AUTHORIZATION", cause: { message: "Gemini HTTP 400" } });
      expect(JSON.stringify(warn.mock.calls)).not.toContain("private-key-detail");
    } finally { warn.mockRestore(); }
  });

  it("classifies prepaid credit exhaustion as a permanent budget error", async () => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response(
      "prepaid credit exhausted",
      { status: 402 },
    )));
    const service = new WorkerGeminiService({
      apiKey: "test-key",
      model: "test-model",
      timeoutMs: 1_000,
    });

    await expect(service.generateStructured({
      prompt: "test",
      responseJsonSchema: { type: "object" },
    })).rejects.toMatchObject<Partial<GeminiServiceError>>({
      kind: "BUDGET_EXHAUSTED",
    });
  });

  it("recognizes Google's exact unsupported-location condition without exposing its raw message", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    try {
      const detail = { error: { status: "FAILED_PRECONDITION", message: "User location is not supported for the API use." } };
      expect(classifyGeminiError(400, JSON.stringify(detail))).toEqual({ httpStatus: 400, status: "FAILED_PRECONDITION", reason: "LOCATION_UNSUPPORTED" });
      const upstream = vi.fn().mockResolvedValue(Response.json(detail, { status: 400 }));
      vi.stubGlobal("fetch", upstream);
      const service = new WorkerGeminiService({ apiKey: "test-key", model: "test-model", timeoutMs: 1_000 });
      await expect(service.generateStructured({ prompt: "test", responseJsonSchema: {} })).rejects.toMatchObject({ kind: "NOT_CONFIGURED" });
      expect(upstream).toHaveBeenCalledTimes(1);
      expect(JSON.stringify(warn.mock.calls)).not.toContain(detail.error.message);
      expect(classifyGeminiError(400, JSON.stringify({ error: { status: "FAILED_PRECONDITION", message: "private-health-content" } }))).toEqual({ httpStatus: 400, status: "FAILED_PRECONDITION" });
    } finally { warn.mockRestore(); }
  });
});
