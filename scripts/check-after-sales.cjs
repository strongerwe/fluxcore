const { chromium } = require("playwright"),
  fs = require("fs"),
  assert = require("node:assert/strict");

assert.equal(process.env.FLUXCORE_SALE_TEST, "isolated");
const order = process.env.FLUXCORE_TEST_ORDER;
assert(/^FC[A-F0-9]{32}$/.test(order));
(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  let p,
    errors = [];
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
        console.log(path.replace(/(?:AS|FC)[A-F0-9]{32}/g, "{no}"), r.status());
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
    await p
      .getByText(admin ? "运营工作台" : "买家", { exact: true })
      .first()
      .waitFor();
    return p;
  }
  const button = (pg, name) =>
    pg.locator(".sales").getByRole("button", { name, exact: true });
  async function click(pg, name) {
    p = pg;
    await button(pg, name).click();
  }
  async function decide(pg, name) {
    await click(pg, name);
    await click(pg, "确认" + name);
  }
  try {
    const m = await login("test_buyer", false);
    await m.setViewportSize({ width: 375, height: 850 });
    await m.locator("button.member").click();
    await m.locator('a[href="/orders"]').first().click();
    await m
      .locator('a[href="/orders/' + order + '"]')
      .first()
      .click();
    await m.locator(".sales").waitFor();
    await m
      .locator(".sales button")
      .filter({ hasText: "申请退货退款" })
      .click();
    assert(
      (await m
        .locator(".sales dialog button:focus")
        .getByText("取消")
        .count()) ||
        (await m.locator(".sales dialog button:focus").innerText()) === "取消",
    );
    await m.keyboard.press("Escape");
    assert(
      (await m.locator(".sales button:focus").innerText()).includes(
        "申请退货退款",
      ),
    );
    await m
      .locator(".sales button")
      .filter({ hasText: "申请退货退款" })
      .click();
    await m.locator(".sales select").selectOption("OTHER");
    let count = 0;
    await m.route("**/orders/*/after-sales", async (route) => {
      if (route.request().method() !== "POST") return route.continue();
      count++;
      const res = await route.fetch({ maxRetries: 0 });
      console.log("lost response", res.status());
      await route.abort();
    });
    await click(m, "确认申请");
    await m.getByText(/结果待确认/).waitFor();
    await click(m, "核查原请求");
    await button(m, "撤回申请").waitFor();
    assert.equal(count, 1);
    await m.waitForURL("**/after-sales/AS*");
    const id = m.url().split("/").pop();
    const a = await login("test_admin");
    await a.locator('main a[href="/trade/after-sales"]').first().click();
    await a
      .locator('nav[aria-label="业务中心"] a')
      .filter({ hasText: "交易中心" })
      .click();
    await a.locator('aside a[href="/trade/after-sales"]').click();
    await a.setViewportSize({ width: 375, height: 860 });
    await a.getByRole("button", { name: "后台导航" }).click();
    await a.locator('dialog a[href="/trade/after-sales"]').click();
    await a.locator(".record").filter({ hasText: id }).click();
    await decide(a, "审核通过");
    await a.locator(".summary").filter({ hasText: "待寄回" }).waitFor();
    await click(m, "刷新进度");
    await click(m, "登记寄回");
    await m.locator(".sales input").fill("aB-" + Date.now());
    await click(m, "确认登记寄回");
    await m.locator(".summary").filter({ hasText: "待验收" }).waitFor();
    await click(a, "刷新进度");
    await decide(a, "验收通过");
    await a
      .locator(".summary")
      .filter({ hasText: "售后完成" })
      .waitFor({ timeout: 20000 });
    await click(m, "刷新进度");
    await m.locator(".summary").filter({ hasText: "模拟退款已到账" }).waitFor();
    for (p of [a, m])
      for (const width of [360, 375, 768, 1440]) {
        await p.setViewportSize({ width, height: 850 });
        assert.equal(
          await p.evaluate(() => document.documentElement.scrollWidth),
          width,
        );
      }
    assert.deepEqual(errors, []);
    console.log("completed");
  } catch (e) {
    console.log(e.message.slice(0, 350), new URL(p.url()).pathname);
    process.exitCode = 1;
  } finally {
    await browser.close();
  }
})();
