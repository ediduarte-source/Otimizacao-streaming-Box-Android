package com.apm888.launcher.v4;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.Address;
import android.location.Geocoder;
import android.location.LocationManager;
import android.os.SystemClock;
import android.telephony.PhoneStateListener;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;
import android.media.session.PlaybackState;
import android.net.TrafficStats;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * APM888 Launcher v4 — tela inicial preta no layout da central JBL (1024x600):
 * barra de status com relogio/data; 3 colunas (Musica | Radar + Dados do
 * carro | Navegacao); dock inferior de 7 itens equidistantes com
 * Início/Waze/Musica/Apps (centro exato)/YouTube e os dois ultimos apps
 * abertos. Sem card de telefone.
 * A letra sincronizada (LRCLIB) fica SEMPRE visivel: anterior/atual/proxima.
 */
public class MainActivity extends Activity {

    private static final String PKG_WAZE = "com.waze";
    private static final String PKG_RADAR_FREE = "com.vialsoft.radarbot_free";
    private static final String PKG_RADAR_PRO = "com.vialsoft.radarbot";
    private static final String PKG_YOUTUBE = "com.google.android.youtube";
    private static final String PKG_YT_MUSIC = "com.google.android.apps.youtube.music";
    /** Ordem de preferencia do botao Musica do dock. */
    private static final String[] MUSIC_PKGS = {
            "com.apple.android.music", PKG_YT_MUSIC, "com.spotify.music"
    };
    private static final String PREFS = "launcher";
    private static final String PREF_LAST_APP = "last_app";
    // Configuracoes do launcher (tela de ajustes, persistidas).
    private static final String PREF_DOCK_NAV = "dock_nav";
    private static final String PREF_DOCK_MUSIC = "dock_music";
    private static final String PREF_DOCK_VIDEO = "dock_video";
    private static final String PREF_LYRIC_SIZE = "lyric_size";
    private static final String PREF_SHOW_CONN = "show_conn";
    private static final String PREF_ACCENT = "accent";
    private static final String[] NAV_PKGS = { PKG_WAZE, "com.google.android.apps.maps" };
    private static final String[] VIDEO_PKGS = {
            PKG_YOUTUBE, PKG_YT_MUSIC, "com.spotify.music", "com.android.chrome" };
    private static final String[] ACCENT_NAMES = { "Branco", "Verde", "Azul", "Laranja" };
    private static final int[] ACCENT_COLORS = {
            0xFFFFFFFF, 0xFF66DD88, 0xFF55AAFF, 0xFFFF9944 };
    private static final String[] LYRIC_SIZE_NAMES = { "Pequena", "Média", "Grande" };
    private static final String PREF_RECENT_APPS = "recent_apps";
    /** Padroes dos dois slots de recentes, em ordem, se instalados. */
    private static final String[] RECENT_DEFAULTS = {
            PKG_YT_MUSIC, "com.spotify.music", "com.android.chrome",
            "tunein.player", "com.google.android.apps.maps"
    };
    private static final long DATA_WARN_BYTES = 2L * 1024 * 1024 * 1024;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Locale ptBr = new Locale("pt", "BR");

    // Status / musica
    private TextView clockView, dateView;
    private TextView titleView, artistView, lyricPrev, lyricNow, lyricNext;
    private ImageView artworkView, sourceIconView;
    private TextView sourceView;
    private Object shownArtwork = null;
    private String shownSourcePkg = null;
    private TextView timeNowView, timeTotalView, notifHint;
    private SeekBar progress;
    /** true enquanto o dedo arrasta a barra: o tick nao sobrescreve. */
    private boolean scrubbing = false;
    private Button playButton;
    // Radar / carro
    private TextView radarStatus, radarDetail, plateView;
    private LinearLayout radarCard;
    private TextView speedView, carPlateView, carLimitLabel;
    private TextView connView;
    // Navegacao
    private TextView navArrowView, navPrimaryView, navSecondaryView, navSourceView;
    private volatile String currentRoad = "";
    private volatile float bearingDeg = -1;
    private Location lastKnownLocation = null;
    private long lastGeocodeElapsed = 0;
    private Location lastGeocodeLocation = null;
    // Dock / overlay
    private LinearLayout lastAppSlot, secondLastAppSlot;
    private LinearLayout dockView;
    private View appsOverlay, settingsOverlay;
    private GradientDrawable progressFill;
    private GridLayout appsGrid;

