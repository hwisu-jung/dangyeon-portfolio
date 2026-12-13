import { afterEach, describe, expect, it, vi } from "vitest";
import { buildApp } from "../src/app.js";
import type { AppConfig } from "../src/config.js";
import type { FirebaseTokenVerifier } from "../src/types/auth.js";

const apps: Awaited<ReturnType<typeof buildApp>>[] = [];

function testConfig(...allowedUids: string[]): AppConfig {
  return {
    port: 8080,
    host: "127.0.0.1",
    firebaseProjectId: "demo-yaksok",
    testAccountUids: new Set(allowedUids),
    geminiApiKey: undefined,
    geminiModel: "test-model",
    geminiTimeoutMs: 1_000,
  };
}

async function createApp(
  config: AppConfig,
  tokenVerifier: FirebaseTokenVerifier,
) {
  const app = await buildApp({ config, tokenVerifier, logger: false });
  apps.push(app);
  return app;
}

afterEach(async () => {
  await Promise.all(apps.splice(0).map((app) => app.close()));
});

describe("GET /health", () => {
  it("returns service health without authentication", async () => {
    const verifyIdToken = vi.fn();
    const app = await createApp(testConfig(), { verifyIdToken });

    const response = await app.inject({ method: "GET", url: "/health" });

    expect(response.statusCode).toBe(200);
    expect(response.json()).toMatchObject({
      status: "ok",
      service: "yaksok-backend",
    });
    expect(verifyIdToken).not.toHaveBeenCalled();
  });
});

describe("Firebase test-account authentication", () => {
  it("rejects requests without a bearer token", async () => {
    const app = await createApp(testConfig("allowed-user"), {
      verifyIdToken: vi.fn(),
    });

    const response = await app.inject({
      method: "GET",
      url: "/v1/auth/check",
    });

    expect(response.statusCode).toBe(401);
    expect(response.json().code).toBe("AUTH_REQUIRED");
  });

  it("rejects invalid Firebase ID tokens", async () => {
    const app = await createApp(testConfig("allowed-user"), {
      verifyIdToken: vi.fn().mockRejectedValue(new Error("invalid token")),
    });

    const response = await app.inject({
      method: "GET",
      url: "/v1/auth/check",
      headers: { authorization: "Bearer invalid" },
    });

    expect(response.statusCode).toBe(401);
    expect(response.json().code).toBe("INVALID_TOKEN");
  });

  it("rejects valid users outside the test allowlist", async () => {
    const app = await createApp(testConfig("allowed-user"), {
      verifyIdToken: vi.fn().mockResolvedValue({ uid: "other-user" }),
    });

    const response = await app.inject({
      method: "GET",
      url: "/v1/auth/check",
      headers: { authorization: "Bearer valid" },
    });

    expect(response.statusCode).toBe(403);
    expect(response.json().code).toBe("TEST_ACCOUNT_ONLY");
  });

  it("allows Firebase users in the test allowlist", async () => {
    const app = await createApp(testConfig("allowed-user"), {
      verifyIdToken: vi.fn().mockResolvedValue({
        uid: "allowed-user",
        email: "tester@example.com",
      }),
    });

    const response = await app.inject({
      method: "GET",
      url: "/v1/auth/check",
      headers: { authorization: "Bearer valid" },
    });

    expect(response.statusCode).toBe(200);
    expect(response.json()).toEqual({
      authenticated: true,
      uid: "allowed-user",
    });
  });
});
