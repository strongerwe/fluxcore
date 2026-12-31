<script setup lang="ts">
import SaleOperations from "../operations/SaleOperations.vue";
import { validOps } from "../operations/afterSales";
import GrantMessages from "../operations/GrantMessages.vue";
import { operationsPath } from "../operations/model";
import CampaignView from "../marketing/CampaignView.vue";
import SaleView from "../orders/SaleView.vue";
import FulfillmentView from "../orders/FulfillmentView.vue";
import OrderLookup from "../orders/OrderLookup.vue";
import LogoutDialog from "./LogoutDialog.vue";
import StaffDirectory from "./StaffDirectory.vue";
import { targetPath } from "../auth/protocol";
import CatalogView from "../catalog/CatalogView.vue";
import { useRouter, useRoute } from "vue-router";
import { computed, ref, watch, onMounted, onUnmounted } from "vue";
import {
  Menu,
  Fold,
  Expand,
  Close,
  Right,
  SwitchButton,
  CircleCheck,
  Warning,
  Lock,
  Loading,
} from "@element-plus/icons-vue";
import BrandLogo from "../BrandLogo.vue";
import { useSession } from "../auth/session";

import { visibleCenters, currentNavigation } from "./adminNavigation";

const session = useSession();
const router = useRouter(),
  route = useRoute();
const collapsed = ref(false);
const drawer = ref<globalThis.HTMLDialogElement>();
const openNav = ref(false);
const centers = computed(() => visibleCenters(session));
const current = computed(() => currentNavigation(centers.value, route.path));
const detail = computed(() =>
  validOps(route.path)
    ? "售后核查详情"
    : route.path.startsWith("/marketing/")
      ? route.path.endsWith("/new")
        ? "新建活动"
        : "活动详情"
      : route.path === "/products/new"
        ? "新建商品"
        : route.path.endsWith("/edit")
          ? "编辑商品"
          : "商品详情",
);
function closeDrawer() {
  drawer.value?.close();
}
const desktop = globalThis.matchMedia("(max-width: 960px)");
onMounted(() => desktop.addEventListener("change", closeDrawer));
onUnmounted(() => desktop.removeEventListener("change", closeDrawer));
watch(() => route.fullPath, closeDrawer);

