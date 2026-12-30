<script setup lang="ts">
import { computed, ref, onUnmounted } from "vue";
import { onBeforeRouteLeave, onBeforeRouteUpdate } from "vue-router";
import { useSession } from "../auth/session";
import type { Product, Sku } from "../catalog/model";
import { RequestFailure } from "../api/client";
import DiscardDialog from "../catalog/DiscardDialog.vue";
import { preview, type Movement, type Balance } from "./model";

const props = defineProps<{ product: Product; sku: Sku }>();
const emit = defineEmits<{ updated: [] }>();
const session = useSession();
const canWrite = computed(() =>
  session.profile?.permissions.includes("inventory:write"),
);
const drawer = ref<globalThis.HTMLDialogElement>(),
  discard = ref<InstanceType<typeof DiscardDialog>>();
const balance = ref<Balance>(),
  rows = ref<Movement[]>([]),
  more = ref(false);
const quantity = ref(""),
  reason = ref(""),
  subtract = ref(false),
  busy = ref(false),
  ready = ref(false),
  notice = ref(""),
  error = ref("");
const next = computed(() =>
  preview(balance.value, quantity.value, subtract.value),
);
const valid = computed(
  () =>
    !!next.value &&
    !!reason.value.trim() &&
    Array.from(reason.value.trim()).length <= 200,
);
const base = "inventory/skus/" + props.sku.id;
const storageKey =
  "inventory.pending." + session.profile?.id + "." + props.sku.id;
const pending = ref(""),
  retry = ref(false);
