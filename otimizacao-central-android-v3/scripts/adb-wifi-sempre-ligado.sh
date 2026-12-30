#!/usr/bin/env bash
# ==============================================================================
# ADB Wi-Fi SEMPRE ligado na box APM888 (Android 9) — aplicar UMA vez.
#
# Grava a propriedade persistente persist.adb.tcp.port=5555. O adbd le essa
# propriedade toda vez que sobe, entao a porta 5555 volta sozinha a cada
# reboot / desligar-ligar, sem ativar nada manualmente.
#
# Uso (com a box acessivel por ADB, USB ou Wi-Fi ja ativo):
#   ./adb-wifi-sempre-ligado.sh                    # dispositivo ja conectado
#   ./adb-wifi-sempre-ligado.sh 100.112.185.79:5555 # conecta antes (ex. Tailscale)
#
# ATENCAO: o script reinicia o adbd no fim para aplicar na hora; a conexao
# ADB atual cai e volta em alguns segundos (reconecte com adb connect).
# Para desfazer: scripts/reverter-v3-apm888.sh limpa a propriedade.
# ==============================================================================
set -euo pipefail

TARGET="${1:-}"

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

if [ -n "${TARGET}" ]; then
  "${ADB}" connect "${TARGET}" || true
  ADB_CMD=("${ADB}" -s "${TARGET}")
else
  ADB_CMD=("${ADB}")
fi

STATE=$("${ADB_CMD[@]}" get-state 2>/dev/null || true)
if [ "${STATE}" != "device" ]; then
  echo "[ERRO] Nenhum dispositivo autorizado (estado: '${STATE}')."
  echo "Ative o ADB Wi-Fi uma ultima vez na box e rode de novo informando o IP:porta."
  exit 1
fi

echo "Antes:  persist.adb.tcp.port='$("${ADB_CMD[@]}" shell getprop persist.adb.tcp.port | tr -d '\r\n')'"

# Propriedade persistente (sobrevive a reboot) + a de sessao, para aplicar ja.
"${ADB_CMD[@]}" shell setprop persist.adb.tcp.port 5555
"${ADB_CMD[@]}" shell setprop service.adb.tcp.port 5555

PERSIST=$("${ADB_CMD[@]}" shell getprop persist.adb.tcp.port | tr -d '\r\n')
echo "Depois: persist.adb.tcp.port='${PERSIST}'"
if [ "${PERSIST}" != "5555" ]; then
  echo "[ERRO] A propriedade nao gravou (SELinux/firmware bloqueou o shell)."
  echo "Nesse caso e preciso root na box; o launcher tenta via su a cada boot."
  exit 1
fi

echo "Reiniciando o adbd para aplicar agora (a conexao ADB vai cair e voltar)..."
"${ADB_CMD[@]}" shell 'stop adbd; start adbd' >/dev/null 2>&1 || true
sleep 3
if [ -n "${TARGET}" ]; then
  "${ADB}" connect "${TARGET}" || true
fi

echo "OK: ADB Wi-Fi fixo na porta 5555, inclusive apos reiniciar/desligar a box."
echo "Teste: desligue e ligue a box e conecte sem ativar nada: adb connect <IP>:5555"
