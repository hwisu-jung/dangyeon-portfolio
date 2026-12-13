import { describe, expect, it, vi } from "vitest";
import {
  GeminiService,
  type GeminiTransport,
} from "../src/services/gemini.js";

describe("GeminiService", () => {
  it("parses structured JSON responses", async () => {
    const transport: GeminiTransport = {
      generateContent: vi.fn().mockResolvedValue({
        text: JSON.stringify([{ name: "테스트약" }]),
      }),
    };
    const service = new GeminiService({
      model: "test-model",
      timeoutMs: 1_000,
      transport,
    });

    const result = await service.generateStructured<{ name: string }[]>({
      prompt: "extract",
      responseJsonSchema: { type: "array" },
      images: [
        { data: Buffer.from([0xff, 0xd8, 0xff]), mimeType: "image/jpeg" },
      ],
    });

    expect(result).toEqual([{ name: "테스트약" }]);
    expect(transport.generateContent).toHaveBeenCalledOnce();
  });

  it("rejects invalid JSON responses", async () => {
    const service = new GeminiService({
      model: "test-model",
      timeoutMs: 1_000,
      transport: {
        generateContent: vi.fn().mockResolvedValue({ text: "not-json" }),
      },
    });

    await expect(
      service.generateStructured({
        prompt: "extract",
        responseJsonSchema: { type: "array" },
      }),
    ).rejects.toMatchObject({ kind: "INVALID_RESPONSE" });
  });
});
