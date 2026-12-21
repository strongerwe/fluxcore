<script setup lang="ts">
import {
  computed,
  onBeforeUnmount,
  onMounted,
  ref,
  reactive,
  nextTick,
} from "vue";
import {
  useRouter,
  useRoute,
  onBeforeRouteUpdate,
  onBeforeRouteLeave,
} from "vue-router";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
import { message, type Product, type Summary } from "../catalog/model";
import { usePage } from "../catalog/records";
import DiscardDialog from "../catalog/DiscardDialog.vue";
import {
  cents,
  displayTime,
  offer,
  statusText,
  yuan,
  type Campaign,
  type Page,
} from "./model";
type Progress = {
  quota: number;
  issued: number;
  queued: number;
  failed: number;
  remaining: number;
  oldestQueuedAt: string | null;
  sampledAt: string;
};
type Receipt = { campaignId: string };
const session = useSession(),
  route = useRoute(),
  router = useRouter();
const flash = route.path.startsWith("/marketing/flash"),
  kind = flash ? "FLASH" : "COUPON",
  label = flash ? "秒杀活动" : "优惠券";
const base = flash ? "/marketing/flash" : "/marketing/coupons",
  id = String(route.params.campaignId || ""),
  fresh = route.path.endsWith("/new"),
  list = !fresh && !id;
const endpoint = id ? "campaigns/" + id : "campaigns";
const data = ref<Campaign>(),
  progress = ref<Progress>(),
  rows = ref<Campaign[]>([]),
  next = ref<string | null>(),
  error = ref(""),
  lag = ref(""),
  busy = ref(false),
  editing = ref(fresh);
const product = ref<Product>(),
  products = usePage<Summary>("products");
const draft = reactive({
  title: "",
  quota: 100,
  start: "",
  end: "",
  until: "",
  sale: "",
  threshold: "",
  reduction: "",
  sku: "",
});
const selected = computed(() =>
  product.value?.skus.find((s) => s.id === draft.sku && s.enabled),
);
const productHint = ref("");
async function describe(x: Campaign) {
  if (!("skuId" in x.rule) || !session.canCatalog) return;
  const rule = x.rule;
  try {
    const info = await session.catalog.request<Product>(
      "products/" + rule.productId,
    );
    const sku = info.skus.find((s) => s.id === rule.skuId);
    productHint.value = sku
      ? [
          info.name,
          Object.values(sku.specs).join(" / "),
          "当前原价 " + yuan(sku.priceCent),
        ].join(" · ")
      : "当前规格不可用";
  } catch (e) {
    productHint.value = message(e);
  }
}
const dirty = ref(false),
  discard = ref<InstanceType<typeof DiscardDialog>>(),
  dialog = ref<globalThis.HTMLDialogElement>(),
  action = ref<"publish" | "stop">("publish");
const recovery = "marketing.receipt." + session.profile!.id + "." + route.path;
const pending = ref(globalThis.sessionStorage.getItem(recovery) || "");
function remember() {
  globalThis.sessionStorage.setItem(
    position + ".scroll",
    String(globalThis.window.scrollY),
  );
}
const position = "marketing.page." + session.profile!.id + "." + kind;
let cursor = globalThis.sessionStorage.getItem(position) || undefined;
let alive = true,
  timer = 0,
  checking = false,
  revision = 0;
const local = (iso: string) =>
  new Date(Date.parse(iso) + 28800000).toISOString().slice(0, 19);
const iso = (s: string) => new Date(s + "+08:00").toISOString();
let saving = false;
const guard = async () =>
  !saving && (!dirty.value || !!(await discard.value?.ask()));
