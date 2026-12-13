import { Buffer } from "node:buffer";
import {
  GeminiServiceError,
  type StructuredGenerationRequest,
  type StructuredGenerator,
} from "../services/gemini-contract.js";

interface GeminiWorkerOptions {
  apiKey: string;
  model: string;
  timeoutMs: number;
}

export class WorkerGeminiService implements StructuredGenerator {
  constructor(private readonly options: GeminiWorkerOptions) {}

  async generateStructured<T>(request: StructuredGenerationRequest): Promise<T> {
    if (!this.options.apiKey) {
      throw new GeminiServiceError("NOT_CONFIGURED", "Gemini API key is not configured.");
    }

    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), this.options.timeoutMs);
    try {
      const parts: object[] = [{ text: request.prompt }];
      for (const image of request.images ?? []) {
        parts.push({
          inlineData: {
            mimeType: image.mimeType,
            data: uint8ArrayToBase64(image.data),
          },
        });
      }

      const response = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/${encodeURIComponent(this.options.model)}:generateContent`,
        {
          method: "POST",
          headers: {
            "content-type": "application/json",
            "x-goog-api-key": this.options.apiKey,
          },
          body: JSON.stringify({
            contents: [{ role: "user", parts }],
            ...(request.systemInstruction
              ? { systemInstruction: { parts: [{ text: request.systemInstruction }] } }
              : {}),
            generationConfig: {
              temperature: 0,
              responseMimeType: "application/json",
              responseJsonSchema: request.responseJsonSchema,
              maxOutputTokens: request.maxOutputTokens ?? 1_024,
            },
          }),
          signal: controller.signal,
        },
      );

      if (!response.ok) {
        const detail = await response.text();
        throw mapGeminiHttpError(response.status, detail);
      }

      const payload = await response.json<{
        candidates?: Array<{ content?: { parts?: Array<{ text?: string }> } }>;
      }>();
      const text = payload.candidates?.[0]?.content?.parts
        ?.map((part) => part.text ?? "")
        .join("")
        .trim();
      if (!text) {
        throw new GeminiServiceError("INVALID_RESPONSE", "Gemini returned an empty response.");
      }
      try {
        return JSON.parse(text) as T;
      } catch (error) {
        throw new GeminiServiceError("INVALID_RESPONSE", "Gemini returned invalid JSON.", { cause: error });
      }
    } catch (error) {
      if (error instanceof GeminiServiceError) throw error;
      if (controller.signal.aborted || (error instanceof Error && error.name === "AbortError")) {
        throw new GeminiServiceError("TIMEOUT", "Gemini request timed out.", { cause: error });
      }
      throw new GeminiServiceError("UPSTREAM", "Gemini request failed.", { cause: error });
    } finally {
      clearTimeout(timeout);
    }
  }
}

function mapGeminiHttpError(status: number, detail: string): GeminiServiceError {
  // Upstream messages may include credentials or submitted content. Log only
  // the HTTP status and explicitly known Google error identifiers.
  const diagnostic = classifyGeminiError(status, detail);
  console.warn("Gemini upstream request rejected", diagnostic);
  const options = { cause: new Error(`Gemini HTTP ${status}`) };
  if (diagnostic.reason === "API_KEY_INVALID" || diagnostic.reason === "API_KEY_EXPIRED") {
    return new GeminiServiceError("AUTHORIZATION", "Gemini credentials were rejected.", options);
  }
  if (diagnostic.reason === "LOCATION_UNSUPPORTED" || diagnostic.reason === "LOCATION_POLICY_VIOLATED") {
    return new GeminiServiceError("NOT_CONFIGURED", "Gemini is unavailable from this server location.", options);
  }
  if (status === 402) return new GeminiServiceError("BUDGET_EXHAUSTED", "Gemini prepaid credit is exhausted.", options);
  if (status === 401 || status === 403) return new GeminiServiceError("AUTHORIZATION", "Gemini credentials were rejected.", options);
  if (status === 408) return new GeminiServiceError("TIMEOUT", "Gemini request timed out.", options);
  if (status === 429) return new GeminiServiceError("RATE_LIMITED", "Gemini rate limit was exceeded.", options);
  return new GeminiServiceError("UPSTREAM", "Gemini request failed.", options);
}

export function classifyGeminiError(httpStatus: number, detail: string): { httpStatus: number; status?: string; reason?: string } {
  const statuses = new Set(["INVALID_ARGUMENT", "FAILED_PRECONDITION", "PERMISSION_DENIED", "UNAUTHENTICATED", "NOT_FOUND", "RESOURCE_EXHAUSTED", "INTERNAL", "UNAVAILABLE", "DEADLINE_EXCEEDED"]);
  const reasons = new Set(["API_KEY_INVALID", "API_KEY_EXPIRED", "API_KEY_SERVICE_BLOCKED", "API_KEY_HTTP_REFERRER_BLOCKED", "API_KEY_IP_ADDRESS_BLOCKED", "SERVICE_DISABLED", "BILLING_DISABLED", "CONSUMER_INVALID", "LOCATION_POLICY_VIOLATED"]);
  try {
    const payload = JSON.parse(detail) as { error?: { status?: string; message?: string; details?: Array<{ reason?: string }> } };
    const status = payload.error?.status;
    const structuredReason = payload.error?.details?.find((item) => item && reasons.has(item.reason ?? ""))?.reason;
    // Google sometimes supplies this condition only as a fixed message. Emit an
    // enum value rather than copying the message (or any submitted content).
    const locationUnsupported = httpStatus === 400 && status === "FAILED_PRECONDITION"
      && typeof payload.error?.message === "string"
      && /^User location is not supported for the API use\.?$/i.test(payload.error.message.trim());
    const reason = structuredReason ?? (locationUnsupported ? "LOCATION_UNSUPPORTED" : undefined);
    return { httpStatus, ...(status && statuses.has(status) ? { status } : {}), ...(reason ? { reason } : {}) };
  } catch { return { httpStatus }; }
}

function uint8ArrayToBase64(data: Uint8Array): string {
  // Use the native encoder rather than expanding every image byte into JS
  // strings. Respect the view bounds so unrelated backing-buffer bytes stay out.
  return Buffer.from(data.buffer, data.byteOffset, data.byteLength).toString("base64");
}
