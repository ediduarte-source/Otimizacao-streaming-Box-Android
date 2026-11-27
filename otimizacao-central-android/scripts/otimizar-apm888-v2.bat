@echo off
chcp 65001 >nul
echo ============================================================
echo   OTIMIZACAO APM888 (v2) - Streaming Box Android 9 (4GB)
echo   Foco: Waze + RadarBot + Apple Music + YouTube Premium
echo ============================================================

where adb >nul 2>&1
if %ERRORLEVEL% NEQ 0 (
    echo [ERRO] ADB nao encontrado. Instale o Android Platform Tools.
    pause
    exit /b 1
)

echo [1/6] Verificando dispositivo conectado...
adb devices

echo [2/6] Acelerando animacoes de interface (0.5x)...
adb shell settings put global window_animation_scale 0.5
adb shell settings put global transition_animation_scale 0.5
adb shell settings put global animator_duration_scale 0.5

echo [3/6] Protegendo Waze, RadarBot, Apple Music e YouTube contra kill de bateria/RAM...
for %%P in (com.waze com.vialsoft.radarbot_free com.vialsoft.radarbot com.apple.android.music com.google.android.youtube) do (
    adb shell dumpsys deviceidle whitelist +%%P >nul 2>&1
    adb shell cmd appops set %%P RUN_IN_BACKGROUND allow >nul 2>&1
    adb shell cmd appops set %%P RUN_ANY_IN_BACKGROUND allow >nul 2>&1
)

echo [4/6] Habilitando sobreposicao (overlay) do RadarBot sobre o Waze...
adb shell cmd appops set com.vialsoft.radarbot_free SYSTEM_ALERT_WINDOW allow >nul 2>&1
adb shell cmd appops set com.vialsoft.radarbot SYSTEM_ALERT_WINDOW allow >nul 2>&1

echo [5/6] Debloat seguro (reversivel) e desativacao do EQ nativo da Box...
for %%B in (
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
) do (
    adb shell pm disable-user --user 0 %%B >nul 2>&1
)

echo [6/6] Limpando cache do sistema...
adb shell pm trim-caches 512M >nul 2>&1

echo ============================================================
echo   CONCLUIDO! Reinicie a APM888 para aplicar todos os ajustes.
echo ============================================================
pause
