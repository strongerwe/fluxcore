<script setup lang="ts">
import { computed, nextTick, onMounted, onBeforeUnmount, ref } from "vue";
import { onBeforeRouteLeave, onBeforeRouteUpdate } from "vue-router";
import { Box } from "@element-plus/icons-vue";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
import { stages, tracking, normalizeOrder, carriers } from "./model";
type Row = {
  dispatchBlocked?: boolean;
  orderNo: string;
  paidAt: string | null;
  fulfillmentState: keyof typeof stages;
};
type Detail = Row & {
  lines: { skuId: string; name: string; quantity: number }[];
  shipment: null | { carrier: keyof typeof carriers; trackingNo: string };
  timeline: { action: string; at: string; actorType: string }[];
};
const session = useSession();
const rows = ref<Row[]>([]),
  cursor = ref<string | null>(),
  state = ref("READY"),
  number = ref("");
const detail = ref<Detail>(),
  busy = ref(false),
  error = ref(""),
  notice = ref(""),
  unknown = ref("");
const carrier = ref(""),
  code = ref(""),
  normalized = computed(() => tracking(code.value));
const modal = ref<globalThis.HTMLDialogElement>(),
  discard = ref<globalThis.HTMLDialogElement>(),
  select = ref<globalThis.HTMLSelectElement>(),
  heading = ref<globalThis.HTMLElement>();
const time = (s: string | null) =>
  s ? new Date(s).toLocaleString("zh-CN", { hour12: false }) : "—";
