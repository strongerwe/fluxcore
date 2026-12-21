import { expect, it, vi } from "vitest";
import { createMemoryHistory } from "vue-router";
import { makeRouter } from "./index";
it("首页、未知地址与返回", async () => {
  const router = makeRouter(createMemoryHistory());
  for (const [path, name] of [
    ["/", "home"],
    ["/missing/item", "missing"],
    ["/", "home"],
  ]) {
    await router.push(path!);
    expect(router.currentRoute.value.name).toBe(name);
  }
});

it("关闭支付时保留交易中心订单查询，支付深链不可达", async () => {
  vi.stubEnv("VITE_ORDER_LOCAL", "true");
  vi.stubEnv("VITE_PAYMENT_LOCAL", "false");
  vi.resetModules();
  try {
    const { makeRouter } = await import("./index");
    const router = makeRouter(createMemoryHistory(), true);
    expect(router.resolve("/trade/payments").name).toBe("missing");
    expect(router.resolve("/trade/orders").matched[0]?.path).toBe(
      "/trade/orders",
    );
  } finally {
    vi.unstubAllEnvs();
    vi.resetModules();
  }
});
