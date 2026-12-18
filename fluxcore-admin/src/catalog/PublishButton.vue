<script setup lang="ts">
import { ref, computed, nextTick } from "vue";
import { useSession } from "../auth/session";
import {
  message,
  amount,
  states,
  type Summary,
  type Product,
  uncertain,
} from "./model";
const props = defineProps<{ item: Summary }>();
const emit = defineEmits<{ changed: [Product] }>();
const session = useSession(),
  dialog = ref<globalThis.HTMLDialogElement>(),
  preview = ref<Product>(),
  busy = ref(false),
  error = ref(""),
  checking = ref(false);
const prices = computed(
  () =>
    preview.value?.skus.filter((s) => s.enabled).map((s) => s.priceCent) ?? [],
);
const path = "products/" + props.item.id;
async function open() {
  if (busy.value) return;
  busy.value = true;
  preview.value = undefined;
  error.value = "";
  if (!dialog.value?.open) dialog.value?.showModal();
  try {
    preview.value = await session.catalog.request<Product>(path);
    checking.value = false;
  } catch (e) {
    error.value = message(e);
    checking.value = true;
  } finally {
    busy.value = false;
    await nextTick();
    dialog.value?.querySelector("button")?.focus();
  }
}
async function submit() {
  const item = preview.value;
  if (!item || busy.value || !session.canPublish) return;
  busy.value = true;
  try {
    const result = await session.catalog.request<Product>(
      path + "/status",
      "PUT",
      {
        version: item.version,
        status: item.status === "ONLINE" ? "OFFLINE" : "ONLINE",
      },
    );
    dialog.value?.close();
    emit("changed", result);
  } catch (e) {
    error.value =
      message(e) + (uncertain(e) ? "。操作结果未知，请先核对。" : "");
    checking.value = true;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <button v-if="session.canPublish" type="button" @click="open">
    {{ item.status === "ONLINE" ? "下架" : "上架" }}
  </button>
  <dialog
    ref="dialog"
    aria-label="商品发布确认"
    @cancel="busy && $event.preventDefault()"
  >
    <h2>核对商品状态</h2>
    <div v-if="preview">
      <p>
        <strong>{{ preview.name }}</strong> · {{ states[preview.status] }} ·
        版本 {{ preview.version }}
      </p>
      <p>
        已启用 {{ prices.length }} 个规格
        <span v-if="prices.length">
          · ¥{{ amount(Math.min(...prices)) }} – ¥{{
            amount(Math.max(...prices))
          }}</span
        >
      </p>
      <p>
        {{
          preview.status === "ONLINE"
            ? "下架后商品将从商城列表移除，原详情链接也会失效。"
            : prices.length
              ? "上架后游客即可查看商品与价格。"
              : "请先启用至少一个规格。"
        }}
      </p>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="busy" role="status">处理中…</p>
    <div class="buttons">
      <button
        class="outline"
        autofocus
        :disabled="busy"
        @click="dialog?.close()"
      >
        取消
      </button>
      <button v-if="checking" :disabled="busy" @click="open">重新核对</button>
      <button
        v-else-if="preview"
        class="primary"
        :disabled="busy || !prices.length"
        @click="submit"
      >
        确认{{ preview.status === "ONLINE" ? "下架" : "上架" }}
      </button>
    </div>
  </dialog>
</template>
