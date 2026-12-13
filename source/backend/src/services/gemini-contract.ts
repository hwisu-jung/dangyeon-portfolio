/** Shared by the Node SDK adapter and the Worker REST adapter. No runtime SDK imports. */
export type SupportedImageMimeType = "image/jpeg" | "image/png";

export interface GeminiImage {
  data: Uint8Array;
  mimeType: SupportedImageMimeType;
}

export interface StructuredGenerationRequest {
  prompt: string;
  responseJsonSchema: unknown;
  images?: readonly GeminiImage[];
  systemInstruction?: string;
  maxOutputTokens?: number;
}

export interface StructuredGenerator {
  generateStructured<T>(request: StructuredGenerationRequest): Promise<T>;
}

export type GeminiServiceErrorKind =
  | "NOT_CONFIGURED"
  | "BUDGET_EXHAUSTED"
  | "AUTHORIZATION"
  | "TIMEOUT"
  | "RATE_LIMITED"
  | "UPSTREAM"
  | "INVALID_RESPONSE";

export class GeminiServiceError extends Error {
  constructor(
    readonly kind: GeminiServiceErrorKind,
    message: string,
    options?: ErrorOptions,
  ) {
    super(message, options);
    this.name = "GeminiServiceError";
  }
}
