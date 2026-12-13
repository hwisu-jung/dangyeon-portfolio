import type { FastifyInstance } from "fastify";

export async function registerHealthRoute(app: FastifyInstance): Promise<void> {
  app.get(
    "/health",
    {
      schema: {
        response: {
          200: {
            type: "object",
            additionalProperties: false,
            required: ["status", "service", "timestamp"],
            properties: {
              status: { type: "string", const: "ok" },
              service: { type: "string", const: "yaksok-backend" },
              timestamp: { type: "string", format: "date-time" },
            },
          },
        },
      },
    },
    async () => ({
      status: "ok" as const,
      service: "yaksok-backend" as const,
      timestamp: new Date().toISOString(),
    }),
  );
}
