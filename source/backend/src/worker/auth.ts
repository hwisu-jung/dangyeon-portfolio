import {
  decodeProtectedHeader,
  importX509,
  jwtVerify,
  type JWTPayload,
} from "jose";
import type { AuthenticatedUser, WorkerEnv } from "./env.js";

const CERT_URL =
  "https://www.googleapis.com/robot/v1/metadata/x509/securetoken@system.gserviceaccount.com";

let cachedCertificates: Record<string, string> = {};
let certificatesExpireAt = 0;
const cachedKeys = new Map<string, CryptoKey>();

export class WorkerAuthError extends Error {
  constructor(
    readonly status: 401 | 403 | 503,
    readonly code: string,
    message: string,
  ) {
    super(message);
    this.name = "WorkerAuthError";
  }
}

export async function authenticateRequest(
  request: Request,
  env: WorkerEnv,
): Promise<AuthenticatedUser> {
  const authorization = request.headers.get("authorization") ?? "";
  if (!authorization.startsWith("Bearer ")) {
    throw new WorkerAuthError(401, "AUTH_REQUIRED", "로그인이 필요합니다.");
  }

  const token = authorization.slice("Bearer ".length).trim();
  if (!token) {
    throw new WorkerAuthError(401, "INVALID_TOKEN", "로그인 정보가 올바르지 않습니다.");
  }

  let payload: JWTPayload;
  try {
    const header = decodeProtectedHeader(token);
    if (header.alg !== "RS256" || !header.kid) throw new Error("Invalid token header");
    const key = await getPublicKey(header.kid);
    const verified = await jwtVerify(token, key, {
      algorithms: ["RS256"],
      audience: env.FIREBASE_PROJECT_ID,
      issuer: `https://securetoken.google.com/${env.FIREBASE_PROJECT_ID}`,
      requiredClaims: ["exp", "iat", "auth_time", "sub"],
    });
    payload = verified.payload;
  } catch (error) {
    if (error instanceof WorkerAuthError) throw error;
    throw new WorkerAuthError(401, "INVALID_TOKEN", "로그인 정보가 만료되었거나 올바르지 않습니다.");
  }

  const now = Math.floor(Date.now() / 1_000);
  const authTime = payload.auth_time;
  if (
    !payload.sub ||
    payload.sub.length > 128 ||
    typeof payload.iat !== "number" ||
    payload.iat > now ||
    typeof authTime !== "number" ||
    authTime > now
  ) {
    throw new WorkerAuthError(401, "INVALID_TOKEN", "로그인 정보가 올바르지 않습니다.");
  }

  const accessMode = env.AI_ACCESS_MODE ?? "test-only";
  if (accessMode === "authenticated") {
    // Public access still requires a verified Firebase token from this project.
    // Anonymous signup must not become a way to farm per-account AI quotas.
    const firebase = payload.firebase as { sign_in_provider?: unknown } | undefined;
    const provider = firebase?.sign_in_provider;
    if (typeof provider !== "string" || !provider || provider === "anonymous") {
      throw new WorkerAuthError(403, "ACCOUNT_LOGIN_REQUIRED", "Google 계정으로 로그인한 후 AI 기능을 이용해 주세요.");
    }
  } else if (accessMode === "test-only") {
    const allowedUids = new Set(
      (env.TEST_ACCOUNT_UIDS ?? "").split(",").map((value) => value.trim()).filter(Boolean),
    );
    if (allowedUids.size === 0 || !allowedUids.has(payload.sub)) {
      throw new WorkerAuthError(403, "TEST_ACCOUNT_REQUIRED", "현재는 허용된 테스트 계정만 AI 기능을 사용할 수 있습니다.");
    }
  } else {
    throw new WorkerAuthError(503, "AI_ACCESS_NOT_CONFIGURED", "AI 접근 설정을 확인하고 있습니다. 잠시 후 다시 이용해 주세요.");
  }

  return {
    uid: payload.sub,
    ...(typeof payload.email === "string" ? { email: payload.email } : {}),
  };
}

async function getPublicKey(kid: string): Promise<CryptoKey> {
  if (Date.now() >= certificatesExpireAt || !cachedCertificates[kid]) {
    const response = await fetch(CERT_URL);
    if (!response.ok) {
      throw new WorkerAuthError(503, "AUTH_SERVICE_UNAVAILABLE", "로그인 확인 서비스를 일시적으로 사용할 수 없습니다.");
    }
    cachedCertificates = await response.json<Record<string, string>>();
    cachedKeys.clear();
    const maxAge = Number(/max-age=(\d+)/i.exec(response.headers.get("cache-control") ?? "")?.[1] ?? 300);
    certificatesExpireAt = Date.now() + Math.max(maxAge, 60) * 1_000;
  }

  const certificate = cachedCertificates[kid];
  if (!certificate) throw new Error("Unknown signing key");
  const existing = cachedKeys.get(kid);
  if (existing) return existing;
  const key = await importX509(certificate, "RS256");
  cachedKeys.set(kid, key);
  return key;
}
