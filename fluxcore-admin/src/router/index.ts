import { opsEnabled, opsRoot, opsPages } from "../operations/afterSales";
import { operationsEnabled, operationsPath } from "../operations/model";
import { marketingEnabled } from "../marketing/model";
import {
  fulfillmentEnabled,
  ordersEnabled,
  paymentsEnabled,
} from "../orders/model";
import { createRouter, type RouterHistory } from "vue-router";
import HomeView from "../views/HomeView.vue";
import NotFoundView from "../views/NotFoundView.vue";
import StaffView from "../views/StaffView.vue";
import {
  catalogEnabled,
  inventoryEnabled,
  validTarget,
} from "../catalog/routes";
export function makeRouter(
  history: RouterHistory,
  staff = false,
  products = catalogEnabled,
  inventory = inventoryEnabled,
) {
  const router = createRouter({
    history,
    routes: [
      ...(staff
        ? [
            ...(opsEnabled
              ? [
                  ...opsPages.map((page) => opsRoot + page),
                  opsRoot + "checks/:caseNo(AS[A-F0-9]{32})",
                ]
              : []),
            ...(operationsEnabled ? [operationsPath] : []),
            ...(marketingEnabled
              ? ["/marketing/flash", "/marketing/coupons"].flatMap((p) => [
                  p,
                  p + "/new",
                  p + "/:campaignId([a-f0-9-]{36})",
                ])
              : []),
            ...(fulfillmentEnabled &&
            import.meta.env.VITE_AFTER_SALES_LOCAL === "true"
              ? [
                  "/trade/after-sales",
                  "/trade/after-sales/:caseNo(AS[A-F0-9]{32})",
                ]
              : []),
            ...(fulfillmentEnabled ? ["/trade/fulfillments"] : []),
            ...(paymentsEnabled ? ["/trade/payments"] : []),
            ...(ordersEnabled ? ["/trade/orders"] : []),
            "/",
            "/login",
            "/auth/callback",
            "/signed-out",
            "/system/staff",
          ].map((path) => ({
            path,
            component: StaffView,
            strict: true,
            sensitive: true,
          }))
        : [{ path: "/", name: "home", component: HomeView }]),
      ...(staff && products
        ? [
            ...(inventory ? ["/inventory"] : []),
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
    if (to.meta.catalog && !validTarget(to.fullPath, inventory)) return "/";
  });
  return router;
}
