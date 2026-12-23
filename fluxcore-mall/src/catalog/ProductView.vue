<script setup lang="ts">
import OffersView from "../marketing/OffersView.vue";
import { marketingEnabled } from "../marketing/model";
import { computed, nextTick, onUnmounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import {
  ArrowRight,
  ArrowLeft,
  Refresh,
  Search,
} from "@element-plus/icons-vue";
import { RequestFailure } from "../api/client";
import {
  type Page,
  type Detail,
  type Sku,
  money,
  pick,
  illustration,
  publicProducts,
} from "./products";
import "./shop.scss";
import AddCart from "../member/AddCart.vue";
import { cartEnabled, ordersEnabled } from "../member/routes";

const api = publicProducts(),
  route = useRoute(),
  router = useRouter();
const enhanced = import.meta.env.VITE_SEARCH_LOCAL === "true";
const sort = ref("relevance"),
  category = ref(""),
  brand = ref(""),
  basic = ref(false);
function filters(): Record<string, string> {
  if (!enhanced || basic.value) return {};
  return {
    ...(sort.value !== "relevance" ? { sort: sort.value } : {}),
    ...(brand.value ? { brandId: brand.value } : {}),
    ...(category.value ? { categoryId: category.value } : {}),
  };
}
function restore(simple = false, keepKeyword = false) {
  basic.value = simple;
  sort.value = "relevance";
  category.value = brand.value = "";
  search(simple || keepKeyword ? keyword.value : "");
}
const canFallback = ref(false);
const page = ref<Page>(),
  detail = ref<Detail>(),
  selected = ref<Sku>(),
  keyword = ref(""),
  notice = ref(""),
  error = ref(""),
  traceId = ref(""),
  loading = ref(false),
  missing = ref(false);
const id = computed(() => String(route.params.id ?? ""));
const varying = computed(() =>
  Object.keys(detail.value?.skus[0]?.specs ?? {}).filter((k) =>
    detail.value?.skus.some(
      (s) => s.specs[k] !== detail.value?.skus[0]?.specs[k],
    ),
  ),
);
const fixed = computed(() =>
  Object.entries(selected.value?.specs ?? {}).filter(
    ([k]) => !varying.value.includes(k),
  ),
);
function target(n = 1, q = String(route.query.keyword ?? "")) {
  return {
    path: "/products",
    query: {
      ...filters(),
      ...(q ? { keyword: q } : {}),
      ...(n > 1 ? { page: String(n) } : {}),
    },
  };
}
function search(q: string) {
  const to = target(1, q.trim());
  if (router.resolve(to).fullPath === route.fullPath) void load();
  else void router.push(to);
}
let generation = 0,
  last = "";
async function load() {
  const ticket = ++generation,
    key = id.value,
    n = Number(route.query.page ?? 1),
    prior = detail.value?.id === key ? selected.value?.id : undefined;
  keyword.value = String(route.query.keyword ?? "");
  sort.value = String(route.query.sort ?? "relevance");
  brand.value = String(route.query.brandId ?? "");
  category.value = String(route.query.categoryId ?? "");
  page.value = detail.value = selected.value = undefined;
  notice.value = error.value = traceId.value = "";
  loading.value = true;
  missing.value = false;
  canFallback.value = false;
  try {
    if (key) {
      last = key;
      const value = await api.detail(key);
      if (ticket !== generation) return;
      detail.value = value;
      selected.value = pick(value.skus, prior);
      if (prior && selected.value.id !== prior)
        notice.value = "原规格已不可选，已为你选择当前最低价规格。";
    } else {
      const value =
        enhanced && !basic.value
          ? await api.search(n, keyword.value, filters())
          : await api.list(n, keyword.value);
      if (ticket !== generation) return;
      if (value.hasMore === undefined && n > 1 && !value.items.length) {
        void router.replace(target(Math.max(1, Math.ceil(value.total / 20))));
        return;
      }
      page.value = value;
    }
  } catch (e) {
    if (ticket !== generation) return;
    missing.value =
      !!key && e instanceof RequestFailure && e.kind === "missing";
    error.value = missing.value
      ? "商品暂不可见"
      : e instanceof RequestFailure && ["login", "forbidden"].includes(e.kind)
        ? "当前请求未获授权"
        : "商品加载失败，请稍后重试";
    if (enhanced && !basic.value && !key && e instanceof RequestFailure) {
      if (["timeout", "unavailable", "network"].includes(e.kind)) {
        canFallback.value = true;
        error.value = "搜索暂不可用，请稍后重试或使用基础名称查询";
      } else if (e.kind === "invalid") error.value = "请检查筛选条件和页码";
    }
    if (e instanceof RequestFailure && e.traceId) traceId.value = e.traceId;
  } finally {
    if (ticket === generation) {
      loading.value = false;
      await nextTick();
      if (ticket === generation) {
        const focus =
          !key && last
            ? globalThis.document.getElementById("card-" + last)
            : null;
        if (!key) last = "";
        if (focus) focus.focus();
        else globalThis.scrollTo(0, 0);
      }
    }
  }
}
watch(
  () => route.fullPath,
  () => {
    if (route.meta.catalog) void load();
  },
  { immediate: true },
);
const inventoryEnabled = import.meta.env.VITE_INVENTORY_LOCAL === "true";
const stock = ref(""),
  stockTrace = ref(""),
  retryStock = ref(false);
let stockTicket = 0,
  reloaded = "";
async function checkStock() {
  const ticket = ++stockTicket;
  const product = detail.value?.id,
    sku = selected.value?.id;
  stock.value = stockTrace.value = "";
  retryStock.value = false;
  if (!inventoryEnabled || !product || !sku) return;
  stock.value = "正在查询库存…";
  try {
    const result = await api.availability(product, sku);
    if (ticket !== stockTicket) return;
    stock.value = result;
    reloaded = "";
  } catch (e) {
    if (ticket !== stockTicket) return;
    const kind = e instanceof RequestFailure ? e.kind : "network";
    if (kind === "missing" && reloaded !== product + "/" + sku) {
      reloaded = product + "/" + sku;
      await load();
      return;
    }
    const denied = kind === "login" || kind === "forbidden";
    stock.value = denied ? "当前请求未获授权" : "库存暂不可查";
    retryStock.value = !denied;
    if (e instanceof RequestFailure) stockTrace.value = e.traceId ?? "";
  }
}
watch([detail, selected], () => void checkStock(), { flush: "sync" });
onUnmounted(() => {
  generation++;
  stockTicket++;
});
</script>
<template>
  <section class="shop">
    <div class="shop-bar">
      <RouterLink
        v-if="id"
        class="shop-link"
        :to="{ path: '/products', query: route.query }"
        ><ArrowLeft />返回商品列表</RouterLink
      >
      <template v-else
        ><h1>探索商品</h1>
        <form class="shop-search" @submit.prevent="search(keyword)">
          <input
            type="search"
            aria-label="商品名称"
            placeholder="搜索商品名称"
            v-model="keyword"
            maxlength="64"
          /><button aria-label="搜索商品"><Search /></button></form
      ></template>
      <button v-if="id && detail" class="quiet" @click="load">
        <Refresh /> 更新商品信息
      </button>
    </div>
    <form
      v-if="enhanced && !id"
      class="criteria"
      @submit.prevent="search(keyword)"
    >
      <template v-if="!basic">
        <select aria-label="商品排序" v-model="sort">
          <option value="relevance">综合排序</option>
          <option value="priceAsc">价格从低到高</option>
          <option value="priceDesc">价格从高到低</option>
        </select>
        <select aria-label="商品类目" v-model="category" :disabled="!page">
          <option value="">全部类目</option>
          <option
            v-if="category && !page?.categories?.some((c) => c.id === category)"
            :value="category"
            disabled
          >
            {{ loading ? "加载中…" : "类目已失效" }}
          </option>
          <option
            v-for="option in page?.categories"
            :key="option.id"
            :value="option.id"
          >
            {{ option.name }}
          </option>
        </select>
        <select aria-label="商品品牌" v-model="brand" :disabled="!page">
          <option value="">全部品牌</option>
          <option
            v-if="brand && !page?.brands?.some((b) => b.id === brand)"
            :value="brand"
            disabled
          >
            {{ loading ? "加载中…" : "品牌已失效" }}
          </option>
          <option
            v-for="option in page?.brands"
            :key="option.id"
            :value="option.id"
          >
            {{ option.name }}
          </option>
        </select>
        <button>应用筛选</button
        ><button type="button" @click="restore(false, true)">清空筛选</button>
      </template>
      <template v-else
        >正在使用基础名称查询
        <button type="button" @click="restore()">返回全文搜索</button></template
      >
    </form>
    <div v-if="loading" class="shop-loading" role="status">正在加载商品…</div>
    <div v-else-if="error" class="shop-empty" role="alert">
      <h2>{{ error }}</h2>
      <button v-if="canFallback" class="shop-link" @click="restore(true)">
        使用基础名称查询
      </button>
      <p v-if="missing">这款商品可能已下架，去看看其他商品吧。</p>
      <button class="shop-link" @click="load">重新查询</button>
      <small v-if="traceId" class="trace"
        >追踪号 <bdi>{{ traceId }}</bdi></small
      >
    </div>
    <template v-else-if="page">
      <div v-if="!page.items.length" class="shop-empty">
        <h2>
          {{
            route.query.keyword || category || brand
              ? "没有找到相关商品"
              : "暂无上架商品"
          }}
        </h2>
        <button
          v-if="route.query.keyword || enhanced"
          class="shop-link"
          @click="restore()"
        >
          清空搜索
        </button>
      </div>
      <template v-else>
        <p class="muted">
          <span v-if="page.hasMore === undefined"
            >共 {{ page.total }} 款商品 ·
          </span>
          类目插画仅供示意
        </p>
        <div class="shop-cards">
          <RouterLink
            v-for="item in page.items"
            :key="item.id"
            :id="'card-' + item.id"
            :to="{ path: '/products/' + item.id, query: route.query }"
          >
            <div
              class="art"
              :style="{ background: illustration(item.categoryName).bg }"
            >
              <img :src="illustration(item.categoryName).src" alt="" />
            </div>
            <small>{{ item.categoryName }} / {{ item.brandName }}</small>
            <h2>{{ item.name }}</h2>
            <div class="price">
              {{ money(item.minPriceCent) }} <small>起</small><ArrowRight />
            </div>
          </RouterLink>
        </div>
        <div
          class="paging"
          v-if="page.page > 1 || page.hasMore || page.total > page.size"
        >
          <button
            :disabled="page.page === 1"
            @click="router.push(target(page.page - 1))"
          >
            上一页</button
          >第 {{ page.page }} 页<button
            :disabled="
              page.hasMore === undefined
                ? page.page * page.size >= page.total
                : !page.hasMore
            "
            @click="router.push(target(page.page + 1))"
          >
            下一页
          </button>
        </div>
      </template></template
    >
    <div v-else-if="detail && selected" class="shop-detail">
      <div>
        <div
          class="art"
          :style="{ background: illustration(detail.categoryName).bg }"
        >
          <img :src="illustration(detail.categoryName).src" alt="" />
        </div>
        <small>类目插画，仅供示意</small>
      </div>
      <div>
        <small>{{ detail.categoryName }} / {{ detail.brandName }}</small>
        <h1>{{ detail.name }}</h1>
        <div class="price" aria-live="polite">
          {{ money(selected.priceCent) }}
        </div>
        <p v-if="notice" role="status">{{ notice }}</p>
        <template v-if="varying.length"
          ><h3>{{ varying.join(" / ") }}</h3>
          <div
            v-if="inventoryEnabled"
            class="choices"
            role="radiogroup"
            :aria-label="varying.join(' / ')"
          >
            <label v-for="sku in detail.skus" :key="sku.id" class="choice">
              <input
                type="radio"
                name="selectedSku"
                :checked="sku.id === selected.id"
                @change="selected = sku"
              />
              <span>{{ varying.map((k) => sku.specs[k]).join(" / ") }}</span>
            </label>
          </div>
          <div v-else class="choices">
            <button
              v-for="sku in detail.skus"
              :key="sku.id"
              :aria-pressed="sku.id === selected.id"
              @click="selected = sku"
            >
              {{ varying.map((k) => sku.specs[k]).join(" / ") }}
            </button>
          </div></template
        >
        <div v-for="[key, value] in fixed" :key="key">
          <h3>{{ key }}</h3>
          <span>{{ value }}</span>
        </div>
        <div class="availability" v-if="inventoryEnabled" aria-live="polite">
          <strong :class="{ available: stock === '有货' }">{{ stock }}</strong>
          <button v-if="retryStock" class="quiet" @click="checkStock">
            重试
          </button>
          <small v-if="stockTrace">追踪号 {{ stockTrace }}</small>
          <small v-else>库存以提交订单时为准</small>
        </div>
        <OffersView
          v-if="marketingEnabled"
          :sku="selected.id"
          :key="'offers' + selected.id"
        />
        <AddCart
          v-if="cartEnabled || ordersEnabled"
          :available="stock === '有货'"
          :key="selected.id"
          :product-id="detail.id"
          :sku-id="selected.id"
        />
        <p v-else class="muted">当前仅供浏览，暂未开放购买。</p>
      </div>
    </div>
  </section>
</template>

<style scoped lang="scss">
.criteria {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin: 14px 0 22px;
  select,
  button {
    background: #fff;
    border: 1px solid #dedbd4;
    border-radius: 12px;
    min-height: 42px;
    padding: 8px 14px;
    font: inherit;
    color: inherit;
  }
  select {
    max-width: min(100%, 16rem);
    text-overflow: ellipsis;
    min-width: 0;
  }
  button {
    cursor: pointer;
  }
  button:first-of-type {
    color: #fff;
    background: #ae4219;
    border-color: #ae4219;
  }
  @media (max-width: 600px) {
    button {
      flex: 1 1 40%;
    }
    select {
      max-width: 100%;
      width: 100%;
    }
  }
}
</style>
