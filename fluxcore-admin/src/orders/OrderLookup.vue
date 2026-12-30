<script setup lang="ts">
import { benefitState, yuan } from "../marketing/model";
import { onMounted, ref } from "vue";
import { onBeforeRouteUpdate } from "vue-router";
import {
  comparePayment,
  type Payment,
  normalizeOrder,
  states,
  type Snapshot,
} from "./model";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
import OrderSearch from "./OrderSearch.vue";
const searchEnabled = import.meta.env.VITE_SEARCH_LOCAL === "true";
function selectOrder(no: string) {
  text.value = no;
  void lookup();
}
const session = useSession();
const props = defineProps<{ payment?: boolean }>();
onBeforeRouteUpdate((to) => {
  if (to.path === "/trade/fulfillments" && data.value && session.canFulfill) {
    globalThis.history.replaceState(
      { ...globalThis.history.state, linkedOrder: data.value.orderNo },
      "",
    );
  }
});
const linked = normalizeOrder(
  String(globalThis.history?.state?.linkedOrder ?? ""),
);
const paymentData = ref<Payment>(),
  paymentError = ref(""),
  payBusy = ref(false);
const text = ref(linked),
  data = ref<Snapshot>(),
  busy = ref(false),
  error = ref("");
const stock = {
  CONFIRMED: "已扣减",
  UNKNOWN: "待核实",
  RESERVED: "已预占",
  RELEASED: "已释放",
  REJECTED: "预占失败",
};
const reasons = {
  USER_CANCELLED: "买家主动取消",
  BENEFIT_REJECTED: "权益锁定失败",
  INSUFFICIENT: "库存不足",
  CREATE_TIMEOUT: "确认库存超时",
  PAYMENT_TIMEOUT: "待支付超时",
};
const time = (s: string) =>
  new Date(s).toLocaleString("zh-CN", { hour12: false });
