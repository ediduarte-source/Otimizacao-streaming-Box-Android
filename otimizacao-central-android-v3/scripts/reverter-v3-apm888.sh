#!/usr/bin/env bash
# ==============================================================================
# Reversão Total — APM888 v3 (Restaura pacotes desativados e Launcher3 original)
# ==============================================================================
set -euo pipefail

TARGET="${1:-}"
if command -v adb >/dev/null 2>&1; then
  ADB="adb"
elif [ -x "/tmp/platform-tools/adb" ]; then
  ADB="/tmp/platform-tools/adb"
else
  echo "[ERRO] ADB não encontrado."
  exit 1
fi

if [ -n "${TARGET}" ]; then
  "${ADB}" connect "${TARGET}"
  ADB_CMD=("${ADB}" -s "${TARGET}")
else
  ADB_CMD=("${ADB}")
fi

echo "Restaurando pacotes desativados..."
for pkg in \
  com.android.musicfx \
  com.android.printspooler \
  com.android.bips \
  com.android.printservice.recommendation \
  com.android.wallpaper.livepicker \
  com.android.dreams.basic \
  com.android.dreams.phototable \
  com.android.egg \
  com.android.protips \
  com.android.traceur \
  com.android.apps.tag \
  com.android.bookmarkprovider \
  com.android.quicksearchbox \
  com.android.calllogbackup \
  com.android.wallpaperbackup \
  com.android.sharedstoragebackup \
  com.android.exchange \
  com.qualcomm.qti.qms.service.telemetry \
  com.qualcomm.qti.perfdump \
  com.qualcomm.qti.poweroffalarm \
  com.qualcomm.wfd.service \
  com.qualcomm.embms \
  com.google.android.feedback \
  com.google.android.videos \
  com.google.android.music \
  com.google.android.apps.docs \
  com.google.android.apps.photos \
  com.dudu.autoui \
  com.uptodown \
  com.estrongs.android.pop \
  com.otimizador.central \
  app.ladb.connect \
  app.remote.adb \
  com.ublox.ucenter; do
  "${ADB_CMD[@]}" shell pm enable "${pkg}" >/dev/null 2>&1 || true
done

echo "Restaurando Launcher original (com.android.launcher3) e ajustes de fábrica..."
"${ADB_CMD[@]}" shell cmd package set-home-activity com.android.launcher3/.Launcher || true
"${ADB_CMD[@]}" shell settings put global window_animation_scale 1.0
"${ADB_CMD[@]}" shell settings put global transition_animation_scale 1.0
"${ADB_CMD[@]}" shell settings put global animator_duration_scale 1.0
"${ADB_CMD[@]}" shell settings put global adaptive_battery_management_enabled 1
"${ADB_CMD[@]}" shell settings put global wifi_scan_always_enabled 1
"${ADB_CMD[@]}" shell settings put global ble_scan_always_enabled 1
"${ADB_CMD[@]}" shell wm overscan reset >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell settings put global enable_freeform_support 0
"${ADB_CMD[@]}" shell settings put global force_resizable_activities 0
"${ADB_CMD[@]}" shell settings put global policy_control null
"${ADB_CMD[@]}" shell settings put secure enabled_accessibility_services "com.tinker.core/com.tinker.core.misc.accessibility.AccessibilityHookerService"
"${ADB_CMD[@]}" shell settings put secure accessibility_enabled 1
"${ADB_CMD[@]}" shell bmgr enable true >/dev/null 2>&1 || true

# Desfaz o ADB Wi-Fi sempre ligado (limpa a propriedade persistente).
# Por ultimo: reiniciar o adbd derruba a conexao atual.
echo "Removendo ADB Wi-Fi fixo (persist.adb.tcp.port)..."
"${ADB_CMD[@]}" shell setprop persist.adb.tcp.port "" >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell setprop service.adb.tcp.port -1 >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell 'stop adbd; start adbd' >/dev/null 2>&1 || true

echo "Reversão concluída! Reinicie a box."
