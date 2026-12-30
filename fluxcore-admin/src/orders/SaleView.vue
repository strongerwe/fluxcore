<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, nextTick } from "vue";
import {
  useRoute,
  useRouter,
  onBeforeRouteLeave,
  onBeforeRouteUpdate,
} from "vue-router";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
const route = useRoute(),
  router = useRouter(),
  session = useSession();
const sale = String(route.params.caseNo || "");
const labels: Record<string, string> = {
  PENDING_REVIEW: "待审核",
  REJECTED: "已驳回",
  WITHDRAWN: "已撤回",
  WAIT_RETURN: "待寄回",
  WAIT_INSPECTION: "待验收",
  REFUNDING: "模拟退款中",
  RESTOCKING: "已退款待回补",
  COMPLETED: "售后完成",
  REVIEW: "待核对",
};
const reasons: Record<string, string> = {
  CHANGED_MIND: "不想要了",
  WRONG_ITEM: "商品发错",
  OTHER: "其他",
  DAMAGED: "商品损坏",
  INCOMPLETE: "数量不符",
  INELIGIBLE: "不符合条件",
  EVIDENCE_MISMATCH: "凭证不符",
  CONFLICT: "待核对",
  IN_TRANSIT: "运输中，签收后可申请",
  EXPIRED: "已超过签收后 168 小时",
  UNSUPPORTED_PROMOTION: "营销订单暂不支持售后",
  ZERO_AMOUNT: "零元订单不支持退款",
  UNSETTLED: "交易尚未结算",
  ACTIVE_CASE: "已有售后申请",
  REFUNDED: "已模拟退款",
  DISABLED: "暂不接受新申请",
};
const actions: Record<string, string> = {
  apply: "申请",
  withdraw: "撤回申请",
  "return-shipment": "登记寄回",
  APPROVE: "审核通过",
  REJECT: "驳回",
  ACCEPT: "验收通过",
  EXCEPTION: "登记异常",
};
type Summary = {
  caseNo: string;
  orderNo: string;
  amountCent: number;
  type: string;
  state: string;
  createdAt: string;
  updatedAt: string;
};
type Page = { items: Summary[]; nextCursor?: string };
type Detail = Summary & {
  reason: string;
  version: number;
  allowedActions: string[];
  returnShipment?: { carrier: string; trackingNo: string };
  refundAt?: string;
  restockedAt?: string;
  reviewStage?: string;
  lines: { name: string; quantity: number; skuId: string }[];
  timeline: {
    at: string;
    state: string;
    reasonCode?: string;
    maskedOperator?: string;
    traceId?: string;
  }[];
};
const item = ref<Detail>(),
  rows = ref<Summary[]>([]),
  cursor = ref<string>(),
  busy = ref(false),
  error = ref(""),
  choice = ref(""),
  reason = ref(""),
  dialog = ref<globalThis.HTMLDialogElement>(),
  cancel = ref<globalThis.HTMLButtonElement>();
const yuan = (n: number) => "¥" + (n / 100).toFixed(2);
const time = (s: string) =>
  new Date(s).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai" });
const kind = (s: string) => (s === "REFUND_ONLY" ? "仅退款" : "退货退款");
const path = "after-sales/" + sale;

const state = ref(String(route.query.state || "ALL")),
  field = ref(route.query.caseNo ? "caseNo" : "orderNo"),
  number = ref(String(route.query.caseNo || route.query.orderNo || ""));
const back = { path: "/trade/after-sales", query: route.query },
  target = sale || "list";
const open = (id: string) =>
  router.push({ path: back.path + "/" + id, query: route.query });
function validate(data: Detail) {
  if (data.caseNo !== sale) throw Error();
}
function list(cursor?: string) {
  return session.sale<Page>("after-sales", { ...route.query, cursor });
}
function filter() {
  const value = number.value.trim().toUpperCase();
  if (
    value &&
    !(field.value === "caseNo" ? /^AS[A-F0-9]{32}$/ : /^FC[A-F0-9]{32}$/).test(
      value,
    )
  ) {
    error.value = "请检查号码类型和完整编号";
    return;
  }
  const dest = {
    path: back.path,
    query: { state: state.value, ...(value ? { [field.value]: value } : {}) },
  };
  if (router.resolve(dest).fullPath === route.fullPath) void load();
  else void router.replace(dest);
}
const dirty = () => !!reason.value;
function resetDraft() {
  reason.value = "";
  choice.value = "";
}
const valid = () =>
  !["REJECT", "EXCEPTION"].includes(choice.value) || !!reason.value;
