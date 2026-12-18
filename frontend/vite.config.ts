import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: { dedupe: ["apexcharts"] },
  build: {
    rolldownOptions: {
      output: {
        // Cache the engine independently of each view's chart types and controls.
        codeSplitting: {
          groups: [{ name: "apexcharts-core", test: /apexcharts[\\/]dist[\\/]core\.esm\.js$/ }],
        },
      },
    },
  },
  server: {
    port: 5173,
    proxy: {
      "/api": {
        target: process.env.VITE_DEV_BACKEND_URL ?? "http://localhost:8080",
        changeOrigin: true,
      },
      "/ws": {
        target: process.env.VITE_DEV_BACKEND_URL ?? "http://localhost:8080",
        ws: true,
      },
    },
  },
});
