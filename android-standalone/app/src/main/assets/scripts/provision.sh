#!/bin/sh
set -e
export HOME=/root
IN=/sdcard/A-Projects/T3CodeAndroid/standalone-input
echo "[1/8] Installing system packages..."
apk update
apk add --no-cache bash git python3 nodejs npm icu-data-full build-base linux-headers make curl openssh-client ca-certificates tar gzip xz ripgrep nano
echo "[2/8] Unpacking T3 bundle..."
if [ ! -f "$IN/t3.tar.gz" ]; then
  echo "ERROR: missing $IN/t3.tar.gz"
  exit 1
fi
rm -rf /opt/t3
mkdir -p /opt/t3
tar -xzf "$IN/t3.tar.gz" -C /opt/t3
echo "[3/8] Building node-pty..."
cd /opt/t3/node_modules/node-pty
rm -rf build
if ! npx --yes node-gyp rebuild > /tmp/gyp.log 2>&1; then
  tail -n 15 /tmp/gyp.log
  exit 1
fi
test -f build/Release/pty.node
cd /root
echo "[4/8] Installing Pi..."
if ! npm install -g --ignore-scripts @earendil-works/pi-coding-agent > /tmp/pi.log 2>&1; then
  echo "WARNING: pi install failed:"
  tail -n 5 /tmp/pi.log
fi
echo "[5/8] Pi config..."
if [ -d "$IN/pi" ]; then
  mkdir -p /root/.pi/agent
  cp -a "$IN/pi/." /root/.pi/agent/
  rm -rf "$IN/pi"
fi

echo "[6/8] Installing OpenCode..."
mkdir -p /usr/local/bin /usr/local/libexec
rm -rf /tmp/oc && mkdir -p /tmp/oc/x
if curl -fL --retry 3 -o /tmp/oc/oc.deb https://github.com/nawa316/opencode-armv7-termux/releases/download/v2.4.1-3/opencode_2.4.1-3_arm.deb &&
  echo "c0060bc90ce0d48b1b2d1b134efe7e2df063c13d599130ca0710b63b4fbe9e79  /tmp/oc/oc.deb" | sha256sum -c &&
  (cd /tmp/oc && ar p oc.deb data.tar.xz | xz -d | tar -x -C x) &&
  rm -rf /opt/opencode && mkdir -p /opt/opencode &&
  cp -r /tmp/oc/x/data/data/com.termux/files/usr/lib/opencode/. /opt/opencode/
then
  rm -rf /opt/opencode/assets/@opentui/core-android-arm
  KEY=$(grep -ohs 'nvapi-[A-Za-z0-9_-]*' /root/.pi/agent/models.json /root/.pi/agent/auth.json | head -n 1 || true)
  if [ -n "$KEY" ]; then
    (umask 077; printf "export NVIDIA_API_KEY='%s'\n" "$KEY" > /opt/opencode/env)
  fi
  cat > /usr/local/bin/opencode <<'OCEOF'
#!/bin/sh
# T3 kills a slow --version probe after 10s, so answer it without starting node.
if [ "$#" -eq 1 ] && [ "$1" = "--version" ]; then
  echo "opencode v2.4.1"
  exit 0
fi
[ -r /opt/opencode/env ] && . /opt/opencode/env
export NODE_COMPILE_CACHE=/root/.cache/node-compile
export OPENCODE_DISABLE_FILEWATCHER=1
export OPENCODE_DISABLE_FFF=1
export OPENCODE_DISABLE_AUTOUPDATE=1
exec node --max-old-space-size=512 --disable-warning=ExperimentalWarning /opt/opencode/opencode.mjs "$@"
OCEOF
  chmod 755 /usr/local/bin/opencode
else
  echo "WARNING: opencode install failed"
fi
rm -rf /tmp/oc

echo "[7/8] Installing GitHub CLI..."
rm -rf /tmp/gh && mkdir -p /tmp/gh
if curl -fL --retry 3 -o /tmp/gh/gh.tar.gz https://github.com/cli/cli/releases/download/v2.63.2/gh_2.63.2_linux_armv6.tar.gz &&
  echo "483c64a4502a56eee1be592e50e6a6ae41663a2f0471c2187dc550c6a3f63696  /tmp/gh/gh.tar.gz" | sha256sum -c &&
  tar -xzf /tmp/gh/gh.tar.gz -C /tmp/gh &&
  cp /tmp/gh/gh_2.63.2_linux_armv6/bin/gh /usr/local/libexec/gh-real
then
  chmod 755 /usr/local/libexec/gh-real
  cat > /usr/local/bin/gh <<'GHEOF'
#!/bin/sh
# T3 shim: gh < 2.81 lacks `auth status --json`; answer it from the text output, pass everything else through.
if [ "$1" = "auth" ] && [ "$2" = "status" ]; then
  case " $* " in
    *" --json "*|*" --json="*) exec node /usr/local/libexec/gh-auth-json.mjs "$@" ;;
  esac
fi
exec /usr/local/libexec/gh-real "$@"
GHEOF
  cat > /usr/local/libexec/gh-auth-json.mjs <<'JSEOF'
import { spawnSync } from "node:child_process";
const args = process.argv.slice(2);
const rest = [];
for (let i = 2; i < args.length; i++) {
  if (args[i] === "--json") { i++; continue; }
  if (args[i].startsWith("--json=")) continue;
  rest.push(args[i]);
}
const r = spawnSync("/usr/local/libexec/gh-real", ["auth", "status", ...rest], { encoding: "utf8", env: process.env });
const text = `${r.stdout || ""}\n${r.stderr || ""}`;
const hosts = {};
let entry = null;
for (const raw of text.split("\n")) {
  const line = raw.replace(/\r/g, "");
  const m = line.match(/^\s*\S+\s+(Logged in to|Failed to log in to)\s+(\S+)\s+account\s+(\S+)\s+\(([^)]*)\)/);
  if (m) {
    const host = m[2].toLowerCase();
    const src = m[4];
    entry = {
      state: m[1] === "Logged in to" ? "success" : "error",
      active: false,
      host,
      login: m[3],
      tokenSource: /^(GH|GITHUB)_(ENTERPRISE_)?TOKEN$/.test(src) ? src : "oauth_token",
    };
    (hosts[host] ||= []).push(entry);
    continue;
  }
  if (!entry) continue;
  const a = line.match(/Active account:\s*(true|false)/);
  if (a) { entry.active = a[1] === "true"; continue; }
  const d = line.match(/^\s*-\s+(.+)$/);
  if (d && entry.state === "error" && !/^(Git operations protocol|Token|Token scopes)/.test(d[1]) && !entry.error) {
    entry.error = d[1].trim();
  }
}
process.stdout.write(JSON.stringify({ hosts }) + "\n");
JSEOF
  chmod 755 /usr/local/bin/gh
else
  echo "WARNING: gh install failed"
fi
rm -rf /tmp/gh

echo "[8/8] Done."
touch /root/.provisioned