const price = (n: number) => "¥" + (n / 100).toFixed(2);
let revision = 0;
function clear() {
  revision++;
  paymentData.value = undefined;
  paymentError.value = "";
  payBusy.value = false;
  data.value = undefined;
  busy.value = false;
  error.value = "";
}
async function paymentLookup(id: string, current: number) {
  payBusy.value = true;
  try {
    const result = await session.order<Payment>(id, true);
    if (current === revision && session.canPayments) paymentData.value = result;
  } catch (e) {
    if (current !== revision) return;
    const f = e instanceof RequestFailure ? e : undefined;
    if (f?.status === 403 || f?.status === 401) {
      clear();
      error.value = "访问权限已改变，请刷新身份";
      return;
    }
    paymentError.value =
      (f?.status === 404
        ? "暂无模拟支付记录，请稍后重新核对"
        : "支付查询失败，请重试") +
      (f?.traceId ? " · 追踪号 " + f.traceId : "");
  } finally {
    if (current === revision) payBusy.value = false;
  }
}
onMounted(() => {
  if (linked) void lookup();
});
async function lookup() {
  clear();
  const id = normalizeOrder(text.value);
  if (!id) {
    error.value = "请输入 FC 开头的完整订单号，后接 32 位数字或 A–F 字母";
    return;
  }
  text.value = id;
  const current = revision;
  busy.value = true;
  if (props.payment) void paymentLookup(id, current);
  try {
    const result = await session.order<Snapshot>(id);
    if (current === revision) data.value = result;
  } catch (e) {
    if (current !== revision) return;
    if (
      props.payment &&
      e instanceof RequestFailure &&
      (e.status === 403 || e.status === 401)
    )
      clear();
    const f = e instanceof RequestFailure ? e : undefined;
    error.value =
      (f?.status === 404
        ? "未找到该订单"
        : f?.status === 403
          ? "无订单查看权限"
          : "查询失败，请重试") + (f?.traceId ? " · 追踪号 " + f.traceId : "");
  } finally {
    if (current === revision) busy.value = false;
  }
}
</script>
<template>
  <section class="lookup">
    <h1>{{ payment ? "支付记录" : "订单查询" }}</h1>
    <OrderSearch
      v-if="!payment && searchEnabled && session.canOrders"
      @open="selectOrder"
      @active="clear"
    />
    <p v-if="payment">仅模拟 · 只读，按订单号核对到账与库存</p>
    <form @submit.prevent="lookup">
      <label for="number">订单号</label>
      <input
        id="number"
        v-model="text"
        autocomplete="off"
        placeholder="粘贴完整订单号"
        @input="clear"
      />
      <button class="action" :disabled="busy || payBusy">
        {{
          busy || payBusy
            ? "查询中…"
            : payment && (data || paymentData)
              ? "重新核对"
              : data
                ? "刷新"
                : "查询"
        }}
      </button>
    </form>
    <p role="alert" v-if="error">{{ error }}</p>
    <p role="alert" v-if="paymentError">{{ paymentError }}</p>
    <p v-if="payment && data && paymentData" class="comparison" role="status">
      {{ comparePayment(data, paymentData) }}
    </p>
    <section :class="{ pair: payment }">
      <article v-if="paymentData" aria-live="polite">
        <small>本地模拟 · {{ paymentData.orderNo }}</small>
        <h2>
          {{
            {
              PENDING: "支付处理中",
              SUCCEEDED: "模拟到账",
              CLOSED: "支付已关闭",
            }[paymentData.state]
          }}
          · {{ price(paymentData.amountCent) }} CNY
        </h2>
        <p>支付号 {{ paymentData.paymentNo }}</p>
        <p>交易号 {{ paymentData.transactionNo ?? "暂无" }}</p>
        <p>创建 {{ time(paymentData.createdAt) }}</p>
        <p v-if="paymentData.paidAt">到账 {{ time(paymentData.paidAt) }}</p>
        <p>更新 {{ time(paymentData.updatedAt) }}</p>
        <p v-if="paymentData.closeRequested">已收到关闭请求</p>
      </article>
      <article v-if="data" aria-live="polite">
        <small>{{ data.orderNo }}</small><RouterLink
          v-if="session.canAfterSales"
          :to="{ path: '/trade/after-sales', query: { orderNo: data.orderNo } }"
          >查看售后</RouterLink
        >
        <RouterLink
          v-if="session.canFulfill && !payment && data.status === 'PAID'"
          :to="{
            path: '/trade/fulfillments',
            state: { linkedOrder: data.orderNo },
          }"
          >查看履约 →</RouterLink
        >
        <h2>{{ states[data.status] }} · {{ stock[data.stockState] }}</h2>
        <p v-if="data.promotion">
          {{ data.promotion.kind === "FLASH" ? "秒杀" : "满减券" }} ·
          {{ data.promotion.title }}<br />商品
          {{ yuan(data.promotion.subtotalCent) }} · 优惠 −{{
            yuan(data.promotion.discountCent)
          }}
          · {{ benefitState[data.promotion.state] }}
          {{ data.promotion.review ? " · 待核对" : "" }}
        </p>
        <p v-if="data.stockReview">库存确认待核对</p>
        <p v-if="data.paymentState === 'REVIEW'">
          已关闭订单检测到模拟到账，待核对
        </p>
        <RouterLink
          v-if="session.canPayments"
          :to="{
            path: payment ? '/trade/orders' : '/trade/payments',
            state: { linkedOrder: data.orderNo },
          }"
          >{{ payment ? "查看订单" : "核对支付" }} →</RouterLink
        >
        <p>提交 {{ time(data.createdAt) }} · 更新 {{ time(data.updatedAt) }}</p>
        <p v-if="data.reservedAt">预占 {{ time(data.reservedAt) }}</p>
        <p v-if="data.deadlineAt">截止 {{ time(data.deadlineAt) }}</p>
        <p v-if="data.closeReason">
          关闭原因 · {{ reasons[data.closeReason] }}
        </p>
        <div v-for="line in data.lines" :key="line.skuId">
          <span
            >{{ line.name }} · {{ Object.values(line.specs).join(" / ")
            }}<br />SKU {{ line.skuId }}</span
          >
          <span>{{ price(line.unitPriceCent) }} × {{ line.quantity }}</span>
          <b>{{ price(line.lineCent) }}</b>
        </div>
        <h3>应付 {{ price(data.amountCent) }}</h3>
      </article>
    </section>
  </section>
</template>
<style scoped lang="scss">
.pair {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 335px), 1fr));
  gap: 14px;
}
.comparison {
  padding: 14px;
  border-radius: 10px;
  background: #f4eee1;
  color: #693c0a;
}
.lookup {
  max-width: 920px;
  overflow-wrap: anywhere;
  form,
  article {
    background: white;
    padding: clamp(14px, 3vw, 30px);
    border: 1px solid #d8e6e3;
    border-radius: 16px;
    margin: 1rem 0;
  }
  form,
  article div {
    display: flex;
    align-items: center;
    gap: 16px;
    flex-wrap: wrap;
  }
  input {
    flex: 1;
    min-width: 0;
    padding: 12px;
    border: 1px solid #a3bbb6;
    border-radius: 9px;
    font: inherit;
  }
  article div {
    border-block: 1px solid #d8e6e3;
    padding: 20px 0;
    justify-content: space-between;
  }
  small,
  p {
    color: #526865;
  }
  h3 {
    text-align: right;
  }
  button {
    background: #00574d;
    color: white;
    border: 0;
    border-radius: 10px;
    padding: 12px 22px;
  }
  @media (max-width: 650px) {
    form {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
    }
    article div span:first-child {
      width: 100%;
    }
  }
}
</style>
