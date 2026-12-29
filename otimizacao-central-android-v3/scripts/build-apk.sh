#!/usr/bin/env bash
# ==============================================================================
# Build Script — APM888 Launcher v3 (APK Nativo Ultra-Leve para Android 9)
# Compila, empacota, alinha (zipalign) e assina (apksigner) sem Gradle bloat.
# ==============================================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="${ROOT_DIR}/app"
BUILD_DIR="${ROOT_DIR}/build"
DIST_DIR="${ROOT_DIR}/dist"

JAVA_HOME="${JAVA_HOME:-/tmp/android-toolchain/jdk/Contents/Home}"
ANDROID_SDK="${ANDROID_SDK_ROOT:-/tmp/android-toolchain/sdk}"
BUILD_TOOLS="${ANDROID_SDK}/build-tools/34.0.0"
ANDROID_JAR="${ANDROID_SDK}/platforms/android-28/android.jar"

JAVAC="${JAVA_HOME}/bin/javac"
KEYTOOL="${JAVA_HOME}/bin/keytool"
AAPT2="${BUILD_TOOLS}/aapt2"
D8="${BUILD_TOOLS}/d8"
ZIPALIGN="${BUILD_TOOLS}/zipalign"
APKSIGNER="${BUILD_TOOLS}/apksigner"

export JAVA_HOME
export PATH="${JAVA_HOME}/bin:${PATH}"

rm -rf "${BUILD_DIR}"
mkdir -p "${BUILD_DIR}/gen" "${BUILD_DIR}/obj" "${BUILD_DIR}/dex" "${BUILD_DIR}/res_compiled" "${DIST_DIR}"

echo "[1/6] Compilando recursos Android (aapt2 compile)..."
"${AAPT2}" compile --dir "${APP_DIR}/src/main/res" -o "${BUILD_DIR}/res_compiled/resources.zip"

echo "[2/6] Linkando recursos e gerando R.java (aapt2 link)..."
"${AAPT2}" link \
  -o "${BUILD_DIR}/unsigned-unaligned.apk" \
  -I "${ANDROID_JAR}" \
  --manifest "${APP_DIR}/src/main/AndroidManifest.xml" \
  --java "${BUILD_DIR}/gen" \
  --min-sdk-version 24 \
  --target-sdk-version 28 \
  "${BUILD_DIR}/res_compiled/resources.zip"

echo "[3/6] Compilando Java nativo (javac --release 8)..."
find "${APP_DIR}/src/main/java" "${BUILD_DIR}/gen" -name "*.java" > "${BUILD_DIR}/sources.txt"
"${JAVAC}" \
  -source 8 -target 8 -encoding UTF-8 \
  -classpath "${ANDROID_JAR}" \
  -d "${BUILD_DIR}/obj" \
  @"${BUILD_DIR}/sources.txt"

echo "[4/6] Convertendo bytecode para DEX otimizado (d8)..."
find "${BUILD_DIR}/obj" -name "*.class" > "${BUILD_DIR}/classes.txt"
"${D8}" \
  --release \
  --min-api 24 \
  --lib "${ANDROID_JAR}" \
  --output "${BUILD_DIR}/dex" \
  $(cat "${BUILD_DIR}/classes.txt")

echo "[5/6] Empacotando classes.dex e alinhando APK (zipalign)..."
cp "${BUILD_DIR}/unsigned-unaligned.apk" "${BUILD_DIR}/with-dex.apk"
(cd "${BUILD_DIR}/dex" && zip -q -u "${BUILD_DIR}/with-dex.apk" classes.dex)
"${ZIPALIGN}" -f -p 4 "${BUILD_DIR}/with-dex.apk" "${BUILD_DIR}/aligned.apk"

echo "[6/6] Assinando APK (v1 + v2 para compatibilidade total Android 9)..."
KEYSTORE="${ROOT_DIR}/app/apm888-v3-release.keystore"
if [ ! -f "${KEYSTORE}" ]; then
  "${KEYTOOL}" -genkeypair -v \
    -keystore "${KEYSTORE}" \
    -alias apm888v3 \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass apm888v3pass \
    -keypass apm888v3pass \
    -dname "CN=APM888 Launcher v3, OU=Auto, O=APM888, L=BR, ST=BR, C=BR" >/dev/null 2>&1
fi

OUT_APK="${DIST_DIR}/APM888-Launcher-v3.apk"
"${APKSIGNER}" sign \
  --ks "${KEYSTORE}" \
  --ks-key-alias apm888v3 \
  --ks-pass pass:apm888v3pass \
  --key-pass pass:apm888v3pass \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --out "${OUT_APK}" \
  "${BUILD_DIR}/aligned.apk"

"${APKSIGNER}" verify --verbose "${OUT_APK}" >/dev/null
ls -lh "${OUT_APK}"
echo "BUILD CONCLUIDO COM SUCESSO: ${OUT_APK}"
