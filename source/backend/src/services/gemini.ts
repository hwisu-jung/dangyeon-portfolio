import {
  ApiError,
  GoogleGenAI,
  type GenerateContentParameters,
  type GenerateContentResponse,
} from "@google/genai";
import type { AppConfig } from "../config.js";
import { GeminiServiceError, type StructuredGenerator, type StructuredGenerationRequest } from "./gemini-contract.js";
export * from "./gemini-contract.js";

export interface GeminiTransport {
  generateContent(
    request: GenerateContentParameters,
  ): Promise<GenerateContentResponse>;
}

export interface GeminiServiceOptions {
  model: string;
  timeoutMs: number;
  transport: GeminiTransport;
}

export class GeminiService implements StructuredGenerator {
  constructor(private readonly options: GeminiServiceOptions) {}

  async generateStructured<T>(
    request: StructuredGenerationRequest,
  ): Promise<T> {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), this.options.timeoutMs);

    try {
      const imageParts = (request.images ?? []).map((image) => ({
        inlineData: {
          data: Buffer.from(image.data).toString("base64"),
          mimeType: image.mimeType,
        },
      }));

      const response = await this.options.transport.generateContent({
        model: this.options.model,
        contents: [request.prompt, ...imageParts],
        config: {
          abortSignal: controller.signal,
          responseMimeType: "application/json",
          responseJsonSchema: request.responseJsonSchema,
          temperature: 0,
          maxOutputTokens: request.maxOutputTokens ?? 4_096,
          ...(request.systemInstruction
            ? { systemInstruction: request.systemInstruction }
            : {}),
        },
      });

      const text = response.text?.trim();
      if (!text) {
        throw new GeminiServiceError(
          "INVALID_RESPONSE",
          "Gemini returned an empty structured response.",
        );
      }

      try {
        return JSON.parse(text) as T;
      } catch (error) {
        throw new GeminiServiceError(
          "INVALID_RESPONSE",
          "Gemini returned invalid JSON.",
          { cause: error },
        );
      }
    } catch (error) {
      if (error instanceof GeminiServiceError) throw error;
      if (controller.signal.aborted || isAbortError(error)) {
        throw new GeminiServiceError("TIMEOUT", "Gemini request timed out.", {
          cause: error,
        });
      }
      if (error instanceof ApiError && error.status === 429) {
        throw new GeminiServiceError(
          "RATE_LIMITED",
          "Gemini rate limit was exceeded.",
          { cause: error },
        );
      }
      throw new GeminiServiceError("UPSTREAM", "Gemini request failed.", {
        cause: error,
      });
    } finally {
      clearTimeout(timeout);
    }
  }
}

class UnavailableGeminiService implements StructuredGenerator {
  async generateStructured<T>(): Promise<T> {
    throw new GeminiServiceError(
      "NOT_CONFIGURED",
      "GEMINI_API_KEY is not configured.",
    );
  }
}

function isAbortError(error: unknown): boolean {
  return error instanceof Error && error.name === "AbortError";
}

export function createGeminiService(config: AppConfig): StructuredGenerator {
  if (!config.geminiApiKey) return new UnavailableGeminiService();

  const client = new GoogleGenAI({ apiKey: config.geminiApiKey });
  return new GeminiService({
    model: config.geminiModel,
    timeoutMs: config.geminiTimeoutMs,
    transport: {
      generateContent: (request) => client.models.generateContent(request),
    },
  });
}
