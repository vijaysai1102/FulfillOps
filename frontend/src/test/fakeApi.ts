import { vi } from "vitest";
import type { Permission, Session } from "../lib/types";

export interface RecordedRequest { method: string; path: string; body: unknown; headers: Record<string, string> }
type Reply = { status?: number; body?: unknown };
type Handler = (request: RecordedRequest) => Reply;

/** Replaces fetch. Routes are "METHOD /path" without the query string. Unknown routes fail loudly. */
export function fakeApi(routes: Record<string, Handler>) {
  const requests: RecordedRequest[] = [];
  vi.stubGlobal("fetch", vi.fn(async (url: string, init: RequestInit = {}) => {
    const request = {
      method: init.method ?? "GET", path: url.replace("/api/v1", ""), headers: init.headers as Record<string, string>,
      body: init.body ? JSON.parse(String(init.body)) : undefined,
    };
    requests.push(request);
    const handler = routes[`${request.method} ${request.path.split("?")[0]}`];
    const { status = 200, body } = handler ? handler(request) : { status: 501, body: { message: `No fake for ${request.method} ${request.path}` } };
    return new Response(status === 204 ? null : JSON.stringify(body), { status });
  }));
  return requests;
}

export const page = <T,>(items: T[], totalItems = items.length) => ({ items, page: 0, size: 15, totalItems, totalPages: Math.ceil(totalItems / 15) });

export function sessionWith(...permissions: Permission[]): Session {
  return {
    accessToken: "access-1", refreshToken: "refresh-1",
    user: { id: "user-1", email: "avery@test.example", fullName: "Avery Morgan", enabled: true, roles: ["OPERATIONS_ADMIN"], permissions, createdAt: "2026-01-01T00:00:00Z" },
  };
}