const logoutDialog = ref<InstanceType<typeof LogoutDialog>>();
const heading = computed(() => {
  if (session.leaving) return "正在退出登录";
  if (session.busy) return "正在验证身份";
  if (session.signedOut) return "已退出登录";
  if (session.pendingLogout) return "退出尚未确认";
  if (session.active) return "暂时无法访问";
  return "运营后台";
});
watch(
  () => [
    route.path,
    session.busy,
    session.active,
    session.profile,
    session.pendingLogout,
  ],
  () => {
    if (session.busy) return;
    if (!session.active) {
      if (
        route.meta.catalog ||
        route.path === "/" ||
        route.path.startsWith("/marketing/") ||
        validOps(route.path) ||
        route.path === operationsPath ||
        route.path.startsWith("/trade/after-sales") ||
        route.path === "/trade/fulfillments" ||
        route.path === "/trade/orders" ||
        route.path === "/trade/payments" ||
        route.path === "/system/staff"
      )
        session.destination = targetPath(route.fullPath);
      const next =
        session.pendingLogout || session.signedOut ? "/signed-out" : "/login";
      if (route.path !== next) void router.replace(next);
    } else if (
      session.profile &&
      ["/login", "/auth/callback", "/signed-out"].includes(route.path)
    )
      void router.replace(session.destination);
  },
  { immediate: true },
);
</script>
<template>
  <main v-if="!session.profile" class="entry">
    <section>
      <BrandLogo />
      <div
        class="badge"
        :class="{ warn: session.message && !session.signedOut }"
        aria-hidden="true"
      >
        <Loading v-if="session.busy" class="spin" />
        <CircleCheck v-else-if="session.signedOut" />
        <Warning v-else-if="session.message" />
        <Lock v-else />
      </div>
      <h1>{{ heading }}</h1>
      <p role="status">
        {{
          session.leaving
            ? "正在结束当前会话，请稍候。"
            : session.busy
              ? "正在获取你的后台权限，请稍候。"
              : session.signedOut
                ? "当前浏览器的会话已结束。你可以关闭此页，或重新登录。"
                : session.message ||
                  "请使用员工账号登录，账号和密码仅在认证中心填写。"
        }}
      </p>
      <template v-if="!session.busy">
        <button
          v-if="session.pendingLogout"
          class="action"
          @click="session.retryLogout"
        >
          重试退出
        </button>
        <button
          v-if="!session.active"
          class="action"
          :class="{ secondary: session.pendingLogout }"
          @click="session.login"
        >
          前往认证中心登录 <Right />
        </button>
        <template v-else>
          <button class="action" @click="session.refresh">重新查询</button>
          <button class="exit" @click="logoutDialog?.open()">
            <SwitchButton aria-hidden="true" />退出登录
          </button>
        </template>
      </template>
    </section>
  </main>
  <div v-else class="shell staff" :class="{ collapsed }">
    <header class="top">
      <button
        class="toggle"
        aria-label="后台导航"
        aria-controls="admin-menu"
        :aria-expanded="openNav"
        @click="
          drawer?.showModal();
          openNav = true;
        "
      >
        <Menu />{{ current?.center.label ?? "工作台" }}
      </button>
      <BrandLogo />
      <nav aria-label="业务中心">
        <RouterLink to="/">工作台</RouterLink>
        <RouterLink
          v-for="center in centers"
          :key="center.label"
          :to="center.links[0].to"
          custom
          v-slot="{ href, navigate }"
        >
          <a
            :href="href"
            :aria-current="current?.center === center ? 'location' : undefined"
            @click="navigate"
            >{{ center.label }}</a
          >
        </RouterLink>
      </nav>
      <b :title="session.profile.displayName">{{
        session.profile.displayName
      }}</b>
      <span>{{
        session.profile.role === "ADMIN" ? "管理员" : "只读人员"
      }}</span>
      <button class="exit" @click="logoutDialog?.open()">
        <SwitchButton aria-hidden="true" />退出登录
      </button>
    </header>
    <dialog
      id="admin-menu"
      ref="drawer"
      aria-label="后台导航"
      @close="openNav = false"
      @click.self="closeDrawer"
    >
      <div>
        <div class="menu-heading">
          后台导航<button aria-label="关闭导航" @click="closeDrawer">
            <Close />
          </button>
        </div>
        <nav aria-label="移动导航">
          <RouterLink to="/" @click="route.fullPath === '/' && closeDrawer()"
            >工作台</RouterLink
          >
          <template v-for="center in centers" :key="center.label">
            <small>{{ center.label }}</small>
            <RouterLink
              v-for="item in center.links"
              :key="item.to"
              :to="item.to"
              :class="{ current: current?.link === item }"
              @click="route.fullPath === item.to && closeDrawer()"
              ><component :is="item.icon" />{{ item.label }}</RouterLink
            >
          </template>
        </nav>
      </div>
    </dialog>
    <aside v-if="current">
      <div class="menu-heading">
        <strong v-if="!collapsed">{{ current.center.label }}</strong>
        <button
          :aria-label="collapsed ? '展开侧栏' : '折叠侧栏'"
          :aria-expanded="!collapsed"
          aria-controls="business-menu"
          @click="collapsed = !collapsed"
        >
          <Expand v-if="collapsed" /><Fold v-else />
        </button>
      </div>
      <nav id="business-menu" aria-label="中心菜单">
        <RouterLink
          v-for="item in current.center.links"
          :key="item.to"
          :to="item.to"
          custom
          v-slot="{ href, navigate }"
        >
          <a
            :href="href"
            :aria-current="current.link === item ? 'page' : undefined"
            :aria-label="item.label"
            :title="collapsed ? item.label : undefined"
            @click="navigate"
          >
            <component :is="item.icon" /><span v-if="!collapsed">{{
              item.label
            }}</span>
          </a>
        </RouterLink>
      </nav>
    </aside>
    <main>
      <div class="content">
        <div v-if="current" class="crumb" aria-label="当前位置">
          <RouterLink :to="current.center.links[0].to">{{
            current.center.label
          }}</RouterLink>
          /
          <template v-if="current.link.to !== route.path"
            ><RouterLink :to="current.link.to">{{
              current.link.label
            }}</RouterLink>
            / {{ detail }}</template
          >
          <template v-else>{{ current.link.label }}</template>
        </div>
        <section v-if="session.message" role="alert">
          <p>{{ session.message }}</p>
          <button class="action" @click="session.refresh">重新查询</button>
        </section>
        <template v-else-if="route.path.startsWith('/marketing/')"
          ><CampaignView
            v-if="session.canMarketing"
            :key="session.profile.id + route.path + session.canRunMarketing"
          />
          <p v-else role="alert">无营销访问权限</p></template
        >
        <template v-else-if="validOps(route.path)">
          <SaleOperations v-if="session.canSaleOps" :key="session.profile.id" />
          <p v-else role="alert">
            无售后运维权限。<RouterLink to="/">返回工作台</RouterLink>
          </p>
        </template>
        <template v-else-if="route.path === operationsPath">
          <GrantMessages v-if="session.canMessages" :key="session.profile.id" />
          <p v-else role="alert">
            无异常消息查询权限。<RouterLink to="/">返回工作台</RouterLink>
          </p>
        </template>
        <template v-else-if="route.path.startsWith('/trade/after-sales')"
          ><SaleView
            v-if="session.canAfterSales"
            :key="route.fullPath + session.profile?.id"
          />
          <p v-else>没有售后查询权限</p></template
        >
        <template v-else-if="route.path === '/trade/fulfillments'">
          <FulfillmentView
            v-if="session.canFulfill"
            :key="session.profile.id + String(session.canShip)"
          />
          <p v-else role="alert">
            无发货管理权限。<RouterLink to="/">返回工作台</RouterLink>
          </p>
        </template>
        <template v-else-if="route.path === '/trade/payments'">
          <OrderLookup
            v-if="session.canPayments"
            payment
            :key="'payment' + session.profile.id"
          />
          <p v-else role="alert">
            无支付记录查看权限。<RouterLink to="/">返回工作台</RouterLink>
          </p>
        </template>
        <template v-else-if="route.path === '/trade/orders'">
          <OrderLookup v-if="session.canOrders" :key="session.profile.id" />
          <p v-else role="alert">
            无订单查看权限。<RouterLink to="/">返回工作台</RouterLink>
          </p>
        </template>
        <template v-else-if="route.meta.catalog">
          <section v-if="session.denied" role="alert">
            权限已发生变化，已关闭当前操作。<button
              class="action"
              :disabled="session.checkingPermissions"
              @click="session.denied = false"
            >
              重新查看
            </button>
          </section>
          <p
            v-else-if="route.path === '/inventory' && !session.canInventory"
            role="alert"
          >
            无库存查看权限。<RouterLink to="/">返回工作台</RouterLink>
          </p>
          <p
            v-else-if="
              !session.canCatalog ||
              ((route.path.endsWith('/edit') ||
                route.path === '/products/new') &&
                !session.canEdit)
            "
            role="alert"
          >
            无此商品操作权限。<RouterLink to="/">返回工作台</RouterLink>
          </p>
          <CatalogView
            v-else
            :key="route.fullPath + session.profile.permissions.join(',')"
          />
        </template>
        <template v-else-if="route.path === '/system/staff'">
          <StaffDirectory v-if="session.canRead" />
          <p v-else>无人员查看权限</p>
        </template>
        <template v-else>
          <section class="hero">
            <small>FLUXCORE / ADMIN</small>
            <h1>运营工作台</h1>
            <p>当前账号 · {{ session.profile.login }}</p>
          </section>
          <div v-if="centers.length" class="centers">
            <section v-for="center in centers" :key="center.label">
              <h2>{{ center.label }}</h2>
              <RouterLink
                v-for="item in center.links"
                :key="item.to"
                :to="item.to"
              >
                <component :is="item.icon" />
                <div>
                  <b>{{ item.label }}</b>
                  <p>{{ item.description }}</p>
                </div>
                <Right />
              </RouterLink>
            </section>
          </div>
          <p v-else class="note">当前账号暂无可访问的业务，请联系管理员。</p>
        </template>
      </div>
    </main>
  </div>
  <LogoutDialog ref="logoutDialog" />
