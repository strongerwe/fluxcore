<script lang="ts">
const remembered = new WeakMap<
  object,
  { q: string; status: string; from: string; to: string; page: number }
>();
</script>
<script setup lang="ts">
import { onBeforeRouteUpdate } from "vue-router";
import { onBeforeUnmount, ref, watch, onMounted } from "vue";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
import { states } from "./model";
type Hit = {
  orderNo: string;
  createdAt: string;
  amountCent: number;
  status: keyof typeof states;
};
type Results = { items: Hit[]; hasMore: boolean; page: number };
const session = useSession();
const emit = defineEmits<{ active: [boolean]; open: [string] }>();
const q = ref(""),
  status = ref(""),
  from = ref(""),
  to = ref("");
const error = ref(""),
  busy = ref(false),
  results = ref<Results>();
const filters = ref<{ open: boolean; showModal(): void; close(): void }>(),
  field = ref<{ focus: () => void }>();
let generation = 0;
const progress = ref(""),
  checking = ref(false);
let probe = 0;
async function refresh() {
  const ticket = ++probe;
  checking.value = true;
  try {
    const p = await session.searchOrders<{
      total: number;
      matched: number;
      checkedAt: string;
    }>({}, true);
    if (ticket === probe)
      progress.value = p.total
        ? "已同步 " +
          p.matched +
          " / " +
          p.total +
          " · 待同步 " +
          (p.total - p.matched) +
          " · " +
          new Date(p.checkedAt).toLocaleTimeString("zh-CN")
        : "暂无订单";
  } catch (e) {
    if (ticket !== probe) return;
    if (
      e instanceof RequestFailure &&
      (e.kind === "login" || e.kind === "forbidden")
    )
      reset();
    progress.value = "进度未知";
  } finally {
    if (ticket === probe) checking.value = false;
  }
}
onMounted(refresh);
onBeforeRouteUpdate((target) => {
  if (
    session.profile &&
    results.value &&
    target.path === "/trade/fulfillments"
  ) {
    remembered.set(session.profile, {
      q: q.value,
      status: status.value,
      from: from.value,
      to: to.value,
      page: results.value.page,
    });
  }
});
onMounted(() => {
  if (!session.profile) return;
  const previous = remembered.get(session.profile);
  if (!previous) return;
  remembered.delete(session.profile);
  q.value = previous.q;
  status.value = previous.status;
  from.value = previous.from;
  to.value = previous.to;
  void lookup(previous.page);
});
watch(() => session.canOrders, reset);

function reset() {
  filters.value?.close();
  generation++;
  busy.value = false;
  results.value = undefined;
  error.value = "";
  q.value = status.value = from.value = to.value = "";
  emit("active", false);
  probe++;
  progress.value = "";
  checking.value = false;
}
let savedFilters: [string, string, string] = ["", "", ""];
function editFilters() {
  savedFilters = [status.value, from.value, to.value];
  filters.value?.showModal();
}
function cancelFilters() {
  if (!filters.value?.open) return;
  [status.value, from.value, to.value] = savedFilters;
  close();
}
function close() {
  filters.value?.close();
  field.value?.focus();
}
async function lookup(page = 1) {
  filters.value?.close();
  const ticket = ++generation;
  busy.value = true;
  error.value = "";
  results.value = undefined;
  emit("active", true);
  const params = {
    page,
    size: 10,
    q: q.value.trim(),
    status: status.value || undefined,
    from: from.value
      ? new Date(from.value + "T00:00:00").toISOString()
      : undefined,
    to: to.value
      ? new Date(
          new Date(to.value + "T00:00:00").getTime() + 86400000,
        ).toISOString()
      : undefined,
  };
  try {
    const data = await session.searchOrders<Results>(params);
    if (ticket !== generation) return;
    if (
      !Array.isArray(data.items) ||
      data.page !== page ||
      typeof data.hasMore !== "boolean" ||
      !data.items.every(
        (row) =>
          /^FC[A-F0-9]{32}$/.test(row.orderNo) &&
          Object.hasOwn(states, row.status) &&
          Number.isSafeInteger(row.amountCent),
      )
    )
      throw new RequestFailure("http");
    results.value = data;
    close();
  } catch (e) {
    if (ticket !== generation) return;
    const f = e instanceof RequestFailure ? e : undefined;
    if (f?.kind === "forbidden" || f?.kind === "login") reset();
    error.value =
      (f?.status === 400
        ? "请核对日期范围，最多 90 天。"
        : f?.kind === "forbidden"
          ? "无订单查询权限"
          : f?.kind === "login"
            ? "请重新登录"
            : "搜索暂不可用，请使用下方订单号直查") +
      (f?.traceId ? " · 追踪号 " + f.traceId : "");
    emit("active", false);
  } finally {
    if (ticket === generation) busy.value = false;
  }
}
watch(() => session.profile?.id, reset);
onBeforeUnmount(() => {
  generation++;
});
function open(no: string) {
  emit("open", no);
}
</script>
<template>
  <section
    class="find-orders"
    aria-label="检索订单"
    @keydown.esc="cancelFilters"
  >
    <form @submit.prevent="lookup()">
      <div class="line">
        <input
          ref="field"
          aria-label="商品名称或订单号"
          type="search"
          placeholder="商品名称或订单号"
          maxlength="64"
          v-model="q"
          autocomplete="off"
        />
        <button type="submit" :disabled="busy">搜索订单</button>
        <button type="button" @click="reset">重置</button>
      </div>
      <button class="toggle" type="button" @click="editFilters">
        筛选状态与日期 · 默认最近 30 天
      </button>
      <dialog
        ref="filters"
        aria-label="订单筛选"
        @cancel.prevent="cancelFilters"
      >
        <strong>订单筛选</strong>
        <div class="ranges">
          <label
            >订单状态<select v-model="status">
              <option value="">全部状态</option>
              <option v-for="(label, key) of states" :key="key" :value="key">
                {{ label }}
              </option>
            </select></label
          >
          <label
            >起始日<input type="date" v-model="from" :max="to || undefined"
          /></label>
          <label
            >结束日<input type="date" v-model="to" :min="from || undefined"
          /></label>
          <button type="button" @click="cancelFilters">取消</button
          ><button>应用筛选</button>
        </div>
      </dialog>
    </form>
    <div class="meter">
      订单索引 · {{ checking ? "核对中…" : progress || "尚未核对"
      }}<button :disabled="checking" @click="refresh">刷新进度</button>
    </div>
    <p role="alert" v-if="error">{{ error }}</p>
    <p role="status" v-if="busy">正在检索订单…</p>
    <template v-if="results">
      <p role="status">
        {{
          results.items.length
            ? "新订单同步可能稍有延迟"
            : "没有匹配的订单，请重置筛选或稍后再试"
        }}
      </p>
      <button
        class="hit"
        v-for="row in results.items"
        :key="row.orderNo"
        @click="open(row.orderNo)"
      >
        <span
          >{{ row.orderNo
          }}<small>{{
            new Date(row.createdAt).toLocaleString("zh-CN")
          }}</small></span
        >
        <strong>{{ states[row.status] }}</strong><span
          >¥{{ (row.amountCent / 100).toFixed(2) }}</span
        ><b>查看 →</b>
      </button>
      <nav v-if="results.page > 1 || results.hasMore">
        <button
          :disabled="results.page === 1"
          @click="lookup(results.page - 1)"
        >
          上一页</button
        >第 {{ results.page }} 页<button
          :disabled="!results.hasMore"
          @click="lookup(results.page + 1)"
        >
          下一页
        </button>
      </nav>
    </template>
  </section>
