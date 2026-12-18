import { createHash } from "node:crypto";
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

import jahiaFederationPlugin from "@jahia/vite-federation-plugin";
import { defineConfig } from "vite";

// The checksum of each locale file. The app-shell requests a namespace listed in window.jahia.localeFiles as
// locales/<lang>.v<checksum>.json, which its URL rewriting serves as locales/<lang>.json: an upgrade of the module
// changes the URL, so a browser never keeps the labels of the previous version in its cache.
const localesDir = "src/main/resources/javascript/locales";
const localeFiles = Object.fromEntries(
  readdirSync(localesDir)
    .filter((file) => file.endsWith(".json"))
    .map((file) => [
      file,
      createHash("md5")
        .update(readFileSync(join(localesDir, file)))
        .digest("hex"),
    ]),
);

export default defineConfig({
  build: {
    outDir: "src/main/resources/javascript/apps",
    emptyOutDir: true,
  },
  css: {
    modules: { generateScopedName: "ci_[local]" },
  },
  define: {
    CONTENT_INTEGRITY_LOCALE_FILES: JSON.stringify(localeFiles),
  },
  plugins: [
    jahiaFederationPlugin({
      exposes: {
        "./init": "./src/javascript/init.js",
      },
    }),
  ],
});
