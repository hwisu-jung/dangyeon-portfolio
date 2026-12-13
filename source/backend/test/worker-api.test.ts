import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AiRequestGuard } from "../src/worker/request-guard.js";
import type { WorkerEnv } from "../src/worker/env.js";
import { loadValidationImages } from "../scripts/validation-fixtures.mjs";

const authentication = vi.hoisted(() => ({ reject: false }));
vi.mock("../src/worker/auth.js", async (original) => {
  const actual = await original<typeof import("../src/worker/auth.js")>();
  return {
    ...actual,
    authenticateRequest: async () => {
      if (authentication.reject) throw new actual.WorkerAuthError(403, "TEST_ACCOUNT_REQUIRED", "허용되지 않은 계정");
      return { uid: "synthetic-user" };
    },
  };
});
import worker from "../src/worker/index.js";

function fixture(overrides: Partial<WorkerEnv> = {}) {
  const rows = new Map<string, unknown>();
  let alarm: number | null = null;
  const storage = {
    get: async (key: string) => rows.get(key),
    put: async (key: string, value: unknown) => { rows.set(key, value); },
    delete: async (key: string) => rows.delete(key),
    getAlarm: async () => alarm,
    setAlarm: async (at: number) => { alarm = at; },
    transaction: async (run: (value: unknown) => unknown) => run(storage),
  };
  const guard = new AiRequestGuard({ storage } as unknown as DurableObjectState);
  const limiter = vi.fn().mockResolvedValue({ success: true });
  const env = {
    FIREBASE_PROJECT_ID: "test-project", TEST_ACCOUNT_UIDS: "synthetic-user",
    GEMINI_API_KEY: "synthetic-key", GEMINI_MODEL: "test-model",
    GEMINI_TIMEOUT_MS: "1000", AI_DAILY_LIMIT: "6", AI_ENABLED: "true",
    AI_RATE_LIMITER: { limit: limiter },
    AI_REQUEST_GUARD: {
      idFromName: (name: string) => name,
      get: () => ({ fetch: (url: string, init: RequestInit) => guard.fetch(new Request(url, init)) }),
    },
    ...overrides,
  } as unknown as WorkerEnv;
  const report = (key = crypto.randomUUID()) => worker.fetch(new Request("https://worker.test/v1/reports/generate", {
    method: "POST", headers: { "content-type": "application/json", "x-idempotency-key": key },
    body: JSON.stringify({ periodDays: 7, healthScore: 88, metrics: { averageFastingGlucose: 104 } }),
  }), env);
  return { env, limiter, report };
}

const generated = { tone: "ENCOURAGE", title: "기록 요약", summary: "기록을 꾸준히 확인해 주세요.", advice: ["기록을 이어가세요."] };
const upstreamResponse = (value: unknown) => Response.json({ candidates: [{ content: { parts: [{ text: JSON.stringify(value) }] } }] });

