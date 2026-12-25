<script setup lang="ts">
import { checkTimer } from "./firstCheck";
import { watch, computed, onMounted, onBeforeUnmount, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useSession } from "../auth/session";
import { createClient, RequestFailure } from "../api/client";
import { hint } from "../member/state";
import { publicProducts } from "../catalog/products";
import { ordersEnabled } from "../member/routes";
import { selection } from "../orders/model";
import {
  type FlashFeedback,
  pollDelay,
  displayTime,
  offer,
  yuan,
  claimText,
  statusText,
  walletText,
  type Benefit,
  type Campaign,
  type Claim,
  type Page,
  type Kind,
} from "./model";
const props = defineProps<{ sku?: string }>();
const session = useSession(),
  route = useRoute(),
  router = useRouter();
const wallet = route.path === "/account/benefits",
  result = route.path.endsWith("/result"),
  id = String(route.params.campaignId || "");
const kind = ref<Kind | "CLAIMS">(
  wallet && globalThis.history.state?.benefitTab === "CLAIMS"
    ? "CLAIMS"
    : props.sku || route.path === "/flash"
      ? "FLASH"
      : "COUPON",
);
const campaigns = ref<Campaign[]>([]),
  benefits = ref<Benefit[]>([]),
  history = ref<Claim[]>([]),
  record = ref<Claim>(),
  detail = ref<Campaign>(),
  awarded = ref<Benefit>();
const loading = ref(false),
  sending = ref(false),
  error = ref(""),
  next = ref<string | null>(),
  now = ref(Date.now()),
  item = ref(""),
  retry = ref(0);
const request = createClient();
let active = true,
  clock = 0,
  step = ref(0);
