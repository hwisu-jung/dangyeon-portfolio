/// <reference types="@cloudflare/workers-types" />

import { Value } from "@sinclair/typebox/value";
import { ReportRequestSchema, type ReportRequest } from "../schemas/report.js";
import {
  GeminiServiceError,
  type GeminiImage,
  type SupportedImageMimeType,
} from "../services/gemini-contract.js";
import { GeminiPrescriptionRecognitionService } from "../services/prescription.js";
import { GeminiReportGenerationService, ReportInputError } from "../services/report.js";
import { authenticateRequest, WorkerAuthError } from "./auth.js";
import type { AuthenticatedUser, WorkerEnv } from "./env.js";
import { WorkerGeminiService } from "./gemini.js";
import { readBoundedBody, RequestBodyError } from "./body.js";
export { AiRequestGuard } from "./request-guard.js";

const MAX_REPORT_BODY_BYTES = 64 * 1024;
const MAX_IMAGE_COUNT = 3;
const MAX_IMAGE_BYTES = 1_500_000;
const MAX_TOTAL_IMAGE_BYTES = 4_000_000;

interface StoredResponse {
  status: number;
  contentType: string;
  body: string;
}

interface GuardBeginResult {
  state: "started" | "pending" | "limited" | "replay";
  response?: StoredResponse;
}

export default {
  async fetch(request: Request, env: WorkerEnv): Promise<Response> {
    const requestId = request.headers.get("x-request-id")?.trim() || crypto.randomUUID();
    const path = new URL(request.url).pathname;

    if (request.method === "GET" && path === "/health") {
      return withRequestId(json({
        status: "ok",
        service: "yaksok-backend",
        runtime: "cloudflare-workers",
        timestamp: new Date().toISOString(),
      }), requestId);
    }

    let user: AuthenticatedUser;
    try {
      user = await authenticateRequest(request, env);
    } catch (error) {
      return withRequestId(mapThrownError(error), requestId);
    }

    if (request.method === "GET" && path === "/v1/auth/check") {
      return withRequestId(json({ requestId, uid: user.uid, allowed: true }), requestId);
    }

    const route = routeKey(request.method, path);
    if (!route) return withRequestId(errorResponse(404, "NOT_FOUND", "요청한 경로를 찾을 수 없습니다.", false, true), requestId);

    // Operators can stop paid upstream calls without taking down Auth or local app features.
    if (env.AI_ENABLED === "false") {
      return withRequestId(errorResponse(503, "AI_SERVICE_UNAVAILABLE", "AI 기능을 현재 사용할 수 없습니다. 기존 기록 조회와 수기 입력은 계속 사용할 수 있습니다.", false, false), requestId);
    }

    const idempotencyKey = request.headers.get("x-idempotency-key")?.trim();
    if (!idempotencyKey) {
      return withRequestId(errorResponse(400, "IDEMPOTENCY_KEY_REQUIRED", "중복 요청 방지를 위한 요청 식별자가 필요합니다.", false, true), requestId);
    }
    if (!/^[A-Za-z0-9._:-]{8,128}$/.test(idempotencyKey)) {
      return withRequestId(errorResponse(400, "INVALID_IDEMPOTENCY_KEY", "요청 식별자 형식이 올바르지 않습니다.", false, true), requestId);
    }

    let burst: { success: boolean };
    try {
      burst = await env.AI_RATE_LIMITER.limit({ key: `${user.uid}:${route}` });
    } catch {
      return withRequestId(errorResponse(503, "AI_GUARD_UNAVAILABLE", "AI 요청 확인 서비스를 일시적으로 사용할 수 없습니다.", true, true), requestId);
    }
    if (!burst.success) {
      return withRequestId(errorResponse(429, "AI_RATE_LIMITED", "AI 요청이 많습니다. 잠시 후 다시 시도해 주세요.", true, true), requestId);
    }

    const guard = env.AI_REQUEST_GUARD.get(env.AI_REQUEST_GUARD.idFromName(user.uid));
    let begin: GuardBeginResult;
    try {
      const beginResponse = await guard.fetch("https://request-guard/begin", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          route,
          requestId: idempotencyKey,
          dailyLimit: positiveInteger(env.AI_DAILY_LIMIT, 6),
        }),
      });
      begin = await beginResponse.json<GuardBeginResult>();
    } catch {
      return withRequestId(errorResponse(503, "AI_GUARD_UNAVAILABLE", "AI 요청 확인 서비스를 일시적으로 사용할 수 없습니다.", true, true), requestId);
    }
    if (begin.state === "replay" && begin.response) {
      return withRequestId(new Response(begin.response.body, {
        status: begin.response.status,
        headers: { "content-type": begin.response.contentType, "x-idempotent-replay": "true" },
      }), requestId);
    }
    if (begin.state === "pending") {
      return withRequestId(errorResponse(409, "AI_REQUEST_IN_PROGRESS", "같은 AI 요청을 처리하고 있습니다.", true, true), requestId);
    }
    if (begin.state === "limited") {
      return withRequestId(errorResponse(429, "AI_DAILY_LIMIT_REACHED", "오늘 사용할 수 있는 AI 요청 횟수를 모두 사용했습니다. 기본 기록 기능은 계속 사용할 수 있습니다.", false, true), requestId);
    }
    if (begin.state !== "started") {
      return withRequestId(errorResponse(503, "AI_GUARD_UNAVAILABLE", "AI 요청 확인 서비스를 일시적으로 사용할 수 없습니다.", true, true), requestId);
    }

    let response: Response;
    try {
      const generator = new WorkerGeminiService({
        apiKey: env.GEMINI_API_KEY,
        model: env.GEMINI_MODEL || "gemini-flash-latest",
        timeoutMs: positiveInteger(env.GEMINI_TIMEOUT_MS, 45_000),
      });
      response = route === "report"
        ? await handleReport(request, generator, requestId)
        : await handlePrescription(request, generator, requestId);
    } catch (error) {
      response = mapThrownError(error);
    }

    const body = await response.clone().text();
    try {
      await guard.fetch("https://request-guard/complete", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          route,
          requestId: idempotencyKey,
          status: response.status,
          contentType: response.headers.get("content-type") ?? "application/json; charset=utf-8",
          body,
        }),
      });
    } catch {
      console.error("Failed to persist AI idempotency result", { route, requestId });
    }
    return withRequestId(response, requestId);
  },
} satisfies ExportedHandler<WorkerEnv>;

