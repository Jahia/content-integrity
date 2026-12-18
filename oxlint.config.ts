import { createHash } from "node:crypto";
import { mkdir, readFile, writeFile } from "node:fs/promises";

const url = "https://raw.githubusercontent.com/Jahia/jahia-dev/v1.1.0/oxlintrc.json";
const sha256 = "4837fb22a15585c34ede4c957e72defc706b3d90fcfac422f8aadd6793a1ff19";
const cache = new URL(`node_modules/.cache/jahia-dev/${sha256}.json`, import.meta.url);
const digest = (text: string) => createHash("sha256").update(text).digest("hex");

async function load() {
  const cached = await readFile(cache, "utf8").catch(() => "");
  if (digest(cached) === sha256) return JSON.parse(cached);
  const response = await fetch(url);
  if (!response.ok) throw new Error(`${url}: HTTP ${response.status}`);
  const text = await response.text();
  if (digest(text) !== sha256) throw new Error(`${url}: sha256 is ${digest(text)}`);
  await mkdir(new URL(".", cache), { recursive: true });
  await writeFile(cache, text);
  return JSON.parse(text);
}

const shared = await load();

export default {
  extends: [shared],
  env: shared.env,
  globals: shared.globals,
  rules: {},
  overrides: [
    {
      // A chai assertion, such as `expect(x).to.be.true`, is an expression statement
      files: ["tests/cypress/**"],
      rules: { "no-unused-expressions": "off" },
    },
  ],
};
