import { createServer } from "../fluxcore-admin/node_modules/vite/dist/node/index.js";
import { createRequire } from "node:module";
const { chromium } = createRequire(import.meta.url)("playwright");
import { resolve } from "node:path";
process.env.VITE_AFTER_SALES_OPS_LOCAL = "true";
const srv = await createServer({
  cacheDir: resolve(".fluxcore/ops21/vite"),
  root: resolve("fluxcore-admin"),
  server: { port: 6174, strictPort: true, host: "127.0.0.1" },
  plugins: [
    {
      name: "probe",
      enforce: "pre",
      load(id) {
        if (!id.endsWith("/src/main.ts")) return;
        return `
import {createApp} from 'vue'
import {createPinia} from 'pinia'
import {createWebHistory} from 'vue-router'
import {makeRouter} from './router'
import App from './App.vue'
import './style.scss'
import {useSession} from './auth/session'
const app=createApp(App).use(createPinia()),s=useSession()
s.active=true
s.profile={id:'1',role:'ADMIN',login:'probe',displayName:'隔离验证',permissions:location.search?['staff:read']:['staff:read','after-sales-ops:read']}
const row={caseNo:'AS'+'A'.repeat(32),orderNo:'FC'+'A'.repeat(32),reason:'DEAD',stage:'REFUND',state:'REFUNDING'}
let reads=0
s.saleOps=async(path)=>{
 if(path.includes("checks/AS")&&++reads===2)await new Promise(resolve=>window.release=resolve)
 return path.includes('checks/AS')?{...row,steps:['RefundPayment','PaymentRefunded','RestockOrder','OrderRestocked'].map(type=>({type,ledger:'ABSENT',status:'DEAD',consumption:'ABSENT',eventId:'1'.repeat(36)})),records:[],amountCent:100,conclusion:'PROCESSING'}:{items:path.endsWith('recoveries')?[]:[row]}}
app.use(makeRouter(createWebHistory(),true)).mount('#app')`;
      },
    },
  ],
});
await srv.listen();
const browser = await chromium.launch({ channel: "chrome", headless: true });
try {
  for (const width of [1440, 375]) {
    const p = await browser.newPage({ viewport: { width, height: 880 } });
    p.setDefaultTimeout(4500);
    p.on("console", (m) => {
      if (m.type() === "error") console.log(m.text().slice(0, 180));
    });
    p.on("response", (r) => {
      if (r.status() > 399) console.log(r.status(), r.url().slice(0, 130));
    });
    p.on("requestfailed", (r) => console.log(r.url().slice(0, 120)));
    p.on("pageerror", (e) => console.log(e.message.slice(0, 120)));
    await p.route("http://127.0.0.1:6174/api/**", (r) => r.abort());
    const url = "http://127.0.0.1:6174/";
    const click = (t) =>
      p.getByText(t, { exact: true }).filter({ visible: true }).first().click();
    try {
      await p.goto(url);
      await p.locator('main a[href$="/exceptions"]').first().click();
      await click("查看核查 →");
      await p.locator("details").first().waitFor();
      if (
        (await p.locator("details").count()) !== 4 ||
        (await p.evaluate(
          () => document.documentElement.scrollWidth > innerWidth,
        ))
      )
        throw Error("layout");
      await click("重新核查");
      await p.getByText("正在查询…").waitFor();
      await click("返回列表");
      await p.locator(".sale-ops article button:focus").waitFor();
      await p.evaluate(() => window.release());
      await p.locator(".sale-ops article button:focus").waitFor();
      if (await p.locator("details").count()) throw Error("stale response");
      if (width === 375)
        await p.getByRole("button", { name: "后台导航" }).click();
      await click("人工处置记录");
      await p.getByText("暂无匹配记录").waitFor();
      if (width === 375)
        await p.getByRole("button", { name: "后台导航" }).click();
      else await p.locator('header a[href$="/exceptions"]').first().click();
      await click("业务一致性核查");
      await p.getByLabel("查询编号").fill(" fc" + "a".repeat(32) + " ");
      await p.keyboard.press("Enter");
      await click("查看核查 →");
      await p.locator("details").first().waitFor();
      await p.goto(url + "?denied");
      await p.locator("main").waitFor();
      if (await p.locator('a[href*="operations/after-sales"]').count())
        throw Error("auth");
      console.log(width, "PASS");
    } catch (e) {
      console.log(
        (await p.locator("body").innerText()).slice(0, 240),
        e.message.slice(0, 200),
      );
      process.exitCode = 1;
    }
    await p.close();
  }
} finally {
  await browser.close();
  await srv.close();
}
