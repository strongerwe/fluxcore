// 只读浏览器回归。先启动双端和本地服务，传入公开商品 ID。多规格时额外检查键盘切款。
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const fs = require("node:fs");
async function run() {
  const product = process.argv[2];
  assert(/^[1-9]\d{0,18}$/.test(product), "需要正整数商品 ID");
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  try {
    const p = await browser.newPage();
    p.setDefaultTimeout(8000);
    await p.goto("http://127.0.0.1:5174/");
    await p.getByText("前往认证中心登录", { exact: true }).click();
    await p.waitForURL((url) => url.origin === "http://[::1]:18081");
    await p.fill("#username", "local_admin");
    await p.fill(
      "#password",
      fs.readFileSync(".fluxcore/local-admin.password", "utf8").trim(),
    );
    await p.keyboard.press("Enter");
    const nav = p.locator('nav a[href="/inventory"]');
    await p.locator('.centers a[href="/inventory"]').click();
    await p.getByRole("heading", { name: "库存管理" }).waitFor();
    const productButton = p.locator(".inventory-list .summary").first();
    const code = (await productButton.locator("small").innerText()).split(
      " · ",
    )[0];
    await p.getByLabel("商品编码").fill(" " + code.toLowerCase() + " ");
    await p.getByRole("button", { name: "查询", exact: true }).click();
    await p.waitForURL(
      (url) =>
        url.pathname === "/inventory" && url.searchParams.get("code") === code,
    );
    await p.reload();
    await productButton.click();
    await p
      .locator(".variant")
      .first()
      .getByRole("button", { name: "库存管理" })
      .click();
    const drawer = p.locator("dialog.drawer[open]");
    const field = drawer.getByPlaceholder("整件数量");
    await field.fill("2");
    for (const width of [375, 720, 721, 1440]) {
      await p.setViewportSize({ width, height: 840 });
      await field.focus();
      assert(
        await field.evaluate((el) => {
          const a = el.getBoundingClientRect(),
            b = el.parentNode.getBoundingClientRect();
          const dialog = el.closest("dialog");
          return (
            a.right < b.right - 10 &&
            Math.abs(a.y + a.height / 2 - b.y - b.height / 2) < 2 &&
            dialog.scrollWidth <= dialog.clientWidth
          );
        }),
      );
      await p.keyboard.press("Escape");
      await p.locator("dialog.discard[open]").waitFor();
      assert.equal(
        await p.evaluate(() => document.activeElement.innerText),
        "继续编辑",
      );
      await p.keyboard.press("Escape");
      assert.equal(await field.inputValue(), "2");
    }
    await drawer.getByText("取消", { exact: true }).click();
    await p
      .locator("dialog.discard[open]")
      .getByText("放弃修改", { exact: true })
      .click();
    await drawer.waitFor({ state: "hidden" });
    await p.setViewportSize({ width: 375, height: 840 });
    await p.getByRole("button", { name: "后台导航" }).click();
    await p.locator('dialog[open] nav a[href="/inventory"]').click();
    await productButton.click();
    await p.locator(".variant").first().waitFor();
    assert(
      await p.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
    );
    await p.goto("http://127.0.0.1:5174/products/" + product);
    await p.getByRole("button", { name: "库存管理" }).first().waitFor();
    // 只在浏览器中模拟本人权限，保留真实服务端授权。
    let read = true;
    await p.route("**/api/admin/me", async (route) => {
      const response = await route.fetch();
      const json = await response.json();
      json.data.permissions = json.data.permissions.filter(
        (key) =>
          key !== "inventory:write" && (read || key !== "inventory:read"),
      );
      await route.fulfill({ response, json });
    });
    await p.goto("http://127.0.0.1:5174/inventory");
    await productButton.click();
    await p.locator(".variant .stock-link").first().click();
    await drawer.getByText("库存流水", { exact: true }).waitFor();
    assert.equal(await drawer.locator("form").count(), 0);
    read = false;
    await p.reload();
    await p.getByText(/无库存查看权限/).waitFor();
    assert.equal(await nav.count(), 0);
    const m = await browser.newPage({ viewport: { width: 375, height: 840 } });
    m.setDefaultTimeout(8000);
    await m.goto("http://127.0.0.1:5173/products/" + product);
    const status = m.locator(".availability strong");
    await status.filter({ hasText: /^(有货|售罄|暂不可售)$/ }).waitFor();
    await m.route("**/availability", (r) => r.abort(), { times: 1 });
    const choices = m.getByRole("radio");
    if ((await choices.count()) > 1) {
      await m.getByRole("radio", { checked: true }).press("ArrowRight");
      console.log("商城多规格键盘切款");
    } else {
      await m.getByRole("button", { name: "更新商品信息" }).click();
      console.log("商城单规格，使用刷新测试，不覆盖切款");
    }
    await status.filter({ hasText: "库存暂不可查" }).waitFor();
    await m.getByText("重试", { exact: true }).click();
    await status.filter({ hasText: /^(有货|售罄|暂不可售)$/ }).waitFor();
    console.log("库存导航、抽屉、权限显示与商城重试通过");
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e.message);
  process.exitCode = 1;
});
