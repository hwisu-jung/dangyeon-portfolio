import { describe, expect, it, vi } from "vitest";
import { buildApp } from "../src/app.js";
import { loadConfig } from "../src/config.js";
import { BillingError, BillingService, accountId, type PlayPurchase, type PurchaseIntent } from "../src/services/billing.js";

async function fixture(productId = "point_tier_10", basePlanId?: string) {
  const records = new Map<string, PurchaseIntent>();
  const read = vi.fn<() => Promise<PlayPurchase>>();
  const service = new BillingService({
    async create(id, value) { records.set(id, value); },
    async get(id) { return records.get(id); },
  }, { get: read });
  const intent = await service.createIntent("alice", { productId, ...(basePlanId ? { basePlanId } : {}) });
  const identity = { obfuscatedExternalAccountId: accountId("alice"), obfuscatedExternalProfileId: intent.intentId };
  const purchase: PlayPurchase = { ...identity, purchaseStateContext: { purchaseState: "PURCHASED" }, productLineItem: [{ productId }] };
  read.mockResolvedValue(purchase);
  return { service, intent, identity, purchase, read, input: { productId, purchaseToken: "sensitive-token" } };
}

describe("billing verification boundary", () => {
  it("recovers from the Play intent, identifies repeated tokens, and stores only the intent", async () => {
    const f = await fixture();
    const first = await f.service.verify("alice", f.input);
    expect(first.state).toBe("VERIFIED");
    expect(await f.service.verify("alice", f.input)).toEqual(first);
    expect(JSON.stringify(first)).not.toContain("sensitive-token");
  });
  it.each(["PENDING", "CANCELLED"])("does not verify %s as completed", async (state) => {
    const f = await fixture();
    f.purchase.purchaseStateContext = { purchaseState: state };
    expect((await f.service.verify("alice", f.input)).state).toBe(state === "PENDING" ? "PENDING" : "INACTIVE");
  });
  it("rejects another UID, missing ownership, wrong intent and wrong product", async () => {
    const f = await fixture();
    await expect(f.service.verify("bob", f.input)).rejects.toMatchObject({ code: "PURCHASE_ACCOUNT_CONFLICT" });
    await expect(f.service.verify("alice", { ...f.input, intentId: "wrong" })).rejects.toMatchObject({ code: "PURCHASE_ACCOUNT_CONFLICT" });
    f.purchase.productLineItem = [{ productId: "point_tier_65" }];
    await expect(f.service.verify("alice", f.input)).rejects.toMatchObject({ code: "PURCHASE_PRODUCT_MISMATCH" });
    delete f.purchase.obfuscatedExternalAccountId;
    await expect(f.service.verify("alice", f.input)).rejects.toMatchObject({ code: "PURCHASE_ACCOUNT_CONFLICT" });
  });
  it("validates base plan and expiry including canceled-but-not-expired subscriptions", async () => {
    const f = await fixture("sub_dangyeon_plus", "monthly");
    const purchase: PlayPurchase = { externalAccountIdentifiers: f.identity, subscriptionState: "SUBSCRIPTION_STATE_CANCELED",
      lineItems: [{ productId: f.input.productId, expiryTime: "2099-01-01T00:00:00Z", offerDetails: { basePlanId: "monthly" } }] };
    f.read.mockResolvedValue(purchase);
    expect((await f.service.verify("alice", f.input)).state).toBe("VERIFIED");
    purchase.lineItems![0]!.expiryTime = "2020-01-01T00:00:00Z";
    expect((await f.service.verify("alice", f.input)).state).toBe("INACTIVE");
    purchase.lineItems![0]!.offerDetails!.basePlanId = "yearly";
    await expect(f.service.verify("alice", f.input)).rejects.toMatchObject({ code: "PURCHASE_PRODUCT_MISMATCH" });
  });
  it("authenticates routes, rejects anonymous users and sanitizes failures", async () => {
    const f = await fixture();
    const app = await buildApp({ logger: false, config: loadConfig({ TEST_ACCOUNT_UIDS: "alice" }), billingService: f.service,
      tokenVerifier: { async verifyIdToken(token) { return { uid: "alice", signInProvider: token === "guest" ? "anonymous" : "google.com" }; } } });
    try {
      const send = (token?: string) => app.inject({ method: "POST", url: "/v1/billing/google-play/verify", payload: f.input,
        ...(token ? { headers: { authorization: `Bearer ${token}` } } : {}) });
      expect((await send()).statusCode).toBe(401);
      expect((await send("guest")).statusCode).toBe(403);
      expect((await send("user")).statusCode).toBe(200);
      f.read.mockRejectedValue(new BillingError(422, "INVALID_PURCHASE"));
      expect((await send("user")).json()).toEqual({ code: "INVALID_PURCHASE", retryable: false });
      f.read.mockRejectedValue(new Error("SDK URL contains sensitive-token"));
      const response = await send("user");
      expect(response.statusCode).toBe(503);
      expect(response.json()).toEqual({ code: "BILLING_UNAVAILABLE", retryable: true });
      expect(response.body).not.toContain("sensitive-token");
    } finally { await app.close(); }
  });
});
