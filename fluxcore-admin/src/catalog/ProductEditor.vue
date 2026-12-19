<script setup lang="ts">
import StockDrawer from "../inventory/StockDrawer.vue";
import { inventoryEnabled } from "../inventory/model";
import CodeInput from "./CodeInput.vue";
import { ref, computed, nextTick, onUnmounted } from "vue";
import {
  onBeforeRouteLeave,
  onBeforeRouteUpdate,
  useRouter,
  useRoute,
} from "vue-router";
import { RequestFailure } from "../api/client";
import { useSession } from "../auth/session";
import {
  type Product,
  type Label,
  type LabelType,
  type Page,
  type Summary,
  draft,
  blank,
  states,
  command,
  message,
  uncertain,
  FieldError,
  amount,
} from "./model";
import LabelPanel from "./LabelPanel.vue";
import PublishButton from "./PublishButton.vue";

import DiscardDialog from "./DiscardDialog.vue";
const discard = ref<InstanceType<typeof DiscardDialog>>();
const session = useSession(),
  route = useRoute(),
  router = useRouter();
const id = String(route.params.id ?? ""),
  editing = !id || route.path.endsWith("/edit"),
  list = { path: "/products", query: route.query };
const old = ref<Product>(),
  current = ref<Product>(),
  form = ref(draft()),
  initial = ref(JSON.stringify(form.value));
const busy = ref(false),
  loading = ref(false),
  error = ref(""),
  problem = ref(""),
  unknown = ref(false),
  saved = ref(""),
  invalid = ref("");
const choice = ref<LabelType>(),
  picker = ref<globalThis.HTMLDialogElement>(),
  confirmation = ref<globalThis.HTMLDialogElement>(),
  editor = ref<globalThis.HTMLFormElement>();
const category = ref(""),
  brand = ref("");
const dirty = computed(
  () => editing && JSON.stringify(form.value) !== initial.value,
);
let live = true;
function leave() {
  if (!session.profile || !session.canEdit || session.denied) return true;
  return !busy.value && (!dirty.value || (discard.value?.ask() ?? false));
}
onBeforeRouteLeave(leave);
onBeforeRouteUpdate(leave);
function warn(e: globalThis.BeforeUnloadEvent) {
  if (dirty.value) {
    e.preventDefault();
    e.returnValue = true;
  }
}
globalThis.addEventListener("beforeunload", warn);
onUnmounted(() => {
  live = false;
  globalThis.removeEventListener("beforeunload", warn);
});
function fill(p: Product) {
  old.value = p;
  form.value = draft(p);
  initial.value = JSON.stringify(form.value);
  problem.value = invalid.value = category.value = brand.value = "";
  unknown.value = false;
  current.value = undefined;
}
async function fetchDetail() {
  loading.value = true;
  error.value = "";
  try {
    fill(await session.catalog.request<Product>("products/" + id));
  } catch (e) {
    error.value = message(e);
  } finally {
    loading.value = false;
  }
}
if (id) void fetchDetail();
function pick(type: LabelType) {
  choice.value = type;
  picker.value?.showModal();
}
function select(label: Label) {
  if (choice.value === "categories") {
    form.value.categoryId = label.id;
    category.value = label.name;
  } else {
    form.value.brandId = label.id;
    brand.value = label.name;
  }
  picker.value?.close();
}
function removeDimension(i: number) {
  form.value.dimensions.splice(i, 1);
  form.value.rows.forEach((row) => row.values.splice(i, 1));
}
async function check() {
  if (busy.value) return;
  busy.value = true;
  try {
    let key = id;
    if (!key) {
      const page = await session.catalog.request<Page<Summary>>(
        "products",
        "GET",
        { code: form.value.code },
      );
      key = page.items[0]?.id ?? "";
    }
    if (key)
      current.value = await session.catalog.request<Product>("products/" + key);
    else {
      unknown.value = false;
      problem.value = "未查到相同商品编码，请核对规格编码后再决定是否保存。";
    }
  } catch (e) {
    if (e instanceof RequestFailure && e.status === 404) {
      error.value = message(e);
      initial.value = JSON.stringify(form.value);
      return;
    }
    problem.value = message(e) + "，请重新核对。";
  } finally {
    busy.value = false;
  }
}
async function save(confirm = false) {
  if (busy.value || unknown.value || !session.canEdit) return;
  problem.value = invalid.value = "";
  current.value = undefined;
  try {
    const input = command(form.value, old.value);
    if (old.value?.status === "ONLINE" && !confirm) {
      confirmation.value?.showModal();
      return;
    }
    confirmation.value?.close();
    busy.value = true;
    const result = await session.catalog.request<Product>(
      id ? "products/" + id : "products",
      id ? "PUT" : "POST",
      input,
    );
    if (!live) return;
    initial.value = JSON.stringify(form.value);
    busy.value = false;
    await router.replace({
      path: "/products/" + result.id,
      query: route.query,
      state: { catalogSaved: result.id },
    });
  } catch (e) {
    if (e instanceof FieldError) {
      problem.value = e.message;
      invalid.value = e.field;
      await nextTick();
      const target = editor.value?.querySelector<globalThis.HTMLElement>(
        '[data-field="' + e.field + '"]',
      );
      target?.focus();
      return;
    }
    problem.value = message(e);
    unknown.value = uncertain(e);
    if (e instanceof RequestFailure && e.status === 404) {
      error.value = problem.value;
      initial.value = JSON.stringify(form.value);
      return;
    }
    if (
      e instanceof RequestFailure &&
      e.status === 409 &&
      session.canEdit &&
      !session.denied &&
      live
    ) {
      busy.value = false;
      await check();
    }
  } finally {
    busy.value = false;
  }
}
function showCurrent() {
  const value = current.value!;
  if (id) fill(value);
  else {
    initial.value = JSON.stringify(form.value);
    void router.replace({ path: "/products/" + value.id, query: route.query });
  }
}
function published(p: Product) {
  fill(p);
  saved.value = states[p.status];
}
if (id && !editing && globalThis.history.state?.catalogSaved === id)
  saved.value = "商品已保存";
