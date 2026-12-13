/// <reference types="@cloudflare/workers-types" />

interface BeginRequest {
  route: string;
  requestId: string;
  dailyLimit: number;
}

interface CompleteRequest {
  route: string;
  requestId: string;
  status: number;
  contentType: string;
  body: string;
}

interface StoredResult {
  status: number;
  contentType: string;
  body: string;
  expiresAt: number;
}

const RESULT_TTL_MS = 10 * 60_000;
const PENDING_TTL_MS = 2 * 60_000;

export class AiRequestGuard {
  constructor(private readonly state: DurableObjectState) {}

  /** Delete health-bearing responses even when their request key is never used again. */
  async alarm(): Promise<void> {
    const now = Date.now();
    let next: number | undefined;
    for (const [key, value] of await this.state.storage.list<StoredResult>({ prefix: "response:" })) {
      if (value.expiresAt <= now) await this.state.storage.delete(key);
      else next = Math.min(next ?? Infinity, value.expiresAt);
    }
    for (const [key, startedAt] of await this.state.storage.list<number>({ prefix: "pending:" })) {
      const expiresAt = startedAt + PENDING_TTL_MS;
      if (expiresAt <= now) await this.state.storage.delete(key);
      else next = Math.min(next ?? Infinity, expiresAt);
    }
    const today = new Date(now).toISOString().slice(0, 10);
    for (const key of (await this.state.storage.list<number>({ prefix: "quota:" })).keys()) {
      if (key !== `quota:${today}`) await this.state.storage.delete(key);
      else next = Math.min(next ?? Infinity, Date.parse(`${today}T00:00:00Z`) + 24 * 60 * 60_000);
    }
    if (next !== undefined) await this.state.storage.setAlarm(next);
  }

  private async scheduleCleanup(at: number): Promise<void> {
    const current = await this.state.storage.getAlarm();
    if (current === null || at < current) await this.state.storage.setAlarm(at);
  }

  async fetch(request: Request): Promise<Response> {
    const path = new URL(request.url).pathname;
    if (request.method !== "POST") return json({ code: "METHOD_NOT_ALLOWED" }, 405);

    if (path === "/begin") return this.begin(await request.json<BeginRequest>());
    if (path === "/complete") return this.complete(await request.json<CompleteRequest>());
    return json({ code: "NOT_FOUND" }, 404);
  }

  private async begin(input: BeginRequest): Promise<Response> {
    if (!isValidInput(input.route, input.requestId) || !Number.isInteger(input.dailyLimit) || input.dailyLimit < 1) {
      return json({ code: "INVALID_GUARD_REQUEST" }, 400);
    }

    const responseKey = `response:${input.route}:${input.requestId}`;
    const pendingKey = `pending:${input.route}:${input.requestId}`;
    const now = Date.now();
    const stored = await this.state.storage.get<StoredResult>(responseKey);
    if (stored && stored.expiresAt > now) return json({ state: "replay", response: stored });
    if (stored) await this.state.storage.delete(responseKey);

    const result = await this.state.storage.transaction(async (storage) => {
      const pending = await storage.get<number>(pendingKey);
      if (pending && now - pending < PENDING_TTL_MS) return { state: "pending" as const };
      if (pending) await storage.delete(pendingKey);

      const day = new Date(now).toISOString().slice(0, 10);
      const quotaKey = `quota:${day}`;
      const used = (await storage.get<number>(quotaKey)) ?? 0;
      if (used >= input.dailyLimit) return { state: "limited" as const };

      await storage.put(quotaKey, used + 1);
      await storage.put(pendingKey, now);
      return { state: "started" as const, remaining: input.dailyLimit - used - 1 };
    });

    await this.scheduleCleanup(now + PENDING_TTL_MS);

    return json(result);
  }

  private async complete(input: CompleteRequest): Promise<Response> {
    if (!isValidInput(input.route, input.requestId) || !Number.isInteger(input.status)) {
      return json({ code: "INVALID_GUARD_REQUEST" }, 400);
    }
    const responseKey = `response:${input.route}:${input.requestId}`;
    const pendingKey = `pending:${input.route}:${input.requestId}`;
    await this.state.storage.put<StoredResult>(responseKey, {
      status: input.status,
      contentType: input.contentType,
      body: input.body,
      expiresAt: Date.now() + RESULT_TTL_MS,
    });
    await this.state.storage.delete(pendingKey);
    await this.scheduleCleanup(Date.now() + RESULT_TTL_MS);
    return json({ state: "completed" });
  }
}

function isValidInput(route: string, requestId: string): boolean {
  return /^[a-z-]{3,40}$/.test(route) && /^[A-Za-z0-9._:-]{8,128}$/.test(requestId);
}

function json(value: unknown, status = 200): Response {
  return Response.json(value, { status });
}
