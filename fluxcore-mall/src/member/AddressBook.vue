<script setup lang="ts">
import { selection } from "../orders/model";
import { ref, computed } from "vue";
import { onBeforeRouteLeave, onBeforeRouteUpdate } from "vue-router";
import ConfirmAction from "./ConfirmAction.vue";
import { normalizePhone, useCollection } from "./state";
const labels = {
  recipient: "收货人",
  phone: "手机号",
  province: "省 / 直辖市",
  city: "城市",
  district: "区县",
  detail: "详细地址",
};
type Form = Record<keyof typeof labels, string>;
type Address = Form & { id: string; isDefault: boolean };
const { data, busy, error, stale, load, write } = useCollection<{
  version: string;
  items: Address[];
}>("addresses");
const drawer = ref<globalThis.HTMLDialogElement>(),
  confirm = ref<InstanceType<typeof ConfirmAction>>(),
  add = ref<globalThis.HTMLButtonElement>();
const blank = () => ({
  recipient: "",
  phone: "",
  province: "",
  city: "",
  district: "",
  detail: "",
});
const form = ref<Form>(blank()),
  editing = ref(""),
  makeDefault = ref(false),
  problem = ref(""),
  original = ref("");
const snapshot = () => JSON.stringify([form.value, makeDefault.value]);
const first = computed(() => !data.value?.items.length);
const compared = ref(false);
const current = computed(() =>
  data.value?.items.find((r) => r.id === editing.value),
);
const blocked = computed(
  () =>
    busy.value ||
    stale.value ||
    compared.value ||
    (editing.value ? !current.value : (data.value?.items.length ?? 0) >= 20),
);
async function compare() {
  await load();
  compared.value = !stale.value;
}
function open(row?: Address) {
  compared.value = false;
  editing.value = row?.id ?? "";
  form.value = blank();
  if (row)
    for (const key of Object.keys(labels) as (keyof Form)[])
      form.value[key] = row[key];
  makeDefault.value = first.value;
  problem.value = "";
  original.value = snapshot();
  drawer.value?.showModal();
}
async function close() {
  if (!drawer.value?.open) return true;
  if (busy.value) return false;
  if (snapshot() !== original.value && !(await confirm.value?.ask()))
    return false;
  drawer.value?.close();
  form.value = blank();
  return true;
}
onBeforeRouteLeave(close);
onBeforeRouteUpdate(close);
async function remove(row: Address) {
  const msg =
    row.isDefault && (data.value?.items.length ?? 0) > 1
      ? "删除默认地址？最早添加的剩余地址将成为默认地址。"
      : "删除这条收货地址？";
  if (
    (await confirm.value?.ask(msg, "删除", "取消")) &&
    (await write("addresses/" + row.id, "DELETE"))
  )
    add.value?.focus();
}
async function save() {
  if (blocked.value) return;
  const fields = blank();
  for (const key of Object.keys(labels) as (keyof Form)[]) {
    fields[key] =
      key === "phone"
        ? normalizePhone(form.value[key])
        : form.value[key].trim();
    if (
      !fields[key] ||
      (key === "phone" && !/^1[3-9]\d{9}$/.test(fields.phone))
    ) {
      problem.value =
        key === "phone" ? "请输入 11 位大陆手机号" : "请填写" + labels[key];
      drawer.value
        ?.querySelector<globalThis.HTMLInputElement>(
          'input[name="' + key + '"]',
        )
        ?.focus();
      return;
    }
  }
  problem.value = "";
  const ok = editing.value
    ? await write("addresses/" + editing.value, "PUT", fields)
    : await write("addresses", "POST", {
        ...fields,
        makeDefault: makeDefault.value,
      });
  if (ok) {
    drawer.value?.close();
    form.value = blank();
  }
}
</script>
<template>
  <section class="member-page">
    <div class="member-title">
      <h1>收货地址</h1>
      <RouterLink v-if="selection" to="/checkout">返回确认订单 →</RouterLink>
      <button
        class="primary"
        ref="add"
        :disabled="busy || !data || stale || data.items.length >= 20"
        @click="open()"
      >
        ＋ 新增地址
      </button>
    </div>
    <p v-if="error" class="message" role="alert">
      {{ error }} <button @click="load()">重新查询</button>
    </p>
    <p v-if="busy" role="status">正在更新地址簿…</p>
    <p class="member-card" v-else-if="data && first">
      还没有收货地址，添加第一条后将自动设为默认。
    </p>
    <article v-for="row in data?.items" :key="row.id" class="member-card">
      <div>
        <b
          >{{ row.recipient }} · {{ row.phone.slice(0, 3) }}****{{
            row.phone.slice(-4)
          }}</b
        >
        <em v-if="row.isDefault">默认</em>
        <p>
          {{ row.province }} {{ row.city }} {{ row.district }} {{ row.detail }}
        </p>
      </div>
      <fieldset class="member-actions" :disabled="busy || stale">
        <button
          v-if="!row.isDefault"
          @click="write('addresses/' + row.id + '/default', 'PUT')"
        >
          设为默认</button
        ><button @click="open(row)">编辑</button
        ><button @click="remove(row)">删除</button>
      </fieldset>
    </article>
    <dialog
      ref="drawer"
      class="address-drawer"
      aria-labelledby="address-heading"
      @cancel.prevent="close"
    >
      <form @submit.prevent="save" novalidate>
        <h2 id="address-heading">{{ editing ? "编辑" : "新增" }}收货地址</h2>
        <label v-for="(label, key) in labels" :key="key"
          >{{ label
          }}<input
            v-model="form[key]"
            :name="key"
            :disabled="busy"
            :type="key === 'phone' ? 'tel' : 'text'"
            :maxlength="key === 'detail' ? 160 : 40"
            :placeholder="key === 'detail' ? '街道、小区及门牌号' : label"
        /></label>
        <label v-if="!editing"
          ><input
            type="checkbox"
            :checked="first || makeDefault"
            :disabled="first || busy"
            @change="makeDefault = !makeDefault"
          />
          设为默认地址</label
        >
        <p role="alert" v-if="problem || error">{{ problem || error }}</p>
        <button type="button" v-if="stale" :disabled="busy" @click="compare">
          刷新后核对再保存
        </button>
        <div role="status" v-if="compared && !stale">
          <button
            type="button"
            v-if="!editing || current"
            @click="compared = false"
          >
            已核对，继续编辑
          </button>
          <p v-if="current">
            当前记录 · {{ current.recipient }} {{ current.phone }}
            {{ current.province }} {{ current.city }} {{ current.district }}
            {{ current.detail }}。请核对上方草稿后再保存。
          </p>
          <p v-else-if="editing">该地址已被删除，请取消编辑。</p>
          <template v-else
            >已保存 {{ data?.items.length }} / 20 条，请核对后再新增。
            <p v-for="row in data?.items" :key="row.id">
              {{ row.recipient }} {{ row.city }} {{ row.detail }}
            </p></template
          >
        </div>
        <div class="member-actions">
          <button type="button" :disabled="busy" @click="close">取消</button
          ><button class="primary" :disabled="blocked">保存</button>
        </div>
      </form>
    </dialog>
    <ConfirmAction ref="confirm" />
  </section>
</template>
