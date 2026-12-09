#!/bin/sh
export HOME=/root
export NODE_OPTIONS="--require /opt/t3/fs-link-shim.cjs"
cd /opt/t3 || exit 1
exec node apps/server/dist/bin.mjs
