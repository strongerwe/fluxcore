import { marketingEnabled, publicOffer } from "../marketing/model";
import { createRouter, type RouterHistory } from "vue-router";
import {
  addressesEnabled,
  cartEnabled,
  ordersEnabled,
  salesEnabled,
  privateTarget,
} from "../member/routes";
import HomeView from "../views/HomeView.vue";
import NotFoundView from "../views/NotFoundView.vue";
import { catalogEnabled, validTarget } from "../catalog/routes";
export function makeRouter(history: RouterHistory, products = catalogEnabled) {
  const router = createRouter({
    history,
    routes: [
      { path: "/", name: "home", component: HomeView },
      ...(marketingEnabled
        ? ["/flash", "/coupons", "/campaigns/:campaignId([a-f0-9-]{36})"].map(
            (path) => ({
              path,
              strict: true,
              sensitive: true,
              component: HomeView,
              meta: { marketing: true },
            }),
          )
        : []),
      ...[
        ...(marketingEnabled
          ? [
              "/account/benefits",
              "/campaigns/:campaignId([a-f0-9-]{36})/result",
            ]
          : []),
        ...(salesEnabled
          ? ["/orders/:no(FC[A-F0-9]{32})/after-sales/:caseNo(AS[A-F0-9]{32})"]
          : []),
        ...(ordersEnabled
          ? ["/checkout", "/orders", "/orders/:no(FC[A-F0-9]{32})"]
          : []),
        ...(addressesEnabled ? ["/account/addresses"] : []),
        ...(cartEnabled && products ? ["/cart"] : []),
      ].map((path) => ({
        path,
        strict: true,
        sensitive: true,
        component: HomeView,
        meta: { member: true },
      })),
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
    if (to.meta.marketing && !publicOffer(to.fullPath)) return "/";
    if (to.meta.member && !privateTarget(to.fullPath)) return "/";
    if (to.meta.catalog && !validTarget(to.fullPath)) return "/";
  });
  return router;
}
