import { applicationDefault, getApps, initializeApp } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import type {
  FastifyInstance,
  FastifyReply,
  FastifyRequest,
} from "fastify";
import type { AppConfig } from "../config.js";
import type {
  AuthenticatedUser,
  FirebaseTokenVerifier,
} from "../types/auth.js";

declare module "fastify" {
  interface FastifyRequest {
    authUser: AuthenticatedUser | null;
  }

  interface FastifyInstance {
    authenticateTestUser(
      request: FastifyRequest,
      reply: FastifyReply,
    ): Promise<void>;
  }
}

function createFirebaseTokenVerifier(projectId: string): FirebaseTokenVerifier {
  const appName = "yaksok-backend";
  const existingApp = getApps().find((app) => app.name === appName);
  const firebaseApp =
    existingApp ??
    initializeApp(
      {
        credential: applicationDefault(),
        projectId,
      },
      appName,
    );

  const auth = getAuth(firebaseApp);

  return {
    async verifyIdToken(idToken) {
      const decoded = await auth.verifyIdToken(idToken);
      return {
        uid: decoded.uid,
        signInProvider: decoded.firebase.sign_in_provider,
        ...(decoded.email ? { email: decoded.email } : {}),
      };
    },
  };
}

function sendAuthError(
  reply: FastifyReply,
  statusCode: 401 | 403,
  code: "AUTH_REQUIRED" | "INVALID_TOKEN" | "TEST_ACCOUNT_ONLY",
  message: string,
): void {
  void reply.code(statusCode).send({ code, message });
}

export interface FirebaseAuthPluginOptions {
  config: AppConfig;
  tokenVerifier?: FirebaseTokenVerifier;
}

export async function registerFirebaseAuth(
  app: FastifyInstance,
  options: FirebaseAuthPluginOptions,
): Promise<void> {
  const verifier =
    options.tokenVerifier ??
    createFirebaseTokenVerifier(options.config.firebaseProjectId);

  app.decorateRequest("authUser", null);
  app.decorate(
    "authenticateTestUser",
    async (request: FastifyRequest, reply: FastifyReply) => {
      const authorization = request.headers.authorization;

      if (!authorization?.startsWith("Bearer ")) {
        sendAuthError(reply, 401, "AUTH_REQUIRED", "로그인이 필요합니다.");
        return;
      }

      const idToken = authorization.slice("Bearer ".length).trim();
      if (!idToken) {
        sendAuthError(reply, 401, "AUTH_REQUIRED", "로그인이 필요합니다.");
        return;
      }

      let user: AuthenticatedUser;
      try {
        user = await verifier.verifyIdToken(idToken);
      } catch (error) {
        request.log.warn("Firebase ID token verification failed");
        sendAuthError(
          reply,
          401,
          "INVALID_TOKEN",
          "로그인 정보가 유효하지 않습니다.",
        );
        return;
      }

      if (!options.config.testAccountUids.has(user.uid)) {
        sendAuthError(
          reply,
          403,
          "TEST_ACCOUNT_ONLY",
          "현재 테스트 계정만 사용할 수 있습니다.",
        );
        return;
      }

      request.authUser = user;
    },
  );
}