    private volatile double speedKmh = 0;
    private volatile float gpsAccuracyM = -1;
    private volatile double altitudeM = Double.NaN;
    private volatile double tripMeters = 0;
    private Location lastTripLocation = null;
    private final long bootElapsed = SystemClock.elapsedRealtime();
    private volatile int lteDbm = 0;
    private volatile int signalLevel = -1;
    private List<Lyrics.Line> lyricLines = new ArrayList<>();
    private String lyricKey = "";
    private String shownTitle = null;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            tick();
            handler.postDelayed(this, 500);
        }
    };

    private final LocationListener locationListener = new LocationListener() {
        @Override public void onLocationChanged(Location loc) {
            if (loc == null) return;
            if (loc.hasSpeed()) speedKmh = loc.getSpeed() * 3.6;
            if (loc.hasAccuracy()) gpsAccuracyM = loc.getAccuracy();
            if (loc.hasAltitude()) altitudeM = loc.getAltitude();
            if (loc.hasBearing()) bearingDeg = loc.getBearing();
            lastKnownLocation = loc;
            PardalDb.onLocation(loc);
            maybeGeocodeRoad(loc);
            // Distancia de viagem desde que o launcher subiu (boot do carro):
            // so soma trechos plausiveis com GPS razoavel.
            if (lastTripLocation != null
                    && (!loc.hasAccuracy() || loc.getAccuracy() <= 50)) {
                float d = loc.distanceTo(lastTripLocation);
                long dt = Math.max(1, loc.getTime() - lastTripLocation.getTime());
                if (d >= 5 && d / (dt / 1000.0) < 60) tripMeters += d;
            }
            if (!loc.hasAccuracy() || loc.getAccuracy() <= 50) {
                lastTripLocation = loc;
            }
        }
        @Override public void onStatusChanged(String p, int s, Bundle e) { }
        @Override public void onProviderEnabled(String p) { }
        @Override public void onProviderDisabled(String p) { }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        State.init(this);
        PardalDb.init(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(buildUi());
        startLocation();
        startSignalListener();
        // Midia sempre executa de onde parou ao iniciar (1x por boot).
        ResumeMedia.scheduleOnHomeStart(this);
        // Botao flutuante: um toque sobre outro app volta pra home.
        FloatingHomeService.startIfAllowed(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        FloatingHomeService.setForeground(getPackageName());
        hideSystemUi();
        refreshLastAppSlot();
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (settingsOverlay != null && settingsOverlay.getVisibility() == View.VISIBLE) {
            settingsOverlay.setVisibility(View.GONE);
        } else if (appsOverlay != null && appsOverlay.getVisibility() == View.VISIBLE) {
            appsOverlay.setVisibility(View.GONE);
        }
        // Launcher: voltar nao sai da tela inicial.
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    // ================= Construcao da UI (programatica, tema preto) =================

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, match());

        column.addView(buildStatusBar());
        column.addView(buildColumns(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        column.addView(buildDock());

        appsOverlay = buildAppsOverlay();
        appsOverlay.setVisibility(View.GONE);
        root.addView(appsOverlay, match());
        settingsOverlay = buildSettingsOverlay();
        settingsOverlay.setVisibility(View.GONE);
        root.addView(settingsOverlay, match());
        applySettings();
        return root;
    }

    private View buildStatusBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(6), dp(16), dp(4));

        clockView = text("--:--", 24, Color.WHITE, true);
        clockView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        bar.addView(clockView);
        dateView = text("", 13, 0xFFAAAAAA, false);
        LinearLayout.LayoutParams dp2 = wrap();
        dp2.leftMargin = dp(12);
        bar.addView(dateView, dp2);

        View spacer = new View(this);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        // Conectividade discreta la em cima, como no launcher anterior:
        // sinal LTE + dados moveis + GPS, com icones, sem poluir os cards.
        connView = text("", 12, 0xFFB0B0B0, false);
        bar.addView(connView);
        // Engrenagem de ajustes, alvo generoso.
        TextView gear = text("⚙", 22, 0xFFCCCCCC, false);
        gear.setGravity(Gravity.CENTER);
        gear.setContentDescription("Configurações do launcher");
        gear.setMinimumWidth(dp(52));
        gear.setMinimumHeight(dp(44));
        addTouchFeedback(gear);
        gear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSettings(); }
        });
        bar.addView(gear);
        return bar;
    }

    private View buildColumns() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(12), dp(4), dp(12), dp(10));

        row.addView(buildMusicCard(), colParams(1.22f));

        LinearLayout middle = new LinearLayout(this);
        middle.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams radarParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 0.92f);
        radarParams.bottomMargin = dp(8);
        middle.addView(buildRadarCard(), radarParams);
        middle.addView(buildCarCard(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.08f));
        row.addView(middle, colParams(1f));

        row.addView(buildNavCard(), colParams(0.92f));
        return row;
    }

    private View buildMusicCard() {
        LinearLayout card = card();
        // Respiro inferior garantido: controles nunca encostam na dock.
        card.setPadding(dp(16), dp(10), dp(16), dp(12));
        TextView musicLabel = label("MÚSICA");
        card.addView(musicLabel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(18)));

        // Capa do album (bitmap da sessao) ao lado de titulo/artista/fonte.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        artworkView = new ImageView(this);
        artworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable artBg = new GradientDrawable();
        artBg.setColor(0xFF1C1C1C);
        artBg.setCornerRadius(dp(10));
        artworkView.setBackground(artBg);
        artworkView.setClipToOutline(true);
        artworkView.setContentDescription("Capa do álbum");
        LinearLayout.LayoutParams artParams =
                new LinearLayout.LayoutParams(dp(68), dp(68));
        artParams.rightMargin = dp(12);
        header.addView(artworkView, artParams);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        titleView = text("Nenhuma música tocando", 19, Color.WHITE, true);
        titleView.setMaxLines(2);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(titleView);
        artistView = text("", 15, 0xFFBBBBBB, false);
        artistView.setMaxLines(1);
        artistView.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(artistView);

        // Fonte: icone + nome do app que esta tocando.
        LinearLayout sourceRow = new LinearLayout(this);
        sourceRow.setOrientation(LinearLayout.HORIZONTAL);
        sourceRow.setGravity(Gravity.CENTER_VERTICAL);
        sourceIconView = new ImageView(this);
        LinearLayout.LayoutParams srcIconParams =
                new LinearLayout.LayoutParams(dp(18), dp(18));
        srcIconParams.rightMargin = dp(6);
        sourceRow.addView(sourceIconView, srcIconParams);
        sourceView = text("", 13, 0xFFB0B0B0, false);
        sourceView.setMaxLines(1);
        sourceView.setEllipsize(TextUtils.TruncateAt.END);
        sourceRow.addView(sourceView);
        LinearLayout.LayoutParams srcParams = wrap();
        srcParams.topMargin = dp(4);
        texts.addView(sourceRow, srcParams);

        header.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        // Tocar na capa/titulo/fonte abre o app de musica atual.
        header.setContentDescription("Abrir o app de música");
        addTouchFeedback(header);
        header.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openCurrentMusicApp(null); }
        });
        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(72));
        headerParams.topMargin = dp(4);
        card.addView(header, headerParams);

        // Letra SEMPRE visivel numa faixa flexivel (peso 1): ela absorve
        // a sobra/falta de altura, nunca empurra progresso/controles
        // pra fora do card. Linhas com altura fixa e 1 linha cada.
        LinearLayout lyricsBox = new LinearLayout(this);
        lyricsBox.setOrientation(LinearLayout.VERTICAL);
        lyricsBox.setGravity(Gravity.CENTER_VERTICAL);
        lyricPrev = lyricLine(15, 0xFF9A9A9A, false);
        lyricNow = lyricLine(19, Color.WHITE, true);
        lyricNext = lyricLine(15, 0xFF9A9A9A, false);
        lyricsBox.addView(lyricPrev, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(22)));
        lyricsBox.addView(lyricNow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(30)));
        lyricsBox.addView(lyricNext, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(22)));
        LinearLayout.LayoutParams lyricsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        lyricsParams.topMargin = dp(6);
        lyricsParams.bottomMargin = dp(2);
        card.addView(lyricsBox, lyricsParams);

        // Barra de progresso TOCAVEL: tocar salta, arrastar busca (seek).
        // Alvo generoso de 48dp de altura com a trilha fina no meio e
        // bolinha grande, facil de acertar com o carro em movimento.
        progress = new SeekBar(this);
        progress.setMax(1000);
        progress.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(0xFF3A3A3A);
        trackBg.setCornerRadius(dp(3));
        trackBg.setSize(0, dp(6));
        GradientDrawable trackFg = new GradientDrawable();
        progressFill = trackFg;
        trackFg.setColor(accentColor());
        trackFg.setCornerRadius(dp(3));
        trackFg.setSize(0, dp(6));
        LayerDrawable track = new LayerDrawable(new android.graphics.drawable.Drawable[]{
                trackBg,
                new ClipDrawable(trackFg, Gravity.LEFT, ClipDrawable.HORIZONTAL)});
        track.setId(0, android.R.id.background);
        track.setId(1, android.R.id.progress);
        // Sem inset vertical o SeekBar estica a trilha pros 48dp inteiros
        // (bloco cinza grosso sobre os comandos, visto na v4.1.2 real):
        // inset de 21dp em cima/embaixo deixa a trilha fina (6dp) no meio.
        track.setLayerInset(0, 0, dp(17), 0, dp(17));
        track.setLayerInset(1, 0, dp(17), 0, dp(17));
        progress.setProgressDrawable(track);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Color.WHITE);
        thumb.setStroke(dp(2), Color.BLACK);
        thumb.setSize(dp(22), dp(22));
        progress.setThumb(thumb);
        progress.setContentDescription("Progresso da música: toque ou arraste para avançar ou voltar");
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser && State.durationMs > 0) {
                    long target = State.durationMs * value / 1000;
                    timeNowView.setText(fmtTime(target));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {
                scrubbing = true;
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                scrubbing = false;
                if (State.durationMs > 0) {
                    State.seekTo(State.durationMs * bar.getProgress() / 1000);
                }
            }
        });
        card.addView(progress, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));

        // Tempo atual a esquerda, total a direita, sob as pontas da barra.
        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        timeNowView = text("0:00", 13, 0xFFCCCCCC, false);
        timeNowView.setTypeface(Typeface.MONOSPACE);
        timeRow.addView(timeNowView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        timeTotalView = text("0:00", 13, 0xFFAAAAAA, false);
        timeTotalView.setTypeface(Typeface.MONOSPACE);
        timeTotalView.setGravity(Gravity.RIGHT);
        timeRow.addView(timeTotalView);
        card.addView(timeRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(16)));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        Button prevButton = transportButton("◀◀", PlaybackState.ACTION_SKIP_TO_PREVIOUS);
        prevButton.setContentDescription("Faixa anterior");
        controls.addView(prevButton);
        playButton = transportButton("▶", PlaybackState.ACTION_PLAY_PAUSE);
        playButton.setContentDescription("Tocar ou pausar");
        controls.addView(playButton);
        Button nextButton = transportButton("▶▶", PlaybackState.ACTION_SKIP_TO_NEXT);
        nextButton.setContentDescription("Próxima faixa");
        controls.addView(nextButton);
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        controlsParams.topMargin = dp(2);
        card.addView(controls, controlsParams);

        notifHint = text("Toque para ativar o acesso a notificações (música e radar)",
                12, 0xFFFFCC66, false);
        notifHint.setMaxLines(1);
        notifHint.setEllipsize(TextUtils.TruncateAt.END);
        notifHint.setGravity(Gravity.CENTER);
        notifHint.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(
                            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this,
                            "Abra Configurações > Notificações", Toast.LENGTH_LONG).show();
                }
            }
        });
        // Aviso (quando visivel) fica ACIMA do bloco inferior fixo:
        // reposicionado antes da barra de progresso pra nao comer o
        // respiro entre controles e dock.
        card.removeView(progress);
        card.removeView(timeRow);
        card.removeView(controls);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(18));
        card.addView(notifHint, hintParams);
        card.addView(progress, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40)));
        card.addView(timeRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(16)));
        card.addView(controls, controlsParams);
        return card;
    }

    private View buildRadarCard() {
        LinearLayout card = card();
        radarCard = card;
        card.addView(label("RADAR"));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        // v4.3.4: distancia grande e COMPLETA, sem ellipsis (pedido
        // dele: "radar a 93..." nao da pra ler). O texto principal e
        // curto por construcao ("93 m"); tipo/fonte vao pequenos embaixo.
        radarStatus = text("Sem alerta", 30, 0xFF66DD88, true);
        radarStatus.setMaxLines(1);
        radarStatus.setSingleLine(true);
        texts.addView(radarStatus);
        radarDetail = text("", 14, 0xFFBBBBBB, false);
        radarDetail.setMaxLines(1);
        radarDetail.setSingleLine(true);
        texts.addView(radarDetail);
        row.addView(texts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // Placa de limite: circulo preto, borda vermelha, numero branco
        // (pedido dele: limites com fundo preto); so aparece quando o
        // alerta anuncia limite em km/h.
        plateView = text("", 22, Color.WHITE, true);
        plateView.setGravity(Gravity.CENTER);
        GradientDrawable plate = new GradientDrawable();
        plate.setShape(GradientDrawable.OVAL);
        plate.setColor(Color.BLACK);
        plate.setStroke(dp(5), 0xFFDD2222);
        plateView.setBackground(plate);
        plateView.setVisibility(View.GONE);
        LinearLayout.LayoutParams plateParams =
                new LinearLayout.LayoutParams(dp(58), dp(58));
        plateParams.leftMargin = dp(8);
        row.addView(plateView, plateParams);
        View sp1 = new View(this);
        card.addView(sp1, new LinearLayout.LayoutParams(1, 0, 1f));
        card.addView(row);
        View sp2 = new View(this);
        card.addView(sp2, new LinearLayout.LayoutParams(1, 0, 1f));
        // Igual ao card de musica: tocar abre o app de radar instalado.
        // O card continua sem marca; so o toque conhece o pacote.
        card.setContentDescription("Radar, toque para abrir");
        addTouchFeedback(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // Clique abre o app da fonte escolhida nas Configuracoes.
                if ("base".equals(State.radarSource)) openSettings();
                else if ("waze".equals(State.radarSource)) launchPackage(PKG_WAZE);
                else if ("maps".equals(State.radarSource)) launchPackage("com.google.android.apps.maps");
                else launchPackage(resolveRadarPackage());
            }
        });
        return card;
    }

    /** App de radar instalado: Pro se houver, senao Free. */
    private String resolveRadarPackage() {
        if (isInstalled(PKG_RADAR_PRO)) return PKG_RADAR_PRO;
        return PKG_RADAR_FREE;
    }

    private View buildCarCard() {
        // So a velocidade, grande e limpa (placa do limite da via ao
        // lado quando anunciado). Conectividade mora na barra de status.
        LinearLayout card = card();
        card.addView(label("VELOCIDADE"));
        View sp1 = new View(this);
        card.addView(sp1, new LinearLayout.LayoutParams(1, 0, 1f));
        LinearLayout speedRow = new LinearLayout(this);
        speedRow.setOrientation(LinearLayout.HORIZONTAL);
        speedRow.setGravity(Gravity.CENTER);
        speedView = text("0", 76, Color.WHITE, true);
        speedView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        speedRow.addView(speedView);
        // Coluna ao lado da velocidade: mini-card do limite da via
        // acima do "km/h" (pedido dele), sempre presente; sem limite
        // conhecido mostra "--" discreto, nunca inventa numero.
        LinearLayout sideCol = new LinearLayout(this);
        sideCol.setOrientation(LinearLayout.VERTICAL);
        sideCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout limitCard = new LinearLayout(this);
        limitCard.setOrientation(LinearLayout.VERTICAL);
        limitCard.setGravity(Gravity.CENTER);
        limitCard.setPadding(dp(4), dp(3), dp(4), dp(3));
        carLimitLabel = text("LIMITE", 10, 0xFF888888, true);
        carLimitLabel.setGravity(Gravity.CENTER);
        limitCard.addView(carLimitLabel);
        carPlateView = text("--", 24, 0xFF888888, true);
        carPlateView.setGravity(Gravity.CENTER);
        carPlateView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        limitCard.addView(carPlateView);
        sideCol.addView(limitCard,
                new LinearLayout.LayoutParams(dp(62), dp(54)));
        // Guarda o mini-card pra trocar fundo/borda no tick.
        limitCard.setTag("limitCard");
        carPlateView.setTag(limitCard);
        TextView unit = text("km/h", 18, 0xFFAAAAAA, false);
        unit.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams unitParams =
                new LinearLayout.LayoutParams(dp(62),
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        unitParams.topMargin = dp(6);
        sideCol.addView(unit, unitParams);
        LinearLayout.LayoutParams sideParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        sideParams.leftMargin = dp(12);
        speedRow.addView(sideCol, sideParams);
        card.addView(speedRow);
        View sp2 = new View(this);
        card.addView(sp2, new LinearLayout.LayoutParams(1, 0, 1f));
        return card;
    }

    private View buildNavCard() {
        LinearLayout card = card();
        card.addView(label("NAVEGAÇÃO"));
        View navSp1 = new View(this);
        card.addView(navSp1, new LinearLayout.LayoutParams(1, 0, 1f));
        // Dados reais de navegacao, sem logo grande: seta da manobra,
        // via/manobra anunciada e ETA/distancia (notificacao Waze/Maps).
        navArrowView = text("\u2191", 48, Color.WHITE, true);
        navArrowView.setGravity(Gravity.CENTER);
        card.addView(navArrowView);
        navPrimaryView = text("Sem rota ativa", 21, Color.WHITE, true);
        navPrimaryView.setGravity(Gravity.CENTER);
        navPrimaryView.setMaxLines(3);
        navPrimaryView.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(navPrimaryView);
        navSecondaryView = text("", 15, 0xFFBBBBBB, false);
        navSecondaryView.setGravity(Gravity.CENTER);
        navSecondaryView.setMaxLines(3);
        navSecondaryView.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(navSecondaryView);
        navSourceView = text("Toque para abrir o Waze", 13, 0xFFA8A8A8, false);
        navSourceView.setGravity(Gravity.CENTER);
        card.addView(navSourceView);
        View navSp2 = new View(this);
        card.addView(navSp2, new LinearLayout.LayoutParams(1, 0, 1f));
        card.setContentDescription("Navegação, toque para abrir");
        addTouchFeedback(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String pkg = State.navPackage;
                launchPackage(pkg != null && pkg.length() > 0 ? pkg : PKG_WAZE);
            }
        });
        return card;
    }

    /** Via atual por geocodificacao reversa do GPS (throttle 20s/100m). */
    private void maybeGeocodeRoad(final Location loc) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastGeocodeElapsed < 20000) return;
        if (lastGeocodeLocation != null
                && loc.distanceTo(lastGeocodeLocation) < 100) return;
        lastGeocodeElapsed = now;
        lastGeocodeLocation = loc;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Geocoder gc = new Geocoder(MainActivity.this, ptBr);
                    List<Address> list = gc.getFromLocation(
                            loc.getLatitude(), loc.getLongitude(), 1);
                    if (list != null && !list.isEmpty()) {
                        Address a = list.get(0);
                        String road = a.getThoroughfare();
                        if (road == null || road.length() == 0) {
                            road = a.getFeatureName();
                        }
                        if (road != null && road.length() > 0) {
                            String city = a.getLocality();
                            currentRoad = road + (city != null && city.length() > 0
                                    ? " \u2022 " + city : "");
                        }
                    }
                } catch (Exception ignored) {
                    // Sem rede/geocoder: card segue honesto, sem via inventada.
                }
            }
        }).start();
    }

    private String compass(float deg) {
        if (deg < 0) return "";
        String[] pts = {"N", "NE", "L", "SE", "S", "SO", "O", "NO"};
        return pts[Math.round(deg / 45f) % 8];
    }

    private void tickNav() {
        // Rota capturada expira apos o TTL curto (2 min): sem rota honesto.
        State.expireExternalNavIfStale();
        State.expireRadarIfStale();
        if (State.navActive && State.navPrimary.length() > 0) {
            navArrowView.setText(State.navArrow.length() > 0 ? State.navArrow : "\u2191");
            navArrowView.setTextColor(0xFF66DD88);
            navPrimaryView.setText(State.navPrimary);
            // Distancia + ETA em destaque; nao repete o que ja esta no texto.
            StringBuilder detail = new StringBuilder();
            if (State.navDistance != null
                    && !State.navPrimary.contains(State.navDistance)) {
                detail.append(State.navDistance);
            }
            if (State.navEta != null
                    && !State.navPrimary.contains(State.navEta)) {
                if (detail.length() > 0) detail.append(" \u2022 ");
                detail.append(State.navEta);
            }
            String secondary = State.navSecondary;
            if (detail.length() > 0 && secondary.length() > 0
                    && !secondary.contains(detail.toString())) {
                // secondary ja traz distancia/ETA/chegada da captura.
                detail = new StringBuilder(secondary);
            } else if (detail.length() == 0) {
                detail.append(secondary);
            }
            navSecondaryView.setText(detail.toString());
            long ageSec = State.navAgeSec();
            navSourceView.setText(State.navApp
                    + (ageSec > 15 ? " \u2022 h\u00e1 " + ageSec + "s" : "")
                    + " \u2022 toque para abrir");
        } else {
            // Sem rota: via atual do GPS (se houver) + rumo/velocidade.
            navArrowView.setText("\u25ce");
            navArrowView.setTextColor(0xFF888888);
            navPrimaryView.setText(currentRoad.length() > 0
                    ? currentRoad : "Sem rota ativa");
            StringBuilder sb = new StringBuilder("Sem rota ativa");
            String c = compass(bearingDeg);
            if (c.length() > 0) sb.append(" \u2022 rumo ").append(c);
            sb.append(" \u2022 ").append(Math.round(speedKmh)).append(" km/h");
            navSecondaryView.setText(sb.toString());
            navSourceView.setText("Toque para abrir o Waze");
        }
    }

    private View buildDock() {
        LinearLayout dock = new LinearLayout(this);
        dockView = dock;
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setBackgroundColor(0xFF0A0A0A);
        dock.setPadding(dp(12), dp(6), dp(12), dp(6));

        dock.addView(dockItem(null, "Início", new View.OnClickListener() {
            @Override public void onClick(View v) {
                appsOverlay.setVisibility(View.GONE);
            }
        }), dockParams());
        String navPkg = dockFixed(PREF_DOCK_NAV, NAV_PKGS, PKG_WAZE);
        dock.addView(dockItem(navPkg, appLabel(navPkg), launchClick(navPkg)), dockParams());
        final String musicPkg = dockFixed(PREF_DOCK_MUSIC, MUSIC_PKGS, musicPackage());
        // Icone de musica abre o app fonte atual (quem esta tocando);
        // sem sessao, o app fixo configurado.
        dock.addView(dockItem(musicPkg, "Música", new View.OnClickListener() {
            @Override public void onClick(View v) { openCurrentMusicApp(musicPkg); }
        }), dockParams());

        // Grade Apps central, em circulo branco.
        TextView appsBtn = text("▦", 20, Color.BLACK, true);
        appsBtn.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.WHITE);
        appsBtn.setBackground(circle);
        appsBtn.setContentDescription("Apps");
        // Mesmo peso dos demais itens: os 7 centros da dock ficam
        // equidistantes (faixas iguais) e Apps, 4o de 7, fica no
        // centro exato da tela, com o circulo centrado na sua faixa.
        LinearLayout appsSlot = new LinearLayout(this);
        appsSlot.setOrientation(LinearLayout.VERTICAL);
        appsSlot.setGravity(Gravity.CENTER);
        appsSlot.addView(appsBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView appsLabel = text("Apps", 11, Color.WHITE, false);
        appsLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams appsLabelParams = wrap();
        appsLabelParams.topMargin = dp(2);
        appsSlot.addView(appsLabel, appsLabelParams);
        appsSlot.setContentDescription("Apps");
        appsSlot.setMinimumHeight(dp(56));
        addTouchFeedback(appsSlot);
        appsSlot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openApps(); }
        });
        dock.addView(appsSlot, dockParams());

        String videoPkg = dockFixed(PREF_DOCK_VIDEO, VIDEO_PKGS, PKG_YOUTUBE);
        dock.addView(dockItem(videoPkg, appLabel(videoPkg), launchClick(videoPkg)),
                dockParams());
        lastAppSlot = new LinearLayout(this);
        dock.addView(lastAppSlot, dockParams());
        secondLastAppSlot = new LinearLayout(this);
        dock.addView(secondLastAppSlot, dockParams());
        return dock;
    }


    // ================= Configuracoes do launcher =================

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private int accentColor() {
        int i = prefs().getInt(PREF_ACCENT, 0);
        return ACCENT_COLORS[Math.max(0, Math.min(i, ACCENT_COLORS.length - 1))];
    }

    /** App fixo escolhido p/ um slot da dock (instalado), ou o padrao. */
    private String dockFixed(String pref, String[] candidates, String fallback) {
        String saved = prefs().getString(pref, "");
        if (saved != null && saved.length() > 0 && isInstalled(saved)) return saved;
        return fallback;
    }

    /** Aplica ajustes persistidos na home (letra, conectividade, destaque). */
    private void applySettings() {
        int size = Math.max(0, Math.min(prefs().getInt(PREF_LYRIC_SIZE, 1), 2));
        float[] prevNext = { 13f, 15f, 17f };
        float[] now = { 16f, 19f, 22f };
        if (lyricPrev != null) lyricPrev.setTextSize(prevNext[size]);
        if (lyricNext != null) lyricNext.setTextSize(prevNext[size]);
        if (lyricNow != null) {
            lyricNow.setTextSize(now[size]);
            lyricNow.setTextColor(accentColor());
        }
        if (progressFill != null) progressFill.setColor(accentColor());
        if (connView != null) connView.setVisibility(
                prefs().getBoolean(PREF_SHOW_CONN, true) ? View.VISIBLE : View.GONE);
    }

    private View buildSettingsOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundColor(0xF2000000);
        overlay.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("Configurações", 24, Color.WHITE, true),
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button close = new Button(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setContentDescription("Fechar configurações");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                settingsOverlay.setVisibility(View.GONE);
            }
        });
        header.addView(close);
        overlay.addView(header);
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setTag("settings_list");
        scroll.addView(list);
        overlay.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return overlay;
    }

    private void openSettings() {
        LinearLayout list = (LinearLayout) settingsOverlay.findViewWithTag("settings_list");
        list.removeAllViews();
        list.addView(settingsRow("Navegação da dock",
                appLabel(dockFixed(PREF_DOCK_NAV, NAV_PKGS, PKG_WAZE)),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        cycleDockFixed(PREF_DOCK_NAV, NAV_PKGS, PKG_WAZE);
                    }
                }));
        list.addView(settingsRow("Música da dock",
                appLabel(dockFixed(PREF_DOCK_MUSIC, MUSIC_PKGS, musicPackage())),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        cycleDockFixed(PREF_DOCK_MUSIC, MUSIC_PKGS, musicPackage());
                    }
                }));
        list.addView(settingsRow("Vídeo da dock",
                appLabel(dockFixed(PREF_DOCK_VIDEO, VIDEO_PKGS, PKG_YOUTUBE)),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        cycleDockFixed(PREF_DOCK_VIDEO, VIDEO_PKGS, PKG_YOUTUBE);
                    }
                }));
        int size = Math.max(0, Math.min(prefs().getInt(PREF_LYRIC_SIZE, 1), 2));
        list.addView(settingsRow("Tamanho da letra", LYRIC_SIZE_NAMES[size],
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        int next = (prefs().getInt(PREF_LYRIC_SIZE, 1) + 1) % 3;
                        prefs().edit().putInt(PREF_LYRIC_SIZE, next).apply();
                        applySettings();
                        openSettings();
                    }
                }));
        boolean showConn = prefs().getBoolean(PREF_SHOW_CONN, true);
        list.addView(settingsRow("Conectividade na barra",
                showConn ? "Mostrar" : "Ocultar",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        prefs().edit().putBoolean(PREF_SHOW_CONN,
                                !prefs().getBoolean(PREF_SHOW_CONN, true)).apply();
                        applySettings();
                        openSettings();
                    }
                }));
        int accent = Math.max(0, Math.min(prefs().getInt(PREF_ACCENT, 0),
                ACCENT_NAMES.length - 1));
        list.addView(settingsRow("Cor de destaque", ACCENT_NAMES[accent],
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        int next = (prefs().getInt(PREF_ACCENT, 0) + 1)
                                % ACCENT_NAMES.length;
                        prefs().edit().putInt(PREF_ACCENT, next).apply();
                        applySettings();
                        openSettings();
                    }
                }));
        boolean resume = prefs().getBoolean(ResumeMedia.PREF_ENABLED, true);
        list.addView(settingsRow("Retomar mídia ao iniciar",
                resume ? "Ligado" : "Desligado",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        prefs().edit().putBoolean(ResumeMedia.PREF_ENABLED,
                                !prefs().getBoolean(
                                        ResumeMedia.PREF_ENABLED, true)).apply();
                        openSettings();
                    }
                }));
        list.addView(settingsRow("Fonte dos radares",
                State.sourceName(State.radarSource),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        State.setRadarSource(MainActivity.this, nextSource(State.radarSource));
                        openSettings();
                    }
                }));
        list.addView(settingsRow("Fonte do limite de velocidade",
                State.sourceName(State.limitSource),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        State.setLimitSource(MainActivity.this, nextSource(State.limitSource));
                        openSettings();
                    }
                }));
        list.addView(settingsRow("Limites estimados (base)",
                State.ignoreEstimatedLimits ? "Ignorar" : "Mostrar (marcado)",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        State.ignoreEstimatedLimits = !State.ignoreEstimatedLimits;
                        prefs().edit().putBoolean("ignore_estimated_limits",
                                State.ignoreEstimatedLimits).apply();
                        openSettings();
                    }
                }));
        list.addView(settingsRow("Base de radares offline",
                PardalDb.status,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        PardalDb.forceUpdate();
                        Toast.makeText(MainActivity.this,
                                "Verificando atualização da base…", Toast.LENGTH_SHORT).show();
                        openSettings();
                    }
                }));
        // ---- Controle de versao (pedido 02/01/2027) ----
        list.addView(text("Versão", 20, Color.WHITE, true));
        String verStatus = VersionInfo.updateAvailable(this)
                ? "Nova versão disponível: " + VersionInfo.latestKnown(this)
                : "Atualizada";
        list.addView(settingsRow("Versão atual",
                VersionInfo.currentName(this) + " (" + VersionInfo.currentCode(this)
                        + ") · " + VersionInfo.BUILD_DATE + " · " + verStatus,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openSettings(); }
                }));
        list.addView(settingsRow("Verificar atualização",
                versionCheckLabel(),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Toast.makeText(MainActivity.this,
                                "Verificando atualização…", Toast.LENGTH_SHORT).show();
                        VersionInfo.checkUpdate(MainActivity.this,
                                new VersionInfo.Callback() {
                            @Override public void onResult(String status) {
                                Toast.makeText(MainActivity.this, status,
                                        Toast.LENGTH_LONG).show();
                                if (settingsOverlay.getVisibility() == View.VISIBLE)
                                    openSettings();
                            }
                        });
                    }
                }));
        list.addView(text("Histórico de versões", 16, Color.WHITE, true));
        for (String h : VersionInfo.HISTORY)
            list.addView(text("• " + h, 13, 0xFFCCCCCC, false));
        list.addView(text("Dados Pardal: © colaboradores do OpenStreetMap (ODbL 1.0) e fontes abertas (DNIT, ANTT, PRF, Inmetro, IBGE, DERs e prefeituras). Não é fonte oficial; a sinalização da via prevalece. Verificação de atualização 1x/dia ao conectar.",
                12, 0xFF9A9A9A, false));
        list.addView(text("Toque numa opção para trocar. Tudo fica salvo.",
                13, 0xFF9A9A9A, false));
        settingsOverlay.setVisibility(View.VISIBLE);
    }

    private String versionCheckLabel() {
        long last = VersionInfo.lastCheck(this);
        if (last <= 0) return "Toque para verificar";
        java.text.SimpleDateFormat f =
                new java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US);
        return "Última: " + f.format(new java.util.Date(last));
    }

    private String nextSource(String cur) {
        String[] order = {"base", "waze", "radarbot", "maps"};
        for (int i = 0; i < order.length; i++)
            if (order[i].equals(cur)) return order[(i + 1) % order.length];
        return "base";
    }

    private View settingsRow(String title, String value, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(8), dp(6), dp(8), dp(6));
        row.addView(text(title, 18, Color.WHITE, false),
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = text(value + "  ›", 18, accentColor(), true);
        row.addView(val);
        addTouchFeedback(row);
        row.setOnClickListener(click);
        row.setContentDescription(title + ": " + value);
        return row;
    }

    /** Gira o app fixo de um slot entre os candidatos instalados. */
    private void cycleDockFixed(String pref, String[] candidates, String fallback) {
        List<String> installed = new ArrayList<>();
        for (String c : candidates) if (isInstalled(c)) installed.add(c);
        if (installed.isEmpty()) return;
        String current = dockFixed(pref, candidates, fallback);
        int idx = installed.indexOf(current);
        String next = installed.get((idx + 1) % installed.size());
        prefs().edit().putString(pref, next).apply();
        rebuildDock();
        openSettings();
    }

    /** Recria a dock no lugar (apps fixos mudaram nos ajustes). */
    private void rebuildDock() {
        if (dockView == null) return;
        android.view.ViewParent parent = dockView.getParent();
        if (!(parent instanceof LinearLayout)) return;
        LinearLayout column = (LinearLayout) parent;
        int index = column.indexOfChild(dockView);
        column.removeView(dockView);
        column.addView(buildDock(), index);
        refreshLastAppSlot();
    }

    private View buildAppsOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundColor(0xF2000000);
        overlay.setPadding(dp(16), dp(12), dp(16), dp(12));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(text("Apps", 24, Color.WHITE, true),
                new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button close = new Button(this);
        close.setText("✕");
        close.setTextColor(Color.WHITE);
        close.setBackgroundColor(Color.TRANSPARENT);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                appsOverlay.setVisibility(View.GONE);
            }
        });
        header.addView(close);
        overlay.addView(header);

        ScrollView scroll = new ScrollView(this);
        appsGrid = new GridLayout(this);
        appsGrid.setColumnCount(5);
        scroll.addView(appsGrid);
        overlay.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        return overlay;
    }

    // ================= Atualizacao periodica =================

    private void tick() {
        Date now = new Date();
        clockView.setText(new SimpleDateFormat("HH:mm", ptBr).format(now));
        dateView.setText(new SimpleDateFormat("EEEE, dd 'de' MMMM", ptBr).format(now));
        tickMusic();
        // Posicao fresca pra retomada (throttle interno de 4 s).
        ResumeMedia.record(this);
        tickRadarAndCar();
        tickNav();
        notifHint.setVisibility(notificationAccessGranted() ? View.GONE : View.VISIBLE);
    }

    private void tickMusic() {
        String title = State.title;
        String artist = State.artist;
        if (title == null || title.length() == 0) {
            titleView.setText("Nenhuma música tocando");
            artistView.setText("");
        } else {
            titleView.setText(title);
            artistView.setText(artist == null ? "" : artist);
        }
        playButton.setText(State.playing ? "❚❚" : "▶");
        updateArtworkAndSource();

        long pos = State.currentPositionMs();
        long dur = State.durationMs;
        progress.setEnabled(dur > 0 && State.controller != null);
        if (!scrubbing) {
            progress.setProgress(dur > 0 ? (int) (pos * 1000 / dur) : 0);
            timeNowView.setText(fmtTime(pos));
        }
        timeTotalView.setText(fmtTime(dur));

        // Nova faixa -> busca letra sincronizada no LRCLIB.
        String key = (title == null ? "" : title) + "|" + (artist == null ? "" : artist);
        if (!key.equals(lyricKey)) {
            lyricKey = key;
            lyricLines = new ArrayList<>();
            if (title != null && title.length() > 0) {
                final String k = key;
                Lyrics.fetch(title, artist, new Lyrics.Callback() {
                    @Override public void onResult(final List<Lyrics.Line> lines) {
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (k.equals(lyricKey)) lyricLines = lines;
                            }
                        });
                    }
                });
            }
        }

        // Anterior / atual / proxima, sempre visiveis.
        if (lyricLines.isEmpty()) {
            lyricPrev.setText("");
            lyricNow.setText(title != null && title.length() > 0
                    ? "Letra não encontrada" : "");
            lyricNext.setText("");
        } else {
            int idx = Lyrics.indexFor(lyricLines, pos);
            lyricPrev.setText(idx > 0 ? lyricLines.get(idx - 1).text : "");
            lyricNow.setText(idx >= 0 ? lyricLines.get(idx).text : "");
            lyricNext.setText(idx + 1 < lyricLines.size()
                    ? lyricLines.get(idx + 1).text : "");
        }
        shownTitle = title;
    }

    /**
     * Capa do album real da sessao; sem capa, icone do app fonte (nunca
     * simbolo generico). Fonte = icone + nome do app que esta tocando.
     * So redesenha quando a capa ou a fonte mudam (sem piscar a cada tick).
     */
    private void updateArtworkAndSource() {
        String pkg = State.mediaPackage == null ? "" : State.mediaPackage;
        Object art = State.artwork;
        if (art != shownArtwork || !pkg.equals(shownSourcePkg)) {
            shownArtwork = art;
            shownSourcePkg = pkg;
            if (State.artwork != null) {
                artworkView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                artworkView.setPadding(0, 0, 0, 0);
                artworkView.setImageBitmap(State.artwork);
            } else if (pkg.length() > 0 && appIcon(pkg) != null) {
                artworkView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                artworkView.setPadding(dp(14), dp(14), dp(14), dp(14));
                artworkView.setImageDrawable(appIcon(pkg));
            } else {
                artworkView.setImageDrawable(null);
            }
            if (pkg.length() > 0) {
                Drawable icon = appIcon(pkg);
                sourceIconView.setImageDrawable(icon);
                sourceIconView.setVisibility(icon == null ? View.GONE : View.VISIBLE);
                sourceView.setText(appLabel(pkg));
            } else {
                sourceIconView.setVisibility(View.GONE);
                sourceView.setText("");
            }
        }
    }

    private void tickRadarAndCar() {
        String detail = State.radarDetail == null ? "" : State.radarDetail;
        if (!detail.isEmpty()) {
            // Com alerta: distancia/tipo apenas; o limite ja vai na
            // placa ao lado, sem repetir no texto.
            detail = detail.replaceAll("\\s*•\\s*limite \\d+ km/h", "")
                           .replaceAll("\\s*•\\s*base offline", "");
        }
        if (State.radarAlert) {
            // Sem rotulo "alerta de radar": o card ja diz isso.
            // v4.3.4 dinamico: distancia extraida e mostrada grande e
            // completa ("93 m"); tipo/direcao + fonte pequenos embaixo.
            // Nada de frase longa truncada com pontinhos.
            Matcher dm = Pattern.compile(
                    "(\\d+(?:[.,]\\d+)?)\\s*(km|m)\\b").matcher(detail);
            if (dm.find()) {
                String dist = dm.group(1).replace('.', ',')
                        + " " + dm.group(2);
                String kind = detail.substring(0, dm.start())
                        .replaceAll("(?i)\\b(radar|a|em)\\b\\s*$", "")
                        .replaceAll("[•·\\-–—:,]+\\s*$", "").trim();
                if (kind.isEmpty() || kind.equalsIgnoreCase("radar"))
                    kind = "Radar";
                else if (kind.length() > 22)
                    kind = kind.substring(0, 22).trim();
                radarStatus.setTextSize(40);
                radarStatus.setText(dist);
                radarDetail.setText(kind + " · "
                        + State.sourceName(State.radarSource));
            } else {
                // Sem distancia reconhecivel: frase curta, fonte menor,
                // quebrando em ate 2 linhas em vez de truncar.
                radarStatus.setTextSize(20);
                radarStatus.setSingleLine(false);
                radarStatus.setMaxLines(2);
                radarStatus.setText(detail.isEmpty() ? "Radar" : detail);
                radarDetail.setText(State.sourceName(State.radarSource));
            }
            radarStatus.setTextColor(0xFFFF5555);
            setCardStroke(radarCard, 0xFFDD2222, 2);
        } else {
            radarStatus.setTextSize(30);
            radarStatus.setSingleLine(true);
            radarStatus.setMaxLines(1);
            radarStatus.setText("Sem alerta");
            radarStatus.setTextColor(0xFF66DD88);
            setCardStroke(radarCard, 0xFF2A2A2A, 1);
            // Sem alerta: so a fonte, curta. O status completo da
            // base (UFs/data/radares) fica nas Configuracoes.
            radarDetail.setText(detail.isEmpty()
                    ? State.sourceName(State.radarSource) : detail);
        }
        if (State.radarAlert && State.radarLimitKmh > 0) {
            plateView.setText(String.valueOf(State.radarLimitKmh));
            plateView.setVisibility(View.VISIBLE);
        } else {
            plateView.setVisibility(View.GONE);
        }

        int kmh = (int) Math.round(speedKmh);
        speedView.setText(String.valueOf(kmh));
        // Vermelho acima do limite da via (Waze/Maps/radar), branco abaixo.
        int limit = State.effectiveLimitKmh();
        boolean over = limit > 0 && kmh > limit;
        speedView.setTextColor(over ? 0xFFFF4444 : Color.WHITE);
        // Mini-card do limite acima do km/h: fundo preto com borda
        // vermelha e numero branco quando conhecido (pedido dele);
        // escuro e discreto com "--" sem limite anunciado. Acima do
        // limite, numero em vermelho vivo.
        View limitCard = (View) carPlateView.getTag();
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        if (limit > 0) {
            bg.setColor(Color.BLACK);
            bg.setStroke(dp(3), 0xFFDD2222);
            carPlateView.setText(String.valueOf(limit));
            carPlateView.setTextColor(over ? 0xFFFF4444 : Color.WHITE);
            carLimitLabel.setText(State.limitEstimated ? "LIMITE EST." : "LIMITE");
            carLimitLabel.setTextColor(0xFFBBBBBB);
        } else {
            bg.setColor(0xFF1A1A1A);
            bg.setStroke(dp(1), 0xFF333333);
            carPlateView.setText("--");
            carPlateView.setTextColor(0xFF888888);
            carLimitLabel.setTextColor(0xFF888888);
        }
        if (limitCard != null) limitCard.setBackground(bg);
        tickConnectivity();
    }

    /** Barra de status: sinal LTE, dados moveis e GPS, discretos. */
    private void tickConnectivity() {
        StringBuilder sb = new StringBuilder();
        sb.append("\uD83D\uDCF6 ");
        if (signalLevel >= 0) {
            String[] bars = {"\u2581", "\u2581\u2582", "\u2581\u2582\u2584",
                    "\u2581\u2582\u2584\u2586", "\u2581\u2582\u2584\u2586\u2588"};
            sb.append(bars[Math.min(4, signalLevel)]).append(" ");
        }
        sb.append("LTE");
        if (lteDbm != 0) sb.append(" ").append(lteDbm).append(" dBm");
        long rx = TrafficStats.getMobileRxBytes();
        long tx = TrafficStats.getMobileTxBytes();
        if (rx != TrafficStats.UNSUPPORTED && tx != TrafficStats.UNSUPPORTED) {
            sb.append("  \u2022  \u21C5 ").append(fmtBytes(rx + tx));
            connView.setTextColor(rx + tx >= DATA_WARN_BYTES
                    ? 0xFFFFCC66 : 0xFFB0B0B0);
        }
        if (gpsAccuracyM >= 0) {
            sb.append("  \u2022  \u25CE GPS \u00B1")
                    .append(Math.round(gpsAccuracyM)).append(" m");
        }
        connView.setText(sb.toString());
        connView.setVisibility(prefs().getBoolean(PREF_SHOW_CONN, true)
                ? View.VISIBLE : View.GONE);
    }

    private boolean notificationAccessGranted() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                "enabled_notification_listeners");
        return enabled != null && enabled.contains(getPackageName());
    }

    // ================= Apps / dock =================

    /** Pacotes fixos do dock: nunca ocupam o slot do ultimo app. */
    private Set<String> fixedPackages() {
        Set<String> fixed = new HashSet<>();
        fixed.add(getPackageName());
        fixed.add(PKG_WAZE);
        fixed.add(PKG_YOUTUBE);
        for (String p : MUSIC_PKGS) fixed.add(p);
        return fixed;
    }

    private String musicPackage() {
        for (String p : MUSIC_PKGS) if (isInstalled(p)) return p;
        return PKG_YT_MUSIC;
    }

    private boolean isInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private Drawable appIcon(String pkg) {
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return String.valueOf(pm.getApplicationLabel(ai));
        } catch (Exception e) {
            return pkg;
        }
    }

    private void launchPackage(String pkg) {
        if (pkg == null) return;
        Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null) {
            Toast.makeText(this, "App não encontrado: " + appLabel(pkg),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Não consegui abrir " + appLabel(pkg),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private View.OnClickListener launchClick(final String pkg) {
        return new View.OnClickListener() {
            @Override public void onClick(View v) { launchPackage(pkg); }
        };
    }

    /**
     * Abre o app de musica atual: fonte da sessao ativa, senao o ultimo
     * app de midia salvo (retomada), senao o fallback (fixo da dock).
     */
    private void openCurrentMusicApp(String fallback) {
        String pkg = State.mediaPackage;
        if (pkg == null || pkg.length() == 0 || !isInstalled(pkg)) {
            pkg = prefs().getString("resume_pkg", "");
        }
        if (pkg == null || pkg.length() == 0 || !isInstalled(pkg)) {
            pkg = fallback;
        }
        if (pkg == null || pkg.length() == 0) {
            pkg = dockFixed(PREF_DOCK_MUSIC, MUSIC_PKGS, musicPackage());
        }
        launchPackage(pkg);
    }

    /** Dois slots de recentes: historico em SharedPreferences. */
    private void refreshLastAppSlot() {
        List<String> recent = recentApps();
        fillRecentSlot(lastAppSlot, recent.get(0));
        fillRecentSlot(secondLastAppSlot, recent.get(1));
    }

    /**
     * Historico dos dois ultimos apps abertos pelo painel (mais recente
     * primeiro), migrando o antigo last_app. Fixos da dock nao entram,
     * exceto o padrao historico YouTube Music; completa com padroes
     * instalados para os dois slots nunca ficarem vazios nem repetidos.
     */
    private List<String> recentApps() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        List<String> recent = new ArrayList<>();
        String saved = prefs.getString(PREF_RECENT_APPS, "");
        if (saved != null) {
            for (String pkg : saved.split(",")) addRecentCandidate(recent, pkg.trim());
        }
        if (recent.isEmpty()) {
            addRecentCandidate(recent, prefs.getString(PREF_LAST_APP, PKG_YT_MUSIC));
        }
        for (String pkg : RECENT_DEFAULTS) {
            if (recent.size() >= 2) break;
            addRecentCandidate(recent, pkg);
        }
        while (recent.size() < 2) recent.add(PKG_YT_MUSIC);
        return recent.subList(0, 2);
    }

    private void addRecentCandidate(List<String> recent, String pkg) {
        if (pkg == null || pkg.length() == 0 || recent.contains(pkg)
                || !isInstalled(pkg)) return;
        if (fixedPackages().contains(pkg) && !PKG_YT_MUSIC.equals(pkg)) return;
        recent.add(pkg);
    }

    /** Registra uso: app vira o mais recente e empurra o anterior. */
    private void recordRecentApp(String pkg) {
        if (pkg == null || fixedPackages().contains(pkg)) return;
        List<String> recent = new ArrayList<>();
        recent.add(pkg);
        for (String old : recentApps()) {
            if (recent.size() >= 2) break;
            if (!old.equals(pkg)) recent.add(old);
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(PREF_RECENT_APPS, recent.get(0) + "," + recent.get(1))
                .putString(PREF_LAST_APP, recent.get(0))
                .apply();
    }

    private void fillRecentSlot(LinearLayout slot, final String pkg) {
        if (slot == null) return;
        slot.removeAllViews();
        slot.setOrientation(LinearLayout.VERTICAL);
        slot.setGravity(Gravity.CENTER);
        ImageView icon = new ImageView(this);
        Drawable d = appIcon(pkg);
        if (d != null) icon.setImageDrawable(d);
        applyDockMonochrome(icon);
        slot.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView label = text(appLabel(pkg), 11, Color.WHITE, false);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams = wrap();
        labelParams.topMargin = dp(2);
        slot.addView(label, labelParams);
        slot.setContentDescription(appLabel(pkg));
        slot.setMinimumHeight(dp(56));
        addTouchFeedback(slot);
        slot.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                recordRecentApp(pkg);
                refreshLastAppSlot();
                launchPackage(pkg);
            }
        });
    }

    private void openApps() {
        appsGrid.removeAllViews();
        PackageManager pm = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> infos = pm.queryIntentActivities(query, 0);
        Collections.sort(infos, new Comparator<ResolveInfo>() {
            @Override public int compare(ResolveInfo a, ResolveInfo b) {
                return String.valueOf(a.loadLabel(pm)).compareToIgnoreCase(
                        String.valueOf(b.loadLabel(pm)));
            }
        });
        Set<String> seen = new HashSet<>();
        int cellWidth = getResources().getDisplayMetrics().widthPixels / 5 - dp(8);
        for (ResolveInfo info : infos) {
            final String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(6), dp(8), dp(6), dp(8));
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(info.loadIcon(pm));
            cell.addView(icon, new LinearLayout.LayoutParams(dp(48), dp(48)));
            TextView label = text(String.valueOf(info.loadLabel(pm)),
                    12, Color.WHITE, false);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            cell.addView(label);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    // Alimenta os slots dos dois ultimos apps (fixos nao entram).
                    recordRecentApp(pkg);
                    appsOverlay.setVisibility(View.GONE);
                    refreshLastAppSlot();
                    launchPackage(pkg);
                }
            });
            appsGrid.addView(cell, new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED),
                    GridLayout.spec(GridLayout.UNDEFINED)));
            cell.getLayoutParams().width = cellWidth;
        }
        appsOverlay.setVisibility(View.VISIBLE);
    }

    /** Icones da dock em preto e branco (pedido do dono), sem tocar nos cards. */
    private void applyDockMonochrome(ImageView icon) {
        ColorMatrix matrix = new ColorMatrix();
        matrix.setSaturation(0f);
        icon.setColorFilter(new ColorMatrixColorFilter(matrix));
    }

    private View dockItem(String pkg, String labelText, View.OnClickListener click) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        Drawable d = pkg == null ? null : appIcon(pkg);
        if (d != null) {
            ImageView icon = new ImageView(this);
            icon.setImageDrawable(d);
            applyDockMonochrome(icon);
            item.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
        } else {
            // Inicio: inicial do dono, "Ed" (de Edicarlos), no lugar do "A".
            TextView ed = text("Ed", 16, Color.WHITE, true);
            ed.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(0xFF222222);
            ed.setBackground(bg);
            item.addView(ed, new LinearLayout.LayoutParams(dp(36), dp(36)));
        }
        TextView label = text(labelText, 11, Color.WHITE, false);
        label.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams labelParams = wrap();
        labelParams.topMargin = dp(2);
        item.addView(label, labelParams);
        item.setContentDescription(labelText);
        item.setMinimumHeight(dp(56));
        addTouchFeedback(item);
        item.setOnClickListener(click);
        return item;
    }

    // ================= Sinal do chip (LTE) =================

    private void startSignalListener() {
        try {
            TelephonyManager tm = (TelephonyManager)
                    getSystemService(Context.TELEPHONY_SERVICE);
            if (tm == null) return;
            tm.listen(new PhoneStateListener() {
                @Override public void onSignalStrengthsChanged(SignalStrength ss) {
                    if (ss == null) return;
                    try { signalLevel = ss.getLevel(); } catch (Exception ignored) { }
                    lteDbm = parseLteDbm(ss.toString());
                }
            }, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS);
        } catch (Exception ignored) {
            // Sem permissao/sem modem: card mostra "sem leitura".
        }
    }

    /** RSRP LTE em dBm do dump do SignalStrength (Android 9), ou 0. */
    static int parseLteDbm(String dump) {
        if (dump == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("mLteRsrp=(-?\\d+)").matcher(dump);
        if (m.find()) {
            int v = Integer.parseInt(m.group(1));
            if (v < 0 && v > -160) return v;
        }
        m = java.util.regex.Pattern.compile("rsrp=(-?\\d+)").matcher(dump);
        if (m.find()) {
            int v = Integer.parseInt(m.group(1));
            if (v < 0 && v > -160) return v;
        }
        return 0;
    }

    // ================= Localizacao (velocidade GPS) =================

    private void startLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
            return;
        }
        try {
            LocationManager lm = (LocationManager)
                    getSystemService(Context.LOCATION_SERVICE);
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                        1000, 0, locationListener);
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                        2000, 0, locationListener);
            }
        } catch (Exception ignored) { }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1) startLocation();
    }

    // ================= Helpers de layout/formatacao =================

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams colParams(float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, weight);
        p.leftMargin = dp(4);
        p.rightMargin = dp(4);
        return p;
    }

    private LinearLayout.LayoutParams dockParams() {
        return new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private void setCardStroke(LinearLayout card, int color, int widthDp) {
        if (card == null || !(card.getBackground() instanceof GradientDrawable)) return;
        ((GradientDrawable) card.getBackground()).setStroke(dp(widthDp), color);
    }

    /** Feedback visual de toque (ripple do tema) em alvos grandes. */
    private void addTouchFeedback(View v) {
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            v.setForeground(getDrawable(tv.resourceId));
        }
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF111111);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), 0xFF2A2A2A);
        card.setBackground(bg);
        card.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT);
        card.setLayoutParams(p);
        return card;
    }

    private TextView label(String s) {
        TextView t = text(s, 12, 0xFFA8A8A8, true);
        t.setLetterSpacing(0.15f);
        return t;
    }

    private TextView lyricLine(int sizeSp, int color, boolean bold) {
        TextView t = text("", sizeSp, color, bold);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    private TextView text(String s, int sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button transportButton(String glyph, final long action) {
        Button b = new Button(this);
        b.setText(glyph);
        b.setTextSize(22);
        b.setMinWidth(dp(76));
        b.setMinimumWidth(dp(76));
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(0, 0, 0, 0);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(76), dp(48)));
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { State.transport(action); }
        });
        return b;
    }

    private String fmtTime(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format(ptBr, "%d:%02d", s / 60, s % 60);
    }

    private String fmtBytes(long bytes) {
        if (bytes >= 1024L * 1024 * 1024) {
            return String.format(ptBr, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
        }
        return String.format(ptBr, "%.1f MB", bytes / (1024.0 * 1024));
    }
}
