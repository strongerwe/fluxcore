// 只读浏览器回归。先启动双端和本地服务，传入至少两个公开规格的商品 ID。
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
    await p.goto("http://127.0.0.1:5174/products/" + product);
    await p.getByText("前往认证中心登录", { exact: true }).click();
    await p.waitForURL((url) => url.origin === "http://[::1]:18081");
    await p.fill("#username", "local_admin");
    await p.fill(
      "#password",
      fs.readFileSync(".fluxcore/local-admin.password", "utf8").trim(),
    );
    await p.keyboard.press("Enter");
    await p.getByRole("button", { name: "库存管理" }).first().click();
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
    const m = await browser.newPage({ viewport: { width: 375, height: 840 } });
    m.setDefaultTimeout(8000);
    await m.goto("http://127.0.0.1:5173/products/" + product);
    const status = m.locator(".availability strong");
    await status.filter({ hasText: /^(有货|售罄|暂不可售)$/ }).waitFor();
    await m.route("**/availability", (r) => r.abort(), { times: 1 });
    await m.getByRole("radio", { checked: true }).press("ArrowRight");
    await status.filter({ hasText: "库存暂不可查" }).waitFor();
    await m.getByText("重试", { exact: true }).click();
    await status.filter({ hasText: /^(有货|售罄|暂不可售)$/ }).waitFor();
    console.log("库存抽屉、键盘切款及重试通过");
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e.message);
  process.exitCode = 1;
});