</script>
<template>
  <DiscardDialog ref="discard" subject="商品" />
  <div v-if="loading" class="skeleton">加载商品中…</div>
  <div v-else-if="error">
    <p role="alert">{{ error }}</p>
    <button @click="fetchDetail">重新查询</button> ·
    <RouterLink :to="list">返回列表</RouterLink>
  </div>
  <template v-else>
    <div class="line">
      <div>
        <small>商品管理 / {{ old?.code ?? "新建" }}</small>
        <h1>
          {{ editing ? (id ? "编辑商品" : "新建商品") : old?.name }}
          <span
            v-if="old"
            class="tag"
            :class="{ off: old.status !== 'ONLINE' }"
            >{{ states[old.status] }}</span
          >
        </h1>
      </div>
      <div class="buttons">
        <RouterLink :to="list" class="outline">返回列表</RouterLink>
        <template v-if="old && !editing">
          <RouterLink
            v-if="session.canEdit"
            class="primary"
            :to="{ path: '/products/' + id + '/edit', query: route.query }"
            >编辑商品</RouterLink
          >
          <PublishButton :item="old" @changed="published"
        /></template>
      </div>
    </div>
    <p v-if="saved" role="status">{{ saved }}</p>
    <template v-if="!editing && old">
      <div class="panel">
        <h2>基本信息</h2>
        <div class="fields">
          <div><small>商品编码</small>{{ old.code }}</div>
          <div><small>类目 ID</small>{{ old.categoryId }}</div>
          <div><small>品牌 ID</small>{{ old.brandId }}</div>
        </div>
      </div>
      <div class="panel">
        <div class="line">
          <h2>销售规格</h2>
          <small
            >已启用 {{ old.skus.filter((s) => s.enabled).length }} /
            {{ old.skus.length }}</small
          >
        </div>
        <div class="sku-view titles">
          <span>SKU 编码</span><span>规格</span><span>标价（元）</span
          ><span>状态</span>
        </div>
        <div class="sku-view" v-for="s in old.skus" :key="s.id">
          <div>
            <b>{{ s.code }}</b>
            <StockDrawer
              v-if="
                inventoryEnabled &&
                session.profile?.permissions.includes('inventory:read')
              "
              :sku="s"
              :product="old"
            />
          </div>
          <span>{{
            Object.entries(s.specs)
              .map(([k, v]) => k + " · " + v)
              .join(" / ") || "无规格"
          }}</span><strong>¥{{ amount(s.priceCent) }}</strong
          ><span class="tag" :class="{ off: !s.enabled }">{{
            s.enabled ? "启用" : "停用"
          }}</span>
        </div>
      </div></template
    >
    <form v-else ref="editor" @submit.prevent="save()">
      <p v-if="invalid" class="field-error" role="alert">{{ problem }}</p>
      <fieldset :disabled="busy || unknown">
        <div class="panel">
          <h2>基本信息</h2>
          <div class="fields">
            <label
              >商品名称<input
                data-field="name"
                v-model="form.name"
                maxlength="120"
                :aria-invalid="invalid === 'name'"
                placeholder="例如 随行音箱"
            /></label>
            <label
              >商品编码<CodeInput
                data-field="code"
                v-model="form.code"
                :disabled="!!id"
                :aria-invalid="invalid === 'code'"
                placeholder="例如 S1"
            /></label>
            <label
              >商品类目<button
                type="button"
                data-field="categoryId"
                class="outline"
                @click="pick('categories')"
              >
                {{
                  category ||
                  (form.categoryId ? "类目 ID " + form.categoryId : "选择类目")
                }}
              </button></label
            >
            <label
              >品牌<button
                type="button"
                data-field="brandId"
                class="outline"
                @click="pick('brands')"
              >
                {{
                  brand ||
                  (form.brandId ? "品牌 ID " + form.brandId : "选择品牌")
                }}
              </button></label
            >
          </div>
          <small>商品和 SKU 编码中的字母自动转为大写，保存后不可修改。</small>
        </div>
        <div class="panel">
          <div class="line">
            <h2>销售规格</h2>
            <button
              v-if="!id"
              type="button"
              :disabled="form.dimensions.length >= 3"
              @click="form.dimensions.push('')"
            >
              ＋ 添加维度
            </button>
          </div>
          <small>{{
            id
              ? "已保存的规格与编码固定，换规格请停用旧行并新增。"
              : "可添加颜色、容量等最多三个维度。无规格商品仅保留一行。"
          }}</small>
          <div class="buttons dimensions" v-if="!id">
            <div v-for="(_, j) in form.dimensions" :key="j">
              <input
                data-field="dimension"
                v-model="form.dimensions[j]"
                :aria-label="'维度' + (j + 1)"
                maxlength="16"
                placeholder="例如 颜色"
              /><button type="button" @click="removeDimension(j)">移除</button>
            </div>
          </div>
          <div
            v-for="(s, i) in form.rows"
            :key="s.id || 'new' + i"
            class="sku-edit"
          >
            <label
              >SKU 编码<CodeInput
                :data-field="'sku' + i"
                v-model="s.code"
                :disabled="!!s.id"
                :aria-invalid="invalid === 'sku' + i"
                placeholder="例如 S1-ORANGE"
            /></label>
            <label v-for="(k, j) in form.dimensions" :key="j"
              >{{ k || "规格值"
              }}<input
                :data-field="'spec' + i"
                v-model="s.values[j]"
                :disabled="!!s.id"
                maxlength="32"
                :aria-invalid="invalid === 'spec' + i"
            /></label>
            <label
              >标价（元）<input
                inputmode="decimal"
                :data-field="'price' + i"
                v-model="s.price"
                :aria-invalid="invalid === 'price' + i"
                placeholder="0.00"
            /></label>
            <label
              ><input
                :data-field="'enabled' + i"
                type="checkbox"
                v-model="s.enabled"
              />
              启用</label
            >
            <button
              v-if="!s.id && form.rows.length > 1"
              type="button"
              @click="form.rows.splice(i, 1)"
            >
              移除规格
            </button>
          </div>
          <button
            class="outline"
            type="button"
            :disabled="!form.dimensions.length || form.rows.length >= 100"
            @click="form.rows.push(blank())"
          >
            ＋ 新增规格
          </button>
        </div>
      </fieldset>
      <p v-if="problem && !invalid" role="alert">{{ problem }}</p>
      <div v-if="current" class="panel compare">
        <h2>当前记录 · 版本 {{ current.version }}</h2>
        <p>
          {{ current.name }} · {{ states[current.status] }} · 类目
          {{ current.categoryId }} / 品牌 {{ current.brandId }}
        </p>
        <p v-for="s in current.skus" :key="s.id">
          {{ s.code }} · {{ Object.values(s.specs).join(" / ") }} · ¥{{
            amount(s.priceCent)
          }}
          · {{ s.enabled ? "启用" : "停用" }}
        </p>
        <button type="button" @click="showCurrent">
          放弃输入，载入当前记录
        </button>
      </div>
      <div class="buttons bottom">
        <RouterLink
          class="outline"
          :to="id ? { path: '/products/' + id, query: route.query } : list"
          >取消</RouterLink
        >
        <template v-if="unknown"
          >保存结果未知，请先核对。<button
            type="button"
            :disabled="busy"
            @click="check"
          >
            核对结果
          </button></template
        >
        <button v-else class="primary" :disabled="busy">
          {{ busy ? "处理中…" : id ? "保存修改" : "保存草稿" }}
        </button>
      </div>
    </form>
    <dialog ref="picker" @close="choice = undefined" aria-label="选择基础资料">
      <button type="button" autofocus @click="picker?.close()">取消</button>
      <LabelPanel
        v-if="choice"
        :key="choice"
        :kind="choice"
        :title="choice === 'categories' ? '类目' : '品牌'"
        pick
        @select="select"
      />
    </dialog>
    <dialog ref="confirmation" aria-label="确认在线修改">
      <h2>确认修改在售商品？</h2>
      <p>保存后，新的价格和规格将立即影响商城展示。</p>
      <div class="buttons">
        <button class="outline" autofocus @click="confirmation?.close()">
          取消</button
        ><button class="primary" @click="save(true)">确认保存</button>
      </div>
    </dialog>
  </template>
</template>
