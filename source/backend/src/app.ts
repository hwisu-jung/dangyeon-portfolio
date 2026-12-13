import multipart from "@fastify/multipart";
import { registerBillingRoutes } from "./routes/billing.js";
import { createBillingService, type BillingService } from "./services/billing.js";
import Fastify, { type FastifyInstance } from "fastify";
import { loadConfig, type AppConfig } from "./config.js";
import {
  registerFirebaseAuth,
  type FirebaseAuthPluginOptions,
} from "./plugins/firebase-auth.js";
import { registerAuthRoute } from "./routes/auth.js";
import { registerHealthRoute } from "./routes/health.js";
import { registerPrescriptionRoutes } from "./routes/prescriptions.js";
import { registerReportRoutes } from "./routes/reports.js";
import { createGeminiService, type StructuredGenerator } from "./services/gemini.js";
import {
  GeminiPrescriptionRecognitionService,
  type PrescriptionRecognitionService,
} from "./services/prescription.js";
import {
  GeminiReportGenerationService,
  type ReportGenerationService,
} from "./services/report.js";
import type { FirebaseTokenVerifier } from "./types/auth.js";

export interface BuildAppOptions {
  billingService?: BillingService;
  config?: AppConfig;
  tokenVerifier?: FirebaseTokenVerifier;
  structuredGenerator?: StructuredGenerator;
  prescriptionRecognitionService?: PrescriptionRecognitionService;
  reportGenerationService?: ReportGenerationService;
  logger?: boolean;
}

export async function buildApp(
  options: BuildAppOptions = {},
): Promise<FastifyInstance> {
  const config = options.config ?? loadConfig();
  const app = Fastify({
    logger: options.logger ?? true,
    requestIdHeader: "x-request-id",
  });

  const authOptions: FirebaseAuthPluginOptions = {
    config,
    ...(options.tokenVerifier ? { tokenVerifier: options.tokenVerifier } : {}),
  };
  await registerFirebaseAuth(app, authOptions);

  await app.register(multipart, {
    limits: {
      files: 3,
      fileSize: 1_500_000,
      parts: 3,
    },
  });

  await registerHealthRoute(app);
  await registerAuthRoute(app);
  await registerBillingRoutes(app, options.billingService ?? createBillingService());
  const generator = options.structuredGenerator ?? createGeminiService(config);
  const reportGenerationService =
    options.reportGenerationService ??
    new GeminiReportGenerationService(generator);
  await registerReportRoutes(app, {
    generationService: reportGenerationService,
  });
  const prescriptionRecognitionService =
    options.prescriptionRecognitionService ??
    new GeminiPrescriptionRecognitionService(generator);
  await registerPrescriptionRoutes(app, {
    recognitionService: prescriptionRecognitionService,
  });

  return app;
}
