import { Type, type Static } from "@sinclair/typebox";

const NullableMetric = Type.Union([Type.Number(), Type.Null()]);

export const ReportMetricsSchema = Type.Object(
  {
    averageFastingGlucose: Type.Optional(NullableMetric),
    averagePostMealGlucose: Type.Optional(NullableMetric),
    medicationAdherence: Type.Optional(
      Type.Union([
        Type.Number({ minimum: 0, maximum: 100 }),
        Type.Null(),
      ]),
    ),
    averageSleepHours: Type.Optional(NullableMetric),
    averageExerciseMinutes: Type.Optional(NullableMetric),
    averageWaterCups: Type.Optional(NullableMetric),
  },
  { additionalProperties: false },
);

export const ReportRequestSchema = Type.Object(
  {
    periodDays: Type.Union([Type.Literal(7), Type.Literal(30)]),
    healthScore: Type.Integer({ minimum: 0, maximum: 100 }),
    metrics: ReportMetricsSchema,
  },
  { additionalProperties: false },
);

export const GeneratedReportSchema = Type.Object(
  {
    tone: Type.Union([
      Type.Literal("PRAISE"),
      Type.Literal("ENCOURAGE"),
      Type.Literal("WARN"),
    ]),
    title: Type.String({ minLength: 1, maxLength: 60 }),
    summary: Type.String({ minLength: 1, maxLength: 240 }),
    advice: Type.Array(Type.String({ minLength: 1, maxLength: 120 }), {
      minItems: 1,
      maxItems: 3,
    }),
  },
  { additionalProperties: false },
);

export type ReportRequest = Static<typeof ReportRequestSchema>;
export type ReportMetrics = Static<typeof ReportMetricsSchema>;
export type GeneratedReport = Static<typeof GeneratedReportSchema>;

export interface HealthReportResult extends GeneratedReport {
  healthScore: number;
  disclaimer: string;
}
