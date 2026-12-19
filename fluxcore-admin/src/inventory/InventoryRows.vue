<script setup lang="ts">
import { computed, ref } from "vue";
import { ArrowDown, Box } from "@element-plus/icons-vue";
import { useSession } from "../auth/session";
import { type Product, type Summary, states, message } from "../catalog/model";
import { RequestFailure } from "../api/client";
import StockDrawer from "./StockDrawer.vue";
import type { Balance } from "./model";

defineProps<{ items: Summary[] }>();
const request = useSession().catalog.request;
const selected = ref(""),
  detail = ref<Product>(),
  failure = ref("");
const offset = ref(0),
  size = 5;
const visible = computed(
  () => detail.value?.skus.slice(offset.value, offset.value + size) ?? [],
);
type Result = { balance: Balance } | { notice: string; retry: boolean };
const values = ref<Record<string, Result | undefined>>({});
const rows = computed(() =>
  visible.value.map((sku) => ({ sku, result: values.value[sku.id] })),
);
let generation = 0;
async function read(id: string) {
  const ticket = generation;
  delete values.value[id];
  try {
    const balance = await request<Balance>("inventory/skus/" + id);
    if (ticket === generation) values.value[id] = { balance };
  } catch (e) {
    if (ticket !== generation) return;
    const missing =
      e instanceof RequestFailure &&
      e.status === 404 &&
      e.code === "STOCK_NOT_INITIALIZED";
    values.value[id] = {
      notice: missing ? "未建账" : message(e),
      retry: !missing,
    };
  }
}
function show(start: number) {
  generation++;
  offset.value = start;
  values.value = {};
  for (const sku of visible.value) void read(sku.id);
}
async function select(id: string) {
  const ticket = ++generation;
  selected.value = id;
  detail.value = undefined;
  failure.value = "";
  if (!id) return;
  try {
    const product = await request<Product>("products/" + id);
    if (ticket !== generation) return;
    detail.value = product;
    show(0);
  } catch (e) {
    if (ticket === generation) failure.value = message(e);
  }
}
</script>
<template>
  <div class="inventory-list">
    <article v-for="item in items" :key="item.id">
      <button
        type="button"
        class="summary"
        :aria-expanded="selected === item.id"
        @click="select(selected === item.id ? '' : item.id)"
      >
        <Box class="box" aria-hidden="true" />
        <span
          >{{ item.name
          }}<small>{{ item.code }} · {{ states[item.status] }}</small></span
        >
        <span>{{ selected === item.id ? "收起" : "查看库存" }}</span><ArrowDown
          class="arrow"
          aria-hidden="true"
        />
      </button>
      <div v-if="selected === item.id" class="details">
        <p v-if="failure" role="alert">
          {{ failure }} <button @click="select(item.id)">重试</button>
        </p>
        <p v-else-if="!detail" role="status">正在加载规格…</p>
        <template v-else>
          <div v-for="{ sku, result } in rows" :key="sku.id" class="variant">
            <div>
              <b>{{
                Object.values(sku.specs).join(" / ") || "默认规格"
              }}</b><small
                >{{ sku.code }}{{ sku.enabled ? "" : " · 已停用" }}</small
              >
            </div>
            <div v-if="!result" role="status">查询中…</div>
            <div v-else-if="'balance' in result" class="counts">
              <span
                >实物 <b>{{ result.balance.onHand }}</b></span
              >
              <span
                >预占 <b>{{ result.balance.reserved }}</b></span
              >
              <span
                >可用 <b>{{ result.balance.available }}</b></span
              >
            </div>
            <div v-else>
              {{ result.notice }}
              <button v-if="result.retry" @click="read(sku.id)">重试</button>
            </div>
            <StockDrawer :product="detail" :sku="sku" @updated="read(sku.id)" />
          </div>
          <div v-if="detail.skus.length > size" class="line">
            <button :disabled="!offset" @click="show(offset - size)">
              上一组
            </button>
            共 {{ detail.skus.length }} 个规格
            <button
              :disabled="offset + size >= detail.skus.length"
              @click="show(offset + size)"
            >
              下一组
            </button>
          </div>
        </template>
      </div>
    </article>
  </div>
</template>
<style scoped lang="scss">
.inventory-list {
  margin-top: 18px;
}
article {
  border-top: 1px solid #e4edea;
}
button.summary {
  width: 100%;
  display: grid;
  grid-template-columns: 38px 1fr auto 18px;
  align-items: center;
  gap: 12px;
  text-align: left;
  padding: 18px 0;
}
.summary span:first-of-type {
  color: #183632;
}
.box {
  background: #ebf6f3;
  border-radius: 10px;
  padding: 8px;
  width: 38px;
  height: 38px;
  box-sizing: border-box;
}
.arrow {
  width: 16px;
}
[aria-expanded="true"] .arrow {
  transform: rotate(180deg);
}
.details {
  background: #f5f9f8;
  padding: 0 16px;
  margin-bottom: 18px;
  border-radius: 12px;
}
.variant {
  display: grid;
  align-items: center;
  grid-template-columns: minmax(0, 1fr) minmax(0, 2fr) auto;
  gap: 16px;
  padding: 16px 0;
  font-size: 14px;
}
.variant + .variant {
  border-top: 1px solid #dbe8e4;
}
.counts {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  font-variant-numeric: tabular-nums;
}
.counts b {
  display: block;
  font-size: 16px;
}
.counts span:last-child {
  color: #00685b;
}
@media (max-width: 780px) {
  button.summary {
    grid-template-columns: 1fr auto 16px;
    gap: 6px;
  }
  .box {
    display: none;
  }
  .variant {
    grid-template-columns: 1fr auto;
    gap: 10px;
  }
  .variant > div:nth-child(2) {
    grid-row: 2;
    grid-column: 1/-1;
  }
}
</style>
