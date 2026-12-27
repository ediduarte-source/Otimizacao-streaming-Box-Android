@echo off
REM ============================================================================
REM Instalador 100% Automatico — APM888 Otimizacao + Launcher v3 (Windows)
REM Uso:
REM   instalar-v3-apm888.bat                    (USB / ADB ja conectado)
REM   instalar-v3-apm888.bat 192.168.3.111:5555 (Wi-Fi)
REM ============================================================================
setlocal enabledelayedexpansion

set "SCRIPT_DIR=%~dp0"
set "APK_PATH=%SCRIPT_DIR%..\dist\APM888-Launcher-v3.apk"
set "TARGET=%~1"

where adb >nul 2>&1
if errorlevel 1 (
  echo [ERRO] ADB nao encontrado no PATH. Instale Android Platform-Tools.
  pause
  exit /b 1
)

if not exist "%APK_PATH%" (
  echo [ERRO] APK nao encontrado em %APK_PATH%
  pause
  exit /b 1
)

echo ==================================================================
echo   INSTALADOR AUTOMATICO APM888 v3 — Ultra-Leve + Debloat Seguro
echo ==================================================================

set "ADB_OPT="
if not "%TARGET%"=="" (
  echo [1/6] Conectando via Wi-Fi em %TARGET%...
  adb connect %TARGET%
  set "ADB_OPT=-s %TARGET%"
) else (
  echo [1/6] Verificando dispositivo conectado...
  adb devices
)

echo [2/6] Limpeza profunda segura (desativando servicos e apps desnecessarios)...
for %%P in (
  com.android.musicfx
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
  com.qualcomm.qti.qms.service.telemetry
  com.qualcomm.qti.perfdump
  com.qualcomm.qti.poweroffalarm
  com.qualcomm.wfd.service
  com.qualcomm.embms
  com.google.android.feedback
  com.google.android.videos
  com.google.android.music
  com.google.android.apps.docs
  com.google.android.apps.photos
  com.dudu.autoui
  com.uptodown
  com.estrongs.android.pop
  com.otimizador.central
  app.ladb.connect
  app.remote.adb
  com.ublox.ucenter
) do (
  adb %ADB_OPT% shell pm disable-user --user 0 %%P >nul 2>&1
  adb %ADB_OPT% shell am force-stop %%P >nul 2>&1
)

echo [3/6] Instalando APM888 Launcher v3...
adb %ADB_OPT% push "%APK_PATH%" /data/local/tmp/apm888-v3.apk
adb %ADB_OPT% shell "pm install -r -g /data/local/tmp/apm888-v3.apk && rm -f /data/local/tmp/apm888-v3.apk"

echo [4/6] Ativando capa do album, Overlay da Dock, Freeform Real e Home padrao...
adb %ADB_OPT% shell cmd notification allow_listener com.apm888.launcher.v3/com.apm888.launcher.v3.MediaBridgeService >nul 2>&1
adb %ADB_OPT% shell cmd appops set com.apm888.launcher.v3 SYSTEM_ALERT_WINDOW allow >nul 2>&1
adb %ADB_OPT% shell wm overscan reset >nul 2>&1
adb %ADB_OPT% shell settings put global enable_freeform_support 1 >nul 2>&1
adb %ADB_OPT% shell settings put global force_resizable_activities 1 >nul 2>&1
adb %ADB_OPT% shell settings put global hidden_api_policy_p_apps 1 >nul 2>&1
adb %ADB_OPT% shell settings put global hidden_api_policy_pre_p_apps 1 >nul 2>&1
adb %ADB_OPT% shell settings put global policy_control "immersive.full=*" >nul 2>&1
adb %ADB_OPT% shell settings put secure enabled_accessibility_services "com.tinker.core/com.tinker.core.misc.accessibility.AccessibilityHookerService:com.apm888.launcher.v3/com.apm888.launcher.v3.RadarDismissService" >nul 2>&1
adb %ADB_OPT% shell settings put secure accessibility_enabled 1 >nul 2>&1
adb %ADB_OPT% shell cmd package set-home-activity com.apm888.launcher.v3/.MainActivity

echo [5/6] Protegendo apps essenciais e ajustando velocidade 0.5x...
for %%P in (com.apm888.launcher.v3 com.waze com.vialsoft.radarbot_free com.vialsoft.radarbot com.apple.android.music com.amazon.mp3 com.google.android.youtube) do (
  adb %ADB_OPT% shell dumpsys deviceidle whitelist +%%P >nul 2>&1
  adb %ADB_OPT% shell cmd appops set %%P RUN_IN_BACKGROUND allow >nul 2>&1
  adb %ADB_OPT% shell cmd appops set %%P RUN_ANY_IN_BACKGROUND allow >nul 2>&1
  adb %ADB_OPT% shell cmd appops set %%P WAKE_LOCK allow >nul 2>&1
)
adb %ADB_OPT% shell cmd appops set com.vialsoft.radarbot_free SYSTEM_ALERT_WINDOW allow >nul 2>&1
adb %ADB_OPT% shell cmd appops set com.vialsoft.radarbot SYSTEM_ALERT_WINDOW allow >nul 2>&1
adb %ADB_OPT% shell settings put global window_animation_scale 0.5
adb %ADB_OPT% shell settings put global transition_animation_scale 0.5
adb %ADB_OPT% shell settings put global animator_duration_scale 0.5
adb %ADB_OPT% shell settings put global adaptive_battery_management_enabled 0
adb %ADB_OPT% shell settings put global wifi_scan_always_enabled 0
adb %ADB_OPT% shell settings put global ble_scan_always_enabled 0
adb %ADB_OPT% shell settings put global wifi_sleep_policy 2
adb %ADB_OPT% shell bmgr enable false >nul 2>&1
adb %ADB_OPT% shell pm trim-caches 1G >nul 2>&1
adb %ADB_OPT% shell cmd package compile -m speed-profile -f com.apm888.launcher.v3 >nul 2>&1

echo [6/6] Abrindo APM888 Launcher v3 na tela...
adb %ADB_OPT% shell am start -a android.intent.action.MAIN -c android.intent.category.HOME com.apm888.launcher.v3/.MainActivity

echo ==================================================================
echo   CONCLUIDO! Reinicie a APM888 para o boot subir 100%% limpo.
echo ==================================================================
pause