const path = "marketing/campaigns/" + id;
async function read<T>(url: string, params?: object) {
  if (session.profile) return session.member<T>(url, "GET", params);
  const r = await request<{ code: string; data: T }>(url, "GET", params);
  if (r.data.code !== "OK" || !r.data.data)
    throw new RequestFailure("http", r.traceId);
  if (r.serverDate && Number.isFinite(Date.parse(r.serverDate)))
    session.clockOffset = Date.parse(r.serverDate) - Date.now();
  return r.data.data;
}
function report(e: unknown) {
  const text: Record<string, string> = {
    NOT_STARTED: "尚未开始",
    ENDED: "活动已结束",
    SOLD_OUT: "名额已领完",
    CLAIM_UNKNOWN: "领取结果待核对",
    MARKETING_UNAVAILABLE: "活动暂时不可用",
  };
  if (e instanceof RequestFailure && e.kind === "limited")
    retry.value = Math.max(
      retry.value,
      Date.now() + 1000 * (e.retryAfter || 1),
    );
  error.value =
    e instanceof RequestFailure && e.code && text[e.code]
      ? text[e.code] + (e.traceId ? " · " + e.traceId : "")
      : hint(e);
}
async function page(more = false) {
  if (loading.value) return;
  loading.value = true;
  error.value = "";
  if (!more) {
    campaigns.value = [];
    history.value = [];
    benefits.value = [];
    next.value = null;
  }
  const cursor = next.value || undefined;
  try {
    if (!wallet) {
      const data = await read<Page<Campaign>>("marketing/campaigns", {
        kind: kind.value,
        cursor,
        skuId: props.sku,
      });
      campaigns.value.push(...data.items);
      next.value = data.nextCursor;
    } else if (kind.value === "CLAIMS") {
      const data = await session.member<Page<Claim>>(
        "marketing/claims",
        "GET",
        { cursor },
      );
      history.value.push(...data.items);
      next.value = data.nextCursor;
    } else {
      const data = await session.member<Page<Benefit>>(
        "marketing/benefits",
        "GET",
        { kind: kind.value, cursor },
      );
      benefits.value.push(...data.items);
      next.value = data.nextCursor;
    }
  } catch (e) {
    report(e);
  } finally {
    loading.value = false;
  }
}
function rememberCard(x: Campaign) {
  if (route.path === "/flash")
    globalThis.history.replaceState(
      { ...globalThis.history.state, returnCard: "/campaigns/" + x.campaignId },
      "",
    );
}
function switchTab(k: Kind | "CLAIMS") {
  kind.value = k;
  void page();
}
const outcome = ref<FlashFeedback["outcome"]>("UNCONFIRMED");
const nextCheck = ref(0);
const title = ref<{ focus(): void }>();
const terminal = computed(
  () => outcome.value === "SOLD_OUT" || outcome.value === "ENDED",
);
const resultTitle = computed(() => {
  if (record.value?.kind === "FLASH" && record.value.state === "QUEUED")
    return "已受理，正在发放";
  if (record.value?.kind === "FLASH" && record.value.state === "GRANTED")
    return "已发放购买资格";
  if (record.value) return claimText[record.value.state];
  if (outcome.value === "SOLD_OUT") return "本场已抢完";
  if (outcome.value === "ENDED") return "活动已结束";
  return step.value >= 5 && !loading.value
    ? "仍未查到记录"
    : "正在核对领取结果";
});
let flash = result && globalThis.history.state?.flashCampaign === id;
const timer = checkTimer(
  (additional) => {
    if (!active) return;
    if (additional) step.value++;
    void load();
  },
  () => globalThis.document.hidden,
);
const visibility = timer.visibility;
watch(
  () => session.profile?.id,
  (owner, previous) => {
    if (!previous || owner === previous || (!result && !id)) return;
    timer.cancel();
    active = false;
    record.value = undefined;
    awarded.value = undefined;
    nextCheck.value = 0;
    error.value = "登录状态已变化，请重新进入活动";
  },
  { flush: "sync" },
);
function scheduleCheck() {
  if (!result || !active || error.value) return;
  const delay = pollDelay(step.value, record.value?.state ?? outcome.value);
  if (!delay) return;
  nextCheck.value = Date.now() + delay;
  timer.schedule(globalThis.performance.now() + delay, true);
}
async function existing() {
  try {
    return await session.member<Claim>(path + "/claim");
  } catch (e) {
    if (!(e instanceof RequestFailure && e.kind === "missing")) throw e;
  }
}
async function inspect() {
  if (!session.profile) return;
  if (!flash || !result) {
    const row = await existing();
    if (!active) return;
    record.value = row;
    if (result && !row) flash = (await read<Campaign>(path)).kind === "FLASH";
    else if (row) flash = row.kind === "FLASH";
    if (row) outcome.value = "RECORDED";
  }
  if (!active) return;
  if (result && flash && (!record.value || record.value.state === "QUEUED")) {
    try {
      const data = await session.member<FlashFeedback>(
        path + "/claim-feedback",
      );
      if (!active) return;
      if (data.outcome === "RECORDED") record.value = data.claim;
      if (!record.value || data.outcome === "RECORDED")
        outcome.value = data.outcome;
    } catch (e) {
      if (!(e instanceof RequestFailure && e.kind === "missing")) throw e;
      const row = await existing();
      if (active && row) record.value = row;
    }
  }
  if (active && record.value?.state === "GRANTED" && record.value.benefitId) {
    awarded.value = undefined;
    const benefit = await session.member<Benefit>(
      "marketing/benefits/" + record.value.benefitId,
    );
    if (active) awarded.value = benefit;
  }
}
function manual() {
  if (loading.value || retry.value > Date.now() || !active) return;
  retry.value = Date.now() + 2000;
  void load(false);
}
async function load(automatic = true) {
  nextCheck.value = 0;

  if (loading.value || sending.value) return;
  if (!id) {
    await page();
    if (
      active &&
      route.path === "/flash" &&
      globalThis.history.state?.returnCard
    ) {
      const card = Array.from(
        globalThis.document.querySelectorAll(".offer-grid a"),
      ).find(
        (a) => a.getAttribute("href") === globalThis.history.state.returnCard,
      );
      if (card instanceof globalThis.HTMLElement) card.focus();
    }
    return;
  }
  loading.value = true;
  error.value = "";
  timer.cancel();
  try {
    if (!result) {
      if (terminal.value) outcome.value = "UNCONFIRMED";
      const x = await read<Campaign>(path);
      detail.value = x;
      const rule = x.rule;
      if ("productId" in rule) {
        try {
          const product = await publicProducts().detail(rule.productId);
          const sku = product.skus.find((s) => s.id === rule.skuId);
          item.value = sku
            ? [
                product.name,
                ...Object.values(sku.specs),
                "原价 " + yuan(sku.priceCent),
              ].join(" · ")
            : "当前规格不可售";
        } catch {
          item.value = "商品信息暂不可用，请下单前核对";
        }
      }
    }
    if (!active) return;
    await inspect();
    if (automatic) scheduleCheck();
  } catch (e) {
    report(e);
  } finally {
    loading.value = false;
  }
}
async function claim() {
  if (!session.profile) return session.login();
  if (
    loading.value ||
    sending.value ||
    record.value ||
    Date.now() < retry.value
  )
    return;
  let key: string | undefined;
  sending.value = true;
  error.value = "";
  try {
    const response = await session.memberResponse<Claim>(
      path + "/claim",
      "POST",
    );
    if (!active) return;
    record.value = response.data;
    key = session.flashCheck.prepare(
      import.meta.env.VITE_FLASH_DELAY_FIRST_CHECK === "true" &&
        detail.value?.kind === "FLASH",
      id,
      response.status,
      response.data,
    );
  } catch (e) {
    if (!active || (e instanceof RequestFailure && e.kind === "login")) return;
    if (
      detail.value?.kind === "FLASH" &&
      e instanceof RequestFailure &&
      e.code === "SOLD_OUT"
    ) {
      outcome.value = "SOLD_OUT";
      return;
    }
    if (
      e instanceof RequestFailure &&
      ["limited", "conflict", "invalid", "forbidden", "missing"].includes(
        e.kind,
      )
    ) {
      report(e);
      return;
    }
  } finally {
    sending.value = false;
  }
  if (active) {
    try {
      const failure = await router.push({
        path: "/campaigns/" + id + "/result",
        state: {
          flashCheckKey: key,
          flashCampaign: detail.value?.kind === "FLASH" ? id : "",
        },
      });
      if (failure) session.flashCheck.clear();
    } catch (e) {
      session.flashCheck.clear();
      throw e;
    }
  }
}
function use(b: Benefit) {
  if (b.state !== "AVAILABLE") return;
  if ("skuId" in b.rule) {
    selection.value = {
      source: "DIRECT",
      skuId: b.rule.skuId,
      productId: b.rule.productId,
      quantity: 1,
      benefitId: b.benefitId,
    };
    void router.push("/checkout");
  } else void router.push("/products");
}
function countdown(c: Campaign) {
  const n = Math.max(
    0,
    Math.ceil(
      (Date.parse(c.status === "SCHEDULED" ? c.startAt : c.endAt) -
        now.value -
        session.clockOffset) /
        1000,
    ),
  );
  return [Math.floor(n / 3600), Math.floor(n / 60) % 60, n % 60]
    .map((v) => String(v).padStart(2, "0"))
    .join(":");
}
onMounted(() => {
  if (result) {
    title.value?.focus();
    globalThis.document.addEventListener("visibilitychange", visibility);
  }
  const entry =
    result &&
    flash &&
    session.profile &&
    session.flashCheck.consume(globalThis.history.state?.flashCheckKey, id);
  if (entry) {
    record.value = entry.claim;
    outcome.value = "RECORDED";
    nextCheck.value =
      Date.now() + Math.max(0, entry.due - globalThis.performance.now());
    timer.schedule(entry.due, false);
  } else void load();
  clock = globalThis.window.setInterval(() => {
    const x = detail.value;
    const before = now.value;
    now.value = Date.now();
    if (
      x &&
      !globalThis.document.hidden &&
      ["SCHEDULED", "LIVE"].includes(x.status)
    ) {
      const boundary =
        Date.parse(x.status === "LIVE" ? x.endAt : x.startAt) -
        session.clockOffset;
      if (before < boundary && now.value >= boundary) void load();
    }
  }, 1000);
});
onBeforeUnmount(() => {
  active = false;
  globalThis.document.removeEventListener("visibilitychange", visibility);
  timer.cancel();
  globalThis.clearInterval(clock);
});
</script>
<template>
  <section :class="['offers', sku ? 'compact' : 'wrap']">
    <div class="offer-head" v-if="!sku">
      <h1 ref="title" tabindex="-1">
        {{
          wallet
            ? "我的权益"
            : result
              ? "领取结果"
              : detail?.title ||
                (id ? "活动详情" : kind === "FLASH" ? "限时秒杀" : "领券中心")
        }}
      </h1>
      <RouterLink v-if="!wallet" to="/account/benefits">我的权益 →</RouterLink>
      <RouterLink v-else to="/coupons">去领券 →</RouterLink>
    </div>
    <div class="tabs" v-if="wallet">
      <button
        v-for="tab in ['COUPON', 'FLASH', 'CLAIMS'] as const"
        :key="tab"
        :disabled="loading"
        :aria-pressed="kind === tab"
        @click="switchTab(tab)"
      >
        {{
          tab === "COUPON"
            ? "优惠券"
            : tab === "FLASH"
              ? "秒杀资格"
              : "领取记录"
        }}
      </button>
    </div>
    <p v-if="loading" role="status">查询中…</p>
    <p v-if="error" role="alert">
      {{ error }}
      <button v-if="!result" :disabled="loading || retry > now" @click="load()">
        重新查询
      </button>
    </p>
    <article v-if="detail">
      <div class="offer-head">
        <strong>{{ offer(detail.rule) }}</strong><b
          >{{ statusText[detail.status] }}
          {{ !detail.available ? " · 暂不可领取" : "" }}</b
        >
      </div>
      <p v-if="detail.status === 'LIVE' || detail.status === 'SCHEDULED'">
        距{{ detail.status === "LIVE" ? "结束" : "开始" }}
        {{ countdown(detail) }}
      </p>
      <p>
        {{ displayTime(detail.startAt) }} 至
        {{ displayTime(detail.endAt) }}（北京时间）
      </p>
      <template v-if="'skuId' in detail.rule"
        ><p>{{ item }}</p>
        <p>
          每人限一件 · 资格发放后 5 分钟内下单，库存以下单预占为准。
        </p></template
      >
      <p v-else>
        全场满减 · 使用截止 {{ displayTime(detail.rule.useUntil) }} ·
        每人限一张，不叠加。
      </p>
      <div v-if="terminal" role="status" class="flash-state">
        <strong>{{ resultTitle }}</strong>
        <RouterLink to="/flash">看看其他秒杀 →</RouterLink>
      </div>
      <RouterLink v-else-if="record" :to="'/campaigns/' + id + '/result'"
        >{{ claimText[record.state] }} · 查看结果 →</RouterLink
      >
      <button
        v-else
        class="hot"
        :disabled="
          !!error ||
          sending ||
          loading ||
          session.busy ||
          detail.status !== 'LIVE' ||
          !detail.available ||
          retry > now
        "
        @click="claim"
      >
        {{
          sending
            ? "正在提交…"
            : !session.profile
              ? "登录后领取"
              : detail.kind === "FLASH"
                ? "抢购买资格"
                : "立即领取"
        }}
      </button>
      <button :disabled="loading || sending" @click="load()">刷新</button>
    </article>
    <article v-else-if="result" aria-live="polite">
      <h2>{{ error && !record ? "暂时无法核对" : resultTitle }}</h2>
      <RouterLink v-if="terminal" to="/flash">看看其他秒杀 →</RouterLink>
      <p>
        {{ record?.title }}
        {{ record?.reason === "COUPON_EXPIRED" ? "券已过期，未发放" : "" }}
      </p>
      <p v-if="!terminal && !record && !loading && !error && step < 5">
        暂未查到领取记录，请勿重复提交。
      </p>
      <p v-if="nextCheck">稍后将自动核对领取结果</p>
      <p v-else-if="record?.state === 'QUEUED' && !loading && !error">
        可稍后在领取记录中查看发放进度。
      </p>
      <template v-if="awarded"
        ><strong
          >{{ offer(awarded.rule) }} · {{ walletText[awarded.state] }}</strong
        >
        <p>有效期至 {{ displayTime(awarded.expiresAt) }}（北京时间）</p>
        <button
          class="hot"
          v-if="
            awarded.state === 'AVAILABLE' &&
            (awarded.kind !== 'FLASH' ||
              (ordersEnabled &&
                Date.parse(awarded.expiresAt) > now + session.clockOffset))
          "
          @click="use(awarded)"
        >
          {{ awarded.kind === "FLASH" ? "去确认订单" : "去选购" }}
        </button>
        <RouterLink v-if="awarded.orderNo" :to="'/orders/' + awarded.orderNo"
          >查看关联订单 →</RouterLink
        ></template
      >
      <div class="flash-state" v-if="!terminal">
        <button :disabled="loading || retry > now" @click="manual">
          手动核对
        </button>
        <RouterLink :to="'/campaigns/' + id">返回详情</RouterLink>
        <RouterLink
          :to="{ path: '/account/benefits', state: { benefitTab: 'CLAIMS' } }"
          >查看领取记录</RouterLink
        >
      </div>
    </article>
    <div v-else class="offer-grid">
      <RouterLink
        v-for="x in campaigns"
        :key="x.campaignId"
        @click="rememberCard(x)"
        :to="'/campaigns/' + x.campaignId"
      >
        <b>{{ x.title }}</b><strong>{{ offer(x.rule) }}</strong>
        <span
          >{{ statusText[x.status] }} ·
          {{
            !x.available
              ? "已领完"
              : x.status === "SCHEDULED"
                ? displayTime(x.startAt) + " 开始"
                : displayTime(x.endAt) + " 截止"
          }}
          ›</span
        >
      </RouterLink>
      <article v-for="b in benefits" :key="b.benefitId">
        <div class="offer-head">
          <b>{{ b.title }}</b><span>{{ walletText[b.state] }}</span>
        </div>
        <strong>{{ offer(b.rule) }}</strong>
        <p>有效期至 {{ displayTime(b.expiresAt) }}</p>
        <button v-if="b.state === 'AVAILABLE'" class="hot" @click="use(b)">
          {{ b.kind === "FLASH" ? "去确认订单" : "去使用" }}
        </button>
        <RouterLink v-else-if="b.orderNo" :to="'/orders/' + b.orderNo"
          >查看关联订单 →</RouterLink
        >
      </article>
      <RouterLink
        v-for="c in history"
        :key="c.campaignId"
        :to="'/campaigns/' + c.campaignId + '/result'"
        ><b>{{ c.title }}</b
        ><strong
          >{{ claimText[c.state] }}
          {{ c.reason === "COUPON_EXPIRED" ? "· 券已过期" : "" }}</strong
        ><span>{{ displayTime(c.acceptedAt) }} ›</span></RouterLink
      >
    </div>
    <p
      v-if="
        !sku &&
        !id &&
        !loading &&
        !error &&
        !history.length &&
        !benefits.length &&
        !campaigns.length
      "
    >
      {{ wallet ? "暂无记录" : "暂无活动" }} ·
      <RouterLink to="/products">去选购</RouterLink>
    </p>
    <button v-if="next" :disabled="loading" @click="page(true)">
      加载更多
    </button>
  </section>
