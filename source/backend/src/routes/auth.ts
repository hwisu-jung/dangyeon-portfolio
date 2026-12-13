import type { FastifyInstance } from "fastify";

export async function registerAuthRoute(app: FastifyInstance): Promise<void> {
  app.get(
    "/v1/auth/check",
    {
      preHandler: app.authenticateTestUser,
    },
    async (request) => ({
      authenticated: true,
      uid: request.authUser?.uid,
    }),
  );
}
