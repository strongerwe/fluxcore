<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from "vue";
import {
  Plus,
  Refresh,
  Search,
  ArrowLeft,
  ArrowRight,
} from "@element-plus/icons-vue";
import { useSession } from "../auth/session";
import {
  allowed,
  hint,
  normalize,
  roles,
  type Edit,
  type Operation,
  type Person,
  type StaffPage,
} from "../api/staff";
import StaffEditor from "./StaffEditor.vue";
const session = useSession();
const can = (kind: Operation) =>
  allowed(session.profile?.permissions ?? [], kind);
const writable = computed(() => can("profile") || can("role") || can("status"));
const edit = ref<Edit>(),
  result = ref<StaffPage>();
const input = ref(""),
  filter = ref(""),
  size = ref(10),
  busy = ref(false),
  error = ref(""),
  notice = ref("");
const pages = computed(() =>
  Math.max(1, Math.ceil((result.value?.total ?? 0) / size.value)),
);
const date = new Intl.DateTimeFormat("zh-CN", {
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});
let sequence = 0;
async function load(page = 1, keep = false) {
  const seq = ++sequence;
  busy.value = true;
  error.value = "";
  if (!keep) notice.value = "";
  try {
    const data = await session.staff.request<StaffPage>("staff", "GET", {
      login: filter.value || undefined,
      page,
      size: size.value,
    });
    if (seq === sequence) result.value = data;
  } catch (e) {
    if (seq === sequence) {
      error.value = hint(e);
      result.value = undefined;
    }
  } finally {
    if (seq === sequence) busy.value = false;
  }
}
function search() {
  try {
    filter.value = input.value.trim() ? normalize(input.value) : "";
  } catch (e) {
    error.value = (e as Error).message;
    return;
  }
  input.value = filter.value;
  void load();
}
async function refresh() {
  if (busy.value) return;
  busy.value = true;
  try {
    await session.refresh();
    if (session.canRead) await load(result.value?.page ?? 1);
  } finally {
    busy.value = false;
  }
}
function close(message?: string) {
  edit.value = undefined;
  if (message) {
    error.value = message;
    notice.value = "";
  }
}
async function saved(person: Person) {
  const creating = edit.value?.kind === "create";
  close();
  notice.value = person.login + (creating ? " 已创建" : " 已保存");
  if (creating) input.value = filter.value = "";
  if (person.id === session.profile?.id) await session.refresh();
  if (session.canRead)
    await load(creating ? 1 : (result.value?.page ?? 1), true);
}
onMounted(() => load());
onUnmounted(() => sequence++);
</script>
<template>
  <section class="directory">
    <div class="heading">
      <h1>人员管理</h1>
      <button
        v-if="can('create')"
        class="primary"
        :disabled="busy"
        @click="edit = { kind: 'create' }"
      >
        <Plus />新增员工</button
      ><span v-else>仅可查看</span>
    </div>
    <div class="panel">
      <form @submit.prevent="search">
        <label
          ><Search /><input
            v-model="input"
            aria-label="登录名"
            type="search"
            placeholder="按登录名精确搜索"
        /></label>
        <button class="primary" :disabled="busy">查询</button>
        <button
          type="button"
          :disabled="busy"
          @click="
            input = '';
            search();
          "
        >
          重置
        </button>
        <button
          type="button"
          class="refresh"
          title="刷新列表与权限"
          aria-label="刷新列表与权限"
          :disabled="busy"
          @click="refresh"
        >
          <Refresh />
        </button>
      </form>
      <p v-if="notice" class="feedback" role="status">{{ notice }}</p>
      <p v-if="error" class="feedback error" role="alert">
        {{ error }} <button :disabled="busy" @click="refresh">刷新列表</button>
      </p>
      <p v-if="busy" class="empty" role="status">正在加载人员…</p>
      <template v-else-if="result">
        <table v-if="result.items.length" aria-label="员工列表">
          <thead>
            <tr>
              <th>员工 / 登录名</th>
              <th>角色</th>
              <th>状态</th>
              <th>更新时间</th>
              <th v-if="writable">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in result.items" :key="row.id">
              <td>
                <div class="person">
                  <span class="avatar" aria-hidden="true">{{
                    Array.from(row.displayName)[0]
                  }}</span>
                  <div>
                    <strong>{{ row.displayName }}</strong><small
                      v-if="row.id === session.profile?.id"
                      >本人</small
                    >
                    <div class="login">{{ row.login }}</div>
                  </div>
                </div>
              </td>
              <td>
                <span class="role" :class="{ admin: row.role === 'ADMIN' }">{{
                  roles[row.role]
                }}</span>
              </td>
              <td>
                <span class="state" :class="{ active: row.enabled }">{{
                  row.enabled ? "已启用" : "已停用"
                }}</span>
              </td>
              <td class="time">{{ date.format(new Date(row.updatedAt)) }}</td>
              <td v-if="writable">
                <div class="ops">
                  <button
                    v-if="can('profile')"
                    @click="edit = { kind: 'profile', person: row }"
                  >
                    编辑
                  </button>
                  <template v-if="row.id !== session.profile?.id">
                    <button
                      v-if="can('role')"
                      @click="edit = { kind: 'role', person: row }"
                    >
                      分配角色
                    </button>
                    <button
                      v-if="can('status')"
                      :class="{ danger: row.enabled }"
                      @click="edit = { kind: 'status', person: row }"
                    >
                      {{ row.enabled ? "停用" : "启用" }}
                    </button>
                  </template>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
        <p v-else class="empty" role="status">
          {{ filter ? "未找到该登录名，请检查拼写或重置查询。" : "暂无员工" }}
        </p>
        <div class="pager">
          <span>共 {{ result.total }} 人</span>
          <select v-model.number="size" aria-label="每页人数" @change="load()">
            <option v-for="n in [5, 10, 20, 50]" :key="n" :value="n">
              {{ n }} 人 / 页
            </option>
          </select>
          <button
            aria-label="上一页"
            :disabled="result.page <= 1"
            @click="load(result.page - 1)"
          >
            <ArrowLeft /></button
          >{{ result.page }} / {{ pages }}
          <button
            aria-label="下一页"
            :disabled="result.page >= pages"
            @click="load(result.page + 1)"
          >
            <ArrowRight />
          </button>
        </div>
      </template>
    </div>
    <StaffEditor v-if="edit" :edit="edit" @close="close" @saved="saved" />
  </section>
