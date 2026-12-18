<script setup lang="ts">
import type { Page } from "./model";
defineProps<{ value: Page<unknown> }>();
defineEmits<{ page: [number] }>();
</script>
<template>
  <div class="line pagebar">
    <span>共 {{ value.total }} 条</span>
    <div v-if="value.total > value.size" class="buttons">
      <button
        type="button"
        :disabled="value.page === 1"
        @click="$emit('page', value.page - 1)"
      >
        上一页</button
      >{{ value.page }} / {{ Math.ceil(value.total / value.size)
      }}<button
        type="button"
        :disabled="value.page * value.size >= value.total"
        @click="$emit('page', value.page + 1)"
      >
        下一页
      </button>
    </div>
  </div>
</template>
