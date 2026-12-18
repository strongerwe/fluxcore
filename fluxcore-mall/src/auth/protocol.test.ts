import { afterEach, beforeEach, expect, it, vi } from "vitest";
import {
  endSession,
  confirmed,
  exchange,
  logoutKey,
  targetPath,
} from "./protocol";
import { identity } from "./session";
const store = new Map<string, string>();
beforeEach(() => {
  vi.stubGlobal("sessionStorage", {
    getItem: (k: string) => store.get(k),
    removeItem: (k: string) => store.delete(k),
  });
  vi.stubGlobal("fetch", vi.fn());
});
afterEach(() => {
  store.clear();
  vi.unstubAllGlobals();
});
it.each([
  "state=s",
  "state=wrong&code=1",
  "state=s&code=1&error=x",
  "state=s&code=1&code=2",
  "state=s&state=s&code=1",
  "state=s&error=denied",
  "state=s&code=1&access_token=x",
])("无效回调消费事务且禁止换码 %s", async (query) => {
  store.set(
    "mall.login",
    JSON.stringify({
      state: "s",
      created: Date.now(),
      nonce: "n",
      verifier: "v",
    }),
  );
  await expect(exchange(new URLSearchParams(query))).rejects.toThrow();
  expect(store.size).toBe(0);
  expect(fetch).not.toHaveBeenCalled();
});
it("注销状态必须独立、未过期且只能消费一次", () => {
  const params = new URLSearchParams("state=x");
  for (const age of [300001, 0]) {
    store.set(
      logoutKey,
      JSON.stringify({ state: "x", created: Date.now() - age }),
    );
    expect(confirmed(params)).toBe(age === 0);
    expect(confirmed(params)).toBe(false);
  }
});
it("限制回跳并核对消费者身份", () => {
  for (const url of [
    "//example.com",
    "/auth/callback",
    "https://example.com",
    "/system/staff?redirect=evil",
  ])
    expect(targetPath(url)).toBe("/");
  expect(targetPath("/system/staff")).toBe("/");
  expect(targetPath("/#categories")).toBe("/#categories");
  const data = {
    id: "2",
    displayName: "测试",
    login: "staff",
    role: "ADMIN",
    extra: "secret",
  };
  expect(() => identity(data, "staff:2")).toThrow();
  expect(() => identity(data, "customer:3")).toThrow();
  expect(identity(data, "customer:2")).not.toHaveProperty("extra");
});

it.each([204, 200, 401, 503])(
  "退出只在 204 时确认成功，状态 %s",
  async (status) => {
    vi.stubGlobal("location", { origin: "http://127.0.0.1:5173" });
    vi.mocked(fetch).mockResolvedValue(new Response(null, { status }));
    expect(await endSession("example")).toBe(status === 204);
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(fetch).toHaveBeenCalledWith(
      "http://[::1]:18081/mall/connect/logout/session",
      expect.objectContaining({
        method: "POST",
        credentials: "omit",
        redirect: "error",
        headers: { Authorization: "Bearer example" },
      }),
    );
    expect(store.size).toBe(0);
  },
);
it("非 Mall 来源不得发起会话退出", async () => {
  vi.stubGlobal("location", { origin: "http://127.0.0.1:5175" });
  await expect(endSession("example")).rejects.toThrow();
  expect(fetch).not.toHaveBeenCalled();
});
