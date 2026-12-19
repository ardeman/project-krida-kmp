import { defineConfig } from "astro/config";

// Static site for GitHub Pages. Output: plain HTML in web/dist, zero JavaScript.
//
// - Custom domain (krida.ardeman.com): leave BASE_PATH empty. public/CNAME sets the domain.
// - No custom domain (https://<user>.github.io/<repo>): build with BASE_PATH=/<repo>.
const base = process.env.BASE_PATH || "/";

export default defineConfig({
  site: "https://krida.ardeman.com",
  base,
  redirects: {
    "/statistik": "/dashboard",
    "/en/stats": "/en/dashboard",
  },
  output: "static",
  trailingSlash: "ignore",
  compressHTML: true,
  build: {
    // CSS goes inline in <head>: one request for the whole page, no render-blocking stylesheet.
    inlineStylesheets: "always",
    format: "directory",
  },
  vite: {
    build: {
      // Older phones: the default target writes `@media (width<=560px)`, which Safari before
      // 16.4 ignores, so those phones would lose the mobile layout.
      cssTarget: ["chrome87", "safari14", "firefox78"],
    },
  },
});
