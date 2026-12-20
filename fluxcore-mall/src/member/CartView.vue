<script setup lang="ts">
import { ordersEnabled } from "./routes";
import { selection } from "../orders/model";
import { useRouter } from "vue-router";
import { computed, ref } from "vue";
import { onBeforeRouteLeave, onBeforeRouteUpdate } from "vue-router";
import ConfirmAction from "./ConfirmAction.vue";
import { useCollection, validQuantity } from "./state";
import { money } from "../catalog/products";
type Line = {
  skuId: string;
  productId: string;
  selected: boolean;
  quantity: number;
  state: "ACTIVE" | "UNKNOWN" | "INVALID";
  name: string | null;
  specs: Record<string, string> | null;
  priceCent: number | null;
};
const { data, busy, stale, error, load, write } = useCollection<{
  items: Line[];
  version: string;
  estimatedTotalCent: number;
}>("cart");
const confirm = ref<InstanceType<typeof ConfirmAction>>(),
  refresh = ref<globalThis.HTMLButtonElement>();
const edit = ref(""),
  value = ref("");
const count = computed(() =>
  data.value?.items.reduce(
    (n, r) => n + (r.selected && r.state === "ACTIVE" ? r.quantity : 0),
    0,
  ),
);
async function discard() {
  if (!edit.value) return !busy.value;
  if (busy.value || !(await confirm.value?.ask())) return false;
  edit.value = "";
  return true;
}
defineExpose({ discard });
onBeforeRouteLeave(discard);
onBeforeRouteUpdate(discard);
function input(row: Line, e: globalThis.Event) {
  value.value = (e.target as globalThis.HTMLInputElement).value;
  edit.value = value.value === String(row.quantity) ? "" : row.skuId;
}
async function update(row: Line, quantity: number, selected = row.selected) {
  if (await write("cart/items/" + row.skuId, "PUT", { quantity, selected }))
    edit.value = "";
}
async function remove(row: Line) {
  if (
    (await confirm.value?.ask("从购物车移除这款商品？", "移除", "取消")) &&
    (await write("cart/items/" + row.skuId, "DELETE"))
  )
    refresh.value?.focus();
}
const router = useRouter();
const unavailable = computed(() =>
  data.value?.items.some((row) => row.selected && row.state !== "ACTIVE"),
);
function checkout() {
  if (
    !data.value ||
    !count.value ||
    unavailable.value ||
    busy.value ||
    edit.value ||
    stale.value
  )
    return;
  selection.value = { source: "CART", cartVersion: data.value.version };
  void router.push("/checkout");
}
async function reload() {
  if (await discard()) await load();
}
</script>
<template>
  <section class="member-page">
    <div class="member-title">
      <h1>购物车</h1>
      <button ref="refresh" :disabled="busy" @click="reload">刷新</button>
    </div>
    <p v-if="error" class="message" role="alert">
      {{ error }} <button @click="reload">重新查询</button>
    </p>
    <p v-if="busy" role="status">正在更新购物车…</p>
    <div v-if="data && !data.items.length" class="member-card">
      购物车还是空的 <RouterLink to="/products">去选购 →</RouterLink>
    </div>
    <article v-for="row in data?.items" :key="row.skuId" class="member-card">
      <div class="cart-product">
        <input
          type="checkbox"
          :aria-label="'选择 ' + (row.name || row.skuId)"
          :disabled="busy || stale || !!edit || row.state !== 'ACTIVE'"
          :checked="row.selected && row.state === 'ACTIVE'"
          @click.prevent="update(row, row.quantity, !row.selected)"
        />
        <div v-if="row.state === 'ACTIVE'">
          <RouterLink :to="'/products/' + row.productId">{{
            row.name
          }}</RouterLink>
          <p>{{ Object.values(row.specs ?? {}).join(" / ") || "标准款" }}</p>
          <strong>{{ money(row.priceCent!) }}</strong>
        </div>
        <div v-else>
          {{ row.state === "INVALID" ? "商品已失效" : "商品暂不可查" }} · SKU
          {{ row.skuId }}
          <p>{{ row.quantity }} 件 · 未计入合计</p>
        </div>
      </div>
      <fieldset
        class="member-actions"
        :disabled="busy || stale || (!!edit && edit !== row.skuId)"
      >
        <template v-if="row.state === 'ACTIVE'">
          <div class="stepper">
            <button
              aria-label="减少数量"
              :disabled="!!edit || row.quantity === 1"
              @click="update(row, row.quantity - 1)"
            >
              −
            </button>
            <input
              :aria-label="'数量 ' + row.skuId"
              inputmode="numeric"
              :value="edit === row.skuId ? value : row.quantity"
              @input="input(row, $event)"
              @keydown.esc="discard"
              @keydown.enter.prevent="
                edit && validQuantity(value) && update(row, Number(value))
              "
            />
            <button
              aria-label="增加数量"
              :disabled="!!edit || row.quantity === 99"
              @click="update(row, row.quantity + 1)"
            >
              ＋
            </button>
          </div>
          <template v-if="edit === row.skuId"
            ><span v-if="!validQuantity(value)" role="alert"
              >请输入 1–99 件</span
            >
            <button
              :disabled="!validQuantity(value)"
              @click="update(row, Number(value))"
            >
              确认数量</button
            ><button @click="discard">取消</button></template
          >
        </template>
        <button :disabled="!!edit" @click="remove(row)">移除</button>
      </fieldset>
    </article>
    <div class="cart-total" v-if="data?.items.length">
      <div>
        已选 {{ count }} 件 · 参考合计
        <strong>{{ money(data.estimatedTotalCent) }}</strong>
        <p>价格和库存以下单时为准</p>
      </div>
      <RouterLink to="/products">继续选购 →</RouterLink>
      <template v-if="ordersEnabled"
        ><p v-if="unavailable">请移除失效的已选商品或刷新重查</p>
        <button
          class="primary"
          :disabled="busy || !!edit || stale || !count || unavailable"
          @click="checkout"
        >
          去结算
        </button></template
      >
    </div>
    <ConfirmAction ref="confirm" />
  </section>
</template>
