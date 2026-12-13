import type { FastifyInstance } from "fastify";
import { Type } from "@sinclair/typebox";
import { BillingError, type BillingService, type IntentInput, type VerifyInput } from "../services/billing.js";

export async function registerBillingRoutes(app: FastifyInstance, service: BillingService) {
  const productId = Type.String({ minLength: 1, maxLength: 100 });
  const intentSchema = Type.Object({ productId, basePlanId: Type.Optional(Type.String({ minLength: 1, maxLength: 100 })) }, { additionalProperties: false });
  const verifySchema = Type.Object({ productId, purchaseToken: Type.String({ minLength: 1, maxLength: 4096 }),
    intentId: Type.Optional(Type.String({ format: "uuid" })) }, { additionalProperties: false });
  const authenticate = async (request: Parameters<typeof app.authenticateTestUser>[0], reply: Parameters<typeof app.authenticateTestUser>[1]) => {
    await app.authenticateTestUser(request, reply);
    if (!reply.sent && (!request.authUser?.signInProvider || request.authUser.signInProvider === "anonymous")) {
      return reply.code(403).send({ code: "LOGIN_REQUIRED", retryable: false });
    }
  };
  const fail = (error: unknown, reply: Parameters<typeof app.authenticateTestUser>[1]) => {
    const safe = error instanceof BillingError ? error : new BillingError(503, "BILLING_UNAVAILABLE", true);
    return reply.code(safe.status).send({ code: safe.code, retryable: safe.retryable });
  };
  app.post<{ Body: IntentInput }>("/v1/billing/purchase-intents", { onRequest: authenticate, schema: { body: intentSchema } }, async (request, reply) => {
    try { return await service.createIntent(request.authUser!.uid, request.body); }
    catch (error) { return fail(error, reply); }
  });
  app.post<{ Body: VerifyInput }>("/v1/billing/google-play/verify", { onRequest: authenticate, schema: { body: verifySchema } }, async (request, reply) => {
    try { return await service.verify(request.authUser!.uid, request.body); }
    catch (error) { return fail(error, reply); }
  });
}
