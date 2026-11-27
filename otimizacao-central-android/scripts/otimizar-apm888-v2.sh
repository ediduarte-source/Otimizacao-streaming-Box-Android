#!/usr/bin/env bash
# ==============================================================================
# Otimização Streaming Box APM888 (v2) — Linux / macOS (ADB)
# Hardware: APM888 | 4GB RAM | Android 9 | Tela 7" | Chip Claro 4G
# Apps foco: Waze + RadarBot + Apple Music + YouTube Premium
# ==============================================================================

set -euo pipefail

echo "============================================================"
echo "  OTIMIZACAO APM888 (v2) — Streaming Box Android 9 (4GB)"
echo "============================================================"

if ! command -v adb >/dev/null 2>&1; then
  echo "[ERRO] ADB nao encontrado no PATH. Instale android-tools-adb."
  exit 1
fi

echo "[1/6] Verificando dispositivo conectado..."
adb devices

echo "[2/6] Acelerando animacoes de interface (0.5x para fluidez em 7\")..."
adb shell settings put global window_animation_scale 0.5
adb shell settings put global transition_animation_scale 0.5
adb shell settings put global animator_duration_scale 0.5

echo "[3/6] Protegendo Waze, RadarBot, Apple Music e YouTube contra kill de RAM/Bateria..."
for pkg in \
  com.waze \
  com.vialsoft.radarbot_free \
  com.vialsoft.radarbot \
  com.apple.android.music \
  com.google.android.youtube; do
  if adb shell pm list packages | grep -q "package:${pkg}$"; then
    echo "  -> Whitelist bateria: ${pkg}"
    adb shell dumpsys deviceidle whitelist +"${pkg}" >/dev/null 2>&1 || true
    adb shell cmd appops set "${pkg}" RUN_IN_BACKGROUND allow >/dev/null 2>&1 || true
    adb shell cmd appops set "${pkg}" RUN_ANY_IN_BACKGROUND allow >/dev/null 2>&1 || true
  fi
done

echo "[4/6] Permitindo overlay (janela flutuante) para RadarBot sobre o Waze..."
for pkg in com.vialsoft.radarbot_free com.vialsoft.radarbot; do
  if adb shell pm list packages | grep -q "package:${pkg}$"; then
    adb shell cmd appops set "${pkg}" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 || true
  fi
done

echo "[5/6] Debloat seguro (desativando apenas servicos inuteis em carro)..."
# Nota: usa disable-user (reversivel com 'pm enable') para evitar qualquer risco de brick
BLOAT_PKGS=(
  com.android.printspooler
  com.android.bips
  com.android.wallpaper.livepicker
  com.android.dreams.basic
  com.android.dreams.phototable
  com.google.android.feedback
  com.google.android.videos
  com.google.android.music
  com.google.android.apps.docs
  com.google.android.apps.photos
  com.android.musicfx
)

for pkg in "${BLOAT_PKGS[@]}"; do
  if adb shell pm list packages | grep -q "package:${pkg}$"; then
    echo "  -> Desativando: ${pkg}"
    adb shell pm disable-user --user 0 "${pkg}" >/dev/null 2>&1 || true
  fi
done
# Nota: com.android.musicfx desativado propositalmente pois o equalizador usado e o da central do carro.

echo "[6/6] Otimizando cache e limpando processos ociosos..."
adb shell pm trim-caches 512M >/dev/null 2>&1 || true

echo "============================================================"
echo "  CONCLUIDO! Reinicie a APM888 para aplicar todos os ajustes."
echo "============================================================"
