<script setup lang="ts">
import { codePattern, normalizeCode } from "./model";
const code = defineModel<string>({ required: true });
function update(event: globalThis.Event) {
  const field = event.target as globalThis.HTMLInputElement;
  const raw = field.value;
  const value = normalizeCode(raw);
  if (value !== raw) {
    const pos =
      (field.selectionStart ?? raw.length) -
      (raw.length - raw.trimStart().length);
    field.value = value;
    field.setSelectionRange(Math.max(0, pos), Math.max(0, pos));
  }
  code.value = value;
}
</script>
<template>
  <input
    :value="code"
    :pattern="codePattern"
    title="2–32 位字母或数字，可用 - 和 _"
    spellcheck="false"
    @input="update"
  />
</template>