onBeforeRouteLeave(guard);
onBeforeRouteUpdate(guard);
onBeforeUnmount(() => {
  alive = false;
  globalThis.clearInterval(timer);
});
async function choose(pid: string, sku = "") {
  const rev = ++revision;
  product.value = undefined;
  draft.sku = "";
  error.value = "";
  try {
    const item = await session.catalog.request<Product>("products/" + pid);
    if (rev !== revision) return;
    product.value = item;
    draft.sku = sku;
  } catch (e) {
    error.value = message(e);
  }
}
function edit() {
  const x = data.value;
  if (x) {
    Object.assign(draft, {
      title: x.title,
      quota: x.quota,
      start: local(x.startAt),
      end: local(x.endAt),
    });
    const r = x.rule;
    if ("saleCent" in r) {
      draft.sale = (r.saleCent / 100).toFixed(2);
      void choose(r.productId, r.skuId);
    } else
      Object.assign(draft, {
        threshold: (r.thresholdCent / 100).toFixed(2),
        reduction: (r.reductionCent / 100).toFixed(2),
        until: local(r.useUntil),
      });
  }
  editing.value = true;
  if (flash) void products.load();
}
async function stats() {
  if (checking || globalThis.document.hidden || !id) return;
  checking = true;
  try {
    const progressResult = await session.marketing<Progress>(
      endpoint + "/progress",
    );
    if (!alive || editing.value) return;
    progress.value = progressResult;
    if (
      data.value &&
      ["LIVE", "SCHEDULED", "PREPARING"].includes(data.value.status)
    ) {
      const version = data.value.version;
      const active = await session.marketing<Campaign>(endpoint);
      if (alive && !editing.value && !saving && data.value.version === version)
        data.value = active;
    }
    lag.value = "";
  } catch (e) {
    lag.value = "进度未更新 · " + message(e);
  } finally {
    checking = false;
  }
}
async function load(page?: string) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    if (list) {
      const result = await session.marketing<Page<Campaign>>(
        "campaigns",
        "GET",
        { kind, cursor: page },
      );
      rows.value = result.items;
      next.value = result.nextCursor;
      cursor = page;
      globalThis.sessionStorage.setItem(position, page || "");
    } else if (id) {
      const item = await session.marketing<Campaign>(endpoint);
      if (item.kind !== kind) throw new RequestFailure("path");
      data.value = item;
      await Promise.all([describe(item), stats()]);
    } else if (session.canRunMarketing) edit();
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
onMounted(async () => {
  await load(cursor);
  if (!alive) return;
  if (list) {
    await nextTick();
    globalThis.window.scrollTo(
      0,
      Number(globalThis.sessionStorage.getItem(position + ".scroll") || 0),
    );
  }
  timer = globalThis.window.setInterval(() => {
    if (!globalThis.document.hidden && id && !editing.value && !busy.value)
      void stats();
  }, 5000);
});
function form() {
  const title = draft.title.trim();
  if (
    !title ||
    Array.from(title).length > 60 ||
    !Number.isInteger(draft.quota) ||
    draft.quota < 1 ||
    draft.quota > 100000
  )
    throw Error("请核对名称及总名额");
  const startAt = iso(draft.start),
    endAt = iso(draft.end);
  if (startAt >= endAt) throw Error("开始时间须早于结束时间");
  const common = { kind, title, quota: draft.quota, startAt, endAt };
  if (flash) {
    const saleCent = cents(draft.sale);
    if (
      !selected.value ||
      product.value?.status !== "ONLINE" ||
      !saleCent ||
      saleCent >= selected.value.priceCent
    )
      throw Error("请选择已上架规格，秒杀价须低于原价，最多两位小数");
    return {
      ...common,
      rule: { skuId: selected.value.id, productId: product.value.id, saleCent },
    };
  }
  const thresholdCent = cents(draft.threshold),
    reductionCent = cents(draft.reduction),
    useUntil = iso(draft.until);
  if (
    !thresholdCent ||
    !reductionCent ||
    reductionCent > thresholdCent ||
    useUntil <= endAt
  )
    throw Error("面额不能超过门槛，使用截止须晚于领取结束，金额最多两位小数");
  return { ...common, rule: { thresholdCent, reductionCent, useUntil } };
}
function confirmAction(value: "stop" | "publish") {
  action.value = value;
  dialog.value?.showModal();
}
async function save(mode: "draft" | "publish" | "stop" | "check") {
  if (busy.value || !session.canRunMarketing) return;
  dialog.value?.close();
  error.value = "";
  const check = mode === "check";
  let fields = {};
  if (mode === "draft") {
    try {
      fields = form();
    } catch (e) {
      error.value = e instanceof Error ? e.message : "请核对输入";
      return;
    }
  }
  if (
    mode === "publish" &&
    data.value &&
    Date.parse(data.value.startAt) <= Date.now()
  ) {
    error.value = "发布前请将开始时间改到未来";
    return;
  }
  busy.value = true;
  saving = true;
  try {
    if (!check) {
      pending.value = globalThis.crypto.randomUUID();
      globalThis.sessionStorage.setItem(recovery, pending.value);
    }
    const result = check
      ? await session.marketing<Receipt>("operations/" + pending.value)
      : await session.marketing<Receipt>(
          endpoint + (mode === "draft" ? "" : "/" + mode),
          mode === "draft" && id ? "PUT" : "POST",
          {
            ...fields,
            requestId: pending.value,
            ...(id ? { version: data.value?.version } : {}),
          },
        );
    if (!alive) return;
    globalThis.sessionStorage.removeItem(recovery);
    pending.value = "";
    dirty.value = false;
    editing.value = false;
    busy.value = false;
    saving = false;
    if (fresh) await router.replace(base + "/" + result.campaignId);
    else await load();
  } catch (e) {
    if (!check && e instanceof RequestFailure && e.status && e.status < 500) {
      pending.value = "";
      globalThis.sessionStorage.removeItem(recovery);
    }
    error.value = check
      ? "尚未定位操作，请稍后核对。" + message(e)
      : message(e);
    if (!check && e instanceof RequestFailure && e.kind === "conflict" && id) {
      try {
        const latest = await session.marketing<Campaign>(endpoint);
        error.value +=
          " · 当前版本 " + latest.version + "，请重新加载后核对商品与时间";
      } catch (f) {
        error.value = message(f);
      }
    }
  } finally {
    saving = false;
    busy.value = false;
  }
}
async function cancel() {
  if (!editing.value) {
    await router.push(base);
    return;
  }
  if (fresh) {
    await router.push(base);
    return;
  }
  if (await guard()) {
    dirty.value = false;
    editing.value = false;
    await load();
  }
}
</script>
<template>
  <section class="marketing">
    <div class="row">
      <h1>
        {{ editing ? (fresh ? "新建" : "编辑") + label : data?.title || label }}
      </h1>
      <RouterLink
        v-if="list && session.canRunMarketing"
        class="main"
        :to="base + '/new'"
        >＋ 新建{{ label }}</RouterLink
      >
      <button v-if="!list" @click="cancel">
        {{ editing ? "取消" : "返回列表" }}
      </button>
    </div>
    <p v-if="error" role="alert">
      {{ error }}
      <button v-if="!editing" @click="load(cursor)">重新加载</button>
    </p>
    <p v-if="pending" role="status">
      操作号 {{ pending }}
      <button :disabled="busy" @click="save('check')">核对结果</button>
    </p>
    <p v-if="busy" role="status">正在处理…</p>
    <template v-if="list">
      <p v-if="!busy && !error && !rows.length">暂无{{ label }}</p>
      <RouterLink
        v-for="x in rows"
        :key="x.campaignId"
        class="line"
        :to="base + '/' + x.campaignId"
        @click="remember"
      >
        <strong>{{ x.title }}</strong><span
          >{{ offer(x.rule) }} · {{ x.quota }} 份</span
        ><span>{{ displayTime(x.startAt) }} 起</span
        ><b>{{ statusText[x.status] }} ›</b>
      </RouterLink>
      <div class="row">
        <button v-if="cursor" @click="load()">首页</button
        ><button v-if="next" @click="load(next)">下一页</button>
      </div>
    </template>
    <form
      v-else-if="editing && session.canRunMarketing"
      @input="dirty = true"
      @submit.prevent="save('draft')"
    >
      <fieldset :disabled="busy || !!pending">
        <label
          >活动名称<input required maxlength="60" v-model="draft.title"
        /></label>
        <label
          >总名额 · 每人限一份<input
            type="number"
            min="1"
            max="100000"
            required
            v-model.number="draft.quota"
        /></label>
        <label
          >发放开始 · 北京时间<input
            type="datetime-local"
            step="1"
            required
            v-model="draft.start"
        /></label>
        <label
          >发放结束 · 北京时间<input
            type="datetime-local"
            step="1"
            required
            v-model="draft.end"
        /></label>
        <template v-if="flash">
          <label
            >搜索上架商品<input
              v-model="products.keyword.value"
              @keydown.enter.prevent="products.load()" /></label
          ><button type="button" @click="products.load()">搜索商品</button>
          <div
            v-if="products.result.value && products.result.value.total > 20"
            class="row"
          >
            <button
              type="button"
              :disabled="products.result.value.page === 1"
              @click="products.load(products.result.value.page - 1)"
            >
              上一页商品
            </button>
            <button
              type="button"
              :disabled="
                products.result.value.page * 20 >= products.result.value.total
              "
              @click="products.load(products.result.value.page + 1)"
            >
              下一页商品
            </button>
          </div>
          <p v-if="products.error.value">{{ products.error.value }}</p>
          <label
            >选择商品<select
              :value="product?.id || ''"
              @change="
                choose(($event.target as HTMLSelectElement).value);
                dirty = true;
              "
            >
              <option disabled value="">请选择</option>
              <option v-if="product" :value="product.id">
                {{ product.name }}
              </option>
              <option
                v-for="p in products.result.value?.items.filter(
                  (p) => p.status === 'ONLINE' && p.id !== product?.id,
                )"
                :key="p.id"
                :value="p.id"
              >
                {{ p.name }}
              </option>
            </select></label
          >
          <label
            >规格与原价<select v-model="draft.sku" required>
              <option disabled value="">请选择</option>
              <option
                v-for="s in product?.skus.filter((s) => s.enabled)"
                :key="s.id"
                :value="s.id"
              >
                {{ Object.values(s.specs).join(" / ") || s.code }} ·
                {{ yuan(s.priceCent) }}
              </option>
            </select></label
          >
          <label
            >秒杀价（元）<input
              required
              inputmode="decimal"
              v-model="draft.sale"
          /></label>
        </template>
        <template v-else>
          <label
            >使用门槛（元）<input
              required
              inputmode="decimal"
              v-model="draft.threshold" /></label
          ><label
            >减免金额（元）<input
              required
              inputmode="decimal"
              v-model="draft.reduction"
          /></label>
          <label
            >使用截止 · 北京时间<input
              type="datetime-local"
              step="1"
              required
              v-model="draft.until"
          /></label>
        </template>
        <button class="main">保存草稿</button>
      </fieldset>
    </form>
    <article v-else-if="data">
      <b>{{ statusText[data.status] }} · {{ offer(data.rule) }}</b>
      <p v-if="'skuId' in data.rule">
        {{ productHint }} · 商品 {{ data.rule.productId }} · SKU
        {{ data.rule.skuId }} · 名额不代表库存，以下单预占为准
      </p>
      <p v-else>全场通用 · 使用截止 {{ displayTime(data.rule.useUntil) }}</p>
      <p>
        {{ displayTime(data.startAt) }} 至
        {{ displayTime(data.endAt) }}（北京时间）
      </p>
      <div v-if="session.canRunMarketing" class="row">
        <template v-if="data.status === 'DRAFT'"
          ><button @click="edit">编辑草稿</button
          ><button
            class="main"
            :disabled="busy || !!pending"
            @click="confirmAction('publish')"
          >
            发布活动
          </button></template
        >
        <button
          v-else-if="['LIVE', 'PREPARING', 'SCHEDULED'].includes(data.status)"
          :disabled="busy || !!pending"
          @click="confirmAction('stop')"
        >
          停止发放
        </button>
      </div>
      <hr />
      <div class="row">
        <h2>发放进度</h2>
        <button @click="stats">刷新</button>
      </div>
      <p v-if="lag" role="alert">{{ lag }}</p>
      <template v-if="progress">
        <div class="meter">
          <i
            :style="{ width: (progress.issued / progress.quota) * 100 + '%' }"
          /><i
            :style="{ width: (progress.queued / progress.quota) * 100 + '%' }"
          />
        </div>
        <p>
          总名额 {{ progress.quota }} · 已发 {{ progress.issued }} · 排队
          {{ progress.queued }} · 剩余 {{ progress.remaining }} · 失败
          {{ progress.failed }}
        </p>
        <small
          >{{
            progress.oldestQueuedAt
              ? "最早等待 " + displayTime(progress.oldestQueuedAt)
              : "暂无等待"
          }}
          · 采样于 {{ displayTime(progress.sampledAt) }} · 消息积压未知</small
        >
      </template>
      <dialog ref="dialog" aria-label="确认操作">
        <h2>{{ action === "stop" ? "停止发放" : "发布活动" }}？</h2>
        <strong
          >{{ data.title }} · {{ offer(data.rule) }} ·
          {{ data.quota }} 份</strong
        >
        <p>
          {{
            "skuId" in data.rule
              ? productHint + " · SKU " + data.rule.skuId
              : "全场满减 · 截止 " + displayTime(data.rule.useUntil)
          }}
        </p>
        <p>
          {{ displayTime(data.startAt) }} 至
          {{ displayTime(data.endAt) }}（北京时间）
        </p>
        <p>
          {{
            action === "stop"
              ? "仅停止新领取，已受理的权益不受影响。"
              : "发布后将无法修改规则。"
          }}
        </p>
        <div class="row">
          <button autofocus @click="dialog?.close()">取消</button
          ><button class="main" @click="save(action)">
            确认{{ action === "stop" ? "停止" : "发布" }}
          </button>
        </div>
      </dialog>
    </article>
    <p v-else-if="fresh">无新建权限</p>
    <DiscardDialog ref="discard" subject="活动" />
  </section>