</template>
<style scoped lang="scss">
.directory {
  color: #183532;
  font-size: 14px;
}
.heading,
form,
label,
button,
.ops,
.pager,
.person {
  display: flex;
  align-items: center;
  gap: 10px;
}
.heading {
  justify-content: space-between;
  margin-bottom: 22px;
  span {
    color: #526a67;
  }
}
h1 {
  font-size: 26px;
  letter-spacing: 0.02em;
}
.panel {
  background: white;
  border: 1px solid #e1e9e7;
  border-radius: 16px;
  overflow: hidden;
  box-shadow: 0 4px 12px #29453a04;
}
form,
.pager {
  padding: 20px 24px;
  flex-wrap: wrap;
}
label,
button,
select {
  padding: 0 14px;
  height: 38px;
  border: 1px solid #d5e1df;
  border-radius: 8px;
  justify-content: center;
  gap: 6px;
}
label {
  color: #6c8180;
  width: min(310px, 45%);
  min-width: 0;
  justify-content: start;
}
input {
  width: 100%;
  min-width: 0;
  border: 0;
  color: #1d3934;
  background: none;
  outline: none;
}
label:focus-within {
  border-color: #007262;
  box-shadow: 0 0 0 3px #def5ef;
}
button:hover {
  background: #f0f7f5;
}
button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}
.primary {
  background: #006759;
  border-color: #006759;
  color: white;
  font-weight: 600;
  &:hover {
    background: #005448;
  }
}
svg {
  width: 17px;
  flex: none;
}
.refresh {
  margin-left: auto;
  padding: 0 10px;
}
table {
  border-collapse: collapse;
  width: 100%;
  text-align: left;
}
th,
td {
  padding: 16px 12px;
  border-bottom: 1px solid #edf1f0;
  white-space: nowrap;
}
th {
  font-size: 13px;
  color: #526563;
  background: #f5f8f8;
  padding-block: 12px;
  font-weight: 500;
}
th:first-child,
td:first-child {
  padding-left: 24px;
  width: 35%;
  white-space: normal;
}
th:last-child,
td:last-child {
  padding-right: 24px;
  text-align: right;
}
tbody tr:hover {
  background: #fbfdfc;
}
.person {
  overflow-wrap: anywhere;
  min-width: 100px;
}
.avatar {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  flex: none;
  background: #def3ed;
  color: #006759;
  border-radius: 50%;
  font-weight: 600;
  font-size: 16px;
}
small {
  margin-left: 6px;
  color: #007363;
}
.time,
.login,
.pager {
  color: #647774;
  font-size: 13px;
}
.role {
  background: #eff2f5;
  color: #536474;
  padding: 4px 9px;
  font-size: 12px;
  border-radius: 6px;
}
.admin {
  color: #435f9d;
  background: #ebf1ff;
}
.state {
  color: #62716f;
  &:before {
    content: "";
    display: inline-block;
    width: 7px;
    height: 7px;
    background: #a3afae;
    border-radius: 50%;
    margin-right: 7px;
    vertical-align: 2px;
  }
}
.active {
  color: #08725e;
  &:before {
    background: #16af84;
  }
}
.ops {
  justify-content: flex-end;
  gap: 12px;
}
.ops button,
.feedback button {
  padding: 0;
  border: none;
  color: #006e5f;
  height: 32px;
  font-weight: 500;
  &:hover {
    text-decoration: underline;
    background: none;
  }
}
.ops .danger {
  color: #b3402c;
}
.pager {
  justify-content: end;
  font-variant-numeric: tabular-nums;
  span {
    margin-right: auto;
  }
  button,
  select {
    height: 32px;
    padding: 0 8px;
    background: white;
    color: inherit;
  }
}
.empty {
  padding: 64px 20px;
  text-align: center;
  color: #637472;
}
.feedback {
  padding: 10px 24px;
  color: #066555;
  background: #eefaf6;
  overflow-wrap: anywhere;
  button {
    display: inline-block;
    margin-left: 8px;
  }
}
.error {
  background: #fff4ee;
  color: #a53b22;
}
@media (max-width: 1090px) {
  table,
  tbody {
    display: block;
  }
  thead {
    position: absolute;
    clip-path: inset(50%);
    width: 1px;
    height: 1px;
    overflow: hidden;
  }
  tr {
    display: flex;
    gap: 10px;
    align-items: center;
    flex-wrap: wrap;
    border-block-start: 1px solid #edf1f0;
    padding: 14px 16px;
  }
  td,
  td:first-child,
  td:last-child {
    padding: 0;
    border: 0;
    width: auto;
  }
  td:first-child {
    flex: 1 1 180px;
    min-width: 0;
  }
  .ops {
    gap: 18px;
  }
  .pager,
  form {
    padding: 14px;
    gap: 7px;
  }
  .pager {
    border-top: 1px solid #edf1f0;
  }
}
@media (max-width: 620px) {
  h1 {
    font-size: 22px;
  }
  td:first-child {
    flex-basis: 100%;
  }
  .time {
    font-size: 12px;
    margin-left: auto;
  }
  td:has(.ops) {
    width: 100%;
  }
  label {
    width: 100%;
  }
  .heading {
    margin-bottom: 14px;
  }
}
</style>
