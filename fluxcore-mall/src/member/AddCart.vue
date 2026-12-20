<script setup lang="ts">
import { ref } from "vue";
import { useSession } from "../auth/session";
import { validQuantity, hint } from "./state";
const props = defineProps<{ productId: string; skuId: string }>();
const session = useSession();
const quantity = ref("1"),
  busy = ref(false),
  message = ref(""),
  added = ref(false);
const uncertain = ref(false);
async function add() {
  if (busy.value || uncertain.value) return;
  if (!session.profile) {
    await session.login();
    return;
  }
  if (!validQuantity(quantity.value)) {
    message.value = "请输入 1–99 件";
    return;
  }
  const item = { ...props, quantity: Number(quantity.value) };
  busy.value = true;
  added.value = false;
  message.value = "";
  try {
    const { version } = await session.member<{ version: string }>(
      "cart/version",
    );
    uncertain.value = true;
    await session.member("cart/items", "POST", { ...item, version });
    uncertain.value = false;
    added.value = true;
    message.value = "已加入购物车";
  } catch (e) {
    message.value =
      hint(e) + (uncertain.value ? "，请先查看购物车核对结果" : "");
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="add-cart">
    <div class="member-actions">
      <div class="stepper">
        <button
          aria-label="减少数量"
          :disabled="busy || !validQuantity(quantity) || Number(quantity) <= 1"
          @click="quantity = String(Number(quantity) - 1)"
        >
          −
        </button>
        <input
          aria-label="加购数量"
          v-model="quantity"
          inputmode="numeric"
          :disabled="busy"
          @keydown.enter.prevent="add"
        />
        <button
          aria-label="增加数量"
          :disabled="busy || Number(quantity) >= 99 || !validQuantity(quantity)"
          @click="quantity = String(Number(quantity) + 1)"
        >
          ＋
        </button>
      </div>
      <button
        class="primary"
        :disabled="busy || uncertain || session.busy"
        @click="add"
      >
        {{ busy ? "正在处理…" : session.profile ? "加入购物车" : "登录后加购" }}
      </button>
    </div>
    <div role="status" v-if="message">
      {{ message }} <RouterLink to="/cart">查看购物车 →</RouterLink>
      <button v-if="added" @click="message = ''">继续浏览</button>
    </div>
  </div>
</template>