describe("Worker AI API and failure contract", () => {
  beforeEach(() => { authentication.reject = false; });
  afterEach(() => { vi.unstubAllGlobals(); vi.useRealTimers(); });

  it("returns a validated report, replays the result, then enforces daily quota without another Gemini call", async () => {
    const upstream = vi.fn().mockImplementation(async () => upstreamResponse(generated));
    vi.stubGlobal("fetch", upstream);
    const f = fixture({ AI_DAILY_LIMIT: "1" });
    const first = await f.report("same-request-key");
    expect(first.status).toBe(200);
    expect(await first.json()).toMatchObject({ report: { healthScore: 88, title: generated.title } });
    const replay = await f.report("same-request-key");
    expect(replay.headers.get("x-idempotent-replay")).toBe("true");
    const limited = await f.report();
    expect(limited.status).toBe(429);
    expect(await limited.json()).toMatchObject({ code: "AI_DAILY_LIMIT_REACHED", retryable: false });
    expect(upstream).toHaveBeenCalledTimes(1);
  });

  it("counts local glucose-validation failures toward quota without a Gemini call", async () => {
    const upstream = vi.fn();
    vi.stubGlobal("fetch", upstream);
    const f = fixture({ AI_DAILY_LIMIT: "1" });
    const invalid = await worker.fetch(new Request("https://worker.test/v1/reports/generate", {
      method: "POST", headers: { "content-type": "application/json", "x-idempotency-key": crypto.randomUUID() },
      body: JSON.stringify({ periodDays: 7, healthScore: 88, metrics: {} }),
    }), f.env);
    expect(invalid.status).toBe(400);
    expect(await invalid.json()).toMatchObject({ code: "GLUCOSE_METRIC_REQUIRED" });
    const limited = await f.report();
    expect(limited.status).toBe(429);
    expect(await limited.json()).toMatchObject({ code: "AI_DAILY_LIMIT_REACHED" });
    expect(upstream).not.toHaveBeenCalled();
  });

  it("recognizes a multipart image through the Worker and does not return the uploaded image", async () => {
    const candidates = [{ name: "테스트약", dosageAmount: "1", dosageUnit: "정", timing: "아침 식후" }];
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(upstreamResponse(candidates)));
    const f = fixture();
    const form = new FormData();
    form.append("images", new Blob([new Uint8Array([0xff, 0xd8, 0xff, 0xd9])], { type: "image/jpeg" }), "synthetic.jpg");
    const result = await worker.fetch(new Request("https://worker.test/v1/prescriptions/recognize", {
      method: "POST", headers: { "x-idempotency-key": "image-request-key" }, body: form,
    }), f.env);
    expect(result.status).toBe(200);
    expect(await result.json()).toEqual({ requestId: expect.any(String), medications: candidates });
  });

  it("rejects a disallowed account before quota or Gemini is accessed", async () => {
    authentication.reject = true;
    const upstream = vi.fn(); vi.stubGlobal("fetch", upstream);
    const f = fixture();
    expect((await f.report()).status).toBe(403);
    expect(f.limiter).not.toHaveBeenCalled();
    expect(upstream).not.toHaveBeenCalled();
  });

  it("rejects burst-limited requests without sending health data upstream", async () => {
    const upstream = vi.fn(); vi.stubGlobal("fetch", upstream);
    const f = fixture(); f.limiter.mockResolvedValue({ success: false });
    const result = await f.report();
    expect(result.status).toBe(429);
    expect(await result.json()).toMatchObject({ code: "AI_RATE_LIMITED", retryable: true });
    expect(upstream).not.toHaveBeenCalled();
  });

  it("stops AI upstream calls while health and authentication remain available", async () => {
    const upstream = vi.fn(); vi.stubGlobal("fetch", upstream);
    const f = fixture({ AI_ENABLED: "false" });
    const stopped = await f.report();
    expect(stopped.status).toBe(503);
    expect(await stopped.json()).toMatchObject({ code: "AI_SERVICE_UNAVAILABLE", retryable: false, aiAvailable: false });
    for (const path of ["/health", "/v1/auth/check"]) {
      expect((await worker.fetch(new Request(`https://worker.test${path}`), f.env)).status).toBe(200);
    }
    expect(f.limiter).not.toHaveBeenCalled();
    expect(upstream).not.toHaveBeenCalled();
  });

  it.each([
    [402, 402, "AI_BUDGET_EXHAUSTED", false, false],
    [403, 503, "AI_SERVICE_UNAVAILABLE", false, false],
    [429, 429, "AI_RATE_LIMITED", true, true],
    [500, 502, "AI_UPSTREAM_ERROR", true, true],
  ])("maps Gemini HTTP %i to the public contract without leaking upstream detail", async (upstreamStatus, status, code, retryable, aiAvailable) => {
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(new Response("private upstream error detail", { status: upstreamStatus as number })));
    const result = await fixture().report();
    expect(result.status).toBe(status);
    const body = await result.json();
    expect(body).toMatchObject({ code, retryable, aiAvailable });
    expect(JSON.stringify(body)).not.toContain("private upstream");
  });

  it("aborts a hanging Gemini request and returns a retryable timeout without auto-retry", async () => {
    vi.useFakeTimers();
    const upstream = vi.fn((_url: string, init: RequestInit) => new Promise((_resolve, reject) => {
      init.signal!.addEventListener("abort", () => reject(new DOMException("aborted", "AbortError")));
    }));
    vi.stubGlobal("fetch", upstream);
    const resultPromise = fixture().report();
    await vi.advanceTimersByTimeAsync(1_001);
    const result = await resultPromise;
    expect(result.status).toBe(504);
    expect(await result.json()).toMatchObject({ code: "AI_TIMEOUT", retryable: true, aiAvailable: true });
    expect(upstream).toHaveBeenCalledTimes(1);
  });

  it.each([
    ["one exact maximum", ["max"], 200, undefined],
    ["one byte above the image limit", ["over"], 413, "IMAGE_TOO_LARGE"],
    ["four images", ["small", "small", "small", "small"], 413, "IMAGE_LIMIT_EXCEEDED"],
    ["exact total maximum", ["max", "max", "totalRemainder"], 200, undefined],
    ["one byte above the total limit", ["max", "max", "totalRemainderOver"], 413, "TOTAL_IMAGE_SIZE_EXCEEDED"],
  ])("checks image byte boundaries: %s", async (_name, names, status, code) => {
    const images = await loadValidationImages();
    const upstream = vi.fn().mockImplementation(async () => upstreamResponse([{ name: "테스트약", dosageAmount: "1", dosageUnit: "정", timing: "아침 식후" }]));
    vi.stubGlobal("fetch", upstream);
    const f = fixture();
    const form = new FormData();
    (names as string[]).forEach((name, index) => form.append("images", new Blob([images[name]], { type: "image/png" }), `synthetic-${index}.png`));
    const result = await worker.fetch(new Request("https://worker.test/v1/prescriptions/recognize", {
      method: "POST", headers: { "x-idempotency-key": crypto.randomUUID() }, body: form,
    }), f.env);
    expect(result.status).toBe(status);
    if (code) expect(await result.json()).toMatchObject({ code });
    else expect(await result.json()).toMatchObject({ medications: [{ name: "테스트약" }] });
    expect(upstream).toHaveBeenCalledTimes(status === 200 ? 1 : 0);
  });

  it("replays a permanent budget error without another upstream call", async () => {
    const upstream = vi.fn().mockResolvedValue(new Response("synthetic prepaid exhaustion", { status: 402 }));
    vi.stubGlobal("fetch", upstream);
    const f = fixture();
    const first = await f.report("budget-result-key");
    const firstBody = await first.json();
    expect(first.status).toBe(402);
    expect(firstBody).toMatchObject({ code: "AI_BUDGET_EXHAUSTED", retryable: false, aiAvailable: false });
    const replay = await f.report("budget-result-key");
    expect(replay.status).toBe(402);
    expect(replay.headers.get("x-idempotent-replay")).toBe("true");
    expect(await replay.json()).toEqual(firstBody);
    expect(upstream).toHaveBeenCalledTimes(1);
  });
});
