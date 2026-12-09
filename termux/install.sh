#!/data/data/com.termux/files/usr/bin/sh
set -e
pkg update -y
pkg install -y nodejs git python make clang openssh
node -v
python -m pip install --quiet setuptools || true
mkdir -p "$HOME/.gyp"
cat > "$HOME/.gyp/include.gypi" <<'EOG'
{'variables':{'android_ndk_path':''}}
EOG
npm install --omit=dev --ignore-scripts
npm rebuild node-pty || echo "node-pty failed: terminals will not work"
cat > start.sh <<'EOS'
#!/data/data/com.termux/files/usr/bin/sh
cd "$(dirname "$0")"
termux-wake-lock 2>/dev/null || true
exec node apps/server/dist/bin.mjs "$@"
EOS
chmod +x start.sh
echo "Done. Start with: ./start.sh"
