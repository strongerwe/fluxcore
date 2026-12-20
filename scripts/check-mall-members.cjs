const { chromium } = require("playwright"),
  fs = require("fs"),
  assert = require("node:assert/strict");
(async () => {
  assert.equal(process.env.FLUXCORE_DAY3_TEST, "isolated");
  const buyer = process.env.FLUXCORE_TEST_BUYER;
  assert(/^day3_b[a-f0-9]{8}$/.test(buyer));
  const b = await chromium.launch({ channel: "chrome", headless: true });
  const p = await b.newPage(),
    home = "http://127.0.0.1:5173/";
  p.setDefaultTimeout(6500);
  let errors = 0;
  p.on("pageerror", () => errors++);
  const btn = (t) => p.getByRole("button", { name: t, exact: true });
  const click = async (t) => btn(t).click();
  const see = async (text) =>
    p.getByText(text, { exact: true }).first().waitFor();
  async function layout() {
    for (const width of [375, 768, 1440]) {
      await p.setViewportSize({ width, height: 800 });
      assert(
        await p.evaluate(
          () =>
            document.documentElement.scrollWidth <= innerWidth &&
            [...document.querySelectorAll("dialog[open]")].every(
              (x) => x.scrollWidth <= x.clientWidth,
            ),
        ),
        String(width),
      );
    }
  }
  try {
    await p.goto(home);
    await click("购物车");
    await click("登录后查看");
    await p.waitForURL(
      (u) => u.origin === "http://[::1]:18081" && u.pathname === "/mall/login",
    );
    await p.fill("#username", buyer);
    await p.fill(
      "#password",
      fs.readFileSync(process.env.FLUXCORE_TEST_PASSWORD_FILE, "utf8").trim(),
    );
    await p.keyboard.press("Enter");
    await p.waitForURL(home + "cart");
    await p.getByText(/购物车还是空的/).waitFor();
    await layout();
    await p.locator(".logo").click();
    await p.setViewportSize({ width: 375, height: 800 });
    await p.locator(".member").click();
    await p.getByRole("link", { name: "收货地址" }).click();
    await p.getByText(/还没有收货地址/).waitFor();
    await click("＋ 新增地址");
    for (const [name, v] of Object.entries({
      recipient: "测试收货人",
      phone: "138-0000-0000",
      province: "浙江省",
      city: "杭州市",
      district: "西湖区",
      detail: "示例路 8 号",
    }))
      await p.fill("input[name=" + name + "]", v);
    await layout();
    await p.keyboard.press("Escape");
    await see("继续编辑");
    await p.keyboard.press("Escape");
    assert.equal(
      await p.locator("input[name=detail]").inputValue(),
      "示例路 8 号",
    );
    await click("保存");
    await see("默认");
    await layout();
    await p.reload();
    await see("默认");
    await p.route(
      "**/api/mall/addresses/*",
      (r) => r.fulfill({ status: 409, json: { code: "VERSION_CONFLICT" } }),
      { times: 1 },
    );
    await btn("编辑").first().click();
    await p.fill("input[name=detail]", "示例路 9 号");
    await click("保存");
    await click("刷新后核对再保存");
    await p.getByText(/当前记录/).waitFor();
    assert(await btn("保存").isDisabled());
    await click("已核对，继续编辑");
    await click("保存");
    await p
      .getByText(/示例路 9 号/)
      .first()
      .waitFor();
    await btn("删除").first().click();
    await p.locator("dialog.member-confirm .primary").click();
    await p.getByText(/还没有收货地址/).waitFor();
    console.log("地址回跳、编辑、放弃保护和删除通过");
    await p.locator(".logo").click();
    await p.getByRole("link", { name: "全部商品" }).first().click();
    await p.locator('a[href^="/products/"]').first().click();
    let writes = 0;
    await p.route("**/api/mall/cart/items", async (r) => {
      writes++;
      const res = await r.fetch({ maxRetries: 0 });
      assert(res.ok());
      await r.abort("failed");
    });
    await click("加入购物车");
    await p.getByText(/请先查看购物车/).waitFor();
    assert(await btn("加入购物车").isDisabled());
    await p.getByText("查看购物车 →").click();
    await p.locator(".cart-product").first().waitFor();
    await layout();
    await btn("增加数量").first().click();
    await p.getByText(/已选 2 件/).waitFor();
    await p.locator(".cart-product input").first().click();
    await p.getByText(/已选 0 件/).waitFor();
    await btn("移除").first().click();
    await p.keyboard.press("Escape");
    await p.locator(".cart-product").first().waitFor();
    await btn("移除").first().click();
    await p.locator("dialog.member-confirm .primary").click();
    await p.getByText(/购物车还是空的/).waitFor();
    await p.setViewportSize({ width: 375, height: 800 });
    await p.locator(".logo").click();
    await click("购物车");
    await p.getByText(/购物车还是空的/).waitFor();
    console.log("购物车首页、加购、改量、取消勾选、移除、窄屏入口通过");
    assert.equal(writes, 1);
    assert.equal(errors, 0);
  } finally {
    await b.close();
  }
})().catch((e) => {
  console.log(e.message.slice(0, 380));
  process.exitCode = 1;
});
