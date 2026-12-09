import fs from "node:fs";
import { selectCliRuntimeExternalDependencies as pick } from "../scripts/lib/cli-external-packages.ts";

const outFile = process.argv[2];

function readCatalog() {
  const cat = {};
  if (fs.existsSync("pnpm-workspace.yaml")) {
    let inside = false;
    for (const line of fs.readFileSync("pnpm-workspace.yaml", "utf8").split(/\r?\n/)) {
      if (/^catalog:\s*$/.test(line)) {
        inside = true;
        continue;
      }
      if (!inside) continue;
      if (/^[^\s#]/.test(line)) break;
      const m = line.match(/^\s+["']?([^"':]+)["']?:\s*["']?([^"'#\s]+)["']?\s*(?:#.*)?$/);
      if (m) cat[m[1]] = m[2];
    }
  }
  const root = JSON.parse(fs.readFileSync("package.json", "utf8"));
  const extra = root.pnpm?.catalog ?? root.workspaces?.catalog ?? root.catalog ?? {};
  return { ...extra, ...cat };
}

const catalog = readCatalog();
const s = JSON.parse(fs.readFileSync("apps/server/package.json", "utf8"));
const skip = [
  /^ffi-rs$/, /^koffi$/, /^@ff-labs\//, /^transcribe-cpp$/, /^@transcribe-cpp\//,
  /^@koromix\//, /^@yuuang\//, /^@napi-rs\/keyring$/, /^@clerk\//, /^@cursor\/sdk$/,
];

const deps = {};
for (const [name, ver] of Object.entries(pick(s.dependencies))) {
  if (skip.some((r) => r.test(name))) continue;
  let v = String(ver);
  if (v.startsWith("catalog:")) {
    const key = v.slice("catalog:".length);
    if (key && key !== "default") throw new Error(`named catalog not supported: ${name} -> ${v}`);
    v = catalog[name];
    if (!v) throw new Error(`catalog version not found for ${name}`);
  }
  if (v.startsWith("workspace:")) throw new Error(`workspace dependency left in bundle: ${name}`);
  deps[name] = v;
}

fs.writeFileSync(
  outFile,
  JSON.stringify(
    { name: "t3-termux", private: true, type: "module", version: s.version, dependencies: deps },
    null,
    2,
  ),
);
console.log("deps kept:", JSON.stringify(deps));
