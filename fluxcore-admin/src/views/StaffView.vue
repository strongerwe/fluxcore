<script setup lang="ts">
import { watch } from "vue";
import { useRouter, useRoute } from "vue-router";
import { Grid, User, Right } from "@element-plus/icons-vue";
import BrandLogo from "../BrandLogo.vue";
import { useSession } from "../auth/session";

const session = useSession();
const router = useRouter(),
  route = useRoute();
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
      if (route.path === "/" || route.path === "/system/staff")
        session.destination = route.path;
      if (route.path !== "/signed-out")
        void router.replace(session.pendingLogout ? "/signed-out" : "/login");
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
      <h1>{{ session.busy ? "正在验证身份" : "运营后台" }}</h1>
      <p role="status">
        {{
          session.message ||
          (session.busy
            ? "请稍候…"
            : "请使用员工账号登录，账号和密码仅在认证中心填写。")
        }}
      </p>
      <template v-if="!session.busy">
        <button
          v-if="session.pendingLogout"
          class="action"
          @click="session.leave"
        >
          重试退出
        </button>
        <button v-if="!session.active" class="action" @click="session.login">
          前往认证中心登录 <Right />
        </button>
        <template v-else>
          <button class="action" @click="session.refresh">重新查询</button>
          <button @click="session.leave">退出登录</button>
        </template>
      </template>
    </section>
  </main>
  <div v-else class="shell staff">
    <aside>
      <BrandLogo />
      <nav>
        <RouterLink to="/"><Grid />工作台</RouterLink>
        <RouterLink v-if="session.canRead" to="/system/staff"
          ><User />人员管理</RouterLink
        >
      </nav>
      <footer>FluxCore Admin <span>v0.0.1</span></footer>
    </aside>
    <main>
      <header>
        <b>{{ session.profile.displayName }}</b><span>{{
          session.profile.role === "ADMIN" ? "管理员" : "只读人员"
        }}</span
        ><button @click="session.leave">退出登录</button>
      </header>
      <div class="content">
        <section v-if="session.message" role="alert">
          <p>{{ session.message }}</p>
          <button class="action" @click="session.refresh">重新查询</button>
        </section>
        <template v-else-if="route.path === '/system/staff'">
          <h1>人员管理</h1>
          <p>
            {{
              session.canRead
                ? "已获得人员查看权限。人员列表尚未接入。"
                : "无人员查看权限"
            }}
          </p>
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
        </template>
      </div>
    </main>
  </div>
</template>
<style scoped lang="scss">
.entry {
  display: grid;
  place-items: center;
  min-height: 100svh;
  background: #eff7f5;
  padding: 20px;
  section {
    width: min(420px, 100%);
    padding: clamp(20px, 5vw, 44px);
    background: white;
    border-radius: 20px;
    box-shadow: 0 14px 44px #103f3910;
  }
  p {
    color: #516662;
    margin: 12px 0;
  }
  button {
    width: 100%;
    margin-top: 16px;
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
</style>
