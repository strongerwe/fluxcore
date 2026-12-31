<script setup lang="ts">
import { computed, nextTick, onUnmounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
import { labels, numberValid, opsRoot, validOps } from "./afterSales";
type Row = {
  caseNo: string;
  orderNo: string;
  state: string;
  stage: string;
  reason: string;
  acceptedAt?: string;
  employee?: string;
  oldAttempts?: number;
  eventId?: string;
};
type Step = {
  type: string;
  status: string;
  consumption: string;
  ledger: string;
  eventId: string;
  commandId: string;
  attempts: number;
  source: string;
  checkedAt: string;
  errorCode: string;
};
type Detail = Row & {
  amountCent: number;
  currency: string;
  conclusion: string;
  checkedAt: string;
  steps: Step[];
  records: Row[];
};
type Page = { items: Row[]; nextCursor: string | null; checkedAt: string };
const route = useRoute(),
  router = useRouter(),
  session = useSession();
const titles: Record<string, string> = {
  exceptions: "售后异常消息",
  checks: "业务一致性核查",
  recoveries: "人工处置记录",
};
const section = computed(
  () => route.path.slice(opsRoot.length).split("/")[0] || "checks",
);
const detail = computed(() => route.path.startsWith(opsRoot + "checks/"));
const initial = () => ({
  stage: "",
  reason: "",
  key: "orderNo",
  number: "",
  cursor: "",
  searched: false,
});
const searches = reactive<Record<string, ReturnType<typeof initial>>>({
  checks: initial(),
  exceptions: initial(),
  recoveries: initial(),
});
const form = computed(() => searches[section.value]!);
const page = ref<Page>(),
  facts = ref<Detail>(),
  busy = ref(false),
  error = ref("");
let generation = 0,
  back = "",
  focus = "";
const text = (key: string) => labels[key] ?? "未知";
const time = (s?: string) =>
  s ? new Date(s).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai" }) : "—";
function open(row: Row) {
  back = route.path;
  focus = row.eventId || row.caseNo;
  void router.push(opsRoot + "checks/" + row.caseNo);
}
async function load(cursor = "", restore = false) {
  const seq = ++generation,
    path = route.path;
  page.value = undefined;
  facts.value = undefined;
  busy.value = false;
  error.value = "";
  if (!validOps(path)) return;
  const f = form.value,
    params: Record<string, string> = {};
  if (!detail.value) {
    if (section.value === "checks" && !f.searched && restore) return;
    f.searched = true;
    f.cursor = cursor;
    f.number = f.number.trim().toUpperCase();
    if (section.value === "checks" || f.number) {
      if (!numberValid(f.key, f.number)) {
        error.value =
          "请输入 " +
          (f.key === "caseNo" ? "AS" : "FC") +
          " 开头的编号，后接 32 位数字或字母 A–F";
        return;
      }
      params[f.key] = f.number;
    }
    if (f.stage) params.stage = f.stage;
    if (f.reason) params.reason = f.reason;
    if (cursor) params.cursor = cursor;
  }
  busy.value = true;
  try {
    if (detail.value) {
      const result = await session.saleOps<Detail>(path, {});
      if (
        seq === generation &&
        path === opsRoot + "checks/" + result.caseNo &&
        result.steps.length === 4
      )
        facts.value = result;
      else if (seq === generation) throw new RequestFailure("network");
    } else {
      const result = await session.saleOps<Page>(path, params);
      if (seq !== generation) return;
      page.value = result;
      if (restore && back === path) {
        await nextTick();
        if (seq === generation)
          globalThis.document.getElementById("sale-" + focus)?.focus();
        back = "";
        focus = "";
      }
    }
  } catch (e) {
    if (seq !== generation) return;
    const failure = e instanceof RequestFailure ? e : null;
    error.value =
      (failure?.kind === "forbidden"
        ? "无权访问"
        : failure?.kind === "timeout"
          ? "核查超时，请重试"
          : failure?.kind === "conflict"
            ? "状态已变化，请重新核查"
            : "查询失败，请重试") +
      (failure?.traceId ? " · TraceId " + failure.traceId : "");
  } finally {
    if (seq === generation) busy.value = false;
  }
}
function reset() {
  Object.assign(form.value, initial());
  void load("", true);
}
watch(
  () => route.path,
  () => void load(form.value.cursor, true),
  { immediate: true },
);
onUnmounted(() => generation++);
</script>
<template>
  <section class="sale-ops" :aria-busy="busy">
    <div class="bar">
      <h1>{{ detail ? "售后核查详情" : titles[section] }}</h1>
      <template v-if="detail">
        <button @click="router.push(back || opsRoot + 'checks')">
          返回列表
        </button>
        <button class="primary" :disabled="busy" @click="load()">
          重新核查
        </button>
      </template>
    </div>
    <form v-if="!detail" class="bar" @submit.prevent="load()">
      <template v-if="section !== 'exceptions'">
        <select v-model="form.key" aria-label="查询类型">
          <option value="orderNo">订单号</option>
          <option value="caseNo">售后号</option>
        </select>
        <input
          v-model="form.number"
          aria-label="查询编号"
          :placeholder="
            section === 'checks' ? '请输入完整编号' : '编号（选填）'
          "
        />
      </template>
      <select
        v-if="section !== 'checks'"
        v-model="form.stage"
        aria-label="阶段"
      >
        <option value="">全部阶段</option>
        <option value="REFUND">退款</option>
        <option value="RESTOCK">库存回补</option>
      </select>
      <select
        v-if="section === 'exceptions'"
        v-model="form.reason"
        aria-label="原因"
      >
        <option value="">全部原因</option>
        <option
          v-for="key in ['DEAD', 'REVIEW', 'OVERDUE']"
          :key="key"
          :value="key"
        >
          {{ text(key) }}
        </option>
      </select>
      <button type="submit" class="primary" :disabled="busy">查询</button>
      <button type="button" @click="reset">重置</button>
    </form>
    <p v-if="section === 'exceptions'">
      仅列出订单服务发现的异常。其他案件可按单核查。
    </p>
    <p v-if="busy" role="status" class="note">正在查询…</p>
    <p v-else-if="error" role="alert" class="note">{{ error }}</p>
    <template v-if="page">
      <p>核查于 {{ time(page.checkedAt) }}</p>
      <p v-if="!page.items.length" role="status">暂无匹配记录</p>
      <article v-for="r in page.items" :key="r.eventId || r.caseNo" class="bar">
        <div>
          <strong>{{ r.caseNo }}</strong><br />{{ r.orderNo }}
        </div>
        <span>{{ text(r.stage) }} · {{ text(r.reason || r.state) }}</span>
        <span v-if="r.acceptedAt"
          >{{ time(r.acceptedAt) }} · {{ r.employee }} · 原尝试
          {{ r.oldAttempts }} 次 · 已受理</span
        >
        <button :id="'sale-' + (r.eventId || r.caseNo)" @click="open(r)">
          查看核查 →
        </button>
      </article>
      <button v-if="form.cursor" @click="load()">回到首页</button>
      <button v-if="page.nextCursor" @click="load(page.nextCursor)">
        下一页
      </button>
    </template>
    <template v-if="facts">
      <h2>{{ text(facts.conclusion) }} · {{ text(facts.state) }}</h2>
      <p>
        {{ facts.caseNo }} · {{ facts.orderNo }} · {{ facts.currency }}
        {{ (facts.amountCent / 100).toFixed(2) }}
      </p>
      <p>核查于 {{ time(facts.checkedAt) }}（北京时间）</p>
      <p class="note">
        死信证据未核实，仅可查询。<strong
          v-if="
            facts.steps[0]?.ledger === 'MATCH' &&
            facts.steps[2]?.ledger === 'ABSENT'
          "
          >已退款，未查到库存回补，请勿重复退款。</strong
        >
      </p>
      <article v-for="step in facts.steps" :key="step.type">
        <div class="bar">
          <strong>{{ text(step.type) }}</strong><span
            >发送 · {{ text(step.status) }}（{{ step.attempts }} 次）</span
          ><span>消费 · {{ text(step.consumption) }}</span
          ><span>业务 · {{ text(step.ledger) }}</span>
        </div>
        <details>
          <summary>展开证据</summary>
          <div>
            事件号 {{ step.eventId || "—" }} · 命令号
            {{ step.commandId || "—" }}
          </div>
          <div>
            {{ step.source }} · {{ time(step.checkedAt) }} · 死信范围未知 ·
            错误码 {{ step.errorCode || "—" }}
          </div>
        </details>
      </article>
      <h2>最近处置记录</h2>
      <p v-if="!facts.records.length">暂无受理记录</p>
      <p v-for="r in facts.records" :key="r.eventId">
        {{ time(r.acceptedAt) }} · {{ r.employee }} · {{ text(r.reason) }} ·
        原尝试 {{ r.oldAttempts }} 次 · 已受理
      </p>
    </template>
  </section>
</template>
<style scoped lang="scss">
.sale-ops {
  background: white;
  border-radius: 18px;
  padding: clamp(16px, 3vw, 36px);
  line-height: 1.7;
  overflow-wrap: anywhere;
  min-width: 0;
  .bar {
    display: flex;
    align-items: center;
    gap: 14px;
    flex-wrap: wrap;
    > * {
      min-width: 0;
      max-width: 100%;
    }
  }
  h1,
  article strong {
    margin: 0 auto 0 0;
  }
  h2 {
    font-size: 1.12rem;
    margin-top: 1.6rem;
  }
  form,
  article {
    padding: 18px 0;
    border-bottom: 1px solid #dbe8e5;
  }
  button,
  select,
  input {
    color: #16453e;
    background: white;
    border: 1px solid #a5c5bf;
    border-radius: 9px;
    padding: 10px 14px;
    font: inherit;
  }
  .primary {
    background: #00675a;
    color: white;
  }
  summary,
  button {
    cursor: pointer;
    color: #00675a;
  }
  details {
    margin-top: 10px;
  }
  .note {
    padding: 14px;
    background: #fff4db;
    color: #754100;
    border-radius: 10px;
  }
  @media (max-width: 640px) {
    article .bar,
    article.bar {
      align-items: flex-start;
      flex-direction: column;
      gap: 6px;
    }
    input {
      width: 100%;
    }
  }
}
</style>
