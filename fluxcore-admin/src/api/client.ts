import axios, { type AxiosAdapter } from "axios";

const prefix = "/api/admin/";
type Failure = "login" | "forbidden" | "timeout" | "network" | "path";
export class RequestFailure extends Error {
  constructor(
    readonly kind: Failure,
    readonly traceId?: string,
  ) {
    super(kind);
  }
}

export function createClient(adapter?: AxiosAdapter) {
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
      const response = await client.request<T>({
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
        status === 401
          ? "login"
          : status === 403
            ? "forbidden"
            : error.code === "ECONNABORTED" || error.code === "ETIMEDOUT"
              ? "timeout"
              : "network";
      throw new RequestFailure(kind, error.response?.headers["x-trace-id"]);
    }
  };
}