function payload(): [string, unknown] {
  return [
    path +
      "/" +
      (choice.value === "APPROVE" || choice.value === "REJECT"
        ? "review"
        : "inspection"),
    {
      version: item.value?.version,
      decision: choice.value,
      ...(reason.value ? { reasonCode: reason.value } : {}),
    },
  ];
}

const storage = "sale." + session.profile?.id + "." + target;
const pending = ref(globalThis.sessionStorage.getItem(storage));
let active = true,
  timer: number | undefined,
  step = 0;
function show(data: Detail) {
  if (!active) return;
  validate(data);
  item.value = data;
  if (["REFUNDING", "RESTOCKING"].includes(data.state) && step < 3)
    timer = globalThis.window.setTimeout(
      () => load(),
      [2000, 5000, 10000][step++],
    );
}
function failure(e: unknown) {
  const err = e instanceof RequestFailure ? e : undefined;
  error.value =
    (err?.kind === "forbidden"
      ? "无权操作"
      : err?.kind === "login"
        ? "请重新登录"
        : err?.kind === "conflict"
          ? "状态或运单冲突，请核对最新信息"
          : "暂时无法核实，请稍后重查") +
    (err?.traceId ? " · " + err.traceId : "");
}
async function load(more = false) {
  if (busy.value) return;
  globalThis.clearTimeout(timer);
  busy.value = true;
  error.value = "";
  try {
    if (pending.value) {
      const receipt = await session.sale<{ caseNo: string }>(
        "after-sales/requests/" + pending.value,
      );
      const data = await session.sale<Detail>("after-sales/" + receipt.caseNo);
      if (!active) return;
      validate(data);
      clear();
      if (!sale) {
        await open(data.caseNo);
        return;
      }
      show(data);
    } else if (sale) show(await session.sale<Detail>(path));
    else {
      const page = await list(more ? cursor.value : undefined);
      rows.value = more ? [...rows.value, ...page.items] : page.items;
      cursor.value = page.nextCursor;
    }
  } catch (e) {
    item.value = undefined;
    rows.value = [];
    cursor.value = undefined;
    failure(e);
  } finally {
    busy.value = false;
  }
}
function clear() {
  globalThis.sessionStorage.removeItem(storage);
  pending.value = null;
}
function ask(action: string) {
  if (choice.value !== action) reason.value = "";
  choice.value = action;
  dialog.value?.showModal();
  void nextTick(() => cancel.value?.focus());
}
let resolveLeave: ((v: boolean) => void) | undefined;
function leave() {
  if (!session.active) return true;
  if (busy.value && pending.value) return false;
  if (!dirty() || !session.active) return true;
  return new Promise<boolean>((resolve) => {
    resolveLeave = resolve;
    discard.value = true;
    dialog.value?.showModal();
    void nextTick(() => cancel.value?.focus());
  });
}
const discard = ref(false);
function close(yes = false) {
  if (discard.value) {
    resolveLeave?.(yes);
    resolveLeave = undefined;
    discard.value = false;
    if (!yes && choice.value) return;
  }
  dialog.value?.close();
}
onBeforeRouteLeave(leave);
onBeforeRouteUpdate(leave);
async function submit() {
  if (busy.value || pending.value) return;
  const [url, body] = payload();
  const key = globalThis.crypto.randomUUID();
  globalThis.sessionStorage.setItem(storage, key);
  pending.value = key;
  busy.value = true;
  error.value = "";
  dialog.value?.close();
  resetDraft();
  let conflict = false;
  try {
    const data = await session.sale<Detail>(url, body, key);
    if (!active) return;
    validate(data);
    clear();
    step = 0;
    if (sale) show(data);
    else {
      busy.value = false;
      await open(data.caseNo);
    }
  } catch (e) {
    if (!active) return;
    failure(e);
    if (
      e instanceof RequestFailure &&
      [
        "conflict",
        "forbidden",
        "login",
        ...(e.status === 400 || e.status === 404 ? ["http"] : []),
        "missing",
        "limited",
      ].includes(e.kind)
    ) {
      clear();
      conflict = e.kind === "conflict" || e.status === 400;
    }
    item.value = undefined;
  } finally {
    busy.value = false;
  }
  if (conflict) {
    const msg = error.value;
    await load();
    error.value = msg + " " + error.value;
  }
}
onMounted(() => load());
onBeforeUnmount(() => {
  active = false;
  globalThis.clearTimeout(timer);
});
</script>
<template>
  <section class="sales">
    <header>
      <h2>售后管理</h2>
      <RouterLink v-if="sale" :to="back">返回列表</RouterLink>
      <button
        :disabled="busy"
        @click="
          step = 0;
          load();
        "
      >
        {{ pending ? "核查原请求" : "刷新进度" }}
      </button>
    </header>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="pending && !busy" role="status">
      结果待确认，请核查原请求，勿重复提交。
    </p>
    <p v-if="busy" class="loading">正在核对…</p>
    <template v-if="!sale && !pending">
      <form class="tools" @submit.prevent="filter">
        <select v-model="state" aria-label="售后状态">
          <option value="ALL">全部状态</option>
          <option v-for="(name, id) in labels" :key="id" :value="id">
            {{ name }}
          </option>
        </select>
        <select v-model="field" aria-label="号码类型">
          <option value="orderNo">订单号</option>
          <option value="caseNo">售后号</option>
        </select>
        <input
          v-model="number"
          aria-label="精确查询"
          placeholder="输入完整号码"
        /><button class="primary" :disabled="busy">查询</button
        ><button
          type="button"
          @click="
            state = 'ALL';
            field = 'orderNo';
            number = '';
            filter();
          "
        >
          重置
        </button>
      </form>
      <p v-if="!busy && !error && !rows.length">暂无符合条件的售后单</p>
      <button
        v-for="row in rows"
        :key="row.caseNo"
        class="record"
        @click="open(row.caseNo)"
      >
        <span
          >{{ row.caseNo }} · {{ kind(row.type)
          }}<small>{{ row.orderNo }} · {{ time(row.createdAt) }}</small></span
        ><strong>{{ yuan(row.amountCent) }} · {{ labels[row.state] }} →</strong>
      </button>
      <button v-if="cursor" :disabled="busy" @click="load(true)">
        加载更多
      </button>
    </template>
    <template v-if="item && !pending">
      <div class="summary">
        <strong
          >{{ labels[item.state] }} · {{ kind(item.type) }}
          {{ yuan(item.amountCent) }}</strong
        >
        <p>订单 {{ item.orderNo }} · 售后 {{ item.caseNo }}</p>
        <p>原因 · {{ reasons[item.reason] }}</p>
        <p v-for="line in item.lines" :key="line.skuId">
          {{ line.name }} × {{ line.quantity }}
        </p>
        <p v-if="item.returnShipment">
          模拟寄回 · {{ item.returnShipment.carrier }}
          {{ item.returnShipment.trackingNo }}
        </p>
        <p v-if="item.refundAt">
          模拟退款已到账 {{ yuan(item.amountCent) }} ·
          {{ time(item.refundAt) }}，无需再次申请
        </p>
        <p v-if="item.restockedAt">已回补 · {{ time(item.restockedAt) }}</p>
      </div>
      <p
        role="status"
        v-if="
          ['REFUNDING', 'RESTOCKING'].includes(item.state) &&
          Date.now() - Date.parse(item.updatedAt) > 60000
        "
      >
        处理超过一分钟，结果待核对。请刷新进度，无需再次提交。
      </p>
      <ol>
        <li v-for="(e, index) in item.timeline" :key="index">
          {{ time(e.at) }} · {{ labels[e.state] }}
          {{ reasons[e.reasonCode || ""]
          }}<small v-if="e.maskedOperator"
            >{{ e.maskedOperator }} · {{ e.traceId }}</small
          >
        </li>
      </ol>

      <p v-if="item.reviewStage">待核对 · {{ item.reviewStage }}</p>
      <div class="tools" v-if="item.allowedActions.includes('review')">
        <button class="primary" :disabled="busy" @click="ask('APPROVE')">
          审核通过</button
        ><button :disabled="busy" @click="ask('REJECT')">驳回</button>
      </div>
      <div class="tools" v-if="item.allowedActions.includes('inspection')">
        <button class="primary" :disabled="busy" @click="ask('ACCEPT')">
          验收通过</button
        ><button :disabled="busy" @click="ask('EXCEPTION')">登记异常</button>
      </div>
    </template>
    <dialog ref="dialog" aria-labelledby="sale-title" @cancel.prevent="close()">
      <h3 id="sale-title">
        {{ discard ? "放弃未保存的修改？" : actions[choice] }}
      </h3>
      <template v-if="discard"
        ><button ref="cancel" @click="close()">继续编辑</button
        ><button @click="close(true)">放弃修改</button></template
      >
      <form v-else @submit.prevent="submit">
        <template v-if="item"
          ><p>{{ kind(item.type) }} · 整单 {{ yuan(item.amountCent) }}</p>
          <p v-if="choice === 'APPROVE'">
            {{
              item.type === "REFUND_ONLY"
                ? "通过后将发起模拟退款，无法撤销。"
                : "通过后等待买家寄回，验收后才退款。"
            }}
          </p>
          <p v-if="choice === 'ACCEPT'">
            请确认商品与数量完整可回库，将发起模拟退款和库存回补。
          </p>
          <p v-if="choice === 'EXCEPTION'">将转入待核对，暂停退款和回补。</p>
          <label v-if="choice === 'EXCEPTION' || choice === 'REJECT'"
            >原因<select v-model="reason">
              <option value="">请选择</option>
              <option
                v-for="code in choice === 'REJECT'
                  ? ['INELIGIBLE', 'EVIDENCE_MISMATCH']
                  : ['DAMAGED', 'INCOMPLETE', 'WRONG_ITEM']"
                :key="code"
                :value="code"
              >
                {{ reasons[code] }}
              </option>
            </select></label
          ></template
        >
        <footer>
          <button ref="cancel" type="button" @click="close()">取消</button
          ><button class="primary" :disabled="busy || !valid()">
            确认{{ actions[choice] }}
          </button>
        </footer>
      </form>
    </dialog>
  </section>