async function handleReport(
  request: Request,
  generator: WorkerGeminiService,
  requestId: string,
): Promise<Response> {
  if (!isJson(request)) return errorResponse(415, "JSON_REQUIRED", "JSON 요청만 사용할 수 있습니다.", false, true);
  const bodyText = new TextDecoder().decode(await readBoundedBody(request, MAX_REPORT_BODY_BYTES));
  let input: unknown;
  try {
    input = JSON.parse(bodyText);
  } catch {
    return errorResponse(400, "INVALID_JSON", "요청 JSON 형식이 올바르지 않습니다.", false, true);
  }
  if (!Value.Check(ReportRequestSchema, input)) {
    return errorResponse(400, "INVALID_REPORT_REQUEST", "리포트 요청 값이 올바르지 않습니다.", false, true);
  }
  const report = await new GeminiReportGenerationService(generator).generate(input as ReportRequest);
  return json({ requestId, report });
}

async function handlePrescription(
  request: Request,
  generator: WorkerGeminiService,
  requestId: string,
): Promise<Response> {
  const contentType = request.headers.get("content-type") ?? "";
  if (!contentType.toLowerCase().startsWith("multipart/form-data")) {
    return errorResponse(400, "MULTIPART_REQUIRED", "처방전 이미지를 multipart/form-data 형식으로 전송해 주세요.", false, true);
  }
  const declaredLength = Number(request.headers.get("content-length") ?? 0);
  if (Number.isFinite(declaredLength) && declaredLength > MAX_TOTAL_IMAGE_BYTES + 100_000) {
    return errorResponse(413, "TOTAL_IMAGE_SIZE_EXCEEDED", "전체 이미지 크기는 4MB 이하여야 합니다.", false, true);
  }

  let form: FormData;
  try {
    const bytes = await readBoundedBody(request, MAX_TOTAL_IMAGE_BYTES + 100_000);
    form = await new Response(bytes, { headers: { "content-type": contentType } }).formData();
  } catch (error) {
    if (error instanceof RequestBodyError) throw error;
    return errorResponse(400, "INVALID_MULTIPART", "이미지 전송 형식이 올바르지 않습니다.", false, true);
  }
  const values = form.getAll("images");
  if (values.length === 0) return errorResponse(400, "IMAGE_REQUIRED", "처방전 이미지를 한 장 이상 첨부해 주세요.", false, true);
  if (values.length > MAX_IMAGE_COUNT) return errorResponse(413, "IMAGE_LIMIT_EXCEEDED", "이미지는 최대 3장까지 업로드할 수 있습니다.", false, true);

  const images: GeminiImage[] = [];
  let totalBytes = 0;
  for (const value of values) {
    if (typeof value === "string") return errorResponse(415, "UNSUPPORTED_IMAGE_TYPE", "JPEG 또는 PNG 이미지만 업로드할 수 있습니다.", false, true);
    if (value.size > MAX_IMAGE_BYTES) return errorResponse(413, "IMAGE_TOO_LARGE", "이미지 한 장의 크기는 1.5MB 이하여야 합니다.", false, true);
    const data = new Uint8Array(await value.arrayBuffer());
    const mimeType = detectImageMimeType(data);
    if (!mimeType) return errorResponse(415, "UNSUPPORTED_IMAGE_TYPE", "JPEG 또는 PNG 이미지만 업로드할 수 있습니다.", false, true);
    totalBytes += data.byteLength;
    if (totalBytes > MAX_TOTAL_IMAGE_BYTES) return errorResponse(413, "TOTAL_IMAGE_SIZE_EXCEEDED", "전체 이미지 크기는 4MB 이하여야 합니다.", false, true);
    images.push({ data, mimeType });
  }

  const medications = await new GeminiPrescriptionRecognitionService(generator).recognize(images);
  return json({ requestId, medications });
}

