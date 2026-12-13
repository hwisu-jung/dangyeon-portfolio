import { afterEach, describe, expect, it, vi } from "vitest";
import { AiRequestGuard } from "../src/worker/request-guard.js";

function fixture() {
  const rows = new Map<string, unknown>();
  let alarmAt: number | null = null;
  const storage = {
    get: async (key: string) => rows.get(key),
    put: async (key: string, value: unknown) => { rows.set(key, value); },
    delete: async (key: string) => rows.delete(key),
    list: async ({ prefix }: { prefix: string }) => new Map([...rows].filter(([key]) => key.startsWith(prefix))),
    transaction: async (run: (value: unknown) => unknown) => run(storage),
    getAlarm: async () => alarmAt,
    setAlarm: async (at: number) => { alarmAt = at; },
  };
  const guard = new AiRequestGuard({ storage } as unknown as DurableObjectState);
  async function call(path: string, body: object) {
    return (await guard.fetch(new Request(`https://guard/${path}`, {
      method: "POST", body: JSON.stringify(body),
    }))).json() as Promise<{ state: string }>;
  }
  return { rows, guard, call, alarmAt: () => alarmAt };
}

describe("Durable AI result cleanup", () => {
  afterEach(() => vi.useRealTimers());
  it("deletes health-bearing results after TTL without another request for that key", async () => {
    vi.useFakeTimers(); vi.setSystemTime(new Date("2026-10-12T01:00:00Z"));
    const f = fixture();
    const input = { route: "report", requestId: "request-123", dailyLimit: 1 };
    expect(await f.call("begin", input)).toMatchObject({ state: "started" });
    expect(await f.call("begin", input)).toMatchObject({ state: "pending" });
    await f.call("complete", { ...input, status: 200, contentType: "application/json", body: "synthetic health report" });
    expect(await f.call("begin", input)).toMatchObject({ state: "replay" });
    vi.advanceTimersByTime(2 * 60_000);
    await f.guard.alarm();
    expect(f.rows.has("response:report:request-123")).toBe(true);
    expect(f.alarmAt()).toBe(Date.now() + 8 * 60_000);
    vi.advanceTimersByTime(8 * 60_000);
    await f.guard.alarm();
    expect(f.rows.has("response:report:request-123")).toBe(false);
    expect(await f.call("begin", { ...input, requestId: "request-456" })).toMatchObject({ state: "limited" });
  });
  it("cleans abandoned requests and previous-day quota rows", async () => {
    vi.useFakeTimers(); vi.setSystemTime(new Date("2026-10-12T23:59:00Z"));
    const f = fixture();
    await f.call("begin", { route: "report", requestId: "request-123", dailyLimit: 1 });
    vi.advanceTimersByTime(2 * 60_000);
    await f.guard.alarm();
    expect(f.rows.size).toBe(0);
    expect(await f.call("begin", { route: "report", requestId: "request-456", dailyLimit: 1 })).toMatchObject({ state: "started" });
  });
});
