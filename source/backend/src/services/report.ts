import { Value } from "@sinclair/typebox/value";
import {
  GeneratedReportSchema,
  type GeneratedReport,
  type HealthReportResult,
  type ReportRequest,
} from "../schemas/report.js";
import {
  GeminiServiceError,
  type StructuredGenerator,
} from "./gemini-contract.js";

export const REPORT_DISCLAIMER =
  "이 리포트는 입력한 건강 기록을 바탕으로 제공되는 자가관리 참고 정보이며, 의료진의 진단이나 처방을 대신하지 않습니다.";

const REPORT_SYSTEM_INSTRUCTION = `
당신은 제2형 당뇨병 초기 성인의 자가관리 기록을 짧고 이해하기 쉽게 정리하는 도우미입니다.
의료진처럼 진단하거나 치료·처방을 지시하지 마세요.
약의 중단, 용량 변경 또는 복용 시간 변경을 권하지 마세요.
입력에 없는 수치, 질환, 증상, 원인 또는 효과를 만들지 마세요.
응급 상황을 판단하거나 안전을 보장한다고 표현하지 마세요.
반드시 제공된 JSON 스키마에 맞는 한국어 결과만 반환하세요.
`.trim();

export interface ReportGenerationService {
  generate(input: ReportRequest): Promise<HealthReportResult>;
}

export class GeminiReportGenerationService implements ReportGenerationService {
  constructor(private readonly generator: StructuredGenerator) {}

  async generate(input: ReportRequest): Promise<HealthReportResult> {
    requireGlucoseMetric(input);

    const generated = await this.generator.generateStructured<unknown>({
      prompt: buildPrompt(input),
      responseJsonSchema: GeneratedReportSchema,
      systemInstruction: REPORT_SYSTEM_INSTRUCTION,
      maxOutputTokens: 1_024,
    });

    if (!Value.Check(GeneratedReportSchema, generated)) {
      throw new GeminiServiceError(
        "INVALID_RESPONSE",
        "Gemini report response did not match the schema.",
      );
    }

    const normalized = normalizeGeneratedReport(generated);
    validateGeneratedNumbers(normalized, input);

    return {
      ...normalized,
      healthScore: input.healthScore,
      disclaimer: REPORT_DISCLAIMER,
    };
  }
}

export class ReportInputError extends Error {
  constructor(
    readonly code: string,
    message: string,
  ) {
    super(message);
    this.name = "ReportInputError";
  }
}

function requireGlucoseMetric(input: ReportRequest): void {
  const hasGlucose =
    input.metrics.averageFastingGlucose != null ||
    input.metrics.averagePostMealGlucose != null;
  if (!hasGlucose) {
    throw new ReportInputError(
      "GLUCOSE_METRIC_REQUIRED",
      "리포트를 만들려면 공복 또는 식후 혈당 기록이 필요합니다.",
    );
  }
}

function buildPrompt(input: ReportRequest): string {
  const metrics = Object.fromEntries(
    Object.entries(input.metrics).filter(([, value]) => value != null),
  );

  return `
다음은 사용자가 앱에 직접 입력한 최근 ${input.periodDays}일의 요약 기록입니다.

${JSON.stringify({
  periodDays: input.periodDays,
  healthScore: input.healthScore,
  metrics,
})}

작성 규칙:
- tone은 건강 점수와 기록을 종합해 PRAISE, ENCOURAGE, WARN 중 하나로 정하세요.
- title은 한 문장, summary는 최대 두 문장으로 작성하세요.
- advice는 사용자가 바로 실천할 수 있는 안전한 자가관리 조언 1~3개로 작성하세요.
- 입력값에 없는 숫자를 새로 만들지 마세요.
- 건강 점수는 수정하거나 다시 계산하지 마세요.
- 진단, 처방, 투약 변경 또는 확정적 인과관계를 표현하지 마세요.
`.trim();
}

function normalizeGeneratedReport(report: GeneratedReport): GeneratedReport {
  return {
    tone: report.tone,
    title: cleanText(report.title, 60),
    summary: cleanText(report.summary, 240),
    advice: report.advice
      .map((item) => cleanText(item, 120))
      .filter(Boolean)
      .slice(0, 3),
  };
}

function cleanText(value: string, maxLength: number): string {
  return value.replace(/\s+/g, " ").trim().slice(0, maxLength);
}

function validateGeneratedNumbers(
  report: GeneratedReport,
  input: ReportRequest,
): void {
  const allowedNumbers = new Set(
    [input.periodDays, input.healthScore, ...Object.values(input.metrics)]
      .filter((value): value is number => typeof value === "number")
      .map(normalizeNumber),
  );
  const text = [report.title, report.summary, ...report.advice].join(" ");
  const generatedNumbers = text.match(/\d+(?:\.\d+)?/g) ?? [];
  const unsupported = generatedNumbers.filter(
    (value) => !allowedNumbers.has(normalizeNumber(Number(value))),
  );

  if (unsupported.length > 0) {
    throw new GeminiServiceError(
      "INVALID_RESPONSE",
      `Gemini report contained unsupported numbers: ${unsupported.join(", ")}`,
    );
  }
}

function normalizeNumber(value: number): string {
  return Number.isInteger(value) ? String(value) : String(Number(value.toFixed(2)));
}