</template>
<style lang="scss">
.offers-strip,
.offers .offer-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(290px, 100%), 1fr));
  gap: 18px;
}
.offers-strip {
  margin: 24px auto;
  max-width: 1200px;
  a {
    display: flex;
    justify-content: space-between;
    align-items: center;
    padding: 24px;
    background: #fce6d5;
    color: #93340e;
    border-radius: 18px;
    gap: 12px;
  }
  a + a {
    color: #31584a;
    background: #e5f0e7;
  }
  b {
    font-size: 20px;
  }
}
.offers {
  padding-block: 34px;
  line-height: 1.65;
  overflow-wrap: anywhere;
  text-align: left;
  &.compact {
    padding: 0;
    font-size: 14px;
  }
  .offer-head,
  .tabs {
    display: flex;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    flex-wrap: wrap;
  }
  .tabs {
    justify-content: flex-start;
    margin-bottom: 20px;
  }
  h1 {
    font-size: clamp(22px, 3vw, 32px);
    margin: 12px 0;
  }
  article,
  .offer-grid > a {
    display: block;
    background: linear-gradient(110deg, #fff6ee, #fffdfb);
    border: 1px solid #ecd9cc;
    border-radius: 18px;
    padding: clamp(16px, 3vw, 28px);
    margin: 8px 0;
  }
  strong {
    display: block;
    color: #b83d0d;
    font-size: 22px;
    margin: 6px 0;
  }
  button {
    border: 1px solid #e2d7ca;
    border-radius: 24px;
    background: #fff;
    color: #853312;
    padding: 11px 18px;
    margin: 4px 8px 4px 0;
    cursor: pointer;
  }
  button.hot,
  button[aria-pressed="true"] {
    background: #b74112;
    color: white;
    border-color: #b74112;
  }
  button:disabled {
    opacity: 0.52;
    cursor: default;
  }
  a {
    color: #913412;
    font-weight: 600;
  }
  span,
  p {
    font-size: 14px;
    color: #665246;
  }
}
@media (max-width: 680px) {
  .offers-strip {
    padding: 0 14px;
    gap: 10px;
  }
  .offers .tabs {
    gap: 0;
  }
  .offers .tabs button {
    padding: 10px 12px;
  }
}
</style>

<style scoped lang="scss">
.flash-state {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  flex-wrap: wrap;
  margin-block: 1rem;
  a,
  button {
    display: inline-flex;
    align-items: center;
    min-height: 44px;
  }
}
</style>
