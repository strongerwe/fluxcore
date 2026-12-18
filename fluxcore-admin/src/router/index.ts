import { createRouter, type RouterHistory } from "vue-router";
import HomeView from "../views/HomeView.vue";
import NotFoundView from "../views/NotFoundView.vue";
import StaffView from "../views/StaffView.vue";
import { catalogEnabled, validTarget } from "../catalog/routes";
export function makeRouter(
  history: RouterHistory,
  staff = false,
  products = catalogEnabled,
) {
  const router = createRouter({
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
      ...(staff && products
        ? [
            "/product/catalog",
            "/products/new",
            "/products/:id([1-9]\\d*)/edit",
            "/products",
            "/products/:id([1-9]\\d*)",
          ].map((path) => ({
            path,
            strict: true,
            sensitive: true,
            component: StaffView,
            meta: { catalog: true },
          }))
        : []),
      { path: "/:pathMatch(.*)*", name: "missing", component: NotFoundView },
    ],
  });
  router.beforeEach((to) => {
    if (to.meta.catalog && !validTarget(to.fullPath)) return "/";
  });
  return router;
}
