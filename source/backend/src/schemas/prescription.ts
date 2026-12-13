import { Type, type Static } from "@sinclair/typebox";

export const MedicationCandidateSchema = Type.Object(
  {
    name: Type.String(),
    dosageAmount: Type.String(),
    dosageUnit: Type.Union([
      Type.Literal("mg"),
      Type.Literal("ml"),
      Type.Literal("정"),
    ]),
    timing: Type.String(),
  },
  { additionalProperties: false },
);

export const PrescriptionExtractionSchema = Type.Array(
  MedicationCandidateSchema,
  { maxItems: 50 },
);

export type MedicationCandidate = Static<typeof MedicationCandidateSchema>;
