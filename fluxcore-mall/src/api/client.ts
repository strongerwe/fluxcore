import axios, { type AxiosAdapter } from "axios";

const prefix = "/api/mall/";
type Failure =
  | "login"
  | "conflict"
  | "invalid"
  | "forbidden"
  | "timeout"
  | "network"
  | "path"
  | "unavailable"
  | "missing"
  | "http"
  | "limited";
export class RequestFailure extends Error {
  constructor(
    readonly kind: Failure,
    readonly traceId?: string,
    readonly retryAfter?: number,
    readonly code?: string,
    readonly relatedOrderNo?: string,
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
        ...(method === "GET" || method === "DELETE"
          ? { params: data }
          : { data }),
      });
      return {
        status: response.status,
        data: response.data,
        serverDate: response.headers["date"] as string | undefined,
        traceId: response.headers["x-trace-id"] as string | undefined,
      };
    } catch (error) {
      if (!axios.isAxiosError(error)) throw new RequestFailure("network");
      const status = error.response?.status;
      const kind =
        status === 409
          ? "conflict"
          : status === 400
            ? "invalid"
            : status === 404
              ? "missing"
              : status === 503
                ? "unavailable"
                : status === 429
                  ? "limited"
                  : status === 401
                    ? "login"
                    : status === 403
                      ? "forbidden"
                      : error.code === "ECONNABORTED" ||
                          error.code === "ETIMEDOUT"
                        ? "timeout"
                        : "network";
      throw new RequestFailure(
        kind,
        /^[a-zA-Z0-9_-]{1,64}$/.test(
          error.response?.headers["x-trace-id"] ?? "",
        )
          ? error.response?.headers["x-trace-id"]
          : undefined,
        Number(error.response?.headers["retry-after"]) || undefined,
        error.response?.data?.code,
        error.response?.data?.relatedOrderNo,
      );
    }
  };
}
