<script setup lang="ts">
import { money } from "../catalog/products";
import { mask, type Snapshot } from "./model";
defineProps<{ value: Snapshot }>();
</script>
<template>
  <div class="member-card">
    <div>
      <b>{{ value.shipping.recipient }} · {{ mask(value.shipping.phone) }}</b>
      <p>
        {{ value.shipping.province }} {{ value.shipping.city }}
        {{ value.shipping.district }} {{ value.shipping.detail }}
      </p>
    </div>
    <slot />
  </div>
  <div class="member-card" v-for="line in value.lines" :key="line.skuId">
    <div>
      <b>{{ line.name }}</b>
      <p>
        {{ Object.values(line.specs).join(" / ") || "标准款" }} ·
        {{ money(line.unitPriceCent) }} × {{ line.quantity }}
      </p>
    </div>
    <strong>{{ money(line.lineCent) }}</strong>
  </div>
</template>
