import { createHash, randomUUID } from "node:crypto";
import { getApp } from "firebase-admin/app";
import { getFirestore } from "firebase-admin/firestore";
import { GoogleAuth } from "google-auth-library";

export const PLAY_PACKAGE = "com.aistudio.yaksokdm.xkzqpb";
export const SUBSCRIPTION_PRODUCT = "sub_dangyeon_plus";
const POINT_PRODUCTS = new Set(["point_tier_10", "point_tier_35", "point_tier_65"]);
const BASE_PLANS = new Set(["monthly", "yearly"]);

export class BillingError extends Error {
  constructor(readonly status: number, readonly code: string, readonly retryable = false) {
    super(code);
  }
}
export interface IntentInput { productId: string; basePlanId?: string }
export interface PurchaseIntent extends IntentInput { uid: string; createdAt: string }
export interface IntentStore {
  create(id: string, intent: PurchaseIntent): Promise<void>;
  get(id: string): Promise<PurchaseIntent | undefined>;
}
export interface PlayPurchase {
  obfuscatedExternalAccountId?: string;
  obfuscatedExternalProfileId?: string;
  externalAccountIdentifiers?: { obfuscatedExternalAccountId?: string; obfuscatedExternalProfileId?: string };
  purchaseStateContext?: { purchaseState?: string };
  productLineItem?: { productId?: string; productOfferDetails?: { consumptionState?: string; quantity?: number } }[];
  subscriptionState?: string;
  lineItems?: { productId?: string; expiryTime?: string; offerDetails?: { basePlanId?: string; offerId?: string } }[];
}
export interface PlayPurchaseReader {
  get(productId: string, token: string): Promise<PlayPurchase>;
}
export interface VerifyInput { productId: string; purchaseToken: string; intentId?: string }
export interface Verification {
  purchaseKey: string;
  productId: string;
  state: "VERIFIED" | "PENDING" | "INACTIVE";
  basePlanId?: string;
  subscriptionState?: string;
  expiryTime?: string;
}

export function accountId(uid: string): string {
  return createHash("sha256").update(`${PLAY_PACKAGE}:${uid}`).digest("hex");
}
function requireProduct(productId: string): void {
  if (productId !== SUBSCRIPTION_PRODUCT && !POINT_PRODUCTS.has(productId)) {
    throw new BillingError(400, "UNKNOWN_PRODUCT");
  }
}
function requirePlan(input: IntentInput): void {
  requireProduct(input.productId);
  if (input.productId === SUBSCRIPTION_PRODUCT ? !BASE_PLANS.has(input.basePlanId ?? "") : input.basePlanId !== undefined) {
    throw new BillingError(400, "INVALID_BASE_PLAN");
  }
}

export class BillingService {
  constructor(private readonly intents: IntentStore, private readonly play: PlayPurchaseReader) {}

  async createIntent(uid: string, input: IntentInput) {
    requirePlan(input);
    const intentId = randomUUID();
    await this.intents.create(intentId, { ...input, uid, createdAt: new Date().toISOString() });
    return { intentId, obfuscatedAccountId: accountId(uid) };
  }

