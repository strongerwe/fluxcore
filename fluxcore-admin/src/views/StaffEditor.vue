<script setup lang="ts">
import { onMounted, reactive, ref, useTemplateRef, watch } from "vue";
import { Close } from "@element-plus/icons-vue";
import { useSession } from "../auth/session";
import {
  allowed,
  command,
  hint,
  roles,
  type Edit,
  type Person,
  type Role,
} from "../api/staff";
import { RequestFailure } from "../api/client";
const { edit } = defineProps<{ edit: Edit }>();
const emit = defineEmits<{
  close: [message?: string];
  saved: [person: Person];
}>();
const session = useSession();
const person = edit.kind === "create" ? undefined : edit.person;
const values = reactive({
  login: person?.login ?? "",
  displayName: person?.displayName ?? "",
  role: person?.role ?? ("READ_ONLY" as Role),
  initialPassword: "",
});
const title = {
  create: "新增员工",
  profile: "编辑显示名",
  role: "分配角色",
  status: person?.enabled ? "停用账号" : "启用账号",
}[edit.kind];
const dialog = useTemplateRef("dialog");
const busy = ref(false),
  error = ref("");
onMounted(() => dialog.value?.showModal());
watch(
  () => session.profile?.permissions,
  (permissions) => {
    if (!permissions || !allowed(permissions, edit.kind))
      emit("close", "权限已变更，当前操作已取消");
  },
);
async function save() {
  if (
    busy.value ||
    !session.profile ||
    !allowed(session.profile.permissions, edit.kind)
  )
    return;
  error.value = "";
  let request;
  try {
    request = command(edit, values);
  } catch (e) {
    error.value = (e as Error).message;
    return;
  }
  busy.value = true;
  try {
    const updated = await session.staff.request<Person>(
      request.path,
      request.method,
      request.body,
    );
    emit("saved", updated);
  } catch (e) {
    const message = hint(e, true);
    if (
      e instanceof RequestFailure &&
      (e.status === 400 || e.code === "LOGIN_EXISTS")
    )
      error.value = message;
    else emit("close", message);
  } finally {
    busy.value = false;
    values.initialPassword = "";
  }
}
</script>
<template>
  <dialog
    ref="dialog"
    aria-labelledby="editor-title"
    @cancel.prevent="!busy && emit('close')"
  >
    <form @submit.prevent="save">
      <div class="line">
        <h2 id="editor-title">{{ title }}</h2>
        <button
          type="button"
          aria-label="关闭"
          :disabled="busy"
          @click="emit('close')"
        >
          <Close />
        </button>
      </div>
      <p v-if="person">{{ person.displayName }} · {{ person.login }}</p>
      <label v-if="edit.kind === 'create'"
        >登录名<input
          v-model="values.login"
          autofocus
          autocomplete="off"
          placeholder="3–64 位英文、数字、下划线或连字符"
          required
      /></label>
      <label v-if="edit.kind === 'create' || edit.kind === 'profile'"
        >显示名<input
          v-model="values.displayName"
          :autofocus="edit.kind === 'profile'"
          placeholder="请输入员工姓名"
          required
      /></label>
      <label v-if="edit.kind === 'create'"
        >初始密码<input
          v-model="values.initialPassword"
          type="password"
          autocomplete="new-password"
          placeholder="15–128 个字符，避免常见弱密码"
          required
      /></label>
      <label v-if="edit.kind === 'role' || edit.kind === 'create'"
        >角色<select v-model="values.role">
          <option value="READ_ONLY">只读人员</option>
          <option value="ADMIN">管理员</option>
        </select></label
      >
      <p v-if="edit.kind === 'role' || edit.kind === 'create'" class="info">
        {{ roles[values.role] }}可{{
          values.role === "ADMIN"
            ? "创建员工、编辑资料、分配角色和启停账号。"
            : "查看人员列表，无法修改人员信息。"
        }}<template v-if="edit.kind === 'role'">更改后立即生效。</template>
      </p>
      <p v-if="edit.kind === 'status'" class="info">
        {{
          person?.enabled
            ? "停用后，该员工的所有登录会话将失效，且无法再次登录。"
            : "启用后，该员工需要重新登录，原有会话不会恢复。"
        }}
      </p>
      <p v-if="error" role="alert">{{ error }}</p>
      <div class="actions">
        <button
          type="button"
          :disabled="busy"
          :autofocus="edit.kind === 'status'"
          @click="emit('close')"
        >
          取消
        </button>
        <button
          class="primary"
          :class="{ danger: edit.kind === 'status' && person?.enabled }"
          :disabled="
            busy || (edit.kind === 'role' && person?.role === values.role)
          "
        >
          {{
            busy
              ? "提交中…"
              : edit.kind === "status"
                ? person?.enabled
                  ? "确认停用"
                  : "确认启用"
                : edit.kind === "create"
                  ? "确认新增"
                  : "保存"
          }}
        </button>
      </div>
    </form>
  </dialog>
</template>
<style scoped lang="scss">
dialog {
  width: min(440px, calc(100% - 32px));
  max-height: 92svh;
  border: 0;
  border-radius: 18px;
  padding: 26px;
  color: #173632;
  box-shadow: 0 25px 90px #102e3440;
  overflow-wrap: anywhere;
}
dialog::backdrop {
  background: #102b3266;
  backdrop-filter: blur(3px);
}
.line,
.actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
h2 {
  margin: 0;
  font-size: 21px;
}
label {
  display: block;
  margin-top: 16px;
  font-weight: 600;
  font-size: 14px;
}
input,
select {
  display: block;
  margin-top: 6px;
  border: 1px solid #ccd9d8;
  border-radius: 8px;
  background: white;
  width: 100%;
  padding: 10px;
  font: inherit;
  font-weight: 400;
  color: #163632;
}
p {
  font-size: 14px;
  color: #516969;
  margin-top: 8px;
}
.info {
  padding: 13px;
  border-radius: 9px;
  background: #f1f7f6;
  margin-top: 16px;
}
[role="alert"] {
  color: #ab3527;
}
.actions {
  margin-top: 24px;
  justify-content: flex-end;
  gap: 10px;
  button {
    border-radius: 9px;
    padding: 9px 18px;
    border: 1px solid #dbe5e2;
  }
  .primary {
    background: #006759;
    color: white;
    border-color: transparent;
  }
  .danger {
    background: #ad3d2d;
  }
}
button:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
</style>
