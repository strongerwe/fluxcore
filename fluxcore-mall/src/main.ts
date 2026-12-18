import { createApp } from "vue";
import { createPinia } from "pinia";
import { createWebHistory } from "vue-router";
import App from "./App.vue";
import { makeRouter } from "./router";
import "element-plus/es/components/dialog/style/css";
import "element-plus/es/components/overlay/style/css";
import "./style.scss";
createApp(App)
  .use(createPinia())
  .use(makeRouter(createWebHistory()))
  .mount("#app");
