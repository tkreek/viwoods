import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// Served from the APK's assets by the Android WebView (see android/.../AssetServer.java).
export default defineConfig({
  base: "./",
  plugins: [react()],
  define: { "process.env.IS_PREACT": JSON.stringify("false") },
  build: { outDir: "dist", assetsInlineLimit: 0, chunkSizeWarningLimit: 4000 },
});
