import { afterEach, describe, expect, it, vi } from "vitest";
import { buildApp } from "../src/app.js";
import type { AppConfig } from "../src/config.js";
import { GeminiServiceError } from "../src/services/gemini.js";
import type { ReportGenerationService } from "../src/services/report.js";

const apps: Awaited<ReturnType<typeof buildApp>>[] = [];

const config: AppConfig = {
  port: 8080,
  host: "127.0.0.1",
  firebaseProjectId: "demo-yaksok",
  testAccountUids: new Set(["allowed-user"]),
  geminiApiKey: undefined,
  geminiModel: "test-model",
  geminiTimeoutMs: 1_000,
};

async function createApp(service: ReportGenerationService) {
  const app = await buildApp({
    config,
    logger: false,
    tokenVerifier: {
      verifyIdToken: vi.fn().mockResolvedValue({ uid: "allowed-user" }),
    },
    reportGenerationService: service,
  });
  apps.push(app);
  return app;
}

afterEach(async () => {
  await Promise.all(apps.splice(0).map((app) => app.close()));
});

describe("POST /v1/reports/generate", () => {
  it("requires Firebase authentication", async () => {
    const service = { generate: vi.fn() };
    const app = await createApp(service);

    const response = await app.inject({
      method: "POST",
      url: "/v1/reports/generate",
      payload: {
        periodDays: 7,
        healthScore: 90,
        metrics: { averageFastingGlucose: 96 },
      },
    });

    expect(response.statusCode).toBe(401);
    expect(service.generate).not.toHaveBeenCalled();
  });

  it("returns a generated report for an allowed test account", async () => {
    const service: ReportGenerationService = {
      generate: vi.fn().mockResolvedValue({
        tone: "PRAISE",
        title: "안정적인 기록이에요",
        summary: "건강 기록을 꾸준히 이어가고 있습니다.",
        advice: ["현재의 기록 습관을 유지하세요."],
        healthScore: 90,
        disclaimer: "참고 정보입니다.",
      }),
    };
    const app = await createApp(service);

    const response = await app.inject({
      method: "POST",
      url: "/v1/reports/generate",
      headers: { authorization: "Bearer valid" },
      payload: {
        periodDays: 7,
        healthScore: 90,
        metrics: {
          averageFastingGlucose: 96,
          averagePostMealGlucose: 132,
        },
      },
    });

    expect(response.statusCode).toBe(200);
    expect(response.json()).toMatchObject({
      requestId: expect.any(String),
      report: {
        healthScore: 90,
        tone: "PRAISE",
      },
    });
    expect(service.generate).toHaveBeenCalledOnce();
  });

  it("rejects invalid request values before invoking the service", async () => {
    const service = { generate: vi.fn() };
    const app = await createApp(service);

    const response = await app.inject({
      method: "POST",
      url: "/v1/reports/generate",
      headers: { authorization: "Bearer valid" },
      payload: {
        periodDays: 14,
        healthScore: 120,
        metrics: { averageFastingGlucose: 96 },
      },
    });

    expect(response.statusCode).toBe(400);
    expect(service.generate).not.toHaveBeenCalled();
  });

  it("maps Gemini timeouts to a safe API error", async () => {
    const service: ReportGenerationService = {
      generate: vi.fn().mockRejectedValue(
        new GeminiServiceError("TIMEOUT", "timeout"),
      ),
    };
    const app = await createApp(service);

    const response = await app.inject({
      method: "POST",
      url: "/v1/reports/generate",
      headers: { authorization: "Bearer valid" },
      payload: {
        periodDays: 30,
        healthScore: 64,
        metrics: { averagePostMealGlucose: 180 },
      },
    });

    expect(response.statusCode).toBe(504);
    expect(response.json().code).toBe("AI_SERVICE_TIMEOUT");
  });
});
