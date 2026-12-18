import { createRouter, type RouterHistory } from "vue-router";
import HomeView from "../views/HomeView.vue";
import NotFoundView from "../views/NotFoundView.vue";
export function makeRouter(history: RouterHistory) {
  return createRouter({
    history,
    routes: [
      { path: "/", name: "home", component: HomeView },
      { path: "/:pathMatch(.*)*", name: "missing", component: NotFoundView },
    ],
  });
}
