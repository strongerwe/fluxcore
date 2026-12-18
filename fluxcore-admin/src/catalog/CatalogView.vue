<script setup lang="ts">
import { ref } from "vue";
import { useRouter, useRoute } from "vue-router";
import { useSession } from "../auth/session";
import { codePattern, states, type Summary } from "./model";
import { usePage } from "./records";
import LabelPanel from "./LabelPanel.vue";
import ProductEditor from "./ProductEditor.vue";
import PublishButton from "./PublishButton.vue";
import PageBar from "./PageBar.vue";
import "./catalog.scss";
const route = useRoute(),
  router = useRouter(),
  session = useSession();
const { result, error, loading, load, keyword, code } =
  usePage<Summary>("products");
const page = Number(route.query.page ?? 1),
  notice = ref("");
keyword.value = String(route.query.keyword ?? "");
code.value = String(route.query.code ?? "");
if (route.path === "/products") void load(page);
function search(n = 1) {
  const to = {
    path: "/products",
    query: {
      ...(n > 1 ? { page: String(n) } : {}),
      ...(keyword.value.trim() ? { keyword: keyword.value.trim() } : {}),
      ...(code.value ? { code: code.value } : {}),
    },
  };
  if (router.resolve(to).fullPath === route.fullPath) void load(n);
  else void router.push(to);
}
function refresh(p: Summary) {
  notice.value = p.name + " · " + states[p.status];
  void load(page);
}
</script>
<template>
  <div class="catalog">
    <template v-if="route.path === '/product/catalog'"
      ><h1>类目与品牌</h1>
      <div class="pair">
        <LabelPanel kind="categories" title="类目" /><LabelPanel
          kind="brands"
          title="品牌"
        /></div
    ></template>
    <template v-else-if="route.path === '/products'">
      <div class="line">
        <div>
          <small>商品中心</small>
          <h1>商品管理</h1>
        </div>
        <RouterLink
          v-if="session.canEdit"
          class="primary"
          :to="{ path: '/products/new', query: route.query }"
          >＋ 新建商品</RouterLink
        >
      </div>
      <div class="panel">
        <form class="filters" @submit.prevent="search()">
          <input
            v-model="keyword"
            type="search"
            placeholder="商品名称"
            aria-label="商品名称"
            maxlength="64"
          /><input
            v-model="code"
            type="search"
            aria-label="商品编码"
            :pattern="codePattern"
            placeholder="精确编码"
            maxlength="32"
          /><button class="primary">查询</button
          ><button
            type="button"
            @click="
              keyword = code = '';
              search();
            "
          >
            重置
          </button>
        </form>
        <p v-if="notice" role="status">{{ notice }}</p>
        <div v-if="loading" class="skeleton">加载商品中…</div>
        <p v-else-if="error" role="alert">
          {{ error }} <button @click="load(page)">重试</button>
        </p>
        <template v-else-if="result">
          <div v-if="!result.items.length" class="empty">暂无匹配的商品</div>
          <template v-else>
            <div class="product-row titles">
              <span>商品 / 编码</span><span>类目 ID</span><span>品牌 ID</span
              ><span>状态</span><span>操作</span>
            </div>
            <div
              v-for="item in result.items"
              :key="item.id"
              class="product-row"
            >
              <div>
                <RouterLink
                  :to="{ path: '/products/' + item.id, query: route.query }"
                  >{{ item.name }}</RouterLink><small>{{ item.code }}</small>
              </div>
              <span data-title="类目 ID">{{ item.categoryId }}</span><span
                data-title="品牌 ID"
                >{{ item.brandId }}</span
              >
              <span class="tag" :class="{ off: item.status !== 'ONLINE' }">{{
                states[item.status]
              }}</span>
              <div class="buttons">
                <RouterLink
                  :to="{ path: '/products/' + item.id, query: route.query }"
                  >查看</RouterLink
                >
                <RouterLink
                  v-if="session.canEdit"
                  :to="{
                    path: '/products/' + item.id + '/edit',
                    query: route.query,
                  }"
                  >编辑</RouterLink
                >
                <PublishButton :item="item" @changed="refresh" />
              </div></div
          ></template>
          <PageBar :value="result" @page="search"
        /></template>
      </div>
    </template>
    <ProductEditor v-else />
  </div>
</template>
