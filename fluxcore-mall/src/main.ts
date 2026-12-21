import { targetPath } from "./auth/protocol";
import { createApp } from "vue";
import { createPinia } from "pinia";
import { createWebHistory } from "vue-router";
import App from "./App.vue";
import { makeRouter } from "./router";
import "element-plus/es/components/dialog/style/css";
import "element-plus/es/components/overlay/style/css";
import "./style.scss";
import { useSession } from "./auth/session";
const pinia = createPinia();
const app = createApp(App).use(pinia);
const session = useSession(pinia);
const callback = location.pathname === "/auth/callback";
const initialized = session.initialize();
if (["/auth/callback", "/signed-out"].includes(location.pathname))
  history.replaceState(null, "", "/");
const router = makeRouter(createWebHistory());
app.use(router).mount("#app");
void initialized.then(() => {
  if (
    callback &&
    session.profile &&
    session.destination !== "/" &&
    session.destination !== "/#categories" &&
    targetPath(session.destination) === session.destination
  )
    void router.replace(session.destination);
});
