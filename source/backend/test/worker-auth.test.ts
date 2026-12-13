import { beforeEach, afterEach, describe, expect, it, vi } from "vitest";
import { generateKeyPair, SignJWT } from "jose";
import type { WorkerEnv } from "../src/worker/env.js";

const certificate = vi.hoisted(() => ({ key: null as unknown }));
vi.mock("jose", async (original) => ({
  ...await original<typeof import("jose")>(),
  // Certificate parsing is stubbed; JWT signatures and claims use real jose verification.
  importX509: async () => certificate.key,
}));

describe("Worker Firebase authentication boundary", () => {
  beforeEach(() => vi.resetModules());
  afterEach(() => vi.unstubAllGlobals());
  it("rejects a request without a Firebase bearer token", async () => {
    const { authenticateRequest } = await import("../src/worker/auth.js");
    await expect(authenticateRequest(
      new Request("https://example.test/v1/auth/check"),
      { FIREBASE_PROJECT_ID: "test-project" } as WorkerEnv,
    )).rejects.toMatchObject({
      status: 401,
      code: "AUTH_REQUIRED",
    });
  });

  it.each(["valid", "expired", "missing-exp", "wrong-project", "wrong-signature", "denied-uid"])("checks signed token case %s", async (scenario) => {
    const pair = await generateKeyPair("RS256");
    certificate.key = pair.publicKey;
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ "review-key": "fixture" })));
    const now = Math.floor(Date.now() / 1000);
    const project = scenario === "wrong-project" ? "other-project" : "test-project";
    const claims: Record<string, unknown> = {
      sub: "synthetic-user", iat: now - 10, auth_time: now - 20,
      aud: project, iss: `https://securetoken.google.com/${project}`,
    };
    if (scenario !== "missing-exp") claims.exp = scenario === "expired" ? now - 1 : now + 600;
    const signingKey = scenario === "wrong-signature" ? (await generateKeyPair("RS256")).privateKey : pair.privateKey;
    const token = await new SignJWT(claims).setProtectedHeader({ alg: "RS256", kid: "review-key" }).sign(signingKey);
    const { authenticateRequest } = await import("../src/worker/auth.js");
    const result = authenticateRequest(new Request("https://example.test", { headers: { authorization: `Bearer ${token}` } }), {
      FIREBASE_PROJECT_ID: "test-project", TEST_ACCOUNT_UIDS: scenario === "denied-uid" ? "someone-else" : "synthetic-user",
    } as WorkerEnv);
    if (scenario === "valid") await expect(result).resolves.toEqual({ uid: "synthetic-user" });
    else await expect(result).rejects.toMatchObject({ status: scenario === "denied-uid" ? 403 : 401 });
  });

  it.each([
    ["new-google-user", "google.com", "authenticated", 200],
    ["new-password-user", "password", "authenticated", 200],
    ["anonymous-user", "anonymous", "authenticated", 403],
    ["missing-provider", undefined, "authenticated", 403],
    ["unknown-mode", "google.com", "typo", 503],
    ["default-remains-restricted", "google.com", undefined, 403],
  ])("enforces public access boundary: %s", async (_name, provider, mode, status) => {
    const pair = await generateKeyPair("RS256");
    certificate.key = pair.publicKey;
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ "review-key": "fixture" })));
    const now = Math.floor(Date.now() / 1000);
    const token = await new SignJWT({
      sub: "not-in-any-allowlist", iat: now - 10, auth_time: now - 20, exp: now + 600,
      aud: "test-project", iss: "https://securetoken.google.com/test-project",
      ...(provider ? { firebase: { sign_in_provider: provider } } : {}),
    }).setProtectedHeader({ alg: "RS256", kid: "review-key" }).sign(pair.privateKey);
    const { authenticateRequest } = await import("../src/worker/auth.js");
    const result = authenticateRequest(new Request("https://example.test", {
      headers: { authorization: `Bearer ${token}` },
    }), { FIREBASE_PROJECT_ID: "test-project", AI_ACCESS_MODE: mode } as WorkerEnv);
    if (status === 200) await expect(result).resolves.toEqual({ uid: "not-in-any-allowlist" });
    else await expect(result).rejects.toMatchObject({ status });
  });

  it.each(["expired", "wrong-project", "wrong-signature"])("public mode still verifies %s", async (scenario) => {
    const pair = await generateKeyPair("RS256");
    certificate.key = pair.publicKey;
    vi.stubGlobal("fetch", vi.fn().mockResolvedValue(Response.json({ "review-key": "fixture" })));
    const now = Math.floor(Date.now() / 1000);
    const project = scenario === "wrong-project" ? "other-project" : "test-project";
    const token = await new SignJWT({
      sub: "new-user", iat: now - 10, auth_time: now - 20,
      exp: scenario === "expired" ? now - 1 : now + 600,
      aud: project, iss: `https://securetoken.google.com/${project}`,
      firebase: { sign_in_provider: "google.com" },
    }).setProtectedHeader({ alg: "RS256", kid: "review-key" }).sign(
      scenario === "wrong-signature" ? (await generateKeyPair("RS256")).privateKey : pair.privateKey,
    );
    const { authenticateRequest } = await import("../src/worker/auth.js");
    await expect(authenticateRequest(new Request("https://example.test", {
      headers: { authorization: `Bearer ${token}` },
    }), { FIREBASE_PROJECT_ID: "test-project", AI_ACCESS_MODE: "authenticated" } as WorkerEnv))
      .rejects.toMatchObject({ status: 401, code: "INVALID_TOKEN" });
  });
});
