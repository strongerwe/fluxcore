<script setup lang="ts">
import OffersView from "../marketing/OffersView.vue";
import { marketingEnabled, privateOffer } from "../marketing/model";
import CheckoutView from "../orders/CheckoutView.vue";
import OrdersView from "../orders/OrdersView.vue";
import { addressesEnabled, cartEnabled, ordersEnabled } from "../member/routes";
import AddressBook from "../member/AddressBook.vue";
import CartView from "../member/CartView.vue";
import "../member/member.scss";
import ProductView from "../catalog/ProductView.vue";
import { catalogEnabled } from "../catalog/routes";
import { useRouter, useRoute } from "vue-router";
import { computed, ref, watch } from "vue";
import { ElDialog } from "element-plus";
import {
  ArrowRight,
  ArrowLeft,
  ShoppingBag,
  User,
  TopRight,
  Search,
} from "@element-plus/icons-vue";
import BrandLogo from "../BrandLogo.vue";
import { useSession } from "../auth/session";
const route = useRoute(),
  router = useRouter();
const session = useSession();
const account = ref(false);
const confirmExit = ref(false);
watch(
  () => session.profile,
  (profile) => {
    if (!profile) {
      account.value = false;
      confirmExit.value = false;
    }
  },
);
const cartView = ref<InstanceType<typeof CartView>>();
async function exit() {
  confirmExit.value = false;
  if (cartView.value && !(await cartView.value.discard())) return;
  await session.leave();
}
const collections = [
  {
    key: "sound",
    name: "音频设备",
    tag: "AUDIO",
    heading: "好声音，随心听",
    copy: "从书桌到户外，探索你的随行音乐装备。",
    alt: "橘色便携音箱",
    color: "#f8e6d7",
  },
  {
    key: "desk",
    name: "桌面好物",
    tag: "WORKSPACE",
    heading: "桌面，自有章法",
    copy: "从一把键盘开始，布置舒适的工作角落。",
    alt: "双色机械键盘",
    color: "#e0ebe5",
  },
  {
    key: "travel",
    name: "户外出行",
    tag: "OUTDOORS",
    heading: "轻装，去远方",
    copy: "从日常通勤到周末远足，发现实用随行好物。",
    alt: "松绿色水壶",
    color: "#e9e9dc",
  },
];
const index = ref(0);
const current = computed(() => collections[index.value]!);
const dialog = ref("");
const keyword = ref("");
const results = computed(() =>
  collections.filter((item) =>
    (item.name + item.alt + item.tag)
      .toLowerCase()
      .includes(keyword.value.trim().toLowerCase()),
  ),
);
function step(delta: number) {
  index.value = (index.value + delta + collections.length) % collections.length;
}
function show(name: string) {
  dialog.value = name;
  keyword.value = "";
}
</script>
<template>
  <header>
    <div class="wrap bar">
      <BrandLogo />
      <nav>
        <RouterLink to="/">首页</RouterLink
        ><RouterLink v-if="catalogEnabled" to="/products">全部商品</RouterLink
        ><a v-else href="#categories">商品分类</a
        ><button v-if="!catalogEnabled" @click="show('我的订单')">
          我的订单
        </button>
        <template v-if="marketingEnabled"
          ><RouterLink to="/flash">限时秒杀</RouterLink
          ><RouterLink to="/coupons">领券中心</RouterLink></template
        >
      </nav>
      <div class="tools">
        <button
          aria-label="搜索"
          @click="catalogEnabled ? router.push('/products') : show('搜索分类')"
        >
          <Search /></button
        ><button
          v-if="!catalogEnabled || cartEnabled"
          aria-label="购物车"
          @click="cartEnabled ? router.push('/cart') : show('购物车')"
        >
          <ShoppingBag /></button
        ><button
          class="member"
          :disabled="session.busy"
          @click="session.profile ? (account = true) : session.login()"
        >
          <User /><span>{{
            session.busy
              ? session.leaving
                ? "退出中…"
                : "登录中…"
              : session.profile?.displayName || "登录 / 注册"
          }}</span>
        </button>
      </div>
    </div>
  </header>
  <main id="top" class="wrap">
    <div v-if="session.message" class="message" role="status">
      <span>{{ session.message }}</span>
      <button v-if="session.pendingLogout" @click="session.retryLogout">
        核对退出状态
      </button>
      <button v-else-if="session.active" @click="session.refresh">
        重新查询
      </button>
    </div>
    <ElDialog v-model="account" title="个人中心" width="380px" align-center>
      <div v-if="session.profile" class="summary">
        <b>{{ session.profile.displayName }}</b>
        <p>登录名 {{ session.profile.login }}</p>
        <p>会员编号 {{ session.profile.id }}</p>
        <RouterLink
          v-if="marketingEnabled"
          class="address-entry"
          to="/account/benefits"
          @click="account = false"
          >我的权益<ArrowRight
        /></RouterLink>
        <RouterLink
          v-if="ordersEnabled"
          class="address-entry"
          to="/orders"
          @click="account = false"
          >我的订单<ArrowRight
        /></RouterLink>
        <RouterLink
          v-if="addressesEnabled"
          class="address-entry"
          to="/account/addresses"
          @click="account = false"
          >收货地址 <ArrowRight
        /></RouterLink>
      </div>
      <template #footer
        ><button
          class="cta"
          @click="
            account = false;
            confirmExit = true;
          "
        >
          退出登录
        </button></template
      >
    </ElDialog>
    <ElDialog
      v-model="confirmExit"
      title="确认退出商城？"
      width="380px"
      align-center
    >
      <p>退出后仍可浏览商品。此浏览器中的其他商城标签页也会退出。</p>
      <template #footer>
        <button class="cancel" autofocus @click="confirmExit = false">
          取消
        </button>
        <button class="cta" @click="exit">确认退出</button>
      </template>
    </ElDialog>
    <section v-if="route.meta.member && !session.profile" class="member-page">
      <h1>
        {{
          privateOffer(route.path)
            ? "我的权益"
            : route.path === "/cart"
              ? "购物车"
              : route.path === "/checkout"
                ? "确认订单"
                : route.path.startsWith("/orders")
                  ? "我的订单"
                  : "收货地址"
        }}
      </h1>
      <p v-if="session.busy">正在验证身份…</p>
      <button
        v-else-if="!session.active"
        class="primary"
        @click="session.login"
      >
        登录后查看
      </button>
    </section>
    <OffersView
      v-else-if="route.meta.marketing || privateOffer(route.path)"
      :key="route.path + (session.profile?.id || 'guest')"
    />
    <CheckoutView
      v-else-if="route.path === '/checkout'"
      :key="session.profile?.id"
    />
    <OrdersView
      v-else-if="route.path.startsWith('/orders')"
      :key="route.path + session.profile?.id"
    />
    <AddressBook
      v-else-if="route.path === '/account/addresses'"
      :key="session.profile?.id"
    />
    <CartView
      ref="cartView"
      v-else-if="route.path === '/cart'"
      :key="session.profile?.id"
    />
    <ProductView v-else-if="route.meta.catalog" />
    <template v-else>
      <section
        class="hero"
        :style="{ backgroundColor: current.color }"
        aria-label="主题推荐"
      >
        <div class="intro" aria-live="polite">
          <small>FLUXCORE / {{ current.tag }}</small>
          <h1>{{ current.heading }}</h1>
          <p>{{ current.copy }}</p>
          <form
            v-if="catalogEnabled"
            class="shop-search"
            @submit.prevent="
              router.push({
                path: '/products',
                query: keyword.trim() ? { keyword: keyword.trim() } : {},
              })
            "
          >
            <input
              v-model="keyword"
              type="search"
              maxlength="64"
              aria-label="商品名称"
              placeholder="搜索商品名称"
            /><button>搜索</button>
          </form>
          <RouterLink v-if="catalogEnabled" class="shop-link" to="/products"
            >全部商品 <ArrowRight
          /></RouterLink>
          <button v-else class="cta" @click="show(current.name)">
            浏览{{ current.name }} <ArrowRight />
          </button>
        </div>
        <img :src="'/' + current.key + '.svg'" :alt="current.alt + '插画'" />
        <div class="slider">
          <button aria-label="上一个主题" @click="step(-1)">
            <ArrowLeft /></button
          ><span>0{{ index + 1 }} / 03</span
          ><button aria-label="下一个主题" @click="step(1)">
            <ArrowRight />
          </button>
        </div>
      </section>
      <div class="offers-strip" v-if="marketingEnabled">
        <RouterLink to="/flash"
          ><b>限时秒杀</b><span>抢单件特价资格 →</span></RouterLink
        >
        <RouterLink to="/coupons"
          ><b>领券中心</b><span>全场满减券 →</span></RouterLink
        >
      </div>
      <section v-if="!catalogEnabled" id="categories">
        <div class="heading">
          <h2>探索分类</h2>
          <span>商城预览 · 商品尚未上架</span>
        </div>
        <div class="grid">
          <button
            v-for="item in collections"
            :key="item.key"
            :style="{ backgroundColor: item.color }"
            @click="show(item.name)"
          >
            <small>{{ item.tag }}</small><b>{{ item.name }}</b
            ><TopRight /><img :src="'/' + item.key + '.svg'" alt="" />
          </button>
        </div>
      </section>
    </template>
    <button v-if="!catalogEnabled" class="orders" @click="show('我的订单')">
      我的订单 <ArrowRight />
    </button>
    <ElDialog
      :model-value="!!dialog"
      :title="dialog"
      width="430px"
      @close="dialog = ''"
    >
      <template v-if="dialog === '搜索分类'"
        ><input
          v-model="keyword"
          aria-label="分类或物品名称"
          placeholder="搜索分类、音箱、键盘、水壶"
        /><button
          v-for="item in results"
          :key="item.key"
          class="result"
          @click="show(item.name)"
        >
          {{ item.name }} <ArrowRight />
        </button>
        <p v-if="!results.length">未找到相关分类，请更换关键词。</p></template
      >
      <p v-else>
        {{
          collections.some((item) => item.name === dialog)
            ? "此分类暂无上架商品，页面插画仅供预览。"
            : "当前为商城预览，" + dialog + "功能尚未接入。"
        }}
      </p>
    </ElDialog>
  </main>
</template>
