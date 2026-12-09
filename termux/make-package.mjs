import fs from "node:fs";
import { selectCliRuntimeExternalDependencies as pick } from "../scripts/lib/cli-external-packages.ts";

const outFile = process.argv[2];
const s = JSON.parse(fs.readFileSync("apps/server/package.json", "utf8"));
const skip = [
  /^ffi-rs$/, /^koffi$/, /^@ff-labs\//, /^transcribe-cpp$/, /^@transcribe-cpp\//,
  /^@koromix\//, /^@yuuang\//, /^@napi-rs\/keyring$/, /^@clerk\//, /^@cursor\/sdk$/,
];
const deps = Object.fromEntries(
  Object.entries(pick(s.dependencies)).filter(([n]) => !skip.some((r) => r.test(n))),
);
fs.writeFileSync(
  outFile,
  JSON.stringify(
    { name: "t3-termux", private: true, type: "module", version: s.version, dependencies: deps },
    null,
    2,
  ),
);
console.log("deps kept:", Object.keys(deps).length);
