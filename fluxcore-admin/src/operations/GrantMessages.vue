<script setup lang="ts">
import {
  ref,
  computed,
  watch,
  onBeforeUnmount,
  onMounted,
  nextTick,
} from "vue";
import { useSession } from "../auth/session";
import { RequestFailure } from "../api/client";
import {
  statuses,
  outcomes,
  reasons,
  storageKey,
  validEvent,
  type Summary,
  type Detail,
  type Receipt,
} from "./model";
import { useGrantReview } from "./review";
const session = useSession();
const key = storageKey + session.profile!.id + ".";
const status = ref<keyof typeof statuses>("DEAD"),
  search = ref(""),
  items = ref<Summary[]>([]),
  cursors = ref([""]),
  next = ref<string | null>(null);
const detail = ref<Detail>(),
  notice = ref(""),
  pending = ref(""),
  reason = ref(""),
  loading = ref(false),
  sending = ref(false);
const dialog = ref<globalThis.HTMLDialogElement>(),
  cancel = ref<globalThis.HTMLButtonElement>(),
  restore = ref<globalThis.HTMLButtonElement>(),
  heading = ref<globalThis.HTMLElement>();
let sequence = 0,
  trigger: globalThis.HTMLElement | undefined,
  timer: number | undefined;
const readDetail = (event: string) =>
  session.marketing<Detail>("grant-messages/" + event);
const { review, checking, check, reset } = useGrantReview(
  detail,
  readDetail,
  error,
);
const busy = computed(() => loading.value || sending.value || checking.value);
const showEvidence = computed(() => !review.value || review.value.fresh);
const time = (v: string | null) =>
  v
    ? new Date(v).toLocaleString("zh-CN", {
        hour12: false,
        timeZoneName: "short",
      })
    : "—";
const label = (code: string | null) =>
  code ? (reasons[code] ?? "请核对最新证据") : "";
