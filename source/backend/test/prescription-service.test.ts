import { describe, expect, it, vi } from "vitest";
import { GeminiPrescriptionRecognitionService } from "../src/services/prescription.js";
import type { StructuredGenerator } from "../src/services/gemini.js";

const image = {
  data: Buffer.from([0xff, 0xd8, 0xff]),
  mimeType: "image/jpeg" as const,
};

describe("GeminiPrescriptionRecognitionService", () => {
  it("normalizes and removes duplicate medication candidates", async () => {
    const generator: StructuredGenerator = {
      generateStructured: vi.fn().mockResolvedValue([
        {
          name: "  메트포르민   정 ",
          dosageAmount: " 500 ",
          dosageUnit: "mg",
          timing: " 아침   식후 ",
        },
        {
          name: "메트포르민 정",
          dosageAmount: "500",
          dosageUnit: "mg",
          timing: "아침 식후",
        },
      ]),
    };
    const service = new GeminiPrescriptionRecognitionService(generator);

    await expect(service.recognize([image])).resolves.toEqual([
      {
        name: "메트포르민 정",
        dosageAmount: "500",
        dosageUnit: "mg",
        timing: "아침 식후",
      },
    ]);
  });

  it("rejects structured responses outside the medication schema", async () => {
    const generator: StructuredGenerator = {
      generateStructured: vi.fn().mockResolvedValue([
        {
          name: "테스트약",
          dosageAmount: "1",
          dosageUnit: "tablet",
          timing: "아침",
        },
      ]),
    };
    const service = new GeminiPrescriptionRecognitionService(generator);

    await expect(service.recognize([image])).rejects.toMatchObject({
      kind: "INVALID_RESPONSE",
    });
  });
});