const labels = {
  INIT: "建账",
  ADJUST: "调整",
  RESERVE: "预占",
  CONFIRM: "扣减",
  RESTOCK: "售后回补",
  RELEASE: "释放",
};
const request = session.catalog.request;
let original: { path: string; data: unknown } | undefined;
function message(e: unknown, fallback: string) {
  const trace = e instanceof RequestFailure ? e.traceId : undefined;
  return fallback + (trace ? " · 追踪号 " + trace : "");
}
async function history(append = false) {
  const cursor = append ? rows.value.at(-1)?.movementId : undefined;
  const page = await request<{ items: Movement[]; hasMore: boolean }>(
    base + "/movements",
    "GET",
    cursor ? { beforeId: cursor } : undefined,
  );
  rows.value = append ? [...rows.value, ...page.items] : page.items;
  more.value = page.hasMore;
}
async function load() {
  ready.value = false;
  rows.value = [];
  more.value = false;
  balance.value = undefined;
  try {
    balance.value = await request<Balance>(base);
  } catch (e) {
    if (!(
      e instanceof RequestFailure &&
      e.status === 404 &&
      e.code === "STOCK_NOT_INITIALIZED"
    ))
      throw e;
  }
  if (balance.value) await history();
  ready.value = true;
}
async function refresh(append = false) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    if (append) await history(true);
    else await load();
  } catch (e) {
    error.value = message(e, "加载失败，请重新查询");
  } finally {
    busy.value = false;
  }
}
function clear() {
  quantity.value = reason.value = "";
  subtract.value = false;
}
function open() {
  clear();
  notice.value = error.value = "";
  const saved = globalThis.sessionStorage.getItem(storageKey);
  if (saved) {
    try {
      const { requestId, data } = JSON.parse(saved);
      if (
        typeof requestId !== "string" ||
        requestId !== data?.requestId ||
        data.productId !== props.product.id
      )
        throw new Error();
      pending.value = requestId;
      // 只从当前 SKU 和请求类型还原路径，绝不信任存储中的目标地址。
      original = {
        path: base + (data.version ? "/adjustments" : "/initializations"),
        data,
      };
    } catch {
      error.value = "无法读取待核对请求，请先核对流水";
      pending.value = saved;
      original = undefined;
    }
  }
  drawer.value?.showModal();
  void refresh();
}
function resolved() {
  globalThis.sessionStorage.removeItem(storageKey);
  pending.value = "";
  retry.value = false;
  original = undefined;
}
async function save(mode: "new" | "check" | "retry") {
  if (busy.value) return;
  if (mode === "new") {
    if (
      !ready.value ||
      pending.value ||
      !valid.value ||
      !next.value ||
      !canWrite.value
    )
      return;
    const requestId = globalThis.crypto.randomUUID();
    const data = {
      requestId,
      productId: props.product.id,
      reason: reason.value.trim(),
      ...(balance.value
        ? { version: balance.value.version, delta: next.value.delta }
        : { quantity: next.value.delta }),
    };
    original = {
      path: base + (balance.value ? "/adjustments" : "/initializations"),
      data,
    };
    try {
      globalThis.sessionStorage.setItem(
        storageKey,
        JSON.stringify({ requestId, data }),
      );
    } catch {
      error.value = "无法保存核对信息，本次未提交";
      return;
    }
    pending.value = requestId;
  }
  if (!pending.value || (mode !== "check" && (!original || !canWrite.value)))
    return;
  busy.value = true;
  notice.value = error.value = "";
  retry.value = false;
  try {
    const result =
      mode === "check"
        ? await request<{ requestId: string }>(
            "inventory/receipts/" + pending.value,
          )
        : await request<{ requestId: string }>(
            original!.path,
            "POST",
            original!.data,
          );
    if (result.requestId !== pending.value) throw new Error();
    resolved();
    clear();
    notice.value = "已确认入账";
    emit("updated");
  } catch (e) {
    if (mode === "check") {
      retry.value =
        !!original &&
        e instanceof RequestFailure &&
        e.code === "RECEIPT_NOT_FOUND";
      error.value = message(e, "尚未查到回执，请稍后再核对");
    } else if (
      e instanceof RequestFailure &&
      [400, 401, 403, 404, 409].includes(e.status ?? 0)
    ) {
      resolved();
      error.value = message(
        e,
        e.status === 409
          ? "库存已变化，请核对最新余额后再提交"
          : "未入账，请核对商品与输入",
      );
    } else error.value = message(e, "提交结果待确认，请先核对回执");
  } finally {
    if (!pending.value && session.profile && !session.denied) {
      try {
        await load();
      } catch (e) {
        error.value = message(e, "请重新加载最新余额");
      }
    }
    busy.value = false;
  }
}
async function leave() {
  if (!drawer.value?.open || !session.profile || session.denied) return true;
  if (busy.value) return false;
  if (
    !pending.value &&
    (quantity.value || reason.value || subtract.value) &&
    !(await discard.value?.ask())
  )
    return false;
  drawer.value.close();
  return true;
}
onBeforeRouteLeave(leave);
onBeforeRouteUpdate(leave);
function unload(e: globalThis.BeforeUnloadEvent) {
  if (drawer.value?.open && (quantity.value || reason.value || pending.value)) {
    e.preventDefault();
    e.returnValue = true;
  }
}
globalThis.addEventListener("beforeunload", unload);
onUnmounted(() => globalThis.removeEventListener("beforeunload", unload));
</script>
<template>
  <button type="button" class="stock-link" @click="open">库存管理</button>
  <dialog
    ref="drawer"
    class="drawer"
    aria-label="库存管理"
    @cancel.prevent="leave"
    @keydown.esc.stop.prevent="leave"
    @click.self="leave"
  >
    <div class="inside">
      <header>
        <div>
          <small>库存管理 · {{ sku.code }}</small>
          <h2>{{ product.name }}</h2>
          {{ Object.values(sku.specs).join(" / ") }}
        </div>
        <button type="button" class="outline" :disabled="busy" @click="leave">
          关闭
        </button>
      </header>
      <p role="status" v-if="busy">正在处理…</p>
      <p role="status" v-if="notice">{{ notice }}</p>
      <p role="alert" v-if="error">{{ error }}</p>
      <button class="outline" v-if="!ready && !busy" @click="refresh()">
        重新查询
      </button>
      <div v-if="balance" class="numbers">
        <div>
          实物<b>{{ balance.onHand }}</b>
        </div>
        <div>
          预占<b>{{ balance.reserved }}</b>
        </div>
        <div>
          可用<b>{{ balance.available }}</b>
        </div>
      </div>
      <p v-else-if="ready">此规格尚未建账</p>
      <div v-if="pending" class="pending">
        待核对请求 {{ pending }}
        <button class="primary" :disabled="busy" @click="save('check')">
          核对回执
        </button>
        <button
          v-if="retry && canWrite"
          class="outline"
          :disabled="busy"
          @click="save('retry')"
        >
          按原请求重试
        </button>
      </div>
      <form v-else-if="ready && canWrite" @submit.prevent="save('new')">
        <fieldset :disabled="busy">
          <div class="direction" v-if="balance">
            <button
              type="button"
              v-for="(text, i) in ['增加', '减少']"
              :key="text"
              :aria-pressed="subtract === !!i"
              @click="subtract = !!i"
            >
              {{ text }}
            </button>
          </div>
          <label
            >{{ balance ? "调整" : "初始" }}数量<span class="unit"
              ><input
                v-model="quantity"
                inputmode="numeric"
                placeholder="整件数量"
              />
              件</span
            ></label
          >
          <p v-if="quantity && !next" role="alert">
            请输入有效整件数，调整后可用不能为负，实物不能超过 999999999。
          </p>
          <p v-if="next" aria-live="polite">
            入账后 · 实物 {{ next.onHand }} 件， 可用 {{ next.available }} 件
          </p>
          <label
            >原因<input
              v-model="reason"
              placeholder="请填写本次库存变动原因"
              maxlength="200"
          /></label>
          <div class="actions">
            <button class="outline" type="button" @click="leave">取消</button>
            <button type="submit" class="primary" :disabled="!valid">
              {{ balance ? (subtract ? "确认减少" : "确认增加") : "确认建账" }}
              {{ next ? quantity + " 件" : "" }}
            </button>
          </div>
        </fieldset>
      </form>
      <section v-if="ready">
        <h3>库存流水</h3>
        <p v-if="!rows.length">暂无记录</p>
        <article v-for="row in rows" :key="row.movementId">
          <b>{{ labels[row.kind] }} · {{ row.reason }}</b>
          <div>
            实物 {{ row.beforeOnHand }} → {{ row.after.onHand }} · 预占
            {{ row.beforeReserved }} → {{ row.after.reserved }}
          </div>
          <small
            >{{ row.actor }} ·
            {{ new Date(row.createdAt).toLocaleString() }}</small
          >
          <small>追踪号 {{ row.traceId }}</small>
        </article>
        <button
          v-if="more"
          class="outline"
          :disabled="busy"
          @click="refresh(true)"
        >
          更多记录
        </button>
      </section>
    </div>
  </dialog>
  <DiscardDialog ref="discard" subject="库存调整" />