let active = true;
let decide: ((answer: boolean) => void) | undefined;
function clear() {
  carrier.value = "";
  code.value = "";
}
function answer(ok: boolean) {
  if (ok) clear();
  discard.value?.close();
  decide?.(ok);
  decide = undefined;
}
function leave() {
  if (!session.canShip || !session.active) {
    clear();
    return true;
  }
  if (busy.value) return false;
  if (modal.value?.open) {
    modal.value.close();
    return false;
  }
  if (!carrier.value && !code.value) return true;
  if (decide) return false;
  discard.value?.showModal();
  return new Promise<boolean>((resolve) => {
    decide = resolve;
  });
}
onBeforeRouteLeave(leave);
onBeforeRouteUpdate(leave);
onBeforeUnmount(() => {
  active = false;
  decide?.(false);
  clear();
});
async function back() {
  if (!(await leave())) return;
  detail.value = undefined;
  unknown.value = "";
  notice.value = "";
  error.value = "";
  await nextTick();
  heading.value?.focus();
}
function fail(e: unknown, write = false) {
  const f = e instanceof RequestFailure ? e : undefined;
  if (f?.status === 404) {
    clear();
    detail.value = undefined;
    unknown.value = "";
  }
  if (f?.status === 403 || f?.status === 401) {
    clear();
    detail.value = undefined;
    rows.value = [];
    cursor.value = null;
  }
  if (
    write &&
    detail.value &&
    (!f?.status || f.status >= 500 || f.status < 400)
  ) {
    unknown.value = detail.value.orderNo;
    clear();
  }
  error.value =
    (f?.status === 404
      ? "未找到该履约单"
      : f?.status === 403
        ? "权限已变更"
        : f?.code === "TRACKING_CONFLICT"
          ? "该运单已使用，请核实单号"
          : f?.status === 409
            ? "订单已变化，请重新检查"
            : unknown.value
              ? "发货结果待确认，请重新检查"
              : "查询未完成，请重试") +
    (f?.traceId ? " · 追踪号 " + f.traceId : "");
}
async function page(more = false) {
  const result = await session.fulfillment<{
    items: Row[];
    nextCursor: string | null;
  }>("", { state: state.value, cursor: more ? cursor.value : undefined });
  if (!active) return;
  rows.value = more ? [...rows.value, ...result.items] : result.items;
  cursor.value = result.nextCursor;
}
async function load(more = false) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  notice.value = "";
  if (!more) {
    rows.value = [];
    cursor.value = null;
  }
  try {
    await page(more);
  } catch (e) {
    fail(e);
  } finally {
    busy.value = false;
  }
}
async function view(no: string) {
  if (busy.value) return;
  const id = normalizeOrder(no);
  if (!id) {
    error.value = "请输入 FC 开头的完整订单号";
    return;
  }
  busy.value = true;
  error.value = "";
  notice.value = "";
  try {
    const result = await session.fulfillment<Detail>(id);
    if (!active) return;
    detail.value = result;
    if (result.fulfillmentState !== "READY") {
      clear();
      unknown.value = "";
    }
    if (unknown.value) error.value = "暂未查到发货结果，请稍后重新检查";
    if (result.shipment) await page();
  } catch (e) {
    fail(e);
  } finally {
    busy.value = false;
  }
}
async function edit() {
  modal.value?.showModal();
  await nextTick();
  select.value?.focus();
}
async function ship() {
  const order = detail.value;
  if (
    !order ||
    busy.value ||
    unknown.value ||
    !session.canShip ||
    order.dispatchBlocked ||
    order.fulfillmentState !== "READY" ||
    !normalized.value ||
    !carrier.value
  )
    return;
  busy.value = true;
  error.value = "";
  notice.value = "";
  modal.value?.close();
  try {
    detail.value = await session.fulfillment<Detail>(
      order.orderNo,
      { carrier: carrier.value, trackingNo: normalized.value },
      true,
    );
    clear();
    notice.value = "已记录模拟发货";
    try {
      await page();
    } catch (e) {
      fail(e);
    }
  } catch (e) {
    fail(e, true);
    if (
      e instanceof RequestFailure &&
      e.status === 409 &&
      e.code !== "TRACKING_CONFLICT"
    ) {
      busy.value = false;
      await view(order.orderNo);
    }
  } finally {
    busy.value = false;
  }
}
onMounted(() => {
  const no = normalizeOrder(
    String(globalThis.history.state?.linkedOrder ?? ""),
  );
  void load().then(() => {
    if (active && no) void view(no);
  });
});
</script>
<template>
  <section class="dispatch" :aria-busy="busy">
    <header>
      <div>
        <small>交易中心 · 模拟物流</small>
        <h1 ref="heading" tabindex="-1">发货管理</h1>
      </div>
      <button v-if="detail" :disabled="busy" @click="back">返回列表</button>
    </header>
    <p v-if="error" class="warning" role="alert">{{ error }}</p>
    <p v-if="busy || notice" role="status">{{ busy ? "正在处理…" : notice }}</p>
    <template v-if="!detail">
      <form @submit.prevent="view(number)">
        <select
          v-model="state"
          aria-label="履约状态"
          :disabled="busy"
          @change="load()"
        >
          <option value="ALL">全部履约单</option>
          <option v-for="(label, k) in stages" :key="k" :value="k">
            {{ label }}
          </option>
        </select>
        <input
          v-model="number"
          aria-label="订单号"
          placeholder="输入完整订单号"
          :disabled="busy"
        />
        <button class="solid" :disabled="busy">查单</button>
        <button
          type="button"
          :disabled="busy"
          @click="
            number = '';
            state = 'READY';
            load();
          "
        >
          重置
        </button>
      </form>
      <p v-if="!rows.length && !busy && !error" class="empty">
        <Box />暂无符合条件的订单
      </p>
      <button
        class="row"
        v-for="item in rows"
        :key="item.orderNo"
        :disabled="busy"
        @click="view(item.orderNo)"
      >
        <span
          >{{ item.orderNo
          }}<small>付款时间 · {{ time(item.paidAt) }}</small></span
        >
        <b>{{
          item.dispatchBlocked ? "暂停发货" : stages[item.fulfillmentState]
        }}</b>
        <span
          >{{
            item.fulfillmentState === "READY" && session.canShip
              ? "查看并发货"
              : "查看详情"
          }}
          →</span
        >
      </button>
      <button v-if="cursor" :disabled="busy" @click="load(true)">
        加载更多
      </button>
      <button v-else-if="error" :disabled="busy" @click="load()">
        刷新列表
      </button>
    </template>
    <template v-else>
      <h2>
        {{
          detail.dispatchBlocked ? "暂停发货" : stages[detail.fulfillmentState]
        }}
      </h2>
      <p>{{ detail.orderNo }}</p>
      <p v-if="detail.fulfillmentState === 'REVIEW'">
        交易信息待核对，已暂停履约操作。
      </p>
      <p v-if="detail.fulfillmentState === 'PROCESSING'">
        等待库存或权益回执。
      </p>
      <div v-for="line in detail.lines" :key="line.skuId" class="line">
        {{ line.name }} × {{ line.quantity }}
      </div>
      <p v-if="detail.shipment">
        {{ carriers[detail.shipment.carrier] }} ·
        {{ detail.shipment.trackingNo }}
      </p>
      <p v-for="step in detail.timeline" :key="step.action">
        {{ time(step.at) }} ·
        {{ step.action === "SHIPPED" ? "员工发货" : "买家收货" }}
      </p>
      <footer>
        <button :disabled="busy" @click="view(detail.orderNo)">重新检查</button>
        <button
          class="solid"
          v-if="
            session.canShip &&
            !detail.dispatchBlocked &&
            detail.fulfillmentState === 'READY' &&
            !unknown
          "
          :disabled="busy"
          @click="edit"
        >
          整单发货
        </button>
      </footer>
      <dialog ref="modal" aria-labelledby="dispatch-title">
        <form class="parcel" @submit.prevent="ship">
          <h2 id="dispatch-title">整单发货</h2>
          <small>{{ detail.orderNo }}</small>
          <span v-for="line in detail.lines" :key="line.skuId"
            >{{ line.name }} × {{ line.quantity }}</span
          >
          <label
            >物流公司<select ref="select" v-model="carrier">
              <option value="">请选择物流公司</option>
              <option v-for="(label, k) in carriers" :key="k" :value="k">
                {{ label }}
              </option>
            </select></label
          >
          <label
            >运单号<input
              v-model="code"
              autocomplete="off"
              placeholder="例如 SF1234567890"
          /></label>
          <small>{{
            normalized
              ? "将记录为 " + normalized
              : "6–40 位字母、数字或短横线，首尾不能是短横线"
          }}</small>
          <p class="warning">仅记录模拟发货，确认后不能修改运单。</p>
          <footer>
            <button type="button" @click="modal?.close()">取消</button
            ><button class="solid" :disabled="!carrier || !normalized || busy">
              确认发货
            </button>
          </footer>
        </form>
      </dialog>
    </template>
    <dialog
      ref="discard"
      aria-label="放弃发货草稿"
      @cancel.prevent="answer(false)"
    >
      <h2>放弃未提交的运单？</h2>
      <p>离开将清除已填写的物流信息。</p>
      <footer>
        <button autofocus class="solid" @click="answer(false)">继续编辑</button
        ><button @click="answer(true)">放弃草稿</button>
      </footer>
    </dialog>
  </section>