function error(e: unknown) {
  if (!(e instanceof RequestFailure)) return "操作未完成，请重新检查";
  const hint =
    e.status === 404
      ? "未找到这条营销发件"
      : e.kind === "forbidden"
        ? "当前权限不足"
        : e.kind === "conflict"
          ? label(e.code ?? "STATE_CHANGED")
          : e.kind === "network"
            ? "连接已中断"
            : e.kind === "timeout"
              ? "请求超时"
              : "服务暂不可用，请稍后重新检查";
  return hint + (e.traceId ? " · 追踪号 " + e.traceId : "");
}
function invalidate() {
  reset();
  globalThis.window.clearTimeout(timer);
  loading.value = false;
  return ++sequence;
}
async function list(pages = [""]) {
  const id = invalidate();
  loading.value = true;
  notice.value = "";
  items.value = [];
  next.value = null;
  try {
    const page = await session.marketing<{
      items: Summary[];
      nextCursor: string | null;
    }>("grant-messages", "GET", {
      status: status.value,
      cursor: pages.at(-1) || undefined,
    });
    if (id !== sequence) return;
    items.value = page.items;
    next.value = page.nextCursor;
    cursors.value = pages;
  } catch (e) {
    if (id === sequence) notice.value = error(e);
  } finally {
    if (id === sequence) loading.value = false;
  }
}
function lookup() {
  const value = search.value.trim().toLowerCase();
  if (!validEvent.test(value)) {
    notice.value = "请输入完整事件 ID，或直接选择列表中的详情";
    return;
  }
  void inspect(value);
}
async function inspect(event: string, confirm = false) {
  if (!detail.value)
    trigger = globalThis.document.activeElement as globalThis.HTMLElement;
  const previous = detail.value;
  const id = invalidate();
  loading.value = true;
  notice.value = "";
  try {
    const item = await readDetail(event);
    if (id !== sequence) return;
    detail.value = item;
    pending.value = globalThis.sessionStorage.getItem(key + event) ?? "";
    await nextTick();
    if (id !== sequence) return;
    if (
      confirm &&
      previous?.revision === item.revision &&
      item.eligible &&
      session.canRequeue &&
      !pending.value
    ) {
      reason.value = "";
      dialog.value?.showModal();
      cancel.value?.focus();
    } else {
      heading.value?.focus();
      if (confirm) notice.value = "证据或权限已更新，请重新检查";
      if (pending.value) void checkReceipt();
    }
  } catch (e) {
    if (id === sequence) {
      notice.value = error(e);
      if (detail.value) detail.value.eligible = false;
    }
  } finally {
    if (id === sequence) loading.value = false;
  }
}
function back() {
  invalidate();
  detail.value = undefined;
  notice.value = "";
  pending.value = "";
  if (!items.value.length) void list();
  void nextTick(() => trigger?.focus());
}
function close() {
  dialog.value?.close();
  void nextTick(() => restore.value?.focus());
}
function received(r: Receipt) {
  if (r.requestId !== pending.value || r.eventId !== detail.value?.eventId)
    throw new Error();
  globalThis.sessionStorage.removeItem(key + r.eventId);
  pending.value = "";
  detail.value.eligible = false;
  detail.value.blockReason =
    r.decision === "ACCEPTED" ? "ALREADY_ACCEPTED" : "STATE_CHANGED";
  notice.value =
    r.decision === "ACCEPTED" ? "" : "未受理 · " + label(r.blockReason);
  return r.decision === "ACCEPTED";
}
async function checkReceipt(step = -1) {
  if (!pending.value || !detail.value || sending.value) return;
  const id = invalidate();
  let accepted = false;
  loading.value = true;
  try {
    const r = await session.marketing<Receipt>(
      "grant-receipts/" + pending.value,
    );
    if (id === sequence) accepted = received(r);
  } catch {
    if (id !== sequence) return;
    if (step >= 0 && step < 2) {
      timer = globalThis.window.setTimeout(
        () => checkReceipt(step + 1),
        step === 0 ? 2000 : 7000,
      );
    } else notice.value = "结果待核实，请保留请求号并查询回执。";
  } finally {
    if (id === sequence) loading.value = false;
  }
  if (accepted && id === sequence) void check();
}
async function submit() {
  const item = detail.value;
  if (
    !session.canRequeue ||
    !item?.eligible ||
    !dialog.value?.open ||
    !reason.value ||
    busy.value ||
    pending.value
  )
    return;
  const id = invalidate(),
    requestId = globalThis.crypto.randomUUID();
  let accepted = false;
  sending.value = true;
  dialog.value.close();
  try {
    globalThis.sessionStorage.setItem(key + item.eventId, requestId);
    pending.value = requestId;
    const r = await session.marketing<Receipt>(
      "grant-messages/" + item.eventId + "/requeue",
      "POST",
      { revision: item.revision, reasonCode: reason.value, requestId },
    );
    if (id === sequence) accepted = received(r);
  } catch (e) {
    if (id !== sequence) return;
    if (!pending.value) notice.value = "无法保存请求号，未提交";
    else if (
      e instanceof RequestFailure &&
      [400, 401, 403, 404, 409].includes(e.status ?? 0)
    ) {
      globalThis.sessionStorage.removeItem(key + item.eventId);
      pending.value = "";
      item.eligible = false;
      item.blockReason = e.code ?? "STATE_CHANGED";
      notice.value = error(e);
    } else {
      notice.value =
        "结果待核实，正在查询回执。" +
        (e instanceof RequestFailure && e.traceId ? "追踪号 " + e.traceId : "");
      timer = globalThis.window.setTimeout(() => checkReceipt(0), 1000);
    }
  } finally {
    if (id === sequence) {
      sending.value = false;
      heading.value?.focus();
    }
  }
  if (accepted && id === sequence) void check();
}
watch(
  () => session.canRequeue,
  (v) => {
    if (!v) close();
  },
);
onMounted(() => {
  const saved = Object.keys(globalThis.sessionStorage).find((k) =>
    k.startsWith(key),
  );
  if (saved && validEvent.test(saved.slice(key.length)))
    void inspect(saved.slice(key.length));
  else void list();
});
onBeforeUnmount(() => {
  invalidate();
  dialog.value?.close();
});
</script>
<template>
  <section class="grant-panel">
    <header>
      <div>
        <small>运维中心 · 异常消息</small>
        <h2 ref="heading" tabindex="-1">
          {{ detail ? "发件详情" : "营销权益发件" }}
        </h2>
      </div>
      <button v-if="detail" :disabled="sending" @click="back">返回列表</button
      ><button v-else :disabled="busy" @click="list()">刷新</button>
    </header>
    <p v-if="notice" role="alert" class="notice">{{ notice }}</p>
    <p
      v-if="review"
      role="status"
      aria-live="polite"
      class="review"
      :class="review.tone"
    >
      {{ review.text }}
    </p>
    <p v-else-if="busy" role="status">
      {{ sending ? "正在提交处置决定…" : "正在核对发件证据…" }}
    </p>
    <template v-if="!detail">
      <form class="tools" @submit.prevent="lookup">
        <select v-model="status" aria-label="发送状态" @change="list()">
          <option v-for="(text, k) in statuses" :key="k" :value="k">
            {{ text }}
          </option>
        </select>
        <input
          v-model="search"
          aria-label="事件 ID"
          placeholder="输入完整事件 ID"
          maxlength="50"
        /><button class="primary" :disabled="busy">精确查询</button>
      </form>
      <div v-if="!items.length && !busy && !notice" class="empty">
        暂无符合条件的权益发件
      </div>
      <article v-for="item in items" :key="item.eventId">
        <div>
          <strong
            >{{ statuses[item.status] }} · 本轮 {{ item.attempts }} 次</strong
          ><code>{{ item.eventId }}</code>
        </div>
        <span class="badge" :class="{ warn: item.outcome === 'CONFLICT' }">{{
          outcomes[item.outcome]
        }}</span>
        <button :disabled="busy" @click="inspect(item.eventId)">详情</button>
      </article>
      <footer>
        <button
          :disabled="busy || cursors.length < 2"
          @click="list(cursors.slice(0, -1))"
        >
          上一页</button
        ><span>第 {{ cursors.length }} 页</span
        ><button
          :disabled="busy || !next"
          @click="next && list([...cursors, next])"
        >
          下一页
        </button>
      </footer>
    </template>
    <template v-else>
      <h3 v-if="showEvidence">
        {{ statuses[detail.status] }} · {{ outcomes[detail.outcome] }}
      </h3>
      <dl>
        <dt>事件 ID</dt>
        <dd>{{ detail.eventId }}</dd>
        <template v-if="showEvidence">
          <dt>活动 ID</dt>
          <dd>{{ detail.campaignId ?? "缺失" }}</dd>
          <dt>领取 ID</dt>
          <dd>{{ detail.claimId }}</dd>
          <dt>受理时间</dt>
          <dd>{{ time(detail.acceptedAt) }}</dd>
          <dt>发送记录</dt>
          <dd>
            本轮 {{ detail.attempts }} 次 ·
            {{ detail.lastErrorCode ?? "无错误码" }}
          </dd>
          <dt>证据</dt>
          <dd>
            {{ detail.inboxPresent ? "已有消费" : "未见消费" }} ·
            {{ detail.benefitPresent ? "已有权益" : "未见权益" }} ·
            {{ detail.conflict ? "存在冲突" : "未见冲突" }}
          </dd>
          <dt>核对时间</dt>
          <dd>{{ time(detail.sampledAt) }}</dd>
        </template>
        <template v-else
          ><dt>发放证据</dt>
          <dd>{{ checking ? "正在更新" : "待核实" }}</dd></template
        >
      </dl>
      <p v-if="pending">
        待核实请求号 <code>{{ pending }}</code>
      </p>
      <p v-else-if="!session.canRequeue">当前账号仅可查询</p>
      <p v-else-if="!review && detail.blockReason">
        {{ label(detail.blockReason) }}
      </p>
      <div class="tools">
        <button v-if="review" :aria-disabled="checking" @click="check(true)">
          重新检查
        </button>
        <button
          v-else-if="!pending"
          :disabled="busy"
          @click="inspect(detail.eventId)"
        >
          重新检查
        </button>
        <button v-if="pending" :disabled="busy" @click="checkReceipt()">
          查询回执
        </button>
        <button
          v-else-if="!review && session.canRequeue && detail.eligible"
          ref="restore"
          class="primary"
          :disabled="busy"
          @click="inspect(detail.eventId, true)"
        >
          恢复发送
        </button>
      </div>
      <h3>最近处置记录</h3>
      <p v-if="!showEvidence">{{ checking ? "正在更新" : "处置记录待核对" }}</p>
      <template v-else>
        <p v-if="!detail.history.length">
          {{ review ? "处置记录待核对" : "暂无人工处置" }}
        </p>
        <p v-for="(entry, i) in detail.history" :key="i">
          {{ time(entry.decidedAt) }} · 员工 {{ entry.operator }} ·
          {{ label(entry.reasonCode) }} · 原尝试 {{ entry.oldAttempts }} 次 ·
          {{
            entry.decision === "ACCEPTED" ? "已受理" : label(entry.blockReason)
          }}
        </p>
      </template>
    </template>
    <dialog ref="dialog" aria-labelledby="grant-title" @cancel.prevent="close">
      <h2 id="grant-title">确认恢复原事件？</h2>
      <code>{{ detail?.eventId }}</code>
      <p>将启动新一轮发送，最多尝试 6 次。每个事件仅可人工恢复一次。</p>
      <label
        >故障排除原因<select v-model="reason">
          <option disabled value="">请选择已排除的故障</option>
          <option value="BROKER_RECOVERED">消息服务已恢复</option>
          <option value="TRANSPORT_FIXED">发送故障已排除</option>
        </select></label
      >
      <footer>
        <button ref="cancel" autofocus @click="close">取消</button
        ><button class="primary" :disabled="!reason || busy" @click="submit">
          确认恢复发送
        </button>
      </footer>
    </dialog>
  </section>
