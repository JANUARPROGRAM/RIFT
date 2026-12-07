#!/bin/sh
# Uji integrasi klien RFB RIFT terhadap server VNC nyata (TigerVNC Xvnc) pada loopback.
# Kebutuhan: bash, Xvnc, vncpasswd, xsetroot, kotlinc, JUnit (lihat tools/jvm-check.sh).
set -eu
cd "$(dirname "$0")/.."

DISPLAY_NUM=${DISPLAY_NUM:-77}
PORT=${PORT:-$((5900 + DISPLAY_NUM))}
PASSWORD=${PASSWORD:-Rift1234}
WIDTH=${WIDTH:-640}
HEIGHT=${HEIGHT:-480}
RGB=${RGB:-ff0000}

TMP=$(mktemp -d)
XVNC_PID=""
cleanup() { [ -n "$XVNC_PID" ] && kill "$XVNC_PID" 2>/dev/null || true; rm -rf "$TMP"; }
trap cleanup EXIT INT TERM

printf '%s\n' "$PASSWORD" | vncpasswd -f > "$TMP/passwd"
chmod 600 "$TMP/passwd"

# Hanya melayani loopback; tidak membuka port ke jaringan.
Xvnc ":$DISPLAY_NUM" -geometry "${WIDTH}x${HEIGHT}" -depth 24 -rfbport "$PORT" \
  -rfbauth "$TMP/passwd" -SecurityTypes VncAuth -interface 127.0.0.1 -ac \
  > "$TMP/xvnc.log" 2>&1 &
XVNC_PID=$!

i=0
until bash -c "exec 3<>/dev/tcp/127.0.0.1/$PORT" 2>/dev/null; do
  i=$((i + 1)); [ "$i" -gt 50 ] && { echo "Xvnc tidak siap:"; cat "$TMP/xvnc.log"; exit 1; }
  sleep 0.2
done
DISPLAY=":$DISPLAY_NUM" xsetroot -solid "#$RGB"

export RIFT_VNC_PORT="$PORT" RIFT_VNC_PASSWORD="$PASSWORD" \
       RIFT_VNC_WIDTH="$WIDTH" RIFT_VNC_HEIGHT="$HEIGHT" RIFT_VNC_RGB="$RGB"
sh tools/jvm-check.sh
