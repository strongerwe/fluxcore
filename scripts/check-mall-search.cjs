// 需要本地 Mall 开启商品功能，Node 可解析 Playwright，使用已安装的 Chrome。
const { chromium } = require("playwright");
const assert = require("node:assert/strict");

async function check(page, width, scene) {
  const form = page.locator(".shop-search");
  const input = form.locator("input");
  await input.focus();
  const result = await form.evaluate((el) => {
    const field = el.querySelector("input");
    const button = el.querySelector("button");
    const box = el.getBoundingClientRect();
    const i = field.getBoundingClientRect();
    const b = button.getBoundingClientRect();
    const style = getComputedStyle(el);
    const hero = el.closest(".hero");
    const slider = hero?.querySelector(".slider").getBoundingClientRect();
    const link = hero?.querySelector(".shop-link").getBoundingClientRect();
    const art = hero?.querySelector("img").getBoundingClientRect();
    return {
      offset: Math.abs(i.y + i.height / 2 - b.y - b.height / 2),
      focus:
        style.outlineStyle !== "none" &&
        getComputedStyle(field).outlineStyle === "none",
      fits:
        box.left >= 0 &&
        box.right <= innerWidth &&
        b.right <= box.right &&
        i.right <= b.left &&
        document.documentElement.scrollWidth <= innerWidth,
      clear:
        !hero ||
        (link.bottom < slider.top &&
          box.left >= hero.getBoundingClientRect().left &&
          box.right <= hero.getBoundingClientRect().right &&
          (box.right + 4 <= art.left || box.bottom + 4 <= art.top)),
    };
  });
  if (process.env.SHOTS) {
    const path = process.env.SHOTS + "/" + width + "-" + scene + ".png";
    if (scene === "list") {
      const { x, y, width: w, height: h } = await form.boundingBox();
      await page.screenshot({
        path,
        clip: { x: x - 8, y: y - 8, width: w + 16, height: h + 16 },
      });
    } else await page.locator(".hero").screenshot({ path });
  }
  await page.keyboard.press("Tab");
  const buttonFocus = await form
    .locator("button")
    .evaluate(
      (el) =>
        el.matches(":focus-visible") &&
        getComputedStyle(el).outlineStyle !== "none",
    );
  if (
    result.offset > 0.5 ||
    !result.focus ||
    !result.fits ||
    !result.clear ||
    !buttonFocus
  ) {
    console.error(width, scene, result, { buttonFocus });
    process.exitCode = 1;
  }
}

async function run() {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  try {
    const page = await browser.newPage();
    page.setDefaultTimeout(5000);
    for (const width of [320, 375, 720, 721, 768, 1280]) {
      await page.setViewportSize({ width, height: 850 });
      await page.goto("http://127.0.0.1:5173/");
      for (let index = 1; index <= 3; index++) {
        await page
          .locator(".slider span")
          .filter({ hasText: "0" + index + " / 03" })
          .waitFor();
        await check(page, width, "banner" + index);
        if (index < 3)
          await page.getByRole("button", { name: "下一个主题" }).click();
      }
      const field = page.locator(".shop-search input");
      await field.fill("音箱");
      await field.press("Enter");
      await page.waitForURL("**/products?keyword=*");
      assert.equal(new URL(page.url()).searchParams.get("keyword"), "音箱");
      await check(page, width, "list");
      await field.fill("桌面");
      await page.locator(".shop-search button").click();
      await page.waitForURL(
        (url) => url.searchParams.get("keyword") === "桌面",
      );
      console.log(width, "completed");
    }
  } finally {
    await browser.close();
  }
}
run().catch((error) => {
  console.error(error);
  process.exitCode = 1;
});
