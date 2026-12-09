#!/bin/sh
set -e
export HOME=/root
IN=/sdcard/A-Projects/T3CodeAndroid/standalone-input
echo "[1/6] Installing system packages..."
apk update
apk add --no-cache bash git python3 nodejs npm icu-data-full build-base linux-headers make curl openssh-client ca-certificates tar gzip nano
echo "[2/6] Unpacking T3 bundle..."
if [ ! -f "$IN/t3.tar.gz" ]; then
  echo "ERROR: missing $IN/t3.tar.gz"
  exit 1
fi
rm -rf /opt/t3
mkdir -p /opt/t3
tar -xzf "$IN/t3.tar.gz" -C /opt/t3
echo "[3/6] Building node-pty..."
cd /opt/t3/node_modules/node-pty
rm -rf build
if ! npx --yes node-gyp rebuild > /tmp/gyp.log 2>&1; then
  tail -n 15 /tmp/gyp.log
  exit 1
fi
test -f build/Release/pty.node
echo "[4/6] Installing Pi..."
if ! npm install -g --ignore-scripts @earendil-works/pi-coding-agent > /tmp/pi.log 2>&1; then
  echo "WARNING: pi install failed:"
  tail -n 5 /tmp/pi.log
fi
echo "[5/6] Pi config..."
if [ -d "$IN/pi" ]; then
  mkdir -p /root/.pi/agent
  cp -a "$IN/pi/." /root/.pi/agent/
  rm -rf "$IN/pi"
fi
echo "[6/6] Done."
touch /root/.provisioned
