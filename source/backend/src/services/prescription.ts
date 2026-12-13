import { Value } from "@sinclair/typebox/value";
import {
  PrescriptionExtractionSchema,
  type MedicationCandidate,
} from "../schemas/prescription.js";
import {
  GeminiServiceError,
  type GeminiImage,
  type StructuredGenerator,
} from "./gemini-contract.js";

export interface PrescriptionRecognitionService {
  recognize(images: readonly GeminiImage[]): Promise<MedicationCandidate[]>;
}

const PRESCRIPTION_PROMPT = `
첨부된 처방전 또는 약 봉투 이미지에서 실제로 보이는 약품 정보만 추출하세요.

규칙:
- 약품 하나당 배열 항목 하나를 만드세요.
- 약 이름은 제품명 또는 성분명이 명확히 보일 때만 입력하세요.
- 보이지 않거나 읽을 수 없는 약은 추측해서 만들지 마세요.
- dosageAmount에는 숫자만 입력하세요. 확인되지 않으면 빈 문자열을 입력하세요.
- dosageUnit은 mg, ml, 정 중 하나만 사용하세요.
- timing에는 이미지에 표시된 복용 시점을 입력하세요. 확인되지 않으면 빈 문자열을 입력하세요.
- 여러 이미지에 같은 약이 반복되면 한 번만 반환하세요.
- 설명 문구 없이 JSON 배열만 반환하세요.
`.trim();

export class GeminiPrescriptionRecognitionService
  implements PrescriptionRecognitionService
{
  constructor(private readonly generator: StructuredGenerator) {}

  async recognize(
    images: readonly GeminiImage[],
  ): Promise<MedicationCandidate[]> {
    if (images.length === 0) return [];

    const result = await this.generator.generateStructured<unknown>({
      prompt: PRESCRIPTION_PROMPT,
      responseJsonSchema: PrescriptionExtractionSchema,
      images,
      systemInstruction:
        "당신은 처방전과 약 봉투에서 보이는 문자열만 구조화하는 도우미입니다. 의료적 판단이나 추측을 하지 마세요.",
      maxOutputTokens: 2_048,
    });

    if (!Value.Check(PrescriptionExtractionSchema, result)) {
      throw new GeminiServiceError(
        "INVALID_RESPONSE",
        "Gemini prescription response did not match the schema.",
      );
    }

    const unique = new Map<string, MedicationCandidate>();
    for (const candidate of result) {
      const normalized = normalizeCandidate(candidate);
      if (!normalized.name) continue;
      const key = [
        normalized.name.toLocaleLowerCase("ko-KR"),
        normalized.dosageAmount,
        normalized.dosageUnit,
        normalized.timing,
      ].join("|");
      unique.set(key, normalized);
    }

    return [...unique.values()];
  }
}

function normalizeCandidate(candidate: MedicationCandidate): MedicationCandidate {
  return {
    name: cleanText(candidate.name, 120),
    dosageAmount: cleanText(candidate.dosageAmount, 30),
    dosageUnit: candidate.dosageUnit,
    timing: cleanText(candidate.timing, 80),
  };
}

function cleanText(value: string, maxLength: number): string {
  return value.replace(/\s+/g, " ").trim().slice(0, maxLength);
}