</template>
<style scoped lang="scss">
.stock-link {
  display: block;
  color: #006b5e;
  font-weight: 600;
  margin-top: 5px;
}
dialog.drawer {
  margin: 0 0 0 auto;
  width: min(480px, 100vw);
  max-width: 100vw;
  height: 100dvh;
  max-height: 100dvh;
  padding: 0;
  border-radius: 0;
  overflow-wrap: anywhere;
}
.inside {
  padding: clamp(18px, 5vw, 30px);
  display: grid;
  gap: 20px;
  min-height: 100%;
  align-content: start;
  grid-template-columns: minmax(0, 1fr);
}
header,
.actions,
.unit,
.direction {
  display: flex;
  align-items: center;
  gap: 10px;
  justify-content: space-between;
}
header button {
  flex: none;
}
.numbers {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  background: #edf7f4;
  padding: 16px 10px;
  border-radius: 14px;
  text-align: center;
  color: #23534c;
}
.numbers b {
  display: block;
  font-size: clamp(14px, 3.6vw, 21px);
  font-variant-numeric: tabular-nums;
}
fieldset {
  border: 0;
  padding: 0;
  margin: 0;
  min-width: 0;
  display: grid;
  gap: 14px;
}
.direction {
  background: #f2f5f4;
  border-radius: 12px;
  padding: 4px;
}
.direction button {
  flex: 1;
  padding: 8px;
  border-radius: 9px;
}
.direction [aria-pressed="true"] {
  background: white;
  box-shadow: 0 2px 5px #04252217;
  color: #006b5e;
  font-weight: 700;
}
.unit {
  border: 1px solid #bfd4ce;
  border-radius: 10px;
  padding-right: 14px;
}
.unit:focus-within {
  outline: 2px solid #007a69;
}
dialog.drawer .unit input:not([type="checkbox"]) {
  margin: 0;
  border: 0;
  outline: none;
  min-width: 0;
}
dialog.drawer fieldset label {
  margin: 0;
  display: grid;
  gap: 6px;
}
dialog.drawer p {
  margin: 0;
}
dialog.drawer header {
  height: auto;
  padding: 0 0 14px;
}
article {
  border-top: 1px solid #e1ebe8;
  padding: 14px 0;
}
small {
  display: block;
  color: #526d67;
}
[role="alert"] {
  color: #a53717;
}
.pending {
  display: grid;
  gap: 10px;
}
</style>
