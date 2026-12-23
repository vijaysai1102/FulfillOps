import type { Session } from "./types";

const SESSION_KEY = "fulfillops.session";
const HTTP_UNAUTHORIZED = 401;
const HTTP_NO_CONTENT = 204;

export class ApiError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    message: string,
    readonly fieldErrors: Record<string, string> = {},
    readonly correlationId?: string,
  ) {
    super(message);
  }
}

type SessionListener = (session: Session | null) => void;
const listeners = new Set<SessionListener>();
let refreshInProgress: Promise<Session> | null = null;

/** Kept per tab: refresh tokens rotate, so two tabs sharing one would sign each other out. */
export function readSession(): Session | null {
  const stored = sessionStorage.getItem(SESSION_KEY);
  return stored ? (JSON.parse(stored) as Session) : null;
}

export function storeSession(session: Session | null) {
  if (session) sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
  else sessionStorage.removeItem(SESSION_KEY);
  listeners.forEach((listener) => listener(session));
}

export function onSessionChange(listener: SessionListener) {
  listeners.add(listener);
  return () => void listeners.delete(listener);
}

interface RequestOptions {
  method?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  body?: unknown;
  headers?: Record<string, string>;
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const session = readSession();
  const response = await send(path, options, session?.accessToken);
  if (response.status === HTTP_UNAUTHORIZED && session) {
    const renewed = await renewSession(session);
    return parse<T>(await send(path, options, renewed.accessToken));
  }
  return parse<T>(response);
}

export function login(email: string, password: string) {
  return publicPost<Session>("/auth/login", { email, password });
}

export function register(email: string, password: string, fullName: string) {
  return publicPost("/auth/register", { email, password, fullName });
}

export async function logout() {
  const session = readSession();
  storeSession(null);
  // The local session is already gone. A failed call only leaves a token that expires on its own.
  if (session) await publicPost("/auth/logout", { refreshToken: session.refreshToken }).catch(() => undefined);
}

export function query(parameters: Record<string, string | number | boolean | undefined | null>) {
  const search = new URLSearchParams();
  Object.entries(parameters).forEach(([name, value]) => {
    if (value !== undefined && value !== null && value !== "") search.set(name, String(value));
  });
  const text = search.toString();
  return text ? `?${text}` : "";
}

async function publicPost<T>(path: string, body: unknown): Promise<T> {
  return parse<T>(await send(path, { method: "POST", body }));
}

/** Parallel requests that all get 401 must share one refresh, because each refresh token works only once. */
function renewSession(expired: Session): Promise<Session> {
  refreshInProgress ??= publicPost<Session>("/auth/refresh", { refreshToken: expired.refreshToken })
    .then((renewed) => {
      storeSession(renewed);
      return renewed;
    })
    .catch((error: unknown) => {
      if (error instanceof ApiError && error.status === HTTP_UNAUTHORIZED) storeSession(null);
      throw error;
    })
    .finally(() => {
      refreshInProgress = null;
    });
  return refreshInProgress;
}

async function send(path: string, { method = "GET", body, headers }: RequestOptions, accessToken?: string) {
  try {
    return await fetch(`/api/v1${path}`, {
      method,
      headers: {
        ...(body === undefined ? {} : { "Content-Type": "application/json" }),
        ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
        ...headers,
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "NETWORK_ERROR", "The server cannot be reached. Check your connection and try again.");
  }
}

async function parse<T>(response: Response): Promise<T> {
  if (response.status === HTTP_NO_CONTENT) return undefined as T;
  const body = await response.json().catch(() => null);
  if (!response.ok) {
    throw new ApiError(
      response.status,
      body?.code ?? "UNKNOWN",
      body?.message ?? `The request failed with status ${response.status}`,
      body?.fieldErrors,
      body?.correlationId,
    );
  }
  return body as T;
}
