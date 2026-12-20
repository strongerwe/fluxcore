<script setup lang="ts">
import { computed, ref, onBeforeUnmount, onMounted } from "vue";
import { useRoute } from "vue-router";
import { useSession } from "../auth/session";
import { money } from "../catalog/products";
import { hint } from "../member/state";
import { RequestFailure } from "../api/client";
import BasketSummary from "./BasketSummary.vue";
import {
  states,
  reasons,
  time,
  countdown,
  pendingStatus,
  type Summary,
  type Detail,
} from "./model";
const no = String(useRoute().params.no || "");
const session = useSession();
const rows = ref<Summary[]>([]),
  cursor = ref<string | null>(),
  busy = ref(false),
  error = ref(""),
  detail = ref<Detail>(),
  now = ref(Date.now()),
  copied = ref("");
const remaining = computed(() =>
  detail.value?.deadlineAt
    ? countdown(detail.value.deadlineAt, now.value + session.clockOffset)
    : "",
);
let live = true,
  timer = 0,
  clock = 0,
  count = 0,
  expired = "";
async function load(more = false) {
  if (!live || busy.value) return;
  globalThis.clearTimeout(timer);
  busy.value = true;
  error.value = "";
  try {
    if (no) {
      const result = await session.member<Detail>("orders/" + no);
      if (!live) return;
      detail.value = result;
      if (
        pendingStatus(result.status) &&
        !globalThis.document.hidden &&
        count++ < 10
      )
        timer = globalThis.window.setTimeout(() => void load(), 2000);
    } else {
      const page = await session.member<{
        items: Summary[];
        nextCursor: string | null;
      }>("orders", "GET", more ? { cursor: cursor.value } : undefined);
      if (!live) return;
      rows.value = more ? [...rows.value, ...page.items] : page.items;
      cursor.value = page.nextCursor;
    }
  } catch (e) {
    error.value = hint(e);
    if (
      e instanceof RequestFailure &&
      ["forbidden", "missing", "login"].includes(e.kind)
    ) {
      detail.value = undefined;
      rows.value = [];
      cursor.value = null;
    }
  } finally {
    busy.value = false;
  }
}
function refresh() {
  count = 0;
  void load();
}
function visible() {
  if (globalThis.document.hidden) globalThis.clearTimeout(timer);
  else if (no) refresh();
}
async function copy() {
  try {
    await globalThis.navigator.clipboard.writeText(no);
    copied.value = "已复制";
  } catch {
    copied.value = "请选中订单号手动复制";
  }
}
onMounted(() => {
  globalThis.document.addEventListener("visibilitychange", visible);
  clock = globalThis.window.setInterval(() => {
    now.value = Date.now();
    const deadline = detail.value?.deadlineAt;
    if (
      deadline &&
      remaining.value === "00:00" &&
      expired !== deadline &&
      !globalThis.document.hidden &&
      !busy.value
    ) {
      expired = deadline;
      refresh();
    }
  }, 1000);
  refresh();
});
onBeforeUnmount(() => {
  live = false;
  globalThis.clearTimeout(timer);
  globalThis.clearInterval(clock);
  globalThis.document.removeEventListener("visibilitychange", visible);
});
</script>
<template>
  <section class="member-page">
    <div class="member-title">
      <h1>{{ no ? "订单详情" : "我的订单" }}</h1>
      <RouterLink v-if="no" to="/orders">我的订单 →</RouterLink>
      <button :disabled="busy" @click="refresh">
        {{ no ? "刷新状态" : "刷新" }}
      </button>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="busy && !detail" role="status">正在查询订单…</p>
    <template v-if="no && detail">
      <div class="member-card">
        <div aria-live="polite">
          <small>{{ no }}</small>
          <h2>{{ states[detail.status] }}</h2>
          <p v-if="detail.status === 'CREATING'">
            已收到订单，正在确认库存。离开后可从我的订单查看进度。
          </p>
          <p v-else-if="detail.status === 'CLOSING'">
            正在核实库存释放结果，请勿重复下单。
          </p>
          <p v-else-if="detail.status === 'PENDING_PAYMENT'">
            已预占库存。支付暂未开放，到期自动关闭。
          </p>
          <p v-else-if="detail.closeReason">
            {{ reasons[detail.closeReason] }}
          </p>
          <p v-if="detail.source === 'CART'">
            商品仍保留在购物车，再次购买请重新勾选。
          </p>
          <small
            >提交 {{ time(detail.createdAt) }} · 更新
            {{ time(detail.updatedAt) }}</small
          >
        </div>
        <button @click="copy">{{ copied || "复制订单号" }}</button>
      </div>
      <p v-if="remaining">距离截止 {{ remaining }}</p>
      <BasketSummary :value="detail" />
      <div class="member-card">
        <RouterLink to="/products">继续购物 →</RouterLink
        ><strong>应付 {{ money(detail.amountCent) }}</strong>
      </div>
    </template>
    <template v-else-if="!no">
      <div v-if="!rows.length && !busy && !error" class="member-card">
        暂无订单 <RouterLink to="/products">去选购 →</RouterLink>
      </div>
      <article class="member-card" v-for="row in rows" :key="row.orderNo">
        <div>
          <small>{{ time(row.createdAt) }} · {{ row.orderNo }}</small>
          <h3>{{ row.firstItemName }} · 共 {{ row.totalQuantity }} 件</h3>
          <em>{{ states[row.status] }}</em>
        </div>
        <strong>{{ money(row.amountCent) }}</strong>
        <RouterLink :to="'/orders/' + row.orderNo">查看详情 →</RouterLink>
      </article>
      <button v-if="cursor" :disabled="busy" @click="load(true)">
        加载更多
      </button>
    </template>
  </section>
</template>
