import { expect, it } from "vitest";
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
