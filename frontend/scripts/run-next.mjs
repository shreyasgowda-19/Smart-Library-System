import { spawn } from "node:child_process";
import path from "node:path";

const command = process.argv[2] || "dev";
const extraArgs = process.argv.slice(3);
const nextBin = path.resolve("node_modules/next/dist/bin/next");

const args = [nextBin, command];
if (command === "dev" || command === "build") {
  args.push("--webpack");
}
args.push(...extraArgs);

const env = { ...process.env };
if (process.platform === "win32" && !env.NEXT_TEST_WASM_DIR) {
  env.NEXT_TEST_WASM_DIR = path.resolve("node_modules/@next/swc-wasm-nodejs");
}

const child = spawn(process.execPath, args, {
  stdio: "inherit",
  env,
});

child.on("exit", (code) => {
  process.exit(code ?? 0);
});
