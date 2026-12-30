#!/usr/bin/env bash
# ==============================================================================
# Instalador 100% Automático — APM888 Otimização + Launcher v3 (macOS / Linux)
# Ao instalar, remove/desativa (de forma reversível) tudo que não é necessário
# na box para deixá-la ultra-leve e rápida, instala a APM888 Launcher v3,
# ativa capa real do Apple Music, protege Waze+RadarBot e define Home padrão.
#
# Uso:
#   ./instalar-v3-apm888.sh                    # Usa dispositivo USB ou ADB ativo
#   ./instalar-v3-apm888.sh 192.168.3.111:5555 # Conecta via Wi-Fi automaticamente
# ==============================================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK_PATH="${ROOT_DIR}/dist/APM888-Launcher-v3.apk"
TARGET="${1:-}"

# Localiza ADB automaticamente
if command -v adb >/dev/null 2>&1; then
  ADB="adb"
elif [ -x "/tmp/platform-tools/adb" ]; then
  ADB="/tmp/platform-tools/adb"
elif [ -x "${HOME}/Library/Android/sdk/platform-tools/adb" ]; then
  ADB="${HOME}/Library/Android/sdk/platform-tools/adb"
else
  echo "[ERRO] ADB não encontrado. Instale android-platform-tools ou informe ADB no PATH."
  exit 1
fi

if [ ! -f "${APK_PATH}" ]; then
  echo "[ERRO] APK não encontrado em ${APK_PATH}. Execute scripts/build-apk.sh primeiro."
  exit 1
fi

echo "=================================================================="
echo "  INSTALADOR AUTOMÁTICO APM888 v3 — Ultra-Leve + Debloat Seguro"
echo "=================================================================="

if [ -n "${TARGET}" ]; then
  echo "[1/8] Conectando via ADB Wi-Fi em ${TARGET}..."
  "${ADB}" connect "${TARGET}"
  ADB_CMD=("${ADB}" -s "${TARGET}")
else
  echo "[1/8] Verificando dispositivo conectado..."
  "${ADB}" devices -l
  ADB_CMD=("${ADB}")
fi

STATE=$("${ADB_CMD[@]}" get-state 2>/dev/null || true)
if [ "${STATE}" != "device" ]; then
  echo "[ERRO] Nenhum dispositivo autorizado encontrado (estado: '${STATE}')."
  echo "Dica: informe o IP da box: ./instalar-v3-apm888.sh 192.168.3.111:5555"
  exit 1
fi

echo "[2/8] Salvando backup automático do estado atual..."
BACKUP_FILE="${ROOT_DIR}/backup-antes-v3-$(date +%Y%m%d-%H%M%S).txt"
"${ADB_CMD[@]}" shell '
  echo "=== RAM ANTES ==="
  free -m
  echo "=== HOME ANTES ==="
  cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN
  echo "=== DESATIVADOS ANTES ==="
  pm list packages -d | sort
' > "${BACKUP_FILE}"
echo "  -> Backup salvo em: ${BACKUP_FILE}"

echo "[3/8] Limpeza profunda segura (desativando tudo que não é necessário na box)..."
# 100% reversivel via scripts/reverter-v3-apm888.sh
# Preserva: Waze, RadarBot, Apple Music, YouTube, ZLink/CarPlay, Play Store,
#           4G Claro, GPS, Bluetooth, ApplePie/Tinker middleware, Chrome/WebView e Launcher3.
DEBLOAT_PKGS=(
  # Equalizador interno da box (mantem audio flat para equalizar na central do carro)
  com.android.musicfx
  # Servicos de impressao, protetores de tela, wallpapers animados e extras AOSP
  com.android.printspooler
  com.android.bips
  com.android.printservice.recommendation
  com.android.wallpaper.livepicker
  com.android.dreams.basic
  com.android.dreams.phototable
  com.android.egg
  com.android.protips
  com.android.traceur
  com.android.apps.tag
  com.android.bookmarkprovider
  com.android.quicksearchbox
  com.android.calllogbackup
  com.android.wallpaperbackup
  com.android.sharedstoragebackup
  com.android.exchange
  # Telemetria / debug / recursos sem uso automotivo da Qualcomm
  com.qualcomm.qti.qms.service.telemetry
  com.qualcomm.qti.perfdump
  com.qualcomm.qti.poweroffalarm
  com.qualcomm.wfd.service
  com.qualcomm.embms
  # Google bloatware nao automotivo
  com.google.android.feedback
  com.google.android.videos
  com.google.android.music
  com.google.android.apps.docs
  com.google.android.apps.photos
  # Launchers pesadas anteriores e apps extras pesados em segundo plano
  com.dudu.autoui
  com.uptodown
  com.estrongs.android.pop
  com.otimizador.central
  app.ladb.connect
  app.remote.adb
  com.ublox.ucenter
)

for pkg in "${DEBLOAT_PKGS[@]}"; do
  if "${ADB_CMD[@]}" shell pm list packages | grep -q "^package:${pkg}$"; then
    "${ADB_CMD[@]}" shell pm disable-user --user 0 "${pkg}" >/dev/null 2>&1 || true
    "${ADB_CMD[@]}" shell am force-stop "${pkg}" >/dev/null 2>&1 || true
    echo "  -> Desativado (reversível): ${pkg}"
  fi
done

echo "[4/8] Instalando APM888 Launcher v3 ultra-leve..."
"${ADB_CMD[@]}" push "${APK_PATH}" /data/local/tmp/apm888-v3.apk
"${ADB_CMD[@]}" shell 'pm install -r -g /data/local/tmp/apm888-v3.apk && rm -f /data/local/tmp/apm888-v3.apk'

