import { describe, expect, it, vi } from "vitest";
import type { ReportRequest } from "../src/schemas/report.js";
import {
  GeminiReportGenerationService,
  REPORT_DISCLAIMER,
} from "../src/services/report.js";
import type { StructuredGenerator } from "../src/services/gemini.js";

const input: ReportRequest = {
  periodDays: 7,
  healthScore: 90,
  metrics: {
    averageFastingGlucose: 96,
    averagePostMealGlucose: 132,
    medicationAdherence: 88,
    averageSleepHours: 7.5,
  },
};

describe("GeminiReportGenerationService", () => {
  it("returns structured advice while preserving the verified health score", async () => {
    const generator: StructuredGenerator = {
      generateStructured: vi.fn().mockResolvedValue({
        tone: "PRAISE",
        title: "건강 기록을 꾸준히 관리하고 있어요",
        summary: "입력한 기록이 전반적으로 안정적인 흐름을 보입니다.",
        advice: ["현재의 기록 습관을 이어가세요."],
      }),
    };
    const service = new GeminiReportGenerationService(generator);

    const result = await service.generate(input);

    expect(result).toEqual({
      tone: "PRAISE",
      title: "건강 기록을 꾸준히 관리하고 있어요",
      summary: "입력한 기록이 전반적으로 안정적인 흐름을 보입니다.",
      advice: ["현재의 기록 습관을 이어가세요."],
      healthScore: 90,
      disclaimer: REPORT_DISCLAIMER,
    });
    expect(generator.generateStructured).toHaveBeenCalledOnce();
  });

  it("requires at least one glucose metric", async () => {
    const generator: StructuredGenerator = {
      generateStructured: vi.fn(),
    };
    const service = new GeminiReportGenerationService(generator);

    await expect(
      service.generate({
        periodDays: 7,
        healthScore: 80,
        metrics: { medicationAdherence: 100 },
      }),
    ).rejects.toMatchObject({ code: "GLUCOSE_METRIC_REQUIRED" });
    expect(generator.generateStructured).not.toHaveBeenCalled();
  });

  it("rejects numbers that were not present in the verified input", async () => {
    const generator: StructuredGenerator = {
      generateStructured: vi.fn().mockResolvedValue({
        tone: "ENCOURAGE",
        title: "기록을 이어가 보세요",
        summary: "매일 30분 운동하면 반드시 좋아집니다.",
        advice: ["꾸준히 기록하세요."],
      }),
    };
    const service = new GeminiReportGenerationService(generator);

    await expect(service.generate(input)).rejects.toMatchObject({
      kind: "INVALID_RESPONSE",
    });
  });

  it("rejects responses outside the report schema", async () => {
    const generator: StructuredGenerator = {
      generateStructured: vi.fn().mockResolvedValue({
        tone: "UNKNOWN",
        title: "잘못된 결과",
        summary: "형식이 맞지 않습니다.",
        advice: [],
      }),
    };
    const service = new GeminiReportGenerationService(generator);

    await expect(service.generate(input)).rejects.toMatchObject({
      kind: "INVALID_RESPONSE",
    });
  });
});
