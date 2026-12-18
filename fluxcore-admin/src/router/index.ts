import { createRouter, type RouterHistory } from "vue-router";
import HomeView from "../views/HomeView.vue";
import NotFoundView from "../views/NotFoundView.vue";
import StaffView from "../views/StaffView.vue";
export function makeRouter(history: RouterHistory, staff = false) {
  return createRouter({
    history,
    routes: [
      ...(staff
        ? ["/", "/login", "/auth/callback", "/signed-out", "/system/staff"].map(
            (path) => ({
              path,
              component: StaffView,
              strict: true,
              sensitive: true,
            }),
          )
        : [{ path: "/", name: "home", component: HomeView }]),
      { path: "/:pathMatch(.*)*", name: "missing", component: NotFoundView },
    ],
  });
}
