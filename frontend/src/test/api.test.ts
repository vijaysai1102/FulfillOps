import { describe, expect, it } from "vitest";
import { ApiError, api, query, readSession, storeSession } from "../lib/api";
import { fakeApi, sessionWith } from "./fakeApi";

const renewedSession = { ...sessionWith(), accessToken: "access-2", refreshToken: "refresh-2" };

describe("api client", () => {
  it("shares one refresh between parallel requests and repeats them", async () => {
    storeSession(sessionWith());
    const requests = fakeApi({
      "GET /orders": ({ headers }) => (headers.Authorization === "Bearer access-2" ? { body: "ok" } : { status: 401, body: {} }),
      "POST /auth/refresh": () => ({ body: renewedSession }),
    });
    await expect(Promise.all([api("/orders"), api("/orders"), api("/orders")])).resolves.toEqual(["ok", "ok", "ok"]);
    expect(requests.filter((request) => request.path === "/auth/refresh")).toHaveLength(1);
    expect(readSession()?.refreshToken).toBe("refresh-2");
  });

  it("ends the session when the refresh token is refused", async () => {
    storeSession(sessionWith());
    fakeApi({ "GET /orders": () => ({ status: 401, body: {} }), "POST /auth/refresh": () => ({ status: 401, body: { code: "INVALID_REFRESH_TOKEN" } }) });
    await expect(api("/orders")).rejects.toBeInstanceOf(ApiError);
    expect(readSession()).toBeNull();
  });

  it("keeps the session when the refresh fails for another reason", async () => {
    storeSession(sessionWith());
    fakeApi({ "GET /orders": () => ({ status: 401, body: {} }), "POST /auth/refresh": () => ({ status: 503, body: {} }) });
    await expect(api("/orders")).rejects.toMatchObject({ status: 503 });
    expect(readSession()).not.toBeNull();
  });

  it("exposes field errors and the correlation ID", async () => {
    fakeApi({ "POST /products": () => ({ status: 400, body: { code: "VALIDATION_FAILED", message: "Invalid", fieldErrors: { price: "too low" }, correlationId: "trace-1" } }) });
    await expect(api("/products", { method: "POST", body: {} })).rejects.toMatchObject({ code: "VALIDATION_FAILED", fieldErrors: { price: "too low" }, correlationId: "trace-1" });
  });

  it("leaves empty filters out of the query string", () => {
    expect(query({ search: "", page: 0, status: undefined, lowStock: true })).toBe("?page=0&lowStock=true");
  });
});
