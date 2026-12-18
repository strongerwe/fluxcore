<script setup lang="ts">
import { ref } from "vue";
import { ElDialog } from "element-plus";
import {
  Grid,
  Box,
  Goods,
  Document,
  Wallet,
  Present,
  User,
  ArrowRight,
  Menu,
  Close,
  InfoFilled,
} from "@element-plus/icons-vue";
import BrandLogo from "../BrandLogo.vue";
const modules = [
  {
    title: "商品管理",
    icon: Goods,
    desc: "商品资料、SKU 与价格",
    service: "product",
    color: "#116a62",
    bg: "#def4f0",
  },
  {
    title: "库存管理",
    icon: Box,
    desc: "可售库存与预占明细",
    service: "inventory",
    color: "#b76117",
    bg: "#fff0de",
  },
  {
    title: "订单管理",
    icon: Document,
    desc: "订单查询与交易追踪",
    service: "order",
    color: "#3c68bf",
    bg: "#e9f0ff",
  },
  {
    title: "支付管理",
    icon: Wallet,
    desc: "支付流水与对账记录",
    service: "payment",
    color: "#7353bb",
    bg: "#f1edff",
  },
  {
    title: "营销管理",
    icon: Present,
    desc: "秒杀活动与优惠券",
    service: "marketing",
    color: "#b84961",
    bg: "#fce8ed",
  },
  {
    title: "用户管理",
    icon: User,
    desc: "用户资料与地址信息",
    service: "user",
    color: "#327395",
    bg: "#e4f3fa",
  },
];
const selected = ref<(typeof modules)[number]>();
const menuOpen = ref(false);
function openModule(item: (typeof modules)[number]) {
  selected.value = item;
  menuOpen.value = false;
}
</script>
<template>
  <div class="shell" @keydown.esc="menuOpen = false">
    <aside :class="{ open: menuOpen }">
      <BrandLogo /><button
        class="mobile close"
        aria-label="关闭导航"
        @click="menuOpen = false"
      >
        <Close />
      </button>
      <nav>
        <a href="#workspace" @click="menuOpen = false"><Grid />工作台</a>
        <small>业务管理</small
        ><button
          v-for="item in modules"
          :key="item.service"
          @click="openModule(item)"
        >
          <component :is="item.icon" />{{ item.title }}
        </button>
      </nav>
      <footer>FluxCore Admin <span>v0.0.1</span></footer>
    </aside>
    <button
      v-if="menuOpen"
      class="shade"
      aria-label="收起导航"
      @click="menuOpen = false"
    ></button>
    <main id="workspace">
      <header>
        <button class="mobile" aria-label="展开导航" @click="menuOpen = true">
          <Menu /></button
        >运营后台 <ArrowRight /> <b>工作台</b><span>开发预览</span>
      </header>
      <div class="content">
        <section class="hero">
          <small>FLUXCORE / ADMIN</small>
          <h1>运营工作台</h1>
          <p>从商品上架到支付对账，集中查看各业务模块。</p>
          <svg viewBox="0 0 420 210" aria-hidden="true">
            <defs>
              <pattern
                id="grid"
                width="76"
                height="40"
                patternUnits="userSpaceOnUse"
              >
                <path
                  d="M0 0 76 40M0 40 76 0"
                  stroke="#91ead4"
                  opacity=".22"
                  fill="none"
                />
              </pattern>
              <linearGradient id="top" x2="1" y2=".7">
                <stop stop-color="#edfff6" />
                <stop offset="1" stop-color="#4ddab3" />
              </linearGradient>
              <g id="layer" stroke="#bdffea" stroke-linejoin="round">
                <path fill="#2fba9a" d="M0 45v16l85 45V90z" />
                <path fill="#198478" d="M85 90v16l85-45V45z" />
                <path fill="url(#top)" d="M0 45 85 0l85 45-85 45z" />
              </g>
            </defs>
            <path fill="url(#grid)" d="M0 0h420v210H0z" />
            <use href="#layer" x="125" y="83" opacity=".35" />
            <use href="#layer" x="125" y="54" opacity=".7" />
            <use href="#layer" x="125" y="24" />
            <path
              fill="#126b60"
              d="m170 66 40-21 38 20-15 8-23-12-25 13zm21 11 19-10 16 9-19 10z"
            />
            <g fill="#a8fbd2">
              <circle cx="76" cy="80" r="4" />
              <circle cx="342" cy="140" r="4" />
              <circle cx="304" cy="40" r="3" />
            </g>
          </svg>
        </section>
        <h2>业务入口</h2>
        <div class="grid">
          <button
            v-for="item in modules"
            :key="item.service"
            @click="openModule(item)"
          >
            <span :style="{ color: item.color, background: item.bg }"
              ><component :is="item.icon"
            /></span>
            <b>{{ item.title }}</b>
            <p>{{ item.desc }}</p>
            <ArrowRight class="arrow" />
          </button>
        </div>
        <p class="note"><InfoFilled />当前仅展示模块入口，业务接口尚未接入。</p>
      </div>
    </main>
    <ElDialog
      :model-value="!!selected"
      width="420px"
      :title="selected?.title"
      @close="selected = undefined"
    >
      <p v-if="selected">
        {{ selected.desc }}将由 fluxcore-{{ selected.service }}
        提供。当前尚未接入，暂不可查询或修改。
      </p>
    </ElDialog>
  </div>
</template>
