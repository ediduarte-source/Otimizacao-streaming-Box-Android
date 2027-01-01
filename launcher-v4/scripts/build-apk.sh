#!/usr/bin/env bash
# ==============================================================================
# Build Script — APM888 Launcher v4 (Android 9, 1024x600, sem Gradle)
# Usa a toolchain irma em ../toolchain (jdk + sdk build-tools 34.0.0,
# plataforma android-28): aapt2 -> javac -source 8 -> d8 -> zipalign ->
# apksigner com o keystore existente app/apm888-v4-release.keystore
# (alias apm888v4; senha local de dev abaixo; keystore fora do git).
# ==============================================================================
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP_DIR="${ROOT_DIR}/app"
BUILD_DIR="${ROOT_DIR}/build"
DIST_DIR="${ROOT_DIR}/dist"
TOOLCHAIN="${ROOT_DIR}/../toolchain"

JAVA_HOME="${JAVA_HOME:-${TOOLCHAIN}/jdk}"
ANDROID_SDK="${ANDROID_SDK_ROOT:-${TOOLCHAIN}/sdk}"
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

for f in "${JAVAC}" "${AAPT2}" "${D8}" "${ZIPALIGN}" "${APKSIGNER}" "${ANDROID_JAR}"; do
  if [ ! -e "${f}" ]; then
    echo "ERRO: nao encontrei ${f} (toolchain em ../toolchain?)" >&2
    exit 1
  fi
done

rm -rf "${BUILD_DIR}"
mkdir -p "${BUILD_DIR}/gen" "${BUILD_DIR}/obj" "${BUILD_DIR}/dex" \
         "${BUILD_DIR}/res_compiled" "${DIST_DIR}"

echo "[1/6] Compilando recursos (aapt2 compile)..."
"${AAPT2}" compile --dir "${APP_DIR}/src/main/res" \
  -o "${BUILD_DIR}/res_compiled/resources.zip"

echo "[2/6] Linkando recursos e gerando R.java (aapt2 link)..."
"${AAPT2}" link \
  -o "${BUILD_DIR}/unsigned-unaligned.apk" \
  -I "${ANDROID_JAR}" \
  --manifest "${APP_DIR}/src/main/AndroidManifest.xml" \
  --java "${BUILD_DIR}/gen" \
  --min-sdk-version 28 \
  --target-sdk-version 28 \
  "${BUILD_DIR}/res_compiled/resources.zip"

echo "[3/6] Compilando Java (javac -source 8)..."
find "${APP_DIR}/src/main/java" "${BUILD_DIR}/gen" -name "*.java" \
  > "${BUILD_DIR}/sources.txt"
"${JAVAC}" \
  -source 8 -target 8 -encoding UTF-8 \
  -classpath "${ANDROID_JAR}" \
  -d "${BUILD_DIR}/obj" \
  @"${BUILD_DIR}/sources.txt"

echo "[4/6] Convertendo para DEX (d8)..."
find "${BUILD_DIR}/obj" -name "*.class" > "${BUILD_DIR}/classes.txt"
"${D8}" \
  --release \
  --min-api 28 \
  --lib "${ANDROID_JAR}" \
  --output "${BUILD_DIR}/dex" \
  $(cat "${BUILD_DIR}/classes.txt")

echo "[5/6] Empacotando classes.dex e alinhando (zipalign)..."
cp "${BUILD_DIR}/unsigned-unaligned.apk" "${BUILD_DIR}/with-dex.apk"
(cd "${BUILD_DIR}/dex" && zip -q -u "${BUILD_DIR}/with-dex.apk" classes.dex)
"${ZIPALIGN}" -f -p 4 "${BUILD_DIR}/with-dex.apk" "${BUILD_DIR}/aligned.apk"

echo "[6/6] Assinando (apksigner v1+v2, keystore existente)..."
KEYSTORE="${APP_DIR}/apm888-v4-release.keystore"
KEYSTORE_PASS="apm888v4pass"
if [ ! -f "${KEYSTORE}" ]; then
  echo "Keystore nao existe, gerando um novo (dev)..."
  "${KEYTOOL}" -genkeypair -v \
    -keystore "${KEYSTORE}" \
    -alias apm888v4 \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "${KEYSTORE_PASS}" \
    -keypass "${KEYSTORE_PASS}" \
    -dname "CN=APM888 Launcher v4, OU=Auto, O=APM888, L=BR, ST=BR, C=BR" \
    >/dev/null 2>&1
fi

OUT_APK="${DIST_DIR}/APM888-Launcher-v4.apk"
"${APKSIGNER}" sign \
  --ks "${KEYSTORE}" \
  --ks-key-alias apm888v4 \
  --ks-pass "pass:${KEYSTORE_PASS}" \
  --key-pass "pass:${KEYSTORE_PASS}" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --out "${OUT_APK}" \
  "${BUILD_DIR}/aligned.apk"

"${APKSIGNER}" verify --verbose "${OUT_APK}" >/dev/null
ls -lh "${OUT_APK}"
echo "BUILD OK: ${OUT_APK}"
