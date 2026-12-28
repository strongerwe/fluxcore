// BUG-014。仅限 6174 的合成数据。real 和 lost 各会恢复一条指定的测试发件。
const { chromium } = require("playwright");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const [mode, suffix] = process.argv.slice(2);
assert(
  [
    "real",
    "lost",
    "failure",
    "leave",
    "reject",
    "revoke",
    "readonly",
    "logout",
  ].includes(mode),
);
assert(/^(?:[2-9]|1\d|2[0-2])$/.test(suffix));
const event = "11111111-0000-4000-8000-" + suffix.padStart(12, "0");
const origin = "http://127.0.0.1:6174";
const endpoint = origin + "/api/admin/marketing/grant-messages/" + event;
const live = mode === "real" || mode === "lost";
async function run() {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  try {
    const p = await browser.newPage({ viewport: { width: 1360, height: 880 } });
    p.setDefaultTimeout(9500);
    const button = (name) => p.getByRole("button", { name, exact: true });
    const panel = p.locator(".grant-panel");
    await p.goto(origin);
    await button("前往认证中心登录").click();
    await p.waitForURL((url) => url.origin === "http://[::1]:19081");
    await p.fill("input[name=username]", "local_admin");
    await p.fill(
      "input[name=password]",
      fs.readFileSync(".fluxcore/local-admin.password", "utf8").trim(),
    );
    await p.locator("form button[type=submit]").first().click();
    await p.locator('.centers a[href="/operations/grant-messages"]').click();
    await p.getByText("营销权益发件", { exact: true }).waitFor();
    assert.equal(new URL(p.url()).origin, origin);
    assert.match(await p.locator(".top .logo").innerText(), /6174/);
    await p.locator('#business-menu a[aria-label="异常消息"]').click();
    await button("折叠侧栏").click();
    await p.locator('#business-menu a[aria-label="异常消息"]').click();
    await button("展开侧栏").click();
    await p.locator(".top nav").getByText("运维中心").click();
    if (mode === "lost") {
      await p.setViewportSize({ width: 375, height: 812 });
      await button("后台导航").click();
      await p
        .getByRole("navigation", { name: "移动导航" })
        .getByText("异常消息")
        .click();
    }
    const lookup = async (id) => {
      await p.getByLabel("事件 ID").fill(id);
      await button("精确查询").click();
      await button("恢复发送").waitFor();
    };
    let posts = 0,
      reads = 0,
      receipts = 0,
      resolve;
    const gate = new Promise((done) => {
      resolve = done;
    });
    p.on("request", (r) => {
      if (r.url().includes("/grant-receipts/")) receipts++;
    });
    await p.route("**/requeue", async (route) => {
      const req = route.request();
      if (++posts !== 1 || req.url() !== endpoint + "/requeue")
        return route.abort();
      if (live) {
        const response = await route.fetch({ maxRedirects: 0, maxRetries: 0 });
        if (mode === "lost") return route.abort("failed");
        return route.fulfill({ response });
      }
      if (mode === "reject")
        return route.fulfill({ status: 409, json: { code: "STATE_CHANGED" } });
      return route.fulfill({
        status: 202,
        json: {
          code: "OK",
          data: {
            eventId: event,
            requestId: req.postDataJSON().requestId,
            decision: "ACCEPTED",
          },
        },
      });
    });
    await p.route(endpoint, async (route) => {
      if (!posts) return route.continue();
      if (++reads === 1) await gate;
      if (live) return route.continue();
      if (reads === 1)
        return route.fulfill({
          status: 503,
          json: { code: "UNAVAILABLE", traceId: "check14" },
        });
      const response = await route.fetch();
      const json = await response.json();
      Object.assign(json.data, {
        status: "PENDING",
        eligible: false,
        blockReason: "ALREADY_ACCEPTED",
      });
      await route.fulfill({ response, json });
    });
    if (mode === "leave") {
      await button("下一页").click();
      await p.getByText("第 2 页", { exact: true }).waitFor();
    }
    await lookup(event);
    await button("恢复发送").click();
    await button("取消").waitFor();
    assert.equal(
      await p.evaluate(() => document.activeElement.textContent.trim()),
      "取消",
    );
    await p.keyboard.press("Escape");
    await button("恢复发送").click();
    await p.locator("dialog select").selectOption("BROKER_RECOVERED");
    await button("确认恢复发送").dblclick();
    if (mode === "reject") {
      await panel
        .getByText(/证据已更新/)
        .first()
        .waitFor();
      assert.equal(reads, 0);
    } else {
      await panel.getByText(/恢复已受理，正在核对/).waitFor();
      assert.doesNotMatch(
        await panel.innerText(),
        /发送耗尽|暂无人工处置|本轮 6 次/,
      );
      assert.equal(await button("恢复发送").count(), 0);
      assert(
        await p.evaluate(
          () => document.documentElement.scrollWidth <= innerWidth,
        ),
      );
      if (["revoke", "readonly", "logout"].includes(mode)) {
        if (mode === "logout") {
          await p.evaluate(() => {
            const channel = new BroadcastChannel("fluxcore.admin");
            channel.postMessage("logout");
            channel.close();
          });
        } else {
          await p.route(origin + "/api/admin/me", async (route) => {
            const response = await route.fetch();
            const json = await response.json();
            json.data.permissions = json.data.permissions.filter(
              (x) =>
                x !== "marketing-message:requeue" &&
                (mode === "readonly" || x !== "marketing-message:read"),
            );
            await route.fulfill({ response, json });
          });
          await p.evaluate(() => window.dispatchEvent(new Event("focus")));
        }
        if (mode === "readonly")
          await panel.getByText("当前账号仅可查询").waitFor();
        else await panel.waitFor({ state: "detached" });
        resolve();
        await p.waitForTimeout(500);
        if (mode === "readonly")
          assert.equal(await button("恢复发送").count(), 0);
        else assert(!(await p.locator("body").innerText()).includes(event));
      } else if (mode === "leave") {
        await button("返回列表").click();
        await p.getByText("第 2 页", { exact: true }).waitFor();
        assert.equal(await p.getByLabel("事件 ID").inputValue(), event);
        await lookup(event.slice(0, -2) + "02");
        resolve();
        await p.waitForTimeout(500);
        assert.doesNotMatch(await panel.innerText(), /check14|恢复已受理/);
        assert.equal(await button("恢复发送").count(), 1);
      } else {
        resolve();
        if (live) {
          await panel.getByText("已发送 · 已发放", { exact: true }).waitFor();
          await panel.getByText(/原尝试 6 次.*已受理/).waitFor();
          assert.equal(receipts, mode === "lost" ? 1 : 0);
          assert(reads >= 1 && reads <= 3);
          assert(
            await p.evaluate(
              () => document.documentElement.scrollWidth <= innerWidth,
            ),
          );
        } else {
          await panel.getByText(/已受理.*check14/).waitFor();
          await button("重新检查").click();
          await panel.getByText(/发放结果待核实/).waitFor();
          await p.waitForTimeout(2400);
          assert.equal(reads, 2);
        }
      }
    }
    assert.equal(posts, 1);
    console.log(mode, suffix, { posts, receipts, reads });
  } finally {
    await browser.close();
  }
}
run().catch((e) => {
  console.error(
    e.name,
    e.message.split("\n")[0].slice(0, 120),
    e.stack.split("\n").find((l) => l.includes("check-grant-review.cjs")),
  );
  process.exitCode = 1;
});
