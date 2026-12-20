const { chromium } = require("playwright"),
  fs = require("fs"),
  assert = require("node:assert/strict");
assert.equal(process.env.FLUXCORE_ORDER_TEST, "isolated");
const buyer = process.env.FLUXCORE_TEST_BUYER;
assert(/^day3_b[a-f0-9]{8}$/.test(buyer));
const read = (f) => fs.readFileSync(f, "utf8").trim();
const base = "http://127.0.0.1:",
  url = base + "5173/",
  admin = base + "5174/";
(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  let p = await browser.newPage(),
    errors = [],
    writes = 0;
  const btn = (t) => p.getByRole("button", { name: t, exact: true }),
    link = (t) => p.getByRole("link", { name: t, exact: true }).first(),
    see = (t) => p.getByText(t).first().waitFor();
  function setup() {
    p.setDefaultTimeout(8100);
    p.on("pageerror", (e) => errors.push(e.name));
    p.on("response", (r) => {
      if (r.status() >= 400 && r.url().includes("/api/"))
        console.log(new URL(r.url()).pathname, r.status());
    });
  }
  async function layout(name) {
    for (const width of [375, 768, 1440]) {
      await p.setViewportSize({ width, height: 860 });
      let extra = await p.evaluate(
        () => document.documentElement.scrollWidth - innerWidth,
      );
      assert.equal(extra, 0, name + " " + width);
    }
  }
  try {
    setup();
    await p.goto(url);
    await btn("购物车").click();
    await btn("登录后查看").click();
    await p.waitForURL(
      (u) => u.origin === "http://[::1]:18081" && u.pathname === "/mall/login",
    );
    await p.fill("#username", buyer);
    await p.fill("#password", read(process.env.FLUXCORE_TEST_PASSWORD_FILE));
    await p.keyboard.press("Enter");
    await p.waitForURL(url + "cart");
    await p.locator(".logo").click();
    await link("全部商品").click();
    await p.locator('a[href^="/products/"]').first().click();
    await btn("立即购买").click();
    await btn("更换地址").waitFor();
    await layout("checkout");
    await btn("更换地址").click();
    await p.keyboard.press("Escape");
    await p.route("**/api/mall/orders", async (route) => {
      if (route.request().method() !== "POST") return route.continue();
      writes++;
      const response = await route.fetch({ maxRetries: 0 });
      assert.equal(response.status(), 202);
      await route.abort("failed");
    });
    await see("核对测试");
    await p.getByRole("button", { name: /提交订单/ }).click();
    await see("已预占库存");
    assert.equal(writes, 1);
    const no = p.url().split("/").pop();
    await layout("detail");
    await p.reload();
    await see("已预占库存");
    await p.locator(".logo").click();
    await p.locator(".member").click();
    await link("我的订单").click();
    await see(no);
    await layout("orders");
    console.log("立即购买与响应丢失核对通过");
    await p.unroute("**/api/mall/orders");
    await p.setViewportSize({ width: 375, height: 800 });
    await p.locator(".logo").click();
    await link("全部商品").click();
    await p.locator('a[href^="/products/"]').first().click();
    await btn("加入购物车").click();
    await p.getByText("查看购物车 →").click();
    await btn("去结算").click();
    await see("核对测试");
    await p.getByRole("button", { name: /提交订单/ }).click();
    await see("已预占库存");
    console.log("购物车结算通过");
    p = await browser.newPage({ viewport: { width: 1440, height: 850 } });
    setup();
    await p.goto(admin);
    await p.getByText("前往认证中心登录").click();
    await p.waitForURL(
      (u) => u.origin === "http://[::1]:18081" && u.pathname === "/login",
    );
    await p.fill("#username", "local_admin");
    await p.fill(
      "#password",
      read(process.env.FLUXCORE_TEST_ADMIN_PASSWORD_FILE),
    );
    await p.keyboard.press("Enter");
    await p.locator('.centers a[href="/trade/orders"]').click();
    await p.getByLabel("订单号").fill(" " + no.toLowerCase() + " ");
    await p.keyboard.press("Enter");
    await see("已预占");
    assert(!(await p.locator("body").innerText()).includes("核对测试"));
    await layout("admin");
    await btn("折叠侧栏").click();
    await p.locator('aside a[href="/trade/orders"]').click();
    await btn("展开侧栏").click();
    await link("工作台").click();
    await link("交易中心").click();
    await p.getByLabel("订单号").waitFor();
    await link("工作台").click();
    await p.setViewportSize({ width: 375, height: 800 });
    await btn("后台导航").click();
    await p.locator('dialog a[href="/trade/orders"]').click();
    await p.getByLabel("订单号").waitFor();
    assert.deepEqual(errors, []);
    console.log("运营端查单、工作台、顶部与手机入口通过");
  } catch (e) {
    console.log(new URL(p.url()).pathname, e.message.slice(0, 300));
    process.exitCode = 1;
  } finally {
    await browser.close();
  }
})();
