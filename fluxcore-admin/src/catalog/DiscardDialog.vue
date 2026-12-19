<script setup lang="ts">
import { onBeforeUnmount, ref, useId } from "vue";
import { Warning, Close } from "@element-plus/icons-vue";
defineProps<{ subject: string }>();
const dialog = ref<globalThis.HTMLDialogElement>();
const titleId = useId(),
  descriptionId = useId();
let resolve: ((discard: boolean) => void) | undefined;
function ask() {
  if (resolve || !dialog.value) return false;
  dialog.value.showModal();
  return new Promise<boolean>((done) => {
    resolve = done;
  });
}
function finish(discard: boolean) {
  dialog.value?.close();
  resolve?.(discard);
  resolve = undefined;
}
onBeforeUnmount(() => finish(false));
defineExpose({ ask });
</script>
<template>
  <dialog
    ref="dialog"
    class="discard"
    :aria-labelledby="titleId"
    :aria-describedby="descriptionId"
    @cancel.prevent="finish(false)"
    @keydown.esc.stop.prevent="finish(false)"
  >
    <div class="prompt">
      <span class="icon"><Warning aria-hidden="true" /></span>
      <div>
        <h2 :id="titleId">放弃修改？</h2>
        <p :id="descriptionId">{{ subject }}信息尚未保存，放弃后无法恢复。</p>
      </div>
      <button
        class="close"
        type="button"
        aria-label="关闭并继续编辑"
        @click="finish(false)"
      >
        <Close aria-hidden="true" />
      </button>
    </div>
    <div class="actions">
      <button class="primary" type="button" autofocus @click="finish(false)">
        继续编辑
      </button>
      <button class="outline abandon" type="button" @click="finish(true)">
        放弃修改
      </button>
    </div>
  </dialog>
</template>
<style scoped lang="scss">
dialog.discard {
  width: min(414px, calc(100vw - 32px));
  padding: clamp(20px, 4vw, 26px);
  border-radius: 20px;
  box-shadow: 0 18px 70px #08292438;
  &::backdrop {
    background: #102c2b59;
    backdrop-filter: blur(3px);
  }
  .prompt {
    display: grid;
    grid-template-columns: 42px 1fr;
    gap: 14px;
  }
  .icon {
    display: grid;
    place-items: center;
    width: 42px;
    height: 42px;
    background: #fff2df;
    color: #b55d0a;
    border-radius: 14px;
  }
  svg {
    width: 24px;
  }
  h2 {
    padding-right: 26px;
    font-size: 19px;
  }
  p {
    margin: 6px 0 0;
    font-size: 14px;
    color: #576e6a;
    line-height: 1.7;
  }
  .close {
    position: absolute;
    right: 12px;
    top: 12px;
    display: grid;
    place-items: center;
    width: 36px;
    height: 36px;
    border-radius: 10px;
    color: #637773;
  }
  .close:hover {
    background: #f0f5f4;
  }
  .close svg {
    width: 18px;
  }
  .actions {
    display: flex;
    justify-content: flex-end;
    gap: 10px;
    margin-top: 24px;
  }
  .abandon {
    border-color: #edcec9;
    color: #ac392d;
  }
  .abandon:hover {
    background: #fff3f0;
  }
  @media (max-width: 440px) {
    .actions button {
      flex: 1;
      padding-inline: 6px;
    }
  }
}
</style>
