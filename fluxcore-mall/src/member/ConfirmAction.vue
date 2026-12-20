<script setup lang="ts">
import { ref, onBeforeUnmount } from "vue";
const popup = ref<globalThis.HTMLDialogElement>();
const title = ref(""),
  action = ref(""),
  cancel = ref("");
let settle: ((result: boolean) => void) | undefined;
function answer(result: boolean) {
  popup.value?.close();
  settle?.(result);
  settle = undefined;
}
function ask(
  message = "放弃未保存的修改？",
  yes = "放弃修改",
  no = "继续编辑",
) {
  if (settle || !popup.value) return Promise.resolve(false);
  title.value = message;
  action.value = yes;
  cancel.value = no;
  popup.value.showModal();
  return new Promise<boolean>((resolve) => {
    settle = resolve;
  });
}
onBeforeUnmount(() => answer(false));
defineExpose({ ask });
</script>
<template>
  <dialog
    ref="popup"
    class="member-confirm"
    aria-labelledby="member-question"
    @cancel.prevent="answer(false)"
  >
    <h2 id="member-question">{{ title }}</h2>
    <div class="member-actions">
      <button autofocus @click="answer(false)">{{ cancel }}</button><button
        class="primary"
        @click="answer(true)"
      >
        {{ action }}
      </button>
    </div>
  </dialog>
</template>