</template>
<style scoped lang="scss">
.sales {
  --accent: #006659;
  background: white;
  border-radius: 16px;
  padding: clamp(16px, 3vw, 32px);
  margin-block: 16px;
  overflow-wrap: anywhere;
  min-width: 0;
  text-align: left;
  header,
  footer,
  .record,
  .tools {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 12px;
  }
  h2 {
    font-size: 21px;
    margin: 0 auto 0 0;
  }
  header,
  footer {
    padding-block: 12px;
  }
  .summary,
  .loading {
    background: #f5f7f7;
    padding: 16px;
    border-radius: 12px;
  }
  strong,
  a {
    color: var(--accent);
  }
  small {
    display: block;
    color: #586569;
    margin-top: 6px;
  }
  button,
  input,
  select {
    background: white;
    color: inherit;
    font: inherit;
    border: 1px solid #b9ccc8;
    border-radius: 9px;
    padding: 10px;
    min-width: 0;
    max-width: 100%;
  }
  button {
    cursor: pointer;
  }
  button:disabled {
    opacity: 0.55;
    cursor: default;
  }
  .primary {
    background: var(--accent);
    color: white;
    border-color: transparent;
  }
  .record {
    width: 100%;
    text-align: left;
    justify-content: space-between;
    margin-block: 12px;
    padding: 16px;
  }
  .record:hover {
    border-color: var(--accent);
  }
  [role="alert"] {
    color: #963b19;
  }
  dialog {
    color: inherit;
    border: 0;
    border-radius: 18px;
    width: min(430px, 90vw);
    padding: 24px;
    box-sizing: border-box;
  }
  dialog::backdrop {
    background: #10292775;
  }
  li {
    padding: 7px;
  }
  footer {
    justify-content: flex-end;
  }
  label {
    display: grid;
    gap: 6px;
    margin-block: 12px;
  }
  @media (max-width: 480px) {
    .record,
    footer,
    .tools {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
    }
  }
}
</style>
