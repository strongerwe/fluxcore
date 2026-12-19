<script setup lang="ts">
import LogoutDialog from "./LogoutDialog.vue";
import StaffDirectory from "./StaffDirectory.vue";
import { targetPath } from "../auth/protocol";
import CatalogView from "../catalog/CatalogView.vue";
import { useRouter, useRoute } from "vue-router";
import { computed, ref, watch } from "vue";
import {
  Grid,
  Box,
  Goods,
  Collection,
  Menu,
  User,
  Right,
  SwitchButton,
  CircleCheck,
  Warning,
  Lock,
  Loading,
} from "@element-plus/icons-vue";
import BrandLogo from "../BrandLogo.vue";
import { useSession } from "../auth/session";

const openNav = ref(false);
const logoutDialog = ref<InstanceType<typeof LogoutDialog>>();
const session = useSession();
const router = useRouter(),
  route = useRoute();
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
  <div v-else class="shell staff">
    <aside>
      <BrandLogo />
      <button
        v-if="session.canCatalog"
        class="toggle"
        aria-label="商品导航"
        :aria-expanded="openNav"
        @click="openNav = !openNav"
      >
        <Menu /> 导航
      </button>
      <nav
        :class="{ compact: session.canCatalog && !openNav }"
        @click="openNav = false"
      >
        <RouterLink to="/"><Grid />工作台</RouterLink>
        <RouterLink v-if="session.canRead" to="/system/staff"
          ><User />人员管理</RouterLink
        >
        <RouterLink
          v-if="session.canCatalog"
          to="/products"
          :class="{ current: route.path.startsWith('/products') }"
          ><Goods />商品管理</RouterLink
        >
        <RouterLink v-if="session.canCatalog" to="/product/catalog"
          ><Collection />类目与品牌</RouterLink
        >
        <RouterLink v-if="session.canInventory" to="/inventory"
          ><Box />库存管理</RouterLink
        >
      </nav>
      <footer>FluxCore Admin <span>v0.0.1</span></footer>
    </aside>
    <main>
      <header>
        <b>{{ session.profile.displayName }}</b><span>{{
          session.profile.role === "ADMIN" ? "管理员" : "只读人员"
        }}</span
        ><button class="exit" @click="logoutDialog?.open()">
          <SwitchButton aria-hidden="true" />退出登录
        </button>
      </header>
      <div class="content">
        <section v-if="session.message" role="alert">
          <p>{{ session.message }}</p>
          <button class="action" @click="session.refresh">重新查询</button>
        </section>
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
          <RouterLink v-if="session.canRead" class="action" to="/system/staff"
            >进入人员管理 <Right
          /></RouterLink>
          <RouterLink
            v-if="session.canCatalog"
            class="action"
            style="margin-left: 10px"
            to="/products"
            >进入商品管理 <Right
          /></RouterLink>
          <RouterLink
            v-if="session.canInventory"
            class="action"
            style="margin-left: 10px"
            to="/inventory"
            >进入库存管理 <Right
          /></RouterLink>
        </template>
      </div>
    </main>
  </div>
  <LogoutDialog ref="logoutDialog" />
</template>
<style scoped lang="scss">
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
.staff header {
  height: auto;
  min-height: 72px;
  flex-wrap: wrap;
  padding: 12px 5%;
  overflow-wrap: anywhere;
}
.staff nav a:not(.router-link-exact-active) {
  background: transparent;
  color: #516662;
}
@media (max-width: 960px) {
  .staff aside {
    position: static;
    transform: none;
    width: 100%;
    height: auto;
    display: block;
    padding: 0 16px;
  }
  .staff nav {
    display: flex;
  }
  .staff footer {
    display: none;
  }
  .staff main {
    margin: 0;
  }
}
.toggle {
  display: none;
}
.staff nav a.current {
  background: #e4f6f0;
  color: #007763;
}
@media (max-width: 960px) {
  .toggle {
    display: block;
    float: right;
    margin-top: 26px;
    color: #006759;
  }
  .staff nav {
    flex-wrap: wrap;
  }
  .staff nav.compact {
    display: none;
  }
  .staff nav a {
    width: auto;
    gap: 6px;
    padding: 9px;
  }
}
</style>
