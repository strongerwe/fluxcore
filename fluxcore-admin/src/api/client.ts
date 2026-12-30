import axios, { type AxiosAdapter } from "axios";

const prefix = "/api/admin/";
type Failure =
  | "login"
  | "forbidden"
  | "timeout"
  | "network"
  | "path"
  | "conflict"
  | "unavailable"
  | "limited"
  | "http";
const failures: Partial<Record<number, Failure>> = {
  401: "login",
  403: "forbidden",
  409: "conflict",
  429: "limited",
  503: "unavailable",
};
export class RequestFailure extends Error {
  constructor(
    readonly kind: Failure,
    readonly traceId?: string,
    readonly status?: number,
    readonly code?: string,
    readonly retryAfter?: number,
  ) {
    super(kind);
  }
}

export function createClient(adapter?: AxiosAdapter, bearer?: () => string) {
  const client = axios.create({ timeout: 10000, adapter });
  return async function request<T>(
    path: string,
    method: "GET" | "POST" | "PUT" | "PATCH" | "DELETE" = "GET",
    data?: unknown,
    key?: string,
  ) {
    // Only resource segments are accepted. Never interpret user input as a URL.
    if (!path.split("/").every((segment) => /^[a-zA-Z0-9_-]+$/.test(segment))) {
      throw new RequestFailure("path");
    }
    try {
      const token = bearer?.();
      const response = await client.request<T>({
        headers: token
          ? {
              Authorization: "Bearer " + token,
              ...(key ? { "Idempotency-Key": key } : {}),
            }
          : {},
        url: prefix + path,
        method,
        ...(method === "GET" ? { params: data } : { data }),
      });
      return {
        data: response.data,
        traceId: response.headers["x-trace-id"] as string | undefined,
      };
    } catch (error) {
      if (!axios.isAxiosError(error)) throw new RequestFailure("network");
      const status = error.response?.status;
      const kind = status
        ? (failures[status] ?? "http")
        : error.code === "ECONNABORTED" || error.code === "ETIMEDOUT"
          ? "timeout"
          : "network";
      const body = error.response?.data;
      const trace = error.response?.headers["x-trace-id"] ?? body?.traceId;
      const retry = Number(error.response?.headers["retry-after"]);
      throw new RequestFailure(
        kind,
        typeof trace === "string" && /^[a-zA-Z0-9_-]{1,64}$/.test(trace)
          ? trace
          : undefined,
        status,
        typeof body?.code === "string" && /^[A-Z_]{1,48}$/.test(body.code)
          ? body.code
          : undefined,
        Number.isSafeInteger(retry) && retry >= 0 ? retry : undefined,
      );
    }
  };
}
