/// <reference types="@cloudflare/workers-types" />

export interface RateLimiterBinding {
  limit(options: { key: string }): Promise<{ success: boolean }>;
}

export interface WorkerEnv {
  FIREBASE_PROJECT_ID: string;
  TEST_ACCOUNT_UIDS?: string;
  AI_ACCESS_MODE?: "test-only" | "authenticated";
  GEMINI_API_KEY: string;
  GEMINI_MODEL: string;
  GEMINI_TIMEOUT_MS: string;
  AI_DAILY_LIMIT: string;
  AI_ENABLED?: string;
  AI_REQUEST_GUARD: DurableObjectNamespace;
  AI_RATE_LIMITER: RateLimiterBinding;
}

export interface AuthenticatedUser {
  uid: string;
  email?: string;
}
