import type { FastifyInstance, FastifyRequest } from "fastify";
import type { PrescriptionRecognitionService } from "../services/prescription.js";
import {
  GeminiServiceError,
  type GeminiImage,
  type SupportedImageMimeType,
} from "../services/gemini.js";

const MAX_IMAGE_COUNT = 3;
const MAX_IMAGE_BYTES = 1_500_000;
const MAX_TOTAL_IMAGE_BYTES = 4_000_000;

class PrescriptionRequestError extends Error {
  constructor(
    readonly statusCode: 400 | 413 | 415,
    readonly code: string,
    message: string,
  ) {
    super(message);
    this.name = "PrescriptionRequestError";
  }
}

export interface PrescriptionRouteOptions {
  recognitionService: PrescriptionRecognitionService;
}

export async function registerPrescriptionRoutes(
  app: FastifyInstance,
  options: PrescriptionRouteOptions,
): Promise<void> {
  app.post(
    "/v1/prescriptions/recognize",
    {
      preHandler: app.authenticateTestUser,
    },
    async (request, reply) => {
      try {
        const images = await collectImages(request);
        const medications = await options.recognitionService.recognize(images);

        return reply.code(200).send({
          requestId: request.id,
          medications,
        });
      } catch (error) {
        if (error instanceof PrescriptionRequestError) {
          return reply.code(error.statusCode).send({
            code: error.code,
            message: error.message,
          });
        }

        if (isMultipartLimitError(error)) {
          return reply.code(413).send({
            code: "IMAGE_LIMIT_EXCEEDED",
            message: "이미지는 최대 3장, 한 장당 1.5MB까지 업로드할 수 있습니다.",
          });
        }

        if (error instanceof GeminiServiceError) {
          const mapped = mapGeminiError(error);
          request.log.warn(
            { errorKind: error.kind },
            "Prescription recognition failed",
          );
          return reply.code(mapped.statusCode).send({
            code: mapped.code,
            message: mapped.message,
          });
        }

        request.log.error({ err: error }, "Unexpected prescription error");
        return reply.code(500).send({
          code: "INTERNAL_ERROR",
          message: "처방전 인식 중 오류가 발생했습니다.",
        });
      }
    },
  );
}

async function collectImages(request: FastifyRequest): Promise<GeminiImage[]> {
  if (!request.isMultipart()) {
    throw new PrescriptionRequestError(
      400,
      "MULTIPART_REQUIRED",
      "처방전 이미지를 multipart/form-data 형식으로 전송해 주세요.",
    );
  }

  const images: GeminiImage[] = [];
  let totalBytes = 0;

  for await (const file of request.files({
    limits: {
      files: MAX_IMAGE_COUNT,
      fileSize: MAX_IMAGE_BYTES,
      parts: MAX_IMAGE_COUNT,
    },
  })) {
    if (file.fieldname !== "images") {
      file.file.resume();
      throw new PrescriptionRequestError(
        400,
        "INVALID_IMAGE_FIELD",
        "이미지 필드명은 images여야 합니다.",
      );
    }

    const data = await file.toBuffer();
    if (file.file.truncated || data.length > MAX_IMAGE_BYTES) {
      throw new PrescriptionRequestError(
        413,
        "IMAGE_TOO_LARGE",
        "이미지 한 장의 크기는 1.5MB 이하여야 합니다.",
      );
    }

    const mimeType = detectImageMimeType(data);
    if (!mimeType) {
      throw new PrescriptionRequestError(
        415,
        "UNSUPPORTED_IMAGE_TYPE",
        "JPEG 또는 PNG 이미지만 업로드할 수 있습니다.",
      );
    }

    totalBytes += data.length;
    if (totalBytes > MAX_TOTAL_IMAGE_BYTES) {
      throw new PrescriptionRequestError(
        413,
        "TOTAL_IMAGE_SIZE_EXCEEDED",
        "전체 이미지 크기는 4MB 이하여야 합니다.",
      );
    }

    images.push({ data, mimeType });
  }

  if (images.length === 0) {
    throw new PrescriptionRequestError(
      400,
      "IMAGE_REQUIRED",
      "처방전 이미지를 한 장 이상 첨부해 주세요.",
    );
  }

  return images;
}

function detectImageMimeType(data: Buffer): SupportedImageMimeType | null {
  if (
    data.length >= 3 &&
    data[0] === 0xff &&
    data[1] === 0xd8 &&
    data[2] === 0xff
  ) {
    return "image/jpeg";
  }

  const pngSignature = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];
  if (
    data.length >= pngSignature.length &&
    pngSignature.every((value, index) => data[index] === value)
  ) {
    return "image/png";
  }

  return null;
}

function isMultipartLimitError(error: unknown): boolean {
  if (!(error instanceof Error) || !("code" in error)) return false;
  const code = String(error.code);
  return [
    "FST_REQ_FILE_TOO_LARGE",
    "FST_FILES_LIMIT",
    "FST_PARTS_LIMIT",
  ].includes(code);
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
        message: "AI 서비스를 사용할 수 없습니다.",
      };
    case "NOT_CONFIGURED":
      return {
        statusCode: 503,
        code: "AI_NOT_CONFIGURED",
        message: "AI 서비스를 사용할 수 없습니다.",
      };
    case "TIMEOUT":
      return {
        statusCode: 504,
        code: "AI_TIMEOUT",
        message: "처방전 인식 시간이 초과되었습니다. 다시 시도해 주세요.",
      };
    case "RATE_LIMITED":
      return {
        statusCode: 429,
        code: "AI_RATE_LIMITED",
        message: "요청이 많습니다. 잠시 후 다시 시도해 주세요.",
      };
    case "UPSTREAM":
    case "INVALID_RESPONSE":
      return {
        statusCode: 502,
        code: "AI_UPSTREAM_ERROR",
        message: "처방전 인식 결과를 받지 못했습니다.",
      };
  }
}