function mapThrownError(error: unknown): Response {
  if (error instanceof RequestBodyError) {
    return errorResponse(error.status, error.code, error.message, false, true);
  }
  if (error instanceof WorkerAuthError) {
    return errorResponse(error.status, error.code, error.message, error.status === 503, true);
  }
  if (error instanceof ReportInputError) {
    return errorResponse(400, error.code, error.message, false, true);
  }
  if (error instanceof GeminiServiceError) {
    switch (error.kind) {
      case "BUDGET_EXHAUSTED":
        return errorResponse(402, "AI_BUDGET_EXHAUSTED", "준비된 AI 이용 예산이 모두 소진되어 AI 기능이 종료되었습니다. 기존 기록 조회와 수기 입력은 계속 사용할 수 있습니다.", false, false);
      case "NOT_CONFIGURED":
      case "AUTHORIZATION":
        return errorResponse(503, "AI_SERVICE_UNAVAILABLE", "AI 기능을 현재 사용할 수 없습니다. 기존 기록 조회와 수기 입력은 계속 사용할 수 있습니다.", false, false);
      case "TIMEOUT":
        return errorResponse(504, "AI_TIMEOUT", "AI 처리 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요.", true, true);
      case "RATE_LIMITED":
        return errorResponse(429, "AI_RATE_LIMITED", "AI 요청이 많습니다. 잠시 후 다시 시도해 주세요.", true, true);
      case "INVALID_RESPONSE":
        return errorResponse(502, "AI_INVALID_RESPONSE", "AI 결과를 확인할 수 없습니다. 다시 시도할 수 있습니다.", true, true);
      case "UPSTREAM":
        return errorResponse(502, "AI_UPSTREAM_ERROR", "AI 서버에 일시적인 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.", true, true);
    }
  }
  return errorResponse(500, "INTERNAL_ERROR", "AI 요청 처리 중 오류가 발생했습니다.", true, true);
}

function errorResponse(status: number, code: string, message: string, retryable: boolean, aiAvailable: boolean): Response {
  return json({ code, message, retryable, aiAvailable }, status);
}

function json(value: unknown, status = 200): Response {
  return Response.json(value, { status, headers: { "cache-control": "no-store" } });
}

function withRequestId(response: Response, requestId: string): Response {
  const result = new Response(response.body, response);
  result.headers.set("x-request-id", requestId);
  return result;
}

function routeKey(method: string, path: string): "report" | "prescription" | null {
  if (method === "POST" && path === "/v1/reports/generate") return "report";
  if (method === "POST" && path === "/v1/prescriptions/recognize") return "prescription";
  return null;
}

function isJson(request: Request): boolean {
  return (request.headers.get("content-type") ?? "").toLowerCase().startsWith("application/json");
}

function positiveInteger(value: string, fallback: number): number {
  const parsed = Number(value);
  return Number.isInteger(parsed) && parsed > 0 ? parsed : fallback;
}

function detectImageMimeType(data: Uint8Array): SupportedImageMimeType | null {
  if (data.length >= 3 && data[0] === 0xff && data[1] === 0xd8 && data[2] === 0xff) return "image/jpeg";
  const png = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];
  return data.length >= png.length && png.every((value, index) => data[index] === value) ? "image/png" : null;
}
