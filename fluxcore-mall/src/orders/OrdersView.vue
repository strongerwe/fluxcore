<script setup lang="ts">
import { benefitState, yuan } from "../marketing/model";
import { ordersEnabled } from "../member/routes";
import {
  nextTick,
  watch,
  computed,
  ref,
  onBeforeUnmount,
  onMounted,
} from "vue";
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute } from "vue-router";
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
  progressText,
  watchTrade,
  pollDelays,
  type Summary,
  type Detail,
} from "./model";
import OrderSearch from "./OrderSearch.vue";
const searchEnabled = import.meta.env.VITE_SEARCH_LOCAL === "true";
const searching = ref(false);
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
const enabled = ordersEnabled && import.meta.env.VITE_PAYMENT_LOCAL === "true";
const modal = ref<globalThis.HTMLDialogElement>(),
  back = ref<globalThis.HTMLButtonElement>(),
  action = ref<"cancel" | "simulate-payment">("cancel"),
  notice = ref("");
const actionable = computed(
  () =>
    enabled &&
    detail.value?.status === "PENDING_PAYMENT" &&
    remaining.value !== "" &&
    remaining.value !== "00:00" &&
    !error.value,
);
const canPay = computed(
  () => actionable.value && detail.value?.paymentState === "NONE",
);
watch([actionable, canPay], () => {
  if (!actionable.value || (action.value !== "cancel" && !canPay.value))
    modal.value?.close();
});
function leavePanel() {
  if (!modal.value?.open) return true;
  modal.value.close();
  return false;
}
onBeforeRouteLeave(leavePanel);
onBeforeRouteUpdate(leavePanel);
async function openAction(kind: typeof action.value) {
  if (busy.value || !actionable.value) return;
  action.value = kind;
  await nextTick();
  modal.value?.showModal();
  back.value?.focus();
}
async function submitAction() {
  if (
    busy.value ||
    !actionable.value ||
    (action.value !== "cancel" && !canPay.value)
  )
    return;
  modal.value?.close();
  globalThis.clearTimeout(timer);
  busy.value = true;
  notice.value = "正在提交…";
  try {
    const result = await session.member<Detail>(
      "orders/" + no + "/" + action.value,
      "POST",
    );
    if (!live) return;
    detail.value = result;
    notice.value = "";
  } catch (e) {
    if (!live) return;
    notice.value =
      e instanceof RequestFailure && e.kind === "conflict"
        ? "订单状态已变化，请核对最新结果。"
        : hint(e) + " · 已请求核对订单状态";
    if (
      e instanceof RequestFailure &&
      ["login", "forbidden", "missing"].includes(e.kind)
    )
      detail.value = undefined;
  } finally {
    busy.value = false;
  }
  if (live) refresh();
}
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
      if (notice.value.includes("已请求核对"))
        notice.value = "已刷新订单，请按最新状态核对。";
      if (
        watchTrade(result) &&
        !globalThis.document.hidden &&
        count < pollDelays.length
      )
        timer = globalThis.window.setTimeout(
          () => void load(),
          pollDelays[count++],
        );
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
    <OrderSearch
      v-if="!no && searchEnabled"
      @active="searching = $event"
      @open="$router.push('/orders/' + $event)"
    />
    <p v-if="error && !searching" role="alert">{{ error }}</p>
    <p v-if="busy && !detail" role="status">正在查询订单…</p>
    <template v-if="no && detail">
      <div class="member-card">
        <div aria-live="polite">
          <small>{{ no }}</small>
          <h2>
            {{
              detail.status === "CREATING" && detail.promotion
                ? "确认库存与优惠中"
                : states[detail.status]
            }}
          </h2>
          <p v-if="detail.status === 'CREATING'">
            已收到订单，正在确认库存。离开后可从我的订单查看进度。
          </p>
          <p v-if="progressText(detail)">{{ progressText(detail) }}</p>
          <p v-if="detail.paidAt">模拟到账 · {{ time(detail.paidAt) }}</p>
          <p v-if="detail.promotion">
            {{ detail.promotion.kind === "FLASH" ? "秒杀" : "满减券" }} ·
            {{ detail.promotion.title }}<br />商品
            {{ yuan(detail.promotion.subtotalCent) }} · 优惠 −{{
              yuan(detail.promotion.discountCent)
            }}
            · {{ benefitState[detail.promotion.state] }}
            {{ detail.promotion.review ? " · 待核对" : "" }}
          </p>
          <p v-if="detail.closeReason">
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
      <p role="status" v-if="notice">{{ notice }}</p>
      <div class="member-card settlement">
        <strong
          >{{ detail.status === "PENDING_PAYMENT" ? "应付" : "订单金额" }}
          {{ money(detail.amountCent) }}</strong
        >
        <div class="member-actions" v-if="actionable">
          <button :disabled="busy" @click="openAction('cancel')">
            取消订单
          </button>
          <button
            class="primary"
            v-if="canPay"
            :disabled="busy"
            @click="openAction('simulate-payment')"
          >
            模拟支付
          </button>
        </div>
        <RouterLink v-else to="/products">继续购物 →</RouterLink>
      </div>
      <dialog
        ref="modal"
        class="trade-dialog"
        aria-labelledby="trade-title"
        @click.self="modal?.close()"
      >
        <div>
          <small>{{
            action === "cancel" ? "订单管理" : "本地演示 · CNY"
          }}</small>
          <h2 id="trade-title">
            {{ action === "cancel" ? "确认取消订单？" : "模拟收银台" }}
          </h2>
          <p v-if="action === 'cancel'">
            取消后会释放库存，订单无法恢复。{{
              detail.paymentState === "PROCESSING"
                ? "模拟付款处理中，仍可能到账，请核对结果。"
                : ""
            }}
          </p>
          <template v-else
            ><p>本地演示，不会真实扣款。</p>
            <strong>{{ money(detail.amountCent) }}</strong></template
          >
          <small>{{ no }}</small>
          <footer class="member-actions">
            <button ref="back" @click="modal?.close()">
              {{ action === "cancel" ? "保留订单" : "返回详情" }}
            </button>
            <button
              :disabled="busy"
              class="primary"
              :class="{ danger: action === 'cancel' }"
              @click="submitAction"
            >
              {{ action === "cancel" ? "确认取消" : "确认模拟支付" }}
            </button>
          </footer>
        </div>
      </dialog>
    </template>
    <template v-else-if="!no && !searching">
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
<style scoped lang="scss">
.settlement {
  position: sticky;
  bottom: 8px;
  z-index: 2;
  box-shadow: 0 8px 32px #40230912;
  padding-bottom: calc(18px + env(safe-area-inset-bottom));
}
.settlement strong,
.trade-dialog strong {
  color: #a43e15;
  font-size: 1.45rem;
  font-variant-numeric: tabular-nums;
}
.member-actions {
  justify-content: flex-end;
  gap: 16px;
}
.trade-dialog {
  padding: 0;
  border: 0;
  width: min(430px, 92vw);
  border-radius: 22px;
  color: #302720;
  box-shadow: 0 20px 80px #23160542;
  &::backdrop {
    background: #19120c73;
    backdrop-filter: blur(3px);
  }
  > div {
    padding: clamp(20px, 5vw, 32px);
  }
  small {
    display: block;
    color: #6e625a;
    overflow-wrap: anywhere;
    margin: 10px 0;
  }
  h2 {
    margin: 6px 0;
  }
  p {
    line-height: 1.7;
  }
  strong {
    display: block;
    font-size: 2rem;
  }
  footer {
    margin-top: 26px;
  }
  .primary.danger {
    background: #a52729;
    color: white;
  }
}
@media (max-width: 600px) {
  .trade-dialog {
    margin: auto 0 0;
    max-width: none;
    width: 100%;
    border-radius: 22px 22px 0 0;
    padding-bottom: env(safe-area-inset-bottom);
  }
  .settlement .member-actions {
    justify-content: space-between;
  }
}
</style>
