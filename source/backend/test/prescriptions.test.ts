import { afterEach, describe, expect, it, vi } from "vitest";
import { buildApp } from "../src/app.js";
import type { AppConfig } from "../src/config.js";
import type { PrescriptionRecognitionService } from "../src/services/prescription.js";

const apps: Awaited<ReturnType<typeof buildApp>>[] = [];

const config: AppConfig = {
  port: 8080,
  host: "127.0.0.1",
  firebaseProjectId: "demo-yaksok",
  testAccountUids: new Set(["allowed-user"]),
  geminiApiKey: undefined,
  geminiModel: "test-model",
  geminiTimeoutMs: 1_000,
};

async function createApp(service: PrescriptionRecognitionService) {
  const app = await buildApp({
    config,
    logger: false,
    tokenVerifier: {
      verifyIdToken: vi.fn().mockResolvedValue({ uid: "allowed-user" }),
    },
    prescriptionRecognitionService: service,
  });
  apps.push(app);
  return app;
}

async function multipartPayload(
  bytes: Uint8Array,
  type: string,
  fieldName = "images",
) {
  const form = new FormData();
  form.append(fieldName, new Blob([bytes], { type }), "prescription");
  const request = new Request("http://localhost/upload", {
    method: "POST",
    body: form,
  });
  return {
    headers: Object.fromEntries(request.headers.entries()),
    payload: Buffer.from(await request.arrayBuffer()),
  };
}

afterEach(async () => {
  await Promise.all(apps.splice(0).map((app) => app.close()));
});

describe("POST /v1/prescriptions/recognize", () => {
  it("requires Firebase authentication", async () => {
    const service = { recognize: vi.fn() };
    const app = await createApp(service);

    const response = await app.inject({
      method: "POST",
      url: "/v1/prescriptions/recognize",
    });

    expect(response.statusCode).toBe(401);
    expect(service.recognize).not.toHaveBeenCalled();
  });

  it("recognizes a valid PNG image", async () => {
    const service: PrescriptionRecognitionService = {
      recognize: vi.fn().mockResolvedValue([
        {
          name: "메트포르민",
          dosageAmount: "500",
          dosageUnit: "mg",
          timing: "아침 식후",
        },
      ]),
    };
    const app = await createApp(service);
    const multipart = await multipartPayload(
      new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
      "image/png",
    );

    const response = await app.inject({
      method: "POST",
      url: "/v1/prescriptions/recognize",
      headers: {
        ...multipart.headers,
        authorization: "Bearer valid",
      },
      payload: multipart.payload,
    });

    expect(response.statusCode).toBe(200);
    expect(response.json().medications).toEqual([
      {
        name: "메트포르민",
        dosageAmount: "500",
        dosageUnit: "mg",
        timing: "아침 식후",
      },
    ]);
    expect(service.recognize).toHaveBeenCalledOnce();
  });

  it("rejects content that is not a real JPEG or PNG", async () => {
    const service = { recognize: vi.fn() };
    const app = await createApp(service);
    const multipart = await multipartPayload(
      new TextEncoder().encode("not-an-image"),
      "image/png",
    );

    const response = await app.inject({
      method: "POST",
      url: "/v1/prescriptions/recognize",
      headers: {
        ...multipart.headers,
        authorization: "Bearer valid",
      },
      payload: multipart.payload,
    });

    expect(response.statusCode).toBe(415);
    expect(response.json().code).toBe("UNSUPPORTED_IMAGE_TYPE");
    expect(service.recognize).not.toHaveBeenCalled();
  });

  it("requires the multipart field name images", async () => {
    const service = { recognize: vi.fn() };
    const app = await createApp(service);
    const multipart = await multipartPayload(
      new Uint8Array([0xff, 0xd8, 0xff]),
      "image/jpeg",
      "file",
    );

    const response = await app.inject({
      method: "POST",
      url: "/v1/prescriptions/recognize",
      headers: {
        ...multipart.headers,
        authorization: "Bearer valid",
      },
      payload: multipart.payload,
    });

    expect(response.statusCode).toBe(400);
    expect(response.json().code).toBe("INVALID_IMAGE_FIELD");
  });
});
