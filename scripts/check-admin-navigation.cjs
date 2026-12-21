// 本地登录后只读验证导航。编辑草稿不提交。
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const fs = require("node:fs");
async function run() {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  try {
    const p = await browser.newPage();
    p.setDefaultTimeout(8000);
    await p.goto("http://127.0.0.1:5174/products/new?code=AB");
    await p.getByText("前往认证中心登录", { exact: true }).click();
    await p.waitForURL((url) => url.origin === "http://[::1]:18081");
    await p.fill("#username", "local_admin");
    await p.fill(
      "#password",
      fs.readFileSync(".fluxcore/local-admin.password", "utf8").trim(),
    );
    await p.keyboard.press("Enter");
    const top = p.locator(".top nav");
    const home = () => top.getByText("工作台").click();
    const sidebar = p.locator("aside nav");
    const toggle = p.getByRole("button", { name: "后台导航" });
    const drawer = p.locator("#admin-menu");
    const marketing = process.env.FLUXCORE_MARKETING_UI === "enabled";
    const pages = [
      ["人员管理", "/system/staff"],
      ["商品管理", "/products"],
      ["类目与品牌", "/product/catalog"],
      ["库存管理", "/inventory"],
      ...(marketing ? [["秒杀活动", "/marketing/flash"], ["优惠券", "/marketing/coupons"]] : []),
    ];
    const check = async (label, path) => {
      await p.locator("h1").filter({ hasText: label }).waitFor();
      assert.equal(new URL(p.url()).pathname, path);
      assert.equal(
        await sidebar.locator("[aria-current]").getAttribute("href"),
        path,
      );
      assert.equal(
        await top.locator("[aria-current]").innerText(),
        path === "/system/staff" ? "管理中心" : path.startsWith("/marketing/") ? "营销中心" : "商品中心",
      );
      assert((await p.locator(".crumb").innerText()).includes(label));
      assert(
        await p.evaluate(
          () => document.documentElement.scrollWidth <= innerWidth,
        ),
        label,
      );
    };
    const name = p.locator('[data-field="name"]');
    await name.waitFor();
    assert(p.url().endsWith("/products/new?code=AB"));
    await p.reload();
    await name.fill("导航验证草稿");
    await top.getByText("管理中心").click();
    await p.locator("dialog.discard[open]").waitFor();
    await p.keyboard.press("Escape");
    await p.locator("dialog.discard[open]").waitFor({ state: "hidden" });
    assert.equal(await name.inputValue(), "导航验证草稿");
    assert.equal(await top.locator("[aria-current]").innerText(), "商品中心");
    assert.equal(
      await sidebar.locator("[aria-current]").innerText(),
      "商品管理",
    );
    await home();
    await p
      .locator("dialog.discard[open]")
      .getByText("放弃修改", { exact: true })
      .click();
    console.log("登录回跳、刷新、取消切换与草稿通过");
    for (const width of [1440, 961, 960, 375]) {
      await p.setViewportSize({ width, height: 820 });
      const mobile = width <= 960;
      const menu = async () => {
        await toggle.click();
        await drawer.waitFor();
      };
      const back = async () => {
        if (mobile) {
          await menu();
          await drawer.getByText("工作台").click();
        } else await home();
      };
      for (const [label, path] of pages) {
        const card = p.locator('.centers a[href="' + path + '"]');
        await card.waitFor();
        assert.equal(await p.locator("aside").count(), 0);
        assert.equal(await p.locator('.centers a[href="/marketing/flash"]').count(), marketing ? 1 : 0);
        await card.click();
        await check(label, path);
        await back();
      }
      if (mobile) {
        await menu();
        await p.keyboard.press("Escape");
        await drawer.waitFor({ state: "hidden" });
        assert(await toggle.evaluate((el) => el === document.activeElement));
        for (const [label, path] of pages) {
          await menu();
          await drawer.locator('a[href="' + path + '"]').press("Enter");
          await drawer.waitFor({ state: "hidden" });
          await check(label, path);
        }
      } else {
        await top.getByText("管理中心").click();
        await check(...pages[0]);
        assert.equal(await sidebar.locator("a").count(), 1);
        await sidebar.locator("a").click();
        await top.getByText("商品中心").click();
        await check(...pages[1]);
        await p.getByLabel("折叠侧栏").click();
        for (const [label, path] of pages.slice(1,4)) {
          await sidebar.getByLabel(label).press("Enter");
          await check(label, path);
        }
        if (marketing) {
          await top.getByText("营销中心").click();
          for (const [label,path] of pages.slice(4)) {
            await sidebar.getByLabel(label).press("Enter");
            await check(label,path);
          }
        }
        await p.getByLabel("展开侧栏").click();
      }
      await back();
      console.log(width, "工作台与导航通过", pages.length);
    }
    let staff = true;
    await p.route("**/api/admin/me", async (r) => {
      const response = await r.fetch();
      const json = await response.json();
      json.data.permissions = json.data.permissions.filter(
        (k) => k === "self:read" || (staff && k === "staff:read"),
      );
      await r.fulfill({ response, json });
    });
    await p.reload();
    await toggle.click();
    assert.equal(await drawer.locator("a").count(), 2);
    await drawer.getByText("人员管理").click();
    await check(...pages[0]);
    staff = false;
    await p.goto("http://127.0.0.1:5174/");
    await p.getByText(/当前账号暂无/).waitFor();
    assert.equal(await top.locator("a").count(), 1);
    console.log("模拟仅人员与空权限通过");
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e.message);
  process.exitCode = 1;
});
