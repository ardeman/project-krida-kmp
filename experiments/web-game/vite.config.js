import { defineConfig } from "vite";
import { fileURLToPath } from "node:url";

const at = (path) => fileURLToPath(new URL(path, import.meta.url));

export default defineConfig({
  root: "app",
  base: "./",
  resolve: {
    alias: {
      // Kotlin output of `npm run rules`, and the Android app's own sounds and font.
      "@rules": at("./build/compileSync/js/main/productionExecutable/kotlin/krida-web-game.mjs"),
      "@site": at("../../web/public"),
      "@res": at("../../androidApp/src/main/res"),
    },
  },
  server: { fs: { allow: [at("."), at("../../androidApp/src/main/res"), at("../../web/public/krida-login.js")] } },
  build: { outDir: "../dist", emptyOutDir: true, assetsInlineLimit: 0 },
});