</template>
<style scoped lang="scss">
@use "./navigation";
.entry {
  display: grid;
  place-items: center;
  min-height: 100svh;
  padding: 20px;
  background:
    radial-gradient(ellipse at 0 0, #def5ed, transparent 54%),
    radial-gradient(ellipse at 100% 100%, #d8efe9, transparent 56%), #f3f7f7;
  section {
    width: min(448px, 100%);
    padding: clamp(24px, 5vw, 44px);
    background: white;
    text-align: center;
    border-radius: 24px;
    box-shadow:
      0 32px 84px -28px #12494536,
      0 2px 10px #19493e09;
  }
  .logo {
    padding: 0;
    color: #006759;
    font-size: 22px;
  }
  .badge {
    display: grid;
    place-items: center;
    width: 72px;
    height: 72px;
    margin: 42px auto 20px;
    border-radius: 50%;
    background: #def6ee;
    color: #007566;
    box-shadow: 0 0 0 9px #f2fbf8;
    svg {
      width: 36px;
    }
    &.warn {
      color: #ab5813;
      background: #fff1dc;
      box-shadow: 0 0 0 9px #fffbf4;
    }
  }
  h1 {
    font-size: 28px;
    color: #102f30;
  }
  p {
    color: #597071;
    margin: 10px auto;
    max-width: 310px;
    line-height: 1.75;
    overflow-wrap: anywhere;
  }
  button {
    width: 100%;
    min-height: 50px;
  }
  .secondary,
  .exit {
    margin-top: 12px;
    background: white;
    border: 1px solid #d6e0de;
    color: #264c47;
    border-radius: 10px;
  }
  .secondary:hover,
  .exit:hover {
    background: #eff7f5;
  }
}
.exit {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 9px 13px;
  border-radius: 9px;
  font-weight: 500;
  color: #305752;
  border: 1px solid #d6e0de;
  svg {
    width: 17px;
  }
  &:hover {
    color: #a3372a;
    background: #fff4f0;
    border-color: #f5caba;
  }
}
@media (prefers-reduced-motion: no-preference) {
  .spin {
    animation: turn 1.2s linear infinite;
  }
}
@keyframes turn {
  to {
    transform: rotate(360deg);
  }
}
.action {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  background: #006759;
  color: white;
  border-radius: 10px;
  padding: 12px 20px;
  margin-top: 24px;
  font-weight: 600;
}
.action:hover {
  background: #004e42;
}
</style>