echo "[5/8] Ativando capa real do Apple Music, Overlay da Dock, Freeform Real (windowingMode 5) e Home padrão..."
"${ADB_CMD[@]}" shell cmd notification allow_listener com.apm888.launcher.v3/com.apm888.launcher.v3.MediaBridgeService >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell cmd appops set com.apm888.launcher.v3 SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell wm overscan reset >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell settings put global enable_freeform_support 1 >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell settings put global force_resizable_activities 1 >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell settings put global hidden_api_policy_p_apps 1 >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell settings put global hidden_api_policy_pre_p_apps 1 >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell settings put global policy_control "immersive.full=*" >/dev/null 2>&1 || true
CUR_A11Y=$("${ADB_CMD[@]}" shell settings get secure enabled_accessibility_services | tr -d '\r\n')
OUR_A11Y="com.apm888.launcher.v3/com.apm888.launcher.v3.RadarDismissService"
if [ -z "${CUR_A11Y}" ] || [ "${CUR_A11Y}" = "null" ]; then
  NEW_A11Y="${OUR_A11Y}"
elif echo "${CUR_A11Y}" | grep -q "${OUR_A11Y}"; then
  NEW_A11Y="${CUR_A11Y}"
else
  NEW_A11Y="${CUR_A11Y}:${OUR_A11Y}"
fi
"${ADB_CMD[@]}" shell settings put secure enabled_accessibility_services "${NEW_A11Y}" >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell settings put secure accessibility_enabled 1 >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell cmd package set-home-activity com.apm888.launcher.v3/.MainActivity

echo "[6/8] Protegendo Launcher v3, Waze, RadarBot, Apple Music e YouTube contra kill de RAM..."
for pkg in \
  com.apm888.launcher.v3 \
  com.waze \
  com.vialsoft.radarbot_free \
  com.vialsoft.radarbot \
  com.apple.android.music \
  com.amazon.mp3 \
  com.google.android.youtube; do
  if "${ADB_CMD[@]}" shell pm list packages | grep -q "^package:${pkg}$"; then
    "${ADB_CMD[@]}" shell dumpsys deviceidle whitelist +"${pkg}" >/dev/null 2>&1 || true
    "${ADB_CMD[@]}" shell cmd appops set "${pkg}" RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
    "${ADB_CMD[@]}" shell cmd appops set "${pkg}" RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true
    "${ADB_CMD[@]}" shell cmd appops set "${pkg}" WAKE_LOCK allow >/dev/null 2>&1 || true
    "${ADB_CMD[@]}" shell am set-standby-bucket "${pkg}" active >/dev/null 2>&1 || true
    echo "  -> Protegido: ${pkg}"
  fi
done

# Overlay + GPS para RadarBot sobre Waze
for pkg in com.vialsoft.radarbot_free com.vialsoft.radarbot; do
  if "${ADB_CMD[@]}" shell pm list packages | grep -q "^package:${pkg}$"; then
    "${ADB_CMD[@]}" shell cmd appops set "${pkg}" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 || true
    "${ADB_CMD[@]}" shell cmd appops set "${pkg}" FINE_LOCATION allow >/dev/null 2>&1 || true
  fi
done

echo "[7/8] Aplicando ajustes automotivos de velocidade (0.5x, CPU, Wi-Fi/BLE, cache, ART)..."
"${ADB_CMD[@]}" shell '
  settings put global window_animation_scale 0.5
  settings put global transition_animation_scale 0.5
  settings put global animator_duration_scale 0.5
  settings put global adaptive_battery_management_enabled 0
  settings put global wifi_scan_always_enabled 0
  settings put global ble_scan_always_enabled 0
  settings put global wifi_sleep_policy 2
  bmgr enable false 2>/dev/null || true
  pm trim-caches 1G 2>/dev/null || true
  cmd package compile -m speed-profile -f com.apm888.launcher.v3 >/dev/null 2>&1 || true
'

echo "[8/8] Abrindo APM888 Launcher v3 na tela e validando RAM..."
"${ADB_CMD[@]}" shell am start -a android.intent.action.MAIN -c android.intent.category.HOME com.apm888.launcher.v3/.MainActivity >/dev/null
"${ADB_CMD[@]}" shell free -m

# ADB Wi-Fi sempre ligado (inclusive apos reboot): propriedade persistente
# que o adbd le ao subir. Fica por ULTIMO porque reiniciar o adbd derruba
# a conexao atual. O launcher (AdbWifiKeeper) reforca a cada boot.
echo "[extra] Fixando ADB Wi-Fi na porta 5555 (persistente entre reboots)..."
"${ADB_CMD[@]}" shell setprop persist.adb.tcp.port 5555 >/dev/null 2>&1 || true
"${ADB_CMD[@]}" shell setprop service.adb.tcp.port 5555 >/dev/null 2>&1 || true
PERSIST_ADB=$("${ADB_CMD[@]}" shell getprop persist.adb.tcp.port 2>/dev/null | tr -d '\r\n' || true)
if [ "${PERSIST_ADB}" = "5555" ]; then
  echo "  -> persist.adb.tcp.port=5555 gravado; reiniciando adbd para aplicar."
  "${ADB_CMD[@]}" shell 'stop adbd; start adbd' >/dev/null 2>&1 || true
else
  echo "  -> [aviso] persist.adb.tcp.port nao gravou ('${PERSIST_ADB}');"
  echo "     firmware pode exigir root. O launcher tenta via su a cada boot."
fi

echo "=================================================================="
echo "  APM888 LAUNCHER v3 INSTALADA E BOX OTIMIZADA COM SUCESSO!"
echo "  Dica: reinicie a box uma vez para o boot subir 100% limpo."
echo "=================================================================="
