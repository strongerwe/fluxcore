const { chromium } = require("playwright"),
  fs = require("node:fs"),
  assert = require("node:assert/strict");
const buyer = process.env.FLUXCORE_SEARCH_BUYER;
assert(/^mall_[a-f0-9]{8}$/.test(buyer));
async function run() {
  const browser = await chromium.launch({
    channel: "chrome",
    headless: true,
    args: ["--no-proxy-server"],
  });
  try {
    for (const admin of [false, true]) {
      const p = await browser.newPage({
        viewport: { width: 1440, height: 880 },
      });
      const url = "http://127.0.0.1:" + (admin ? "5174" : "5173") + "/";
      p.setDefaultTimeout(8500);
      const btn = (name) =>
        p.getByRole("button", { name, exact: true }).first();
      const errors = [];
      p.on("pageerror", (e) => errors.push(e.name));
      async function layout() {
        for (const width of [375, 1440]) {
          await p.setViewportSize({ width, height: 870 });
          assert.equal(
            await p.evaluate(
              () => document.documentElement.scrollWidth - innerWidth,
            ),
            0,
          );
        }
      }
      await p.goto(url);
      if (admin) await p.getByText("前往认证中心登录").click();
      else {
        await p.getByRole("link", { name: "全部商品" }).first().click();
        await p.getByLabel("商品名称", { exact: true }).fill("手环");
        await p.keyboard.press("Enter");
        await p.getByText("小米手环", { exact: true }).first().waitFor();
        const category = p.getByLabel("商品类目");
        const brand = p.getByLabel("商品品牌");
        const card = p
          .locator(".shop-cards a")
          .filter({ hasText: "小米手环" })
          .first();
        const [catName, brandName] = (
          await card.locator(":scope > small").innerText()
        ).split(" / ");
        await p.setViewportSize({ width: 375, height: 850 });
        await category.selectOption({ label: catName });
        await brand.selectOption({ label: brandName });
        await btn("应用筛选").click();
        await p.waitForURL(
          (u) =>
            u.searchParams.has("brandId") && u.searchParams.has("categoryId"),
        );
        await card.waitFor();
        await layout();
        await p
          .getByLabel("商品名称", { exact: true })
          .fill("不存在的商品BUG008");
        await p.keyboard.press("Enter");
        await p.getByText("没有找到相关商品").waitFor();
        assert.equal(
          await category.locator("option:checked").innerText(),
          catName,
        );
        assert.equal(
          await brand.locator("option:checked").innerText(),
          brandName,
        );
        await btn("清空筛选").click();
        await p.waitForURL(
          (u) =>
            !u.searchParams.has("brandId") && !u.searchParams.has("categoryId"),
        );
        assert.equal(await category.inputValue(), "");
        assert.equal(await brand.inputValue(), "");
        await p.getByLabel("商品名称", { exact: true }).fill("手环");
        await p.keyboard.press("Enter");
        await card.waitFor();
        await p.getByLabel("商品排序").selectOption("priceAsc");
        await btn("应用筛选").click();
        await p.waitForURL(/priceAsc/);
        await p.route("**/search/products?*", (r) =>
          r.fulfill({
            status: 503,
            json: { code: "DEPENDENCY_UNAVAILABLE", traceId: "test" },
          }),
        );
        await btn("搜索商品").click();
        await btn("使用基础名称查询").click();
        await p.getByText("小米手环", { exact: true }).first().waitFor();
        await p.unroute("**/search/products?*");
        await btn("返回全文搜索").click();
        await layout();
        await p.locator("button.member").click();
      }
      await p.waitForURL(
        (u) =>
          u.origin === "http://[::1]:18081" &&
          u.pathname === (admin ? "/login" : "/mall/login"),
      );
      await p.fill("#username", admin ? "local_admin" : buyer);
      await p.fill(
        "#password",
        fs
          .readFileSync(
            admin
              ? process.env.FLUXCORE_TEST_ADMIN_PASSWORD_FILE
              : process.env.FLUXCORE_TEST_BUYER_PASSWORD_FILE,
            "utf8",
          )
          .trim(),
      );
      await p.keyboard.press("Enter");
      await p.waitForURL(
        (u) =>
          u.origin === new URL(url).origin && !u.pathname.startsWith("/auth"),
      );
      if (admin) {
        await p.locator('.centers a[href="/trade/orders"]').first().click();
        await p
          .getByText(/已同步 \d+/)
          .first()
          .waitFor();
        await p.setViewportSize({ width: 375, height: 850 });
        await btn("后台导航").click();
        await p.locator('#admin-menu a[href="/trade/orders"]').first().click();
        await p.keyboard.press("Escape");
      } else {
        await p.locator("button.member").click();
        await p.getByRole("link", { name: "我的订单" }).first().click();
      }
      await p.setViewportSize({ width: 375, height: 850 });
      await btn("筛选状态与日期 · 默认最近 30 天").click();
      await p.getByRole("dialog", { name: "订单筛选" }).waitFor();
      await p.keyboard.press("Escape");
      await p
        .getByRole("dialog", { name: "订单筛选" })
        .waitFor({ state: "hidden" });
      await p.getByLabel("商品名称或订单号").fill("手环");
      await p.keyboard.press("Enter");
      const first = p.locator(".find-orders .hit").first();
      await first.waitFor();
      await layout();
      await btn("重置").click();
      // 先截留有结果的响应，重置后查询空结果，再释放旧响应。
      let release, captured;
      const gate = new Promise((resolve) => {
        release = resolve;
      });
      const pending = new Promise((resolve) => {
        captured = resolve;
      });
      const pattern = "**/search/orders?*";
      await p.route(
        pattern,
        async (route) => {
          const response = await route.fetch();
          captured();
          await gate;
          await route.fulfill({ response });
        },
        { times: 1 },
      );
      const field = p.getByLabel("商品名称或订单号");
      await field.fill("手环");
      await btn("搜索订单").click();
      await pending;
      await btn("重置").click();
      await field.fill("无此订单AC607");
      await btn("搜索订单").click();
      const empty = p.getByText(/没有匹配的订单/);
      await empty.waitFor();
      const finished = p.waitForEvent(
        "requestfinished",
        (r) => new URL(r.url()).searchParams.get("q") === "手环",
      );
      release();
      await finished;
      await p.evaluate(
        () =>
          new Promise((resolve) =>
            requestAnimationFrame(() => requestAnimationFrame(resolve)),
          ),
      );
      assert.equal(await first.count(), 0);
      assert.ok(await empty.isVisible());
      await btn("重置").click();
      await p.route("**/search/orders?*", (r) =>
        r.fulfill({
          status: 503,
          json: { code: "DEPENDENCY_UNAVAILABLE", traceId: "test" },
        }),
      );
      await btn("搜索订单").click();
      await p
        .getByText(/搜索暂不可用/)
        .first()
        .waitFor();
      await p.unroute("**/search/orders?*");
      await field.fill("手环");
      await btn("搜索订单").click();
      await first.click();
      if (!admin) await p.getByRole("heading", { name: "订单详情" }).waitFor();
      else await p.locator(".lookup article").first().waitFor();
      if (admin) {
        await p.route("**/search/orders?*", (r) =>
          r.fulfill({
            status: 403,
            json: { code: "FORBIDDEN", traceId: "test" },
          }),
        );
        await btn("搜索订单").click();
        await p.getByText("无订单查询权限", { exact: false }).first().waitFor();
        assert.equal(
          await p.locator(".find-orders .hit, .lookup article").count(),
          0,
        );
        assert.equal(await p.getByText(/已同步 [0-9]+/).count(), 0);
      }
      if (!admin) {
        await p.goBack();
        await first.waitFor();
        assert.equal(await field.inputValue(), "手环");
        await p.goForward();
        await p.getByRole("heading", { name: "订单详情" }).waitFor();
        await p.goBack();
        await first.waitFor();
        await p.locator("button.member").click();
        await btn("退出登录").click();
        await btn("确认退出").click();
        await p
          .locator("button.member")
          .filter({ hasText: "登录 / 注册" })
          .waitFor();
        assert.equal(await first.count(), 0);
        assert.equal(await field.count(), 0);
        // 可选的另一个空订单测试账号与主回归账号共用本地夹具密码。
        const second = process.env.FLUXCORE_SEARCH_EMPTY_BUYER;
        if (second) {
          assert.ok(second !== buyer && /^mall_[a-f0-9]{8}$/.test(second));
          await p.locator("button.member").click();
          await p.waitForURL("http://[::1]:18081/mall/login");
          await p.fill("#username", second);
          await p.fill(
            "#password",
            fs
              .readFileSync(
                process.env.FLUXCORE_TEST_BUYER_PASSWORD_FILE,
                "utf8",
              )
              .trim(),
          );
          await p.keyboard.press("Enter");
          await p.waitForURL(
            (u) =>
              u.origin === new URL(url).origin &&
              !u.pathname.startsWith("/auth"),
          );
          if (new URL(p.url()).pathname !== "/orders") {
            await p.locator("button.member").click();
            await p.getByRole("link", { name: "我的订单" }).first().click();
          }
          assert.equal(await field.inputValue(), "");
          await btn("搜索订单").click();
          await empty.waitFor();
          assert.equal(await first.count(), 0);
        }
      }
      assert.deepEqual(errors, []);
      console.log(
        admin ? "Admin" : "Mall",
        "search layout, navigation, late response, detail, session and 503 recovery passed",
      );
    }
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e.message.split("\n").slice(0, 4).join("\n"));
  process.exitCode = 1;
});
