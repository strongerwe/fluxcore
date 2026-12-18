<script setup lang="ts">
import { useTemplateRef, watch } from "vue";
import { Close, SwitchButton } from "@element-plus/icons-vue";
import { useSession } from "../auth/session";

const session = useSession();
const dialog = useTemplateRef("dialog");
function open() {
  if (session.active && !session.busy) dialog.value?.showModal();
}
function confirm() {
  dialog.value?.close();
  void session.leave();
}
watch(
  () => session.active,
  (active) => {
    if (!active) dialog.value?.close();
  },
);
defineExpose({ open });
</script>
<template>
  <dialog
    ref="dialog"
    aria-labelledby="logout-title"
    aria-describedby="logout-info"
    @click.self="dialog?.close()"
  >
    <section>
      <button
        class="close"
        type="button"
        aria-label="关闭退出确认"
        @click="dialog?.close()"
      >
        <Close aria-hidden="true" />
      </button>
      <div class="symbol"><SwitchButton aria-hidden="true" /></div>
      <h2 id="logout-title">确认退出登录？</h2>
      <p id="logout-info">
        你将退出<strong v-if="session.profile">
          {{ session.profile.login }}</strong
        ><template v-else>当前账号</template>。再次访问后台时，需要重新登录。
      </p>
      <div class="actions">
        <button type="button" autofocus @click="dialog?.close()">取消</button>
        <button type="button" class="confirm" @click="confirm">确认退出</button>
      </div>
    </section>
  </dialog>
</template>
<style scoped lang="scss">
dialog {
  padding: 0;
  border: none;
  border-radius: 20px;
  width: min(416px, calc(100vw - 32px));
  max-width: none;
  color: #102f30;
  box-shadow: 0 24px 96px #072c3452;
}
dialog::backdrop {
  background: rgba(6, 33, 35, 0.45);
  backdrop-filter: blur(3px);
}
section {
  padding: 30px;
  position: relative;
}
.close {
  position: absolute;
  right: 16px;
  top: 16px;
  width: 36px;
  height: 36px;
  color: #617474;
  border-radius: 50%;
}
.close:hover {
  background: #eef5f4;
}
.close svg {
  width: 18px;
}
.symbol {
  display: grid;
  place-items: center;
  background: #e2f6ef;
  color: #007566;
  border-radius: 15px;
  width: 52px;
  height: 52px;
}
.symbol svg {
  width: 26px;
}
h2 {
  font-size: 22px;
  line-height: 1.4;
  margin: 20px 0 10px;
}
p {
  font-size: 15px;
  line-height: 1.75;
  color: #597071;
  overflow-wrap: anywhere;
}
strong {
  color: #173e38;
}
.actions {
  display: flex;
  gap: 12px;
  justify-content: flex-end;
  margin-top: 26px;
}
.actions button {
  border: 1px solid #d6e0de;
  border-radius: 10px;
  font-weight: 600;
  height: 44px;
  min-width: 94px;
  padding-inline: 18px;
}
.actions button:hover {
  background: #eff7f5;
}
.actions .confirm {
  color: white;
  background: #007566;
  border-color: #007566;
}
.actions .confirm:hover {
  background: #005f54;
}
@media (max-width: 440px) {
  section {
    padding: 24px;
  }
  .actions button {
    flex: 1;
    padding-inline: 4px;
  }
}
</style>