</template>
<style scoped lang="scss">
.find-orders {
  --accent: #00685c;
  background: white;
  color: #203934;
  border: 1px solid #dce6e1;
  border-radius: 16px;
  margin: 16px 0;
  padding: clamp(12px, 2vw, 22px);
  min-width: 0;
  .line,
  .ranges,
  nav,
  .meter {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 10px;
  }
  button,
  select,
  input {
    font: inherit;
    border: 1px solid #cedad6;
    border-radius: 10px;
    padding: 9px 12px;
    background: white;
    color: inherit;
    min-height: 42px;
    min-width: 0;
  }
  button,
  .toggle {
    cursor: pointer;
  }
  .line input {
    flex: 1 1 200px;
  }
  .line button[type="submit"] {
    background: var(--accent);
    color: white;
    border-color: var(--accent);
  }
  .toggle,
  p,
  small,
  .meter {
    font-size: 14px;
    color: #586961;
  }
  .toggle {
    margin: 14px 0 4px;
  }
  dialog {
    border: 0;
    border-radius: 18px;
    padding: 24px;
    color: inherit;
    width: min(560px, 100%);
    box-sizing: border-box;
    &::backdrop {
      background: rgba(10, 34, 29, 0.4);
    }
    @media (max-width: 650px) {
      margin: auto 0 0;
      max-width: 100%;
      border-radius: 18px 18px 0 0;
    }
  }
  .ranges button:last-child {
    background: var(--accent);
    color: white;
  }
  .ranges {
    align-items: flex-end;
    padding: 12px 0;
  }
  label {
    display: grid;
    gap: 5px;
    font-size: 14px;
  }
  .hit {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto auto auto;
    text-align: left;
    gap: 16px;
    align-items: center;
    width: 100%;
    border: 0;
    border-top: 1px solid #e2e9e6;
    border-radius: 0;
    padding: 15px 2px;
    font-size: 14px;
    overflow-wrap: anywhere;
  }
  .hit:hover {
    background: #f7f8f7;
  }
  .hit small {
    display: block;
    margin-top: 6px;
  }
  .hit b {
    color: var(--accent);
  }
  nav {
    justify-content: center;
  }
  .meter {
    margin-top: 10px;
  }
  .meter button {
    margin-left: auto;
  }
  button:disabled {
    opacity: 0.55;
    cursor: default;
  }
  @media (max-width: 650px) {
    .line input {
      flex-basis: 100%;
    }
    .hit {
      grid-template-columns: 1fr auto;
      gap: 8px;
    }
    .hit span:first-child {
      grid-column: 1/-1;
    }
    .ranges label {
      width: 100%;
    }
  }
}
</style>
