import type { FastifyInstance } from "fastify";
import { ReportRequestSchema, type ReportRequest } from "../schemas/report.js";
import { GeminiServiceError } from "../services/gemini.js";
import {
  ReportInputError,
  type ReportGenerationService,
} from "../services/report.js";

export interface ReportRouteOptions {
  generationService: ReportGenerationService;
}

export async function registerReportRoutes(
  app: FastifyInstance,
  options: ReportRouteOptions,
): Promise<void> {
  app.post<{ Body: ReportRequest }>(
    "/v1/reports/generate",
    {
      preHandler: app.authenticateTestUser,
      schema: {
        body: ReportRequestSchema,
      },
    },
    async (request, reply) => {
      try {
        const report = await options.generationService.generate(request.body);
        return reply.code(200).send({ requestId: request.id, report });
      } catch (error) {
        if (error instanceof ReportInputError) {
          return reply.code(400).send({
            code: error.code,
            message: error.message,
          });
        }

        if (error instanceof GeminiServiceError) {
          const mapped = mapGeminiError(error);
          request.log.warn(
            { errorKind: error.kind },
            "Health report generation failed",
          );
          return reply.code(mapped.statusCode).send({
            code: mapped.code,
            message: mapped.message,
          });
        }

        request.log.error({ err: error }, "Unexpected report generation error");
        return reply.code(500).send({
          code: "INTERNAL_ERROR",
          message: "건강 리포트 생성 중 오류가 발생했습니다.",
        });
      }
    },
  );
}

function mapGeminiError(error: GeminiServiceError): {
  statusCode: 402 | 429 | 502 | 503 | 504;
  code: string;
  message: string;
} {
  switch (error.kind) {
    case "BUDGET_EXHAUSTED":
      return {
        statusCode: 402,
        code: "AI_BUDGET_EXHAUSTED",
        message: "준비된 AI 이용 예산이 모두 소진되어 AI 기능이 종료되었습니다.",
      };
    case "AUTHORIZATION":
      return {
        statusCode: 503,
        code: "AI_SERVICE_UNAVAILABLE",
        message: "AI 분석 서비스를 사용할 수 없습니다.",
      };
    case "NOT_CONFIGURED":
      return {
        statusCode: 503,
        code: "AI_SERVICE_NOT_CONFIGURED",
        message: "AI 분석 서비스를 사용할 수 없습니다.",
      };
    case "TIMEOUT":
      return {
        statusCode: 504,
        code: "AI_SERVICE_TIMEOUT",
        message: "AI 분석 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요.",
      };
    case "RATE_LIMITED":
      return {
        statusCode: 429,
        code: "AI_SERVICE_RATE_LIMITED",
        message: "AI 요청이 많습니다. 잠시 후 다시 시도해 주세요.",
      };
    case "INVALID_RESPONSE":
    case "UPSTREAM":
      return {
        statusCode: 502,
        code: "AI_SERVICE_ERROR",
        message: "AI 분석 결과를 확인할 수 없습니다.",
      };
  }
}