  async verify(uid: string, input: VerifyInput): Promise<Verification> {
    requireProduct(input.productId);
    const purchase = await this.play.get(input.productId, input.purchaseToken);
    const identity = input.productId === SUBSCRIPTION_PRODUCT ? purchase.externalAccountIdentifiers : purchase;
    const intentId = identity?.obfuscatedExternalProfileId;
    if (identity?.obfuscatedExternalAccountId !== accountId(uid) || !intentId ||
        !/^[0-9a-f-]{36}$/.test(intentId) || (input.intentId && input.intentId !== intentId)) {
      throw new BillingError(409, "PURCHASE_ACCOUNT_CONFLICT");
    }
    const intent = await this.intents.get(intentId);
    if (!intent || intent.uid !== uid || intent.productId !== input.productId) {
      throw new BillingError(409, "PURCHASE_ACCOUNT_CONFLICT");
    }
    const common = {
      purchaseKey: createHash("sha256").update(`${PLAY_PACKAGE}:${input.purchaseToken}`).digest("hex"),
      productId: input.productId,
    };
    if (input.productId === SUBSCRIPTION_PRODUCT) {
      const item = purchase.lineItems?.[0];
      if (purchase.lineItems?.length !== 1 || item?.productId !== input.productId ||
          !BASE_PLANS.has(item.offerDetails?.basePlanId ?? "") ||
          item.offerDetails?.basePlanId !== intent.basePlanId || item.offerDetails?.offerId) {
        throw new BillingError(422, "PURCHASE_PRODUCT_MISMATCH");
      }
      const state = purchase.subscriptionState;
      if (!state) throw new BillingError(502, "PLAY_INVALID_RESPONSE", true);
      const active = ["SUBSCRIPTION_STATE_ACTIVE", "SUBSCRIPTION_STATE_IN_GRACE_PERIOD", "SUBSCRIPTION_STATE_CANCELED"].includes(state);
      const expiry = Date.parse(item.expiryTime ?? "");
      if (active && !Number.isFinite(expiry)) throw new BillingError(502, "PLAY_INVALID_RESPONSE", true);
      return {
        ...common,
        state: state === "SUBSCRIPTION_STATE_PENDING" ? "PENDING" : active && expiry > Date.now() ? "VERIFIED" : "INACTIVE",
        basePlanId: intent.basePlanId!,
        subscriptionState: state,
        ...(item.expiryTime ? { expiryTime: item.expiryTime } : {}),
      };
    }
    const item = purchase.productLineItem?.[0];
    if (purchase.productLineItem?.length !== 1 || item?.productId !== input.productId) {
      throw new BillingError(422, "PURCHASE_PRODUCT_MISMATCH");
    }
    const state = purchase.purchaseStateContext?.purchaseState;
    if (!["PURCHASED", "PENDING", "CANCELLED"].includes(state ?? "")) {
      throw new BillingError(502, "PLAY_INVALID_RESPONSE", true);
    }
    return { ...common, state: state === "PENDING" ? "PENDING" : state === "PURCHASED" &&
      item.productOfferDetails?.consumptionState !== "CONSUMPTION_STATE_CONSUMED" ? "VERIFIED" : "INACTIVE" };
  }
}

export function createBillingService(): BillingService {
  // Resolve Firebase lazily: other APIs and injected tests do not need Firestore.
  const collection = () => getFirestore(getApp("yaksok-backend")).collection("purchase_intents");
  const auth = new GoogleAuth({ scopes: ["https://www.googleapis.com/auth/androidpublisher"] });
  return new BillingService({
    async create(id, intent) { await collection().doc(id).create(intent); },
    async get(id) { return (await collection().doc(id).get()).data() as PurchaseIntent | undefined; },
  }, {
    async get(productId, token) {
      const resource = productId === SUBSCRIPTION_PRODUCT ? "subscriptionsv2" : "productsv2";
      try {
        const client = await auth.getClient();
        const response = await client.request<PlayPurchase>({
          url: `https://androidpublisher.googleapis.com/androidpublisher/v3/applications/${PLAY_PACKAGE}/purchases/${resource}/tokens/${encodeURIComponent(token)}`,
          timeout: 15_000,
          retry: false,
        });
        return response.data;
      } catch (error) {
        // Never propagate SDK errors: they can contain the token-bearing request URL.
        const status = (error as { response?: { status?: number } }).response?.status;
        if (status === 400 || status === 404 || status === 410) throw new BillingError(422, "INVALID_PURCHASE");
        if (status === 401 || status === 403) throw new BillingError(503, "PLAY_ACCESS_NOT_CONFIGURED");
        throw new BillingError(503, "PLAY_UNAVAILABLE", true);
      }
    },
  });
}
