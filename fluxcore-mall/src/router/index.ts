import { createRouter, type RouterHistory } from "vue-router";
import HomeView from "../views/HomeView.vue";
import NotFoundView from "../views/NotFoundView.vue";
import { catalogEnabled, validTarget } from "../catalog/routes";
export function makeRouter(history: RouterHistory, products = catalogEnabled) {
  const router = createRouter({
    history,
    routes: [
      { path: "/", name: "home", component: HomeView },
      ...(products
        ? ["/products", "/products/:id([1-9]\\d*)"].map((path) => ({
            path,
            strict: true,
            sensitive: true,
            component: HomeView,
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