</template>
<style scoped lang="scss">
.grant-panel {
  padding: clamp(14px, 3vw, 32px);
  background: white;
  border-radius: 18px;
  min-width: 0;
  overflow-wrap: anywhere;
  color: #193b35;
  box-shadow: 0 2px 15px #16383209;
  header,
  article,
  footer,
  .tools {
    display: flex;
    gap: 12px;
    align-items: center;
    flex-wrap: wrap;
  }
  header,
  article {
    justify-content: space-between;
  }
  h2 {
    margin: 4px 0 10px;
    font-size: 23px;
  }
  small,
  dt,
  code {
    color: #546e68;
  }
  code {
    display: block;
    margin: 5px 0;
    font-size: 13px;
  }
  article {
    padding: 16px 0;
    border-bottom: 1px solid #e3ece9;
  }
  article div {
    flex: 1;
    min-width: 0;
  }
  .tools {
    margin: 18px 0;
  }
  input,
  select,
  button {
    font: inherit;
    border: 1px solid #b8d0ca;
    border-radius: 10px;
    background: white;
    padding: 9px 14px;
    min-height: 44px;
    color: inherit;
    max-width: 100%;
  }
  input {
    flex: 1;
    min-width: 200px;
  }
  .review {
    padding: 12px 16px;
    border-radius: 10px;
    line-height: 1.6;
    &.reading {
      background: #edf5ff;
      color: #164e86;
    }
    &.success {
      background: #e3f6ee;
      color: #08604c;
    }
    &.warning {
      background: #fff2df;
      color: #814400;
    }
    &.danger {
      background: #fff0ef;
      color: #972e24;
    }
  }
  button[aria-disabled="true"],
  button:disabled {
    opacity: 0.48;
    cursor: not-allowed;
  }
  .primary {
    background: #056459;
    color: white;
    border-color: #056459;
  }
  footer {
    justify-content: flex-end;
    margin-top: 20px;
  }
  .badge {
    background: #edf7f3;
    color: #166759;
    padding: 5px 12px;
    border-radius: 20px;
  }
  .warn,
  .notice {
    background: #fff2df;
    color: #814400;
    padding: 12px;
    border-radius: 10px;
  }
  .empty {
    text-align: center;
    padding: 46px;
  }
  dl {
    display: grid;
    grid-template-columns: 84px 1fr;
    gap: 14px;
    padding: 18px;
    background: #f5f9f8;
    border-radius: 12px;
  }
  dd {
    margin: 0;
  }
  dialog {
    width: min(440px, 94vw);
    border: 0;
    border-radius: 18px;
    padding: 24px;
    color: inherit;
    box-shadow: 0 20px 70px #102a2440;
  }
  dialog::backdrop {
    background: #0e292566;
  }
  dialog select {
    display: block;
    width: 100%;
    margin-top: 8px;
  }
  @media (max-width: 660px) {
    article div,
    .tools input {
      flex-basis: 100%;
    }
    article {
      border: 1px solid #d7e6e0;
      padding: 14px;
      margin-top: 12px;
      border-radius: 14px;
    }
    dl {
      grid-template-columns: 1fr;
      gap: 5px;
    }
    dd {
      margin-bottom: 10px;
    }
    .tools > * {
      flex-grow: 1;
    }
  }
}
</style>