</template>
<style scoped lang="scss">
.marketing {
  color: #173d38;
  overflow-wrap: anywhere;
  padding: clamp(14px, 3vw, 32px);
  background: white;
  border-radius: 18px;
  line-height: 1.65;
  .row,
  .line {
    display: flex;
    flex-wrap: wrap;
    gap: 12px;
    align-items: center;
    justify-content: space-between;
    margin: 14px 0;
  }
  .line {
    padding: 20px 4px;
    border-bottom: 1px solid #e0ebe7;
    text-decoration: none;
    color: inherit;
    strong {
      flex: 1;
    }
    b {
      color: #08786b;
    }
  }
  h1,
  h2 {
    font-size: clamp(19px, 2vw, 24px);
    margin: 0;
  }
  button,
  .main,
  input,
  select {
    border-radius: 10px;
    padding: 11px 16px;
    border: 1px solid #b8d2cd;
    background: white;
    color: #075e53;
    font: inherit;
    text-decoration: none;
    max-width: 100%;
    box-sizing: border-box;
  }
  button,
  .main {
    font-weight: 600;
    cursor: pointer;
  }
  .main,
  .meter i {
    background: #006d61;
    color: white;
  }
  button:disabled {
    opacity: 0.55;
  }
  fieldset {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(min(100%, 290px), 1fr));
    border: 0;
    padding: 0;
    gap: 18px;
    align-items: end;
  }
  label {
    display: grid;
    gap: 6px;
    min-width: 0;
  }
  input,
  select {
    width: 100%;
    min-width: 0;
    color: #163935;
  }
  hr {
    border: 0;
    border-top: 1px solid #e0ebe7;
    margin: 28px 0;
  }
  .meter {
    display: flex;
    background: #edf4f1;
    height: 12px;
    border-radius: 8px;
    overflow: hidden;
    i + i {
      background: #e5a13d;
    }
  }
  dialog {
    width: min(420px, 85vw);
    box-sizing: border-box;
    border: 0;
    border-radius: 20px;
    color: inherit;
    padding: 24px;
    box-shadow: 0 18px 64px #103d3926;
    &::backdrop {
      background: #0f323968;
    }
  }
  [role="alert"] {
    color: #a63620;
  }
  @media (max-width: 680px) {
    .line {
      display: grid;
      gap: 4px;
    }
    .row {
      gap: 8px;
    }
  }
}
</style>
