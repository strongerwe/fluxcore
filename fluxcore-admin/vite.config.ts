import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";
export default defineConfig({
  plugins: [vue()],
  server: {
    host: "127.0.0.1",
    strictPort: true,
    port: 5174,
    proxy: {
      "/api/admin/": {
        target: "http://127.0.0.1:18080",
        configure(proxy) {
          proxy.on("proxyReq", (req) => req.removeHeader("cookie"));
          proxy.on("proxyRes", (res) => {
            delete res.headers["set-cookie"];
          });
        },
      },
    },
  },
});
