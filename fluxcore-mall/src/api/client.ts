import axios, { type AxiosAdapter } from "axios";

const prefix = "/api/mall/";
type Failure =
  | "login"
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
  ) {
    // Only resource segments are accepted. Never interpret user input as a URL.
    if (!path.split("/").every((segment) => /^[a-zA-Z0-9_-]+$/.test(segment))) {
      throw new RequestFailure("path");
    }
    try {
      const token = bearer?.();
      const response = await client.request<T>({
        headers: token ? { Authorization: "Bearer " + token } : {},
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
      const kind =
        status === 404
          ? "missing"
          : status === 503
            ? "unavailable"
            : status === 429
              ? "limited"
              : status === 401
                ? "login"
                : status === 403
                  ? "forbidden"
                  : error.code === "ECONNABORTED" || error.code === "ETIMEDOUT"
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
      );
    }
  };
}
