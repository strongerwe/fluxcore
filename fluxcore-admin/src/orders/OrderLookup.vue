<script setup lang="ts">
import { ref } from "vue";
import { normalizeOrder, states, type Snapshot } from "./model";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
const session = useSession();
const text = ref(""),
  data = ref<Snapshot>(),
  busy = ref(false),
  error = ref("");
const stock = {
  UNKNOWN: "待核实",
  RESERVED: "已预占",
  RELEASED: "已释放",
  REJECTED: "预占失败",
};
const reasons = {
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
  data.value = undefined;
  busy.value = false;
  error.value = "";
}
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
  try {
    const result = await session.order<Snapshot>(id);
    if (current === revision) data.value = result;
  } catch (e) {
    if (current !== revision) return;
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
    <h1>订单查询</h1>
    <form @submit.prevent="lookup">
      <label for="number">订单号</label>
      <input
        id="number"
        v-model="text"
        autocomplete="off"
        placeholder="粘贴完整订单号"
        @input="clear"
      />
      <button class="action" :disabled="busy">
        {{ busy ? "查询中…" : data ? "刷新" : "查询" }}
      </button>
    </form>
    <p role="alert" v-if="error">{{ error }}</p>
    <article v-if="data" aria-live="polite">
      <small>{{ data.orderNo }}</small>
      <h2>{{ states[data.status] }} · {{ stock[data.stockState] }}</h2>
      <p>提交 {{ time(data.createdAt) }} · 更新 {{ time(data.updatedAt) }}</p>
      <p v-if="data.reservedAt">预占 {{ time(data.reservedAt) }}</p>
      <p v-if="data.deadlineAt">截止 {{ time(data.deadlineAt) }}</p>
      <p v-if="data.closeReason">关闭原因 · {{ reasons[data.closeReason] }}</p>
      <div v-for="line in data.lines" :key="line.skuId">
        <span
          >{{ line.name }} · {{ Object.values(line.specs).join(" / ")
          }}<br />SKU {{ line.skuId }}</span
        >
        <span>{{ price(line.unitPriceCent) }} × {{ line.quantity }}</span>
        <b>{{ price(line.lineCent) }}</b>
      </div>
      <h3>应付 {{ price(data.amountCent) }}</h3>
      <small>支付暂未接入 · 仅供核对</small>
    </article>
  </section>
</template>
<style scoped lang="scss">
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
