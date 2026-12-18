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
void session.initialize();
if (["/auth/callback", "/signed-out"].includes(location.pathname))
  history.replaceState(null, "", "/");
app.use(makeRouter(createWebHistory())).mount("#app");
