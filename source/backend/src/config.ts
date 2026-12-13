export interface AppConfig {
  port: number;
  host: string;
  firebaseProjectId: string;
  testAccountUids: ReadonlySet<string>;
  geminiApiKey: string | undefined;
  geminiModel: string;
  geminiTimeoutMs: number;
}

function parsePort(value: string | undefined): number {
  const port = Number(value ?? "8080");

  if (!Number.isInteger(port) || port < 1 || port > 65_535) {
    throw new Error("PORT must be an integer between 1 and 65535.");
  }

  return port;
}

function parseUidAllowlist(value: string | undefined): ReadonlySet<string> {
  return new Set(
    (value ?? "")
      .split(",")
      .map((uid) => uid.trim())
      .filter(Boolean),
  );
}

function parsePositiveInteger(
  name: string,
  value: string | undefined,
  fallback: number,
): number {
  const parsed = Number(value ?? fallback);
  if (!Number.isInteger(parsed) || parsed < 1) {
    throw new Error(`${name} must be a positive integer.`);
  }
  return parsed;
}

export function loadConfig(env: NodeJS.ProcessEnv = process.env): AppConfig {
  return {
    port: parsePort(env.PORT),
    host: env.HOST?.trim() || "0.0.0.0",
    firebaseProjectId: env.FIREBASE_PROJECT_ID?.trim() || "example-firebase-project",
    testAccountUids: parseUidAllowlist(env.TEST_ACCOUNT_UIDS),
    geminiApiKey: env.GEMINI_API_KEY?.trim() || undefined,
    geminiModel: env.GEMINI_MODEL?.trim() || "gemini-flash-latest",
    geminiTimeoutMs: parsePositiveInteger(
      "GEMINI_TIMEOUT_MS",
      env.GEMINI_TIMEOUT_MS,
      60_000,
    ),
  };
}
