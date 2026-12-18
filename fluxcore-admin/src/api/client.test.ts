import { expect, it, vi } from "vitest";
import { AxiosError, type AxiosAdapter } from "axios";
import { createClient } from "./client";
it("请求限于本端并透传追踪标识", async () => {
  const adapter: AxiosAdapter = async (config) => ({
    config,
    status: 200,
    statusText: "OK",
    data: config.url,
    headers: { "x-trace-id": "abc" },
  });
  expect(await createClient(adapter)("orders/42")).toEqual({
    data: "/api/admin/orders/42",
    traceId: "abc",
  });
});
it.each([
  "/api/admin/orders",
  "/api/mall/orders",
  "/internal/x",
  "../orders",
  "//evil.test",
  "https://evil.test",
  "%2e%2e/orders",
  "a/../b",
  "a\\b",
  "",
])("拒绝非法路径 %s", async (path) => {
  const adapter = vi.fn();
  await expect(createClient(adapter)(path)).rejects.toMatchObject({
    kind: "path",
  });
  expect(adapter).not.toHaveBeenCalled();
});
it.each([
  [401, "login"],
  [403, "forbidden"],
  [0, "timeout"],
  [500, "http"],
  [409, "conflict"],
  [503, "unavailable"],
  [429, "limited"],
] as const)("区分失败 %s 并禁止写入重试", async (status, kind) => {
  const adapter = vi.fn<AxiosAdapter>(async (config) => {
    throw new AxiosError(
      "SECRET",
      status ? "ERR_BAD_RESPONSE" : "ECONNABORTED",
      config,
      undefined,
      {
        status,
        statusText: "",
        headers: { "x-trace-id": "abc" },
        config,
        data: "SECRET",
      },
    );
  });
  const error = await createClient(adapter)("orders", "POST", {
    token: "SECRET",
  }).catch((e) => e);
  expect(error).toMatchObject({ kind, traceId: "abc" });
  expect(JSON.stringify(error)).not.toContain("SECRET");
  expect(adapter).toHaveBeenCalledTimes(1);
});
