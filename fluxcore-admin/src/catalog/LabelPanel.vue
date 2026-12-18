<script setup lang="ts">
import CodeInput from "./CodeInput.vue";
import { ref, nextTick } from "vue";
import { RequestFailure } from "../api/client";
import { useSession } from "../auth/session";
import {
  type Label,
  type LabelType,
  type Page,
  validName,
  normalized,
  message,
  uncertain,
} from "./model";
import { usePage } from "./records";
import PageBar from "./PageBar.vue";
const props = defineProps<{ kind: LabelType; title: string; pick?: boolean }>();
const emit = defineEmits<{ select: [Label] }>();
import DiscardDialog from "./DiscardDialog.vue";
const discard = ref<InstanceType<typeof DiscardDialog>>();
const session = useSession(),
  { result, loading, error, keyword, code, load } = usePage<Label>(props.kind);
void load();
const dialog = ref<globalThis.HTMLDialogElement>(),
  original = ref<Label>(),
  name = ref(""),
  identifier = ref(""),
  enabled = ref(true),
  saving = ref(false),
  confirming = ref(false),
  issue = ref(""),
  latest = ref<Label>(),
  unknown = ref(false),
  saved = ref("");
function edit(item?: Label) {
  original.value = item;
  name.value = item?.name ?? "";
  identifier.value = item?.code ?? "";
  enabled.value = item?.enabled ?? true;
  confirming.value = unknown.value = false;
  issue.value = saved.value = "";
  latest.value = undefined;
  dialog.value?.showModal();
}
async function cancel() {
  if (saving.value) return;
  if (confirming.value) {
    confirming.value = false;
    return;
  }
  if (
    (name.value !== (original.value?.name ?? "") ||
      identifier.value !== (original.value?.code ?? "") ||
      enabled.value !== (original.value?.enabled ?? true)) &&
    !(await discard.value?.ask())
  )
    return;
  dialog.value?.close();
}
async function check() {
  if (saving.value) return;
  saving.value = true;
  try {
    const page = await session.catalog.request<Page<Label>>(props.kind, "GET", {
      code: identifier.value,
    });
    latest.value = page.items[0];
    if (!latest.value) {
      issue.value = "未查到该编码，请核对后再决定是否保存。";
      unknown.value = false;
    }
  } catch (e) {
    issue.value = message(e) + "，请重新核对。";
  } finally {
    saving.value = false;
  }
}
async function save() {
  if (saving.value || !session.canEdit || unknown.value) return;
  if (!validName(name.value, 64)) {
    issue.value = "名称需为 1–64 个字符";
    return;
  }
  if (original.value?.enabled && !enabled.value && !confirming.value) {
    confirming.value = true;
    await nextTick();
    dialog.value?.querySelector("button")?.focus();
    return;
  }
  saving.value = true;
  issue.value = "";
  latest.value = undefined;
  confirming.value = false;
  const old = original.value;
  try {
    const value = await session.catalog.request<Label>(
      props.kind + (old ? "/" + old.id : ""),
      old ? "PUT" : "POST",
      old
        ? {
            name: normalized(name.value),
            enabled: enabled.value,
            version: old.version,
          }
        : { name: normalized(name.value), code: identifier.value },
    );
    dialog.value?.close();
    saved.value = value.name + " 已保存";
    void load(old ? result.value?.page : 1);
  } catch (e) {
    issue.value = message(e);
    unknown.value = uncertain(e);
    if (
      e instanceof RequestFailure &&
      e.status === 409 &&
      session.canEdit &&
      !session.denied
    ) {
      saving.value = false;
      await check();
    }
  } finally {
    saving.value = false;
  }
}
</script>
<template>
  <div class="panel">
    <div class="line">
      <h2>{{ title }}</h2>
      <button
        v-if="!pick && session.canEdit"
        type="button"
        class="outline"
        @click="edit()"
      >
        ＋ 新建{{ title }}
      </button>
    </div>
    <form class="filters" @submit.prevent="load()">
      <input
        type="search"
        v-model="keyword"
        :aria-label="title + '名称查询'"
        placeholder="按名称查询"
        maxlength="64"
      />
      <CodeInput
        type="search"
        v-model="code"
        :aria-label="title + '编码查询'"
        placeholder="精确编码"
      />
      <button class="outline">查询</button>
    </form>
    <p v-if="saved" role="status">{{ saved }}</p>
    <p v-if="loading" class="skeleton">加载中…</p>
    <p v-else-if="error" role="alert">
      {{ error }} <button type="button" @click="load()">重试</button>
    </p>
    <template v-else-if="result">
      <p v-if="!result.items.length" class="empty">暂无匹配的{{ title }}</p>
      <div v-for="item in result.items" :key="item.id" class="line label-row">
        <div>
          <strong>{{ item.name }}</strong><small
            >{{ item.code }} · ID {{ item.id }}</small
          >
        </div>
        <span class="tag" :class="{ off: !item.enabled }">{{
          item.enabled ? "启用" : "已停用"
        }}</span>
        <button
          v-if="pick"
          type="button"
          :disabled="!item.enabled"
          @click="emit('select', item)"
        >
          选择
        </button>
        <button v-else-if="session.canEdit" type="button" @click="edit(item)">
          编辑
        </button>
      </div>
      <PageBar :value="result" @page="load" />
    </template>
    <dialog
      ref="dialog"
      class="drawer"
      :aria-label="title + '维护'"
      @cancel.prevent="cancel"
    >
      <form @submit.prevent="save">
        <div class="line">
          <h2>{{ original ? "编辑" : "新建" }}{{ title }}</h2>
          <button type="button" @click="cancel">取消</button>
        </div>
        <fieldset :disabled="saving || confirming || unknown">
          <label
            >编码<CodeInput
              v-model="identifier"
              required
              :disabled="!!original"
            /><small v-if="!original"
              >字母自动转为大写，保存后不可修改</small
            ></label
          >
          <label>名称<input required maxlength="64" v-model="name" /></label>
          <label v-if="original"
            ><input type="checkbox" v-model="enabled" /> 启用</label
          >
        </fieldset>
        <p v-if="confirming">
          停用后新商品将无法选择此{{
            title
          }}。若已有上架商品引用，请先下架或更换引用。
        </p>
        <p v-if="issue" role="alert">{{ issue }}</p>
        <div v-if="latest" class="compare">
          当前记录 · {{ latest.name }} /
          {{ latest.enabled ? "启用" : "停用" }} · 版本 {{ latest.version }}
          <button
            type="button"
            @click="
              dialog?.close();
              edit(latest);
            "
          >
            放弃输入，载入当前记录
          </button>
        </div>
        <div v-if="unknown">
          保存结果未知，请先按编码核对。<button
            type="button"
            :disabled="saving"
            @click="check"
          >
            核对结果
          </button>
        </div>
        <button v-else class="primary" :disabled="saving">
          {{ saving ? "处理中…" : confirming ? "确认停用" : "保存" }}
        </button>
      </form>
    </dialog>
    <DiscardDialog ref="discard" :subject="title" />
  </div>
</template>