</template>
<style scoped lang="scss">
.dispatch {
  background: white;
  border-radius: 20px;
  padding: clamp(18px, 4vw, 42px);
  overflow-wrap: anywhere;
  color: #153d36;
}
header,
footer,
form,
.row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
header,
.row {
  justify-content: space-between;
}
footer {
  justify-content: flex-end;
  margin-top: 20px;
}
h1,
h2 {
  margin: 6px 0 18px;
}
small {
  display: block;
  color: #58736f;
}
button,
input,
select {
  border: 1px solid #b5cfca;
  border-radius: 10px;
  padding: 10px 14px;
  background: white;
  color: inherit;
  font: inherit;
  max-width: 100%;
}
input {
  flex: 1;
  min-width: 0;
}
.solid {
  background: #006b5d;
  color: white;
  border-color: #006b5d;
}
button:disabled {
  opacity: 0.55;
}
.row {
  width: 100%;
  padding: 20px 0;
  border: none;
  border-bottom: 1px solid #ddebe7;
  border-radius: 0;
  text-align: left;
}
.row:hover {
  color: #006b5d;
}
.row b,
.line {
  background: #edf8f5;
  border-radius: 9px;
  padding: 10px;
  margin: 6px 0;
}
.warning {
  background: #fff5e7;
  color: #824303;
  border-radius: 9px;
  padding: 12px;
}
.empty {
  text-align: center;
  margin: 50px auto;
  color: #577570;
}
.empty svg {
  width: 36px;
  display: block;
  margin: 10px auto;
}
dialog {
  color: inherit;
  border: none;
  border-radius: 18px;
  padding: 26px;
  width: min(440px, 92vw);
  box-shadow: 0 20px 80px #001d1830;
}
dialog::backdrop {
  background: #102f2c70;
}
.parcel {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
}
label input,
label select {
  display: block;
  width: 100%;
  margin-top: 6px;
}
@media (max-width: 650px) {
  form input,
  .row span:first-child {
    flex-basis: 100%;
    width: 100%;
  }
}
</style>
