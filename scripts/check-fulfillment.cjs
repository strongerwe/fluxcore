const { chromium } = require("playwright"),
  fs = require("fs"),
  assert = require("node:assert/strict");

assert.equal(process.env.FLUXCORE_FULFILLMENT_TEST, "isolated");
const order = process.env.FLUXCORE_TEST_ORDER;
assert(/^FC[A-F0-9]{32}$/.test(order));
const lose = process.env.FLUXCORE_DROP_RESPONSE === "true";
(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  let p,
    errors = [],
    writes = 0;
  const btn = (name) => p.getByRole("button", { name, exact: true }),
    see = (name) => p.getByText(name, { exact: true }).first().waitFor();
  async function login(name, admin = true) {
    p = await browser.newPage({ viewport: { width: 1360, height: 850 } });
    p.setDefaultTimeout(6500);
    p.on("pageerror", (e) => errors.push(e.name));
    p.on("response", (r) => {
      const path = new URL(r.url()).pathname;
      if (
        path.includes("/api/") &&
        (r.status() >= 400 || r.request().method() === "POST")
      )
        console.log(path.replace(/FC[A-F0-9]{32}/g, "{no}"), r.status());
      if (/\/(ship|receive)$/.test(path)) writes++;
    });
    await p.goto("http://127.0.0.1:" + (admin ? 8174 : 8173));
    if (admin) await p.getByText("前往认证中心登录").click();
    else await p.locator("button.member").click();
    await p.waitForURL(
      (u) =>
        u.origin === "http://[::1]:31081" &&
        u.pathname === (admin ? "/login" : "/mall/login"),
    );
    await p.fill("#username", name);
    await p.fill(
      "#password",
      fs.readFileSync(process.env.FLUXCORE_TEST_PASSWORD_FILE, "utf8"),
    );
    await p.keyboard.press("Enter");
    if (admin)
      await p.locator('main a[href="/trade/fulfillments"]').first().click();
    else {
      await p.getByText("买家", { exact: true }).first().waitFor();
      await p.locator("button.member").click();
      await p.locator('a[href="/orders"]').first().click();
    }
  }
  const layout = async () => {
    for (const width of [375, 1360]) {
      await p.setViewportSize({ width, height: 860 });
      assert.equal(
        await p.evaluate(
          () => document.documentElement.scrollWidth - innerWidth,
        ),
        0,
      );
    }
  };
  try {
    await login("test_admin");
    await p.locator(".dispatch .row").first().waitFor();
    await layout();
    await p
      .locator('nav[aria-label="业务中心"] a')
      .filter({ hasText: "交易中心" })
      .click();
    await p.locator('aside a[href="/trade/fulfillments"]').click();
    await p.setViewportSize({ width: 375, height: 860 });
    await btn("后台导航").click();
    await p.locator('dialog a[href="/trade/fulfillments"]').click();
    await p.locator(".dispatch .row").filter({ hasText: order }).click();
    await btn("整单发货").click();
    await p.locator(".parcel select").selectOption("SF");
    const tracking = "SF" + Date.now();
    await p.locator(".parcel input").fill(tracking);
    await p.keyboard.press("Escape");
    await btn("整单发货").click();
    assert.equal(await p.locator(".parcel input").inputValue(), tracking);
    await layout();
    if (lose)
      await p.route("**/fulfillments/*/ship", async (route) => {
        const res = await route.fetch({ maxRetries: 0 });
        assert.equal(res.status(), 201);
        writes++;
        await route.abort("failed");
      });
    await btn("确认发货").click();
    if (lose) {
      await p.getByText(/发货结果待确认/).waitFor();
      assert.equal(await btn("整单发货").count(), 0);
      await btn("重新检查").click();
    } else await see("已记录模拟发货");
    await p.getByRole("heading", { name: "待收货", exact: true }).waitFor();
    const admin = p;
    await login("test_buyer", false);
    await btn("待收货").click();
    await p
      .locator("article")
      .filter({ hasText: order })
      .getByText("查看详情 →")
      .click();
    await btn("确认收货").click();
    await btn("暂不确认").click();
    await layout();
    assert.equal(writes, 1);
    if (lose)
      await p.route("**/orders/*/receive", async (route) => {
        const res = await route.fetch({ maxRetries: 0 });
        assert.equal(res.status(), 200);
        writes++;
        await route.abort("failed");
      });
    await btn("确认收货").click();
    await btn("已收货").click();
    if (lose) {
      await p.getByText(/收货结果待确认/).waitFor();
      assert.equal(await btn("确认收货").count(), 0);
      await btn("重新检查").click();
    }
    await p.getByRole("heading", { name: "已完成", exact: true }).waitFor();
    await p.getByText("我的订单 →").click();
    await p
      .locator('button[aria-pressed="true"]')
      .filter({ hasText: "待收货" })
      .waitFor();
    p = admin;
    await btn("重新检查").click();
    await p.getByRole("heading", { name: "已完成", exact: true }).waitFor();
    await login("test_read");
    await p.locator(".dispatch .row").first().click();
    await p.getByRole("heading", { name: "待发货", exact: true }).waitFor();
    assert.equal(await btn("整单发货").count(), 0);
    assert.equal(writes, 2);
    assert.deepEqual(errors, []);
    console.log("OK");
  } catch (e) {
    console.error(e.name, errors, p && new URL(p.url()).pathname);
    process.exitCode = 1;
  } finally {
    await browser.close();
  }
})();
