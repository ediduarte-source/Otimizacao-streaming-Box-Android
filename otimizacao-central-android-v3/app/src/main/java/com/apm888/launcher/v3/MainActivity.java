package com.apm888.launcher.v3;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * APM888 Launcher v3.8 — Ultra-Leve, 100% Nativa para Tela 7" (1024x600 / Android 9).
 * Nova home (design aprovado em prototipo):
 *  - Um unico acento (azul) + cores semanticas so para estado (verde ok, ambar atencao,
 *    vermelho apenas radar/alerta); icones vetoriais no lugar de glifos/emoji
 *  - Tipografia maior para leitura ao volante e alvos de toque >= 48dp com ripple
 *  - Topbar enxuta (hora, data, rede, tema); medidor/Turbo RAM movido para o painel Apps
 *  - Alerta de radar dominante: card cresce, distancia gigante, midia compacta sem
 *    esconder a letra sincronizada (letra sempre visivel, decisao do usuario)
 */
public class MainActivity extends Activity implements MediaBridgeService.Listener, LocationListener {

    public static final String EXTRA_OPEN_APPS = "open_apps";
    public static final String EXTRA_TOGGLE_THEME = "toggle_theme";

    private static final String PREFS = "apm888_v3_prefs";
    private static final String KEY_CUSTOM_PKG = "custom_pkg";
    private static final String KEY_CUSTOM_LABEL = "custom_label";
    private static final String KEY_NIGHT_MODE = "night_mode";

    private static final String PKG_WAZE = "com.waze";
    private static final String PKG_MAPS = "com.google.android.apps.maps";
    private static final String PKG_RADAR_FREE = "com.vialsoft.radarbot_free";
    private static final String PKG_RADAR_PRO = "com.vialsoft.radarbot";
    private static final String PKG_APPLE_MUSIC = "com.apple.android.music";
    private static final String PKG_AMAZON_MUSIC = "com.amazon.mp3";
    private static final String PKG_YOUTUBE = "com.google.android.youtube";
    private static final String PKG_ZLINK = "com.zjinnova.zlink";

    // ---- Tokens da nova home: 1 acento + cores semanticas de estado ----
    private static final int COLOR_ACCENT = 0xFF38BDF8;       // azul: acento unico
    private static final int COLOR_ACCENT_DARK = 0xFF0284C7;  // azul profundo (play, ativo)
    private static final int COLOR_OK = 0xFF34D399;           // verde: estado ok
    private static final int COLOR_WARN = 0xFFFBBF24;         // ambar: atencao
    private static final int COLOR_ALERT = 0xFFEF4444;        // vermelho: SO radar/alerta
    private static final int COLOR_TEXT = 0xFFE2E8F0;
    private static final int COLOR_TEXT_DIM = 0xFF94A3B8;

    // Garante que o aquecimento em 2o plano (Waze + retomada da ultima midia) rode 1x ao ligar/abrir o launcher
    private static boolean sBootAutoStartDone = false;

    private static final class AppEntry {
        final String label;
        final String packageName;
        final Drawable icon;

        AppEntry(String label, String packageName, Drawable icon) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
        }
    }

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor();
    private final SimpleDateFormat mTimeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat mDateFmt = new SimpleDateFormat("EEE, dd MMM", new Locale("pt", "BR"));

    private SharedPreferences mPrefs;
    private boolean mNightMode = true;
    private boolean mShowingApps = false;
    private String mCustomPkg = PKG_RADAR_FREE;
    private String mCustomLabel = "RadarBot";
    private String mActiveMediaPkg = PKG_APPLE_MUSIC;
    private String mActiveNavPkg = PKG_WAZE;

    private MediaBridgeService.MediaSnapshot mCurrentMedia = MediaBridgeService.getLastMedia();

    // UI References
    private LinearLayout mRootLayout;
    private LinearLayout mDockLayout;
    private LinearLayout mTopBar;
    private LinearLayout mHomePanel;
    private LinearLayout mAppsPanel;
    private GridLayout mAppsGrid;
    private TextView mClockText;
    private TextView mDateText;
    private TextView mNetBadge;
    private TextView mRadarBadge;
    private TextView mRamBadge;
    private TextView mThemeBtn;
    private TextView mSpeedValue;
    private TextView mGpsStatus;
    private LinearLayout mDockHomeBtn;
    private LinearLayout mDockAppsBtn;
    private TextView mDockCustomLabelView;
    private ImageView mDockCustomIconView;
    private LinearLayout mDockCustomWrapView;
    private String mDockCustomIconPkg = null;
    private LinearLayout mNavCard;
    private LinearLayout mMediaCard;

    // Live Navigation & Radar Cards
    private LinearLayout mNavInfoCard;
    private TextView mNavInfoSource;
    private TextView mNavInfoPrimary;
    private TextView mNavInfoSecondary;
    private LinearLayout mRadarInfoCard;
    private TextView mRadarInfoBadge;
    private TextView mRadarInfoTitle;
    private TextView mRadarInfoDetail;
    private TextView mRadarLimitSign;

    // Media UI
    private TextView mMediaAppLabel;
    private TextView mLyricsToggleBtn;
    private TextView mVideoToggleBtn;
    private LinearLayout mMusicContentGroup;
    private FrameLayout mVideoModeContainer;
    private ImageView mVideoThumbView;
    private ImageView mVideoPlaceholder;
    private TextView mVideoTitleOverlay;
    private TextView mVideoChannelOverlay;
    private ImageView mAlbumArtView;
    private ImageView mAlbumPlaceholder;
    private FrameLayout mArtFrame;
    private TextView mMediaTitle;
    private TextView mMediaArtist;
    private TextView mMediaAlbum;
    private LinearLayout mLyricsContainer;
    private TextView mLyricsTag;
    private TextView mLyricPrev;
    private TextView mLyricCurrent;
    private TextView mLyricNext;
    private ProgressBar mMediaProgress;
    private TextView mMediaCurTime;
    private TextView mMediaDurTime;
    private ImageView mPlayPauseBtn;

    private boolean mShowLyrics = true;
    private boolean mVideoModeActive = false;
    private boolean mIsCurrentMediaVideo = false;
    private String mLastLyricsKey = "";
    private LyricsFetcher.LyricsData mCurrentLyrics = null;
    private boolean mLoadingLyrics = false;
    private long mLyricOffsetMs = 0L;

    private LocationManager mLocationManager;
    private float mCurrentSpeedKmh = 0f;
    private boolean mGpsLocked = false;
    private List<AppEntry> mCachedApps = new ArrayList<>();

    private final Runnable mSystemTickRunnable = new Runnable() {
        @Override
        public void run() {
            updateClockAndSystemInfo();
            MediaBridgeService.requestRefresh();
            mHandler.postDelayed(this, 3000);
        }
    };

    private final Runnable mMediaTickRunnable = new Runnable() {
        @Override
        public void run() {
            updateMediaProgressUi();
            mHandler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemBars();

        mPrefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        mNightMode = mPrefs.getBoolean(KEY_NIGHT_MODE, true);
        // Slot "ultimo app" da dock (v3.9.0); sem historico, YouTube Music.
        mCustomPkg = LastAppSlot.currentPkg(this);
        mCustomLabel = LastAppSlot.currentLabel(this);

        AdbWifiKeeper.ensureAdbWifi(this);
        buildUi();
        applyTheme();
        loadInstalledAppsAsync();
        startGpsUpdates();
        scheduleBackgroundBootAutoStart();
    }

    /**
     * Rotina automatica ao iniciar a central:
     * 1) Deixa o Waze ja em execucao no segundo plano (sem ficar na tela do Waze nem em tela cheia)
     * 2) Retoma automaticamente a ultima musica ou video utilizado no segundo plano
     * 3) Mantem sempre a Pagina Inicial (Home) visivel na tela!
     */
    private void scheduleBackgroundBootAutoStart() {
        if (sBootAutoStartDone) return;
        sBootAutoStartDone = true;
        MediaBridgeService.allowAutoReturnHome();

        mHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                boolean wazeNeedsWake = isInstalled(PKG_WAZE) && !isProcessRunning(PKG_WAZE);
                long mediaResumeDelay = 500L;

                if (wazeNeedsWake) {
                    mediaResumeDelay = 2700L;
                    try {
                        Intent wazeIntent = getPackageManager().getLaunchIntentForPackage(PKG_WAZE);
                        if (wazeIntent != null) {
                            wazeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                            startActivity(wazeIntent);
                        }
                    } catch (Throwable ignored) {
                    }
                    // Devolve a Pagina Inicial rapidamente enquanto o Waze permanece rodando em 2o plano
                    mHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            MediaBridgeService.bringHomeToFrontIfAllowed(MainActivity.this);
                        }
                    }, 1500L);
                    mHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            MediaBridgeService.bringHomeToFrontIfAllowed(MainActivity.this);
                        }
                    }, 2400L);
                    mHandler.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            MediaBridgeService.bringHomeToFrontIfAllowed(MainActivity.this);
                        }
                    }, 3600L);
                }

                // Retoma a ultima musica ou video automaticamente em 2o plano mantendo a Home na tela
                mHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!MediaBridgeService.isCurrentlyPlaying()) {
                            MediaBridgeService.resumeLastMediaApp(MainActivity.this, null);
                        }
                    }
                }, mediaResumeDelay);
            }
        }, 1600L);
    }

    private boolean isProcessRunning(String targetPkg) {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs == null) return false;
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.pkgList == null) continue;
                for (String pkg : p.pkgList) {
                    if (targetPkg.equals(pkg)) return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        MediaBridgeService.setListener(this);
        refreshDockCustomSlot();
        updateClockAndSystemInfo();
        updateMediaProgressUi();
        mHandler.removeCallbacks(mSystemTickRunnable);
        mHandler.removeCallbacks(mMediaTickRunnable);
        mHandler.post(mSystemTickRunnable);
        mHandler.post(mMediaTickRunnable);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
            DockOverlayService.hide(this);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.hasExtra(EXTRA_TOGGLE_THEME)) {
            mNightMode = intent.getBooleanExtra(EXTRA_TOGGLE_THEME, mNightMode);
            mPrefs.edit().putBoolean(KEY_NIGHT_MODE, mNightMode).apply();
            applyTheme();
            return;
        }
        if (intent != null && intent.getBooleanExtra(EXTRA_OPEN_APPS, false)) {
            showPanel(true);
        } else {
            showPanel(false);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mSystemTickRunnable);
        mHandler.removeCallbacks(mMediaTickRunnable);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        MediaBridgeService.setListener(null);
        if (mLocationManager != null) {
            try {
                mLocationManager.removeUpdates(this);
            } catch (Throwable ignored) {
            }
        }
        mExecutor.shutdownNow();
    }

    @Override
    public void onBackPressed() {
        if (mShowingApps) {
            showPanel(false);
        }
    }

    private void hideSystemBars() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        );
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundedBg(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(color);
        gd.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) {
            gd.setStroke(dp(strokeDp), strokeColor);
        }
        return gd;
    }

    private GradientDrawable gradientCard(int startColor, int endColor, int radiusDp, int strokeColor) {
        GradientDrawable gd = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{startColor, endColor});
        gd.setCornerRadius(dp(radiusDp));
        gd.setStroke(dp(1), strokeColor);
        return gd;
    }

    /** Fundo arredondado com ripple: feedback imediato de toque (carro vibrando). */
    private Drawable touchBg(int color, int radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable content = roundedBg(color, radiusDp, strokeColor, strokeDp);
        GradientDrawable mask = roundedBg(Color.WHITE, radiusDp, 0, 0);
        return new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), content, mask);
    }

    /** Alvo de toque acessivel: clicavel, focavel e com descricao para leitores de tela. */
    private void makeTouchable(View v, String contentDescription) {
        v.setClickable(true);
        v.setFocusable(true);
        v.setContentDescription(contentDescription);
    }

    /** Icone vetorial tingido (res/drawable/ic_*.xml), sem glifo/emoji. */
    private ImageView makeIcon(int resId, int sizeDp, int tintColor) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(resId);
        iv.setColorFilter(tintColor);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return iv;
    }

    /** Icone composto a esquerda de um TextView (pills), tingido na cor do texto. */
    private void setPillIcon(TextView tv, int resId, int tintColor) {
        Drawable d = getResources().getDrawable(resId).mutate();
        d.setTint(tintColor);
        int sz = dp(20);
        d.setBounds(0, 0, sz, sz);
        tv.setCompoundDrawables(d, null, null, null);
        tv.setCompoundDrawablePadding(dp(6));
    }

    private Drawable buildMediaProgressDrawable() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x2EFFFFFF);
        bg.setCornerRadius(dp(4));

        GradientDrawable fg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{COLOR_ACCENT_DARK, COLOR_ACCENT});
        fg.setCornerRadius(dp(4));

        ClipDrawable clip = new ClipDrawable(fg, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable layer = new LayerDrawable(new Drawable[]{bg, clip});
        layer.setId(0, android.R.id.background);
        layer.setId(1, android.R.id.progress);
        return layer;
    }

    private void buildUi() {
        mRootLayout = new LinearLayout(this);
        mRootLayout.setOrientation(LinearLayout.HORIZONTAL);
        mRootLayout.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ================= DOCK LATERAL ESQUERDA (LADO DO MOTORISTA) =================
        mDockLayout = new LinearLayout(this);
        mDockLayout.setOrientation(LinearLayout.VERTICAL);
        mDockLayout.setGravity(Gravity.CENTER_HORIZONTAL);
        mDockLayout.setPadding(dp(6), dp(8), dp(6), dp(8));
        mRootLayout.addView(mDockLayout, new LinearLayout.LayoutParams(
                dp(80), ViewGroup.LayoutParams.MATCH_PARENT));

        mDockHomeBtn = addDockButton(R.drawable.ic_home, "Home", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPanel(false);
            }
        });

        addDockButton(R.drawable.ic_navigation, PKG_WAZE, PKG_MAPS, "Waze", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(PKG_WAZE, PKG_MAPS, "Waze");
            }
        });

        addDockButton(R.drawable.ic_music, PKG_APPLE_MUSIC, null, "Music", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(PKG_APPLE_MUSIC, mActiveMediaPkg, "Apple Music");
            }
        });

        addDockButton(R.drawable.ic_play, PKG_YOUTUBE, null, "YT Prem", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(PKG_YOUTUBE, null, "YouTube");
            }
        });

        LinearLayout customWrap = new LinearLayout(this);
        customWrap.setOrientation(LinearLayout.VERTICAL);
        customWrap.setGravity(Gravity.CENTER);
        customWrap.setPadding(dp(4), dp(6), dp(4), dp(6));
        customWrap.setBackground(touchBg(0x14FFFFFF, 14, 0x3338BDF8, 1));
        makeTouchable(customWrap, "Ultimo app usado: " + mCustomLabel);
        mDockCustomWrapView = customWrap;
        LinearLayout.LayoutParams customLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        customLp.setMargins(0, dp(3), 0, dp(3));

        mDockCustomIconView = new ImageView(this);
        mDockCustomIconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mDockCustomIconView.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        customWrap.addView(mDockCustomIconView);

        mDockCustomLabelView = new TextView(this);
        mDockCustomLabelView.setText(mCustomLabel);
        mDockCustomLabelView.setTextColor(0xDDE2E8F0);
        mDockCustomLabelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mDockCustomLabelView.setTypeface(Typeface.DEFAULT_BOLD);
        mDockCustomLabelView.setSingleLine(true);
        mDockCustomLabelView.setEllipsize(TextUtils.TruncateAt.END);
        mDockCustomLabelView.setGravity(Gravity.CENTER);
        customWrap.addView(mDockCustomLabelView);

        customWrap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(mCustomPkg, null, mCustomLabel);
            }
        });
        customWrap.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showPanel(true);
                Toast.makeText(MainActivity.this,
                        "Este atalho mostra o ultimo app usado", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        mDockLayout.addView(customWrap, customLp);

        mDockAppsBtn = addDockButton(R.drawable.ic_apps, "Apps", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPanel(!mShowingApps);
            }
        });

        // ================= CONTEUDO PRINCIPAL (DIREITA DA DOCK) =================
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        mRootLayout.addView(rightCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        // ---- Barra de Status Automotiva ----
        mTopBar = new LinearLayout(this);
        mTopBar.setOrientation(LinearLayout.HORIZONTAL);
        mTopBar.setGravity(Gravity.CENTER_VERTICAL);
        mTopBar.setPadding(dp(14), dp(6), dp(14), dp(6));
        rightCol.addView(mTopBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        mClockText = new TextView(this);
        mClockText.setText("00:00");
        mClockText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        mClockText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        mTopBar.addView(mClockText);

        mDateText = new TextView(this);
        mDateText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mDateText.setPadding(dp(10), 0, dp(10), 0);
        mTopBar.addView(mDateText);

        mNetBadge = makePill("4G Claro", 0x2234D399, COLOR_OK);
        setPillIcon(mNetBadge, R.drawable.ic_signal, COLOR_OK);
        mTopBar.addView(mNetBadge);

        mRadarBadge = makePill("Radar", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(mRadarBadge, R.drawable.ic_warning, COLOR_TEXT_DIM);
        makeTouchable(mRadarBadge, "Abrir RadarBot");
        mRadarBadge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(resolveRadarBotPackage(), null, "RadarBot");
            }
        });
        mTopBar.addView(mRadarBadge);

        View spacer = new View(this);
        mTopBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // Medidor/Turbo RAM saiu da topbar (diagnostico, nao direcao): vive no painel Apps.
        mThemeBtn = makePill("Noite", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(mThemeBtn, R.drawable.ic_moon, COLOR_TEXT);
        makeTouchable(mThemeBtn, "Alternar tema dia e noite");
        mThemeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mNightMode = !mNightMode;
                mPrefs.edit().putBoolean(KEY_NIGHT_MODE, mNightMode).apply();
                applyTheme();
            }
        });
        mTopBar.addView(mThemeBtn);

        // ---- Area dos Paineis (Home ou App Drawer) ----
        FrameLayout contentFrame = new FrameLayout(this);
        contentFrame.setPadding(dp(12), dp(8), dp(12), dp(12));
        rightCol.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildHomePanel(contentFrame);
        buildAppsPanel(contentFrame);
        showPanel(false);

        setContentView(mRootLayout);
    }

    private LinearLayout addDockButton(int iconRes, String label, boolean active,
                                       View.OnClickListener listener) {
        return addDockButton(iconRes, null, null, label, active, listener);
    }

    // Fixo da dock com icone real do app (v3.9.1, pedido dele apos ver o
    // TuneIn no slot): sem filtro de cor; fallback p/ o vetor se nao houver.
    private LinearLayout addDockButton(int iconRes, String pkg, String fallbackPkg,
                                       String label, boolean active,
                                       View.OnClickListener listener) {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER);
        ImageView icon = makeIcon(iconRes, 28, active ? COLOR_ACCENT : COLOR_TEXT);
        android.graphics.drawable.Drawable real = LastAppSlot.icon(this, pkg);
        if (real == null) real = LastAppSlot.icon(this, fallbackPkg);
        if (real != null) {
            icon.setImageDrawable(real);
            icon.setColorFilter(null);
            icon.setTag("real");
        }
        btn.addView(icon);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(active ? COLOR_ACCENT : COLOR_TEXT);
        tv.setPadding(0, dp(3), 0, 0);
        btn.addView(tv);
        btn.setTag(new View[]{icon, tv});
        styleDockButton(btn, active);
        btn.setOnClickListener(listener);
        makeTouchable(btn, label);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.setMargins(0, dp(3), 0, dp(3));
        mDockLayout.addView(btn, lp);
        return btn;
    }

    private void styleDockButton(LinearLayout btn, boolean active) {
        btn.setBackground(active
                ? touchBg(0x3338BDF8, 14, 0x8838BDF8, 1)
                : touchBg(0x14FFFFFF, 14, 0x1AFFFFFF, 1));
        View[] parts = (View[]) btn.getTag();
        if (parts != null) {
            if (!"real".equals(parts[0].getTag())) {
                ((ImageView) parts[0]).setColorFilter(active ? COLOR_ACCENT : COLOR_TEXT);
            }
            ((TextView) parts[1]).setTextColor(active ? COLOR_ACCENT : COLOR_TEXT);
        }
    }

    private TextView makePill(String text, int bgColor, int textColor) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setMinHeight(dp(48));
        tv.setPadding(dp(14), dp(6), dp(14), dp(6));
        tv.setBackground(touchBg(bgColor, 16, textColor & 0x55FFFFFF, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), 0, dp(3), 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void buildHomePanel(FrameLayout parent) {
        mHomePanel = new LinearLayout(this);
        mHomePanel.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(mHomePanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ========= ESQUERDA (45%): TRAJETO WAZE/MAPS + RADARBOT + VELOCIMETRO =========
        mNavCard = new LinearLayout(this);
        mNavCard.setOrientation(LinearLayout.VERTICAL);
        mNavCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 45f);
        navLp.setMargins(0, 0, dp(10), 0);
        mHomePanel.addView(mNavCard, navLp);

        // Header do Cockpit
        LinearLayout navHeader = new LinearLayout(this);
        navHeader.setOrientation(LinearLayout.HORIZONTAL);
        navHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView navTitle = new TextView(this);
        navTitle.setText("NAVEGAÇÃO");
        navTitle.setTextColor(COLOR_ACCENT);
        navTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        navTitle.setTypeface(Typeface.DEFAULT_BOLD);
        navHeader.addView(navTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mGpsStatus = new TextView(this);
        mGpsStatus.setText("GPS buscando...");
        mGpsStatus.setTextColor(COLOR_TEXT_DIM);
        mGpsStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        navHeader.addView(mGpsStatus);
        mNavCard.addView(navHeader);

        // ---- Linha 1: Card Trajeto Waze/Google Maps (ao vivo, largura cheia) ----
        mNavInfoCard = new LinearLayout(this);
        mNavInfoCard.setOrientation(LinearLayout.VERTICAL);
        mNavInfoCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        mNavInfoCard.setBackground(touchBg(0x330284C7, 14, 0x6638BDF8, 1));
        makeTouchable(mNavInfoCard, "Abrir navegação");
        mNavInfoCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(mActiveNavPkg, PKG_WAZE, "Navegação");
            }
        });
        LinearLayout.LayoutParams navInfoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navInfoLp.setMargins(0, dp(10), 0, dp(8));

        mNavInfoSource = new TextView(this);
        mNavInfoSource.setText("TRAJETO • WAZE / GOOGLE MAPS");
        mNavInfoSource.setTextColor(COLOR_ACCENT);
        mNavInfoSource.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        mNavInfoSource.setTypeface(Typeface.DEFAULT_BOLD);
        mNavInfoCard.addView(mNavInfoSource);

        mNavInfoPrimary = new TextView(this);
        mNavInfoPrimary.setText("Nenhuma rota ativa");
        mNavInfoPrimary.setTextColor(Color.WHITE);
        // v3.8.5: 30sp -> 23sp, proporcional ao card de radares (20sp) e a midia (21sp)
        mNavInfoPrimary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 23);
        mNavInfoPrimary.setTypeface(Typeface.DEFAULT_BOLD);
        mNavInfoPrimary.setMaxLines(2);
        mNavInfoPrimary.setEllipsize(TextUtils.TruncateAt.END);
        mNavInfoPrimary.setPadding(0, dp(3), 0, 0);
        mNavInfoCard.addView(mNavInfoPrimary);

        mNavInfoSecondary = new TextView(this);
        mNavInfoSecondary.setText("Inicie uma rota no Waze ou Maps");
        mNavInfoSecondary.setTextColor(0xFFCBD5E1);
        mNavInfoSecondary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        mNavInfoSecondary.setSingleLine(true);
        mNavInfoSecondary.setEllipsize(TextUtils.TruncateAt.END);
        mNavInfoSecondary.setPadding(0, dp(2), 0, 0);
        mNavInfoCard.addView(mNavInfoSecondary);

        mNavCard.addView(mNavInfoCard, navInfoLp);

        // ---- Linha 2: Card de alerta de radar (sem marca, com placa de limite) ----
        mRadarInfoCard = new LinearLayout(this);
        mRadarInfoCard.setOrientation(LinearLayout.HORIZONTAL);
        mRadarInfoCard.setGravity(Gravity.CENTER_VERTICAL);
        mRadarInfoCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        mRadarInfoCard.setBackground(touchBg(0x14FFFFFF, 14, 0x33FFFFFF, 1));
        makeTouchable(mRadarInfoCard, "Abrir RadarBot");
        mRadarInfoCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(resolveRadarBotPackage(), null, "RadarBot");
            }
        });

        LinearLayout radarTextCol = new LinearLayout(this);
        radarTextCol.setOrientation(LinearLayout.VERTICAL);
        mRadarInfoCard.addView(radarTextCol,
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mRadarInfoBadge = new TextView(this);
        mRadarInfoBadge.setText("ALERTA DE RADAR");
        mRadarInfoBadge.setTextColor(COLOR_TEXT_DIM);
        mRadarInfoBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        mRadarInfoBadge.setTypeface(Typeface.DEFAULT_BOLD);
        radarTextCol.addView(mRadarInfoBadge);

        mRadarInfoTitle = new TextView(this);
        mRadarInfoTitle.setText("Sem alerta no momento");
        mRadarInfoTitle.setTextColor(Color.WHITE);
        mRadarInfoTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        mRadarInfoTitle.setTypeface(Typeface.DEFAULT_BOLD);
        mRadarInfoTitle.setMaxLines(2);
        mRadarInfoTitle.setEllipsize(TextUtils.TruncateAt.END);
        mRadarInfoTitle.setPadding(0, dp(3), 0, 0);
        radarTextCol.addView(mRadarInfoTitle);

        mRadarInfoDetail = new TextView(this);
        mRadarInfoDetail.setText("Toque para abrir alertas em tempo real");
        mRadarInfoDetail.setTextColor(COLOR_TEXT);
        mRadarInfoDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mRadarInfoDetail.setMaxLines(2);
        mRadarInfoDetail.setEllipsize(TextUtils.TruncateAt.END);
        mRadarInfoDetail.setPadding(0, dp(2), 0, 0);
        radarTextCol.addView(mRadarInfoDetail);

        // Placa circular de limite (estilo sinalizacao): so aparece em alerta
        // quando o limite daquele radar veio no texto do alerta.
        mRadarLimitSign = new TextView(this);
        mRadarLimitSign.setGravity(Gravity.CENTER);
        mRadarLimitSign.setTextColor(0xFF111827);
        mRadarLimitSign.setTypeface(Typeface.DEFAULT_BOLD);
        mRadarLimitSign.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        mRadarLimitSign.setLineSpacing(0f, 0.9f);
        GradientDrawable signBg = new GradientDrawable();
        signBg.setShape(GradientDrawable.OVAL);
        signBg.setColor(Color.WHITE);
        signBg.setStroke(dp(6), 0xFFDC2626);
        mRadarLimitSign.setBackground(signBg);
        mRadarLimitSign.setVisibility(View.GONE);
        LinearLayout.LayoutParams signLp = new LinearLayout.LayoutParams(dp(76), dp(76));
        signLp.setMargins(dp(10), 0, 0, 0);
        mRadarInfoCard.addView(mRadarLimitSign, signLp);

        LinearLayout.LayoutParams radarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        radarLp.setMargins(0, 0, 0, dp(6));
        mNavCard.addView(mRadarInfoCard, radarLp);

        // ---- Linha 3: Velocimetro GPS Ao Vivo na base ----
        LinearLayout speedBox = new LinearLayout(this);
        speedBox.setOrientation(LinearLayout.HORIZONTAL);
        speedBox.setGravity(Gravity.CENTER_VERTICAL);
        speedBox.setPadding(dp(6), dp(2), dp(6), dp(2));

        mSpeedValue = new TextView(this);
        mSpeedValue.setText("0");
        mSpeedValue.setTextColor(Color.WHITE);
        mSpeedValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 68);
        mSpeedValue.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        mSpeedValue.setIncludeFontPadding(false);
        speedBox.addView(mSpeedValue);

        LinearLayout speedLabels = new LinearLayout(this);
        speedLabels.setOrientation(LinearLayout.VERTICAL);
        speedLabels.setPadding(dp(10), 0, 0, 0);

        TextView speedUnit = new TextView(this);
        speedUnit.setText("km/h");
        speedUnit.setTextColor(COLOR_ACCENT);
        speedUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        speedUnit.setTypeface(Typeface.DEFAULT_BOLD);
        speedLabels.addView(speedUnit);

        TextView speedSub = new TextView(this);
        speedSub.setText("Velocímetro GPS Ao Vivo");
        speedSub.setTextColor(COLOR_TEXT_DIM);
        speedSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        speedLabels.addView(speedSub);

        speedBox.addView(speedLabels);
        mNavCard.addView(speedBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ========= DIREITA (55%): MIDIA AMPLIADA COM CAPA, LETRA SINCRONIZADA E VIDEO =========
        mMediaCard = new LinearLayout(this);
        mMediaCard.setOrientation(LinearLayout.VERTICAL);
        mMediaCard.setPadding(dp(16), dp(12), dp(16), dp(12));
        mHomePanel.addView(mMediaCard, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 55f));

        // Cabecalho Media
        LinearLayout mediaHeader = new LinearLayout(this);
        mediaHeader.setOrientation(LinearLayout.HORIZONTAL);
        mediaHeader.setGravity(Gravity.CENTER_VERTICAL);

        mMediaAppLabel = new TextView(this);
        mMediaAppLabel.setText("APPLE MUSIC");
        mMediaAppLabel.setTextColor(COLOR_ACCENT);
        mMediaAppLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mMediaAppLabel.setTypeface(Typeface.DEFAULT_BOLD);
        mediaHeader.addView(mMediaAppLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mLyricsToggleBtn = makePill("Letra", 0x330284C7, COLOR_TEXT);
        setPillIcon(mLyricsToggleBtn, R.drawable.ic_mic, COLOR_ACCENT);
        makeTouchable(mLyricsToggleBtn, "Mostrar ou ocultar a letra");
        mLyricsToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (mVideoModeActive) {
                    setMediaCardMode(false);
                } else {
                    mShowLyrics = !mShowLyrics;
                    mLyricsContainer.setVisibility(mShowLyrics ? View.VISIBLE : View.GONE);
                    refreshMediaModeButtons();
                }
            }
        });
        LinearLayout.LayoutParams lyrBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lyrBtnLp.setMargins(0, 0, dp(6), 0);
        mediaHeader.addView(mLyricsToggleBtn, lyrBtnLp);

        mVideoToggleBtn = makePill("Vídeo", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(mVideoToggleBtn, R.drawable.ic_video, COLOR_TEXT_DIM);
        makeTouchable(mVideoToggleBtn, "Alternar janela de vídeo");
        mVideoToggleBtn.setVisibility(View.GONE);
        mVideoToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setMediaCardMode(!mVideoModeActive);
            }
        });
        LinearLayout.LayoutParams vidBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vidBtnLp.setMargins(0, 0, dp(6), 0);
        mediaHeader.addView(mVideoToggleBtn, vidBtnLp);

        ImageView fullBtn = makeIcon(R.drawable.ic_fullscreen, 24, COLOR_TEXT);
        fullBtn.setPadding(dp(12), dp(12), dp(12), dp(12));
        fullBtn.setBackground(touchBg(0x14FFFFFF, 12, 0x33FFFFFF, 1));
        makeTouchable(fullBtn, "Abrir mídia em tela cheia");
        fullBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        fullBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(mActiveMediaPkg, PKG_APPLE_MUSIC, "Mídia");
            }
        });
        mediaHeader.addView(fullBtn);
        mMediaCard.addView(mediaHeader);

        // Container central compartilhado (alterna entre [Capa+Album+Letra] e [Janela de Video 16:9])
        FrameLayout mediaBodySlot = new FrameLayout(this);
        LinearLayout.LayoutParams bodySlotLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        bodySlotLp.setMargins(0, dp(8), 0, dp(8));
        mMediaCard.addView(mediaBodySlot, bodySlotLp);

        // --- MODO A: CAPA + DADOS DO ALBUM + LETRA SINCRONIZADA ---
        mMusicContentGroup = new LinearLayout(this);
        mMusicContentGroup.setOrientation(LinearLayout.VERTICAL);
        mediaBodySlot.addView(mMusicContentGroup, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout artRow = new LinearLayout(this);
        artRow.setOrientation(LinearLayout.HORIZONTAL);
        artRow.setGravity(Gravity.CENTER_VERTICAL);
        artRow.setPadding(0, dp(2), 0, dp(10));
        mMusicContentGroup.addView(artRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout artFrame = new FrameLayout(this);
        mArtFrame = artFrame;
        artFrame.setBackground(gradientCard(0xFF0C4A6E, 0xFF082F49, 14, 0x4438BDF8));
        artFrame.setClipToOutline(true);

        mAlbumPlaceholder = makeIcon(R.drawable.ic_music, 36, 0xDDFFFFFF);
        mAlbumPlaceholder.setPadding(dp(18), dp(18), dp(18), dp(18));
        artFrame.addView(mAlbumPlaceholder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mAlbumArtView = new ImageView(this);
        mAlbumArtView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mAlbumArtView.setVisibility(View.GONE);
        artFrame.addView(mAlbumArtView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        makeTouchable(artFrame, "Abrir o app de música");
        artFrame.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(mActiveMediaPkg, PKG_APPLE_MUSIC, "Apple Music");
            }
        });
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(dp(84), dp(84));
        artFrame.setTag(artLp);
        artLp.setMargins(0, 0, dp(14), 0);
        artRow.addView(artFrame, artLp);

        LinearLayout metaCol = new LinearLayout(this);
        metaCol.setOrientation(LinearLayout.VERTICAL);

        mMediaTitle = new TextView(this);
        mMediaTitle.setText("Toque para ouvir");
        mMediaTitle.setTextColor(Color.WHITE);
        mMediaTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        mMediaTitle.setTypeface(Typeface.DEFAULT_BOLD);
        mMediaTitle.setSingleLine(true);
        mMediaTitle.setEllipsize(TextUtils.TruncateAt.END);
        metaCol.addView(mMediaTitle);

        mMediaArtist = new TextView(this);
        mMediaArtist.setText("Apple Music");
        mMediaArtist.setTextColor(0xFFCBD5E1);
        mMediaArtist.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        mMediaArtist.setSingleLine(true);
        mMediaArtist.setEllipsize(TextUtils.TruncateAt.END);
        mMediaArtist.setPadding(0, dp(3), 0, 0);
        metaCol.addView(mMediaArtist);

        mMediaAlbum = new TextView(this);
        mMediaAlbum.setText("Toque em reproduzir para retomar");
        mMediaAlbum.setTextColor(COLOR_TEXT_DIM);
        mMediaAlbum.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mMediaAlbum.setSingleLine(true);
        mMediaAlbum.setEllipsize(TextUtils.TruncateAt.END);
        mMediaAlbum.setPadding(0, dp(2), 0, 0);
        metaCol.addView(mMediaAlbum);

        artRow.addView(metaCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // Caixa Central de Letra Sincronizada Ao Vivo (Estilo Apple Music)
        mLyricsContainer = new LinearLayout(this);
        mLyricsContainer.setOrientation(LinearLayout.VERTICAL);
        mLyricsContainer.setGravity(Gravity.CENTER_VERTICAL);
        mLyricsContainer.setPadding(dp(14), dp(6), dp(14), dp(6));
        mLyricsContainer.setBackground(roundedBg(0x45000000, 14, 0x3338BDF8, 1));
        LinearLayout.LayoutParams lyrBoxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);

        LinearLayout lyrHeaderRow = new LinearLayout(this);
        lyrHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        lyrHeaderRow.setGravity(Gravity.CENTER_VERTICAL);

        mLyricsTag = new TextView(this);
        mLyricsTag.setText("LETRA AO VIVO");
        mLyricsTag.setTextColor(COLOR_ACCENT);
        mLyricsTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        mLyricsTag.setTypeface(Typeface.DEFAULT_BOLD);
        lyrHeaderRow.addView(mLyricsTag, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView syncMinus = new TextView(this);
        syncMinus.setText("−0.5s");
        syncMinus.setTextColor(COLOR_TEXT);
        syncMinus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        syncMinus.setTypeface(Typeface.DEFAULT_BOLD);
        syncMinus.setGravity(Gravity.CENTER);
        syncMinus.setMinWidth(dp(56));
        syncMinus.setMinHeight(dp(48));
        syncMinus.setPadding(dp(10), dp(6), dp(10), dp(6));
        syncMinus.setBackground(touchBg(0x14FFFFFF, 10, 0x3338BDF8, 1));
        makeTouchable(syncMinus, "Ajustar sincronia da letra");
        syncMinus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mLyricOffsetMs -= 500L;
                updateMediaProgressUi();
            }
        });
        LinearLayout.LayoutParams smLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        smLp.setMargins(0, 0, dp(4), 0);
        lyrHeaderRow.addView(syncMinus, smLp);

        TextView syncPlus = new TextView(this);
        syncPlus.setText("+0.5s");
        syncPlus.setTextColor(COLOR_TEXT);
        syncPlus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        syncPlus.setTypeface(Typeface.DEFAULT_BOLD);
        syncPlus.setGravity(Gravity.CENTER);
        syncPlus.setMinWidth(dp(56));
        syncPlus.setMinHeight(dp(48));
        syncPlus.setPadding(dp(10), dp(6), dp(10), dp(6));
        syncPlus.setBackground(touchBg(0x14FFFFFF, 10, 0x3338BDF8, 1));
        makeTouchable(syncPlus, "Ajustar sincronia da letra");
        syncPlus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mLyricOffsetMs += 500L;
                updateMediaProgressUi();
            }
        });
        lyrHeaderRow.addView(syncPlus);
        mLyricsContainer.addView(lyrHeaderRow);

        mLyricPrev = new TextView(this);
        mLyricPrev.setText("");
        mLyricPrev.setTextColor(0x73CBD5E1);
        mLyricPrev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        mLyricPrev.setIncludeFontPadding(false);
        mLyricPrev.setSingleLine(true);
        mLyricPrev.setEllipsize(TextUtils.TruncateAt.END);
        mLyricPrev.setPadding(0, dp(4), 0, dp(2));
        mLyricsContainer.addView(mLyricPrev);

        mLyricCurrent = new TextView(this);
        mLyricCurrent.setText("Reproduza uma música para ver a letra sincronizada");
        mLyricCurrent.setTextColor(Color.WHITE);
        mLyricCurrent.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        mLyricCurrent.setIncludeFontPadding(false);
        mLyricCurrent.setTypeface(Typeface.DEFAULT_BOLD);
        mLyricCurrent.setMaxLines(2);
        mLyricCurrent.setEllipsize(TextUtils.TruncateAt.END);
        mLyricCurrent.setLineSpacing(dp(1), 1f);
        mLyricsContainer.addView(mLyricCurrent);

        mLyricNext = new TextView(this);
        mLyricNext.setText("");
        mLyricNext.setTextColor(0x99CBD5E1);
        mLyricNext.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        mLyricNext.setIncludeFontPadding(false);
        mLyricNext.setSingleLine(true);
        mLyricNext.setEllipsize(TextUtils.TruncateAt.END);
        mLyricNext.setPadding(0, dp(3), 0, 0);
        mLyricsContainer.addView(mLyricNext);

        mMusicContentGroup.addView(mLyricsContainer, lyrBoxLp);

        // --- MODO B: JANELA DE VIDEO (OCUPA O ESPACO DE CAPA + ALBUM + LETRA) ---
        mVideoModeContainer = new FrameLayout(this);
        mVideoModeContainer.setBackground(gradientCard(0xFF0C4A6E, 0xFF090D16, 14, 0x6638BDF8));
        mVideoModeContainer.setClipToOutline(true);
        mVideoModeContainer.setVisibility(View.GONE);
        mediaBodySlot.addView(mVideoModeContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mVideoThumbView = new ImageView(this);
        mVideoThumbView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        mVideoThumbView.setVisibility(View.GONE);
        mVideoModeContainer.addView(mVideoThumbView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mVideoPlaceholder = makeIcon(R.drawable.ic_video, 56, 0x88FFFFFF);
        mVideoPlaceholder.setPadding(dp(24), dp(24), dp(24), dp(24));
        mVideoModeContainer.addView(mVideoPlaceholder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Sobreposicao escura + botoes para encaixar o player real neste quadro ou expandir
        LinearLayout videoOverlay = new LinearLayout(this);
        videoOverlay.setOrientation(LinearLayout.VERTICAL);
        videoOverlay.setGravity(Gravity.CENTER);
        videoOverlay.setPadding(dp(12), dp(10), dp(12), dp(10));
        videoOverlay.setBackgroundColor(0x99050811);
        mVideoModeContainer.addView(videoOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView vidTag = new TextView(this);
        vidTag.setText("VÍDEO EM REPRODUÇÃO");
        vidTag.setTextColor(COLOR_ACCENT);
        vidTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        vidTag.setTypeface(Typeface.DEFAULT_BOLD);
        vidTag.setGravity(Gravity.CENTER);
        videoOverlay.addView(vidTag);

        mVideoTitleOverlay = new TextView(this);
        mVideoTitleOverlay.setText("Vídeo ativo");
        mVideoTitleOverlay.setTextColor(Color.WHITE);
        mVideoTitleOverlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        mVideoTitleOverlay.setTypeface(Typeface.DEFAULT_BOLD);
        mVideoTitleOverlay.setMaxLines(2);
        mVideoTitleOverlay.setEllipsize(TextUtils.TruncateAt.END);
        mVideoTitleOverlay.setGravity(Gravity.CENTER);
        mVideoTitleOverlay.setPadding(0, dp(4), 0, dp(2));
        videoOverlay.addView(mVideoTitleOverlay);

        mVideoChannelOverlay = new TextView(this);
        mVideoChannelOverlay.setText("YouTube");
        mVideoChannelOverlay.setTextColor(0xFFCBD5E1);
        mVideoChannelOverlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        mVideoChannelOverlay.setSingleLine(true);
        mVideoChannelOverlay.setEllipsize(TextUtils.TruncateAt.END);
        mVideoChannelOverlay.setGravity(Gravity.CENTER);
        mVideoChannelOverlay.setPadding(0, 0, 0, dp(10));
        videoOverlay.addView(mVideoChannelOverlay);

        TextView dockVideoHereBtn = new TextView(this);
        dockVideoHereBtn.setText("EXIBIR VÍDEO NESTA JANELA");
        dockVideoHereBtn.setTextColor(Color.WHITE);
        dockVideoHereBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dockVideoHereBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dockVideoHereBtn.setGravity(Gravity.CENTER);
        dockVideoHereBtn.setMinHeight(dp(56));
        dockVideoHereBtn.setPadding(dp(14), dp(10), dp(14), dp(10));
        dockVideoHereBtn.setBackground(touchBg(COLOR_ACCENT_DARK, 12, 0x8838BDF8, 1));
        makeTouchable(dockVideoHereBtn, "Exibir vídeo nesta janela");
        dockVideoHereBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchVideoInsideCardSlot();
            }
        });
        videoOverlay.addView(dockVideoHereBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView expandVideoBtn = new TextView(this);
        expandVideoBtn.setText("Abrir na área delimitada grande");
        expandVideoBtn.setTextColor(0xFFE2E8F0);
        expandVideoBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        expandVideoBtn.setGravity(Gravity.CENTER);
        expandVideoBtn.setMinHeight(dp(48));
        expandVideoBtn.setPadding(dp(12), dp(10), dp(12), dp(10));
        expandVideoBtn.setBackground(touchBg(0x14FFFFFF, 10, 0x33FFFFFF, 1));
        makeTouchable(expandVideoBtn, "Abrir vídeo na área grande");
        expandVideoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchPackageWithFallback(mActiveMediaPkg, PKG_YOUTUBE, "Vídeo");
            }
        });
        videoOverlay.addView(expandVideoBtn);

        // Barra de Progresso Estilizada + Tempos mm:ss ao vivo
        mMediaProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        mMediaProgress.setMax(1000);
        mMediaProgress.setProgress(0);
        mMediaProgress.setProgressDrawable(buildMediaProgressDrawable());
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        progLp.setMargins(0, 0, 0, dp(3));
        mMediaCard.addView(mMediaProgress, progLp);

        LinearLayout timeRow = new LinearLayout(this);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        mMediaCurTime = new TextView(this);
        mMediaCurTime.setText("0:00");
        mMediaCurTime.setTextColor(0xFFCBD5E1);
        mMediaCurTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mMediaCurTime.setTypeface(Typeface.MONOSPACE);
        timeRow.addView(mMediaCurTime, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mMediaDurTime = new TextView(this);
        mMediaDurTime.setText("--:--");
        mMediaDurTime.setTextColor(0xFF94A3B8);
        mMediaDurTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mMediaDurTime.setTypeface(Typeface.MONOSPACE);
        mMediaDurTime.setGravity(Gravity.END);
        timeRow.addView(mMediaDurTime);

        LinearLayout.LayoutParams timeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        timeLp.setMargins(0, 0, 0, dp(6));
        mMediaCard.addView(timeRow, timeLp);

        // Controles Automotivos Grandes (Anterior / Play-Pause / Proxima)
        LinearLayout controlsRow = new LinearLayout(this);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        mMediaCard.addView(controlsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(76)));

        addMediaControl(controlsRow, R.drawable.ic_skip_prev, 56, 0x14FFFFFF, "Faixa anterior", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MediaBridgeService.skipPrevious(MainActivity.this);
            }
        });
        mPlayPauseBtn = addMediaControl(controlsRow, R.drawable.ic_play, 72, COLOR_ACCENT_DARK, "Reproduzir ou pausar", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MediaBridgeService.togglePlayPause(MainActivity.this);
            }
        });
        addMediaControl(controlsRow, R.drawable.ic_skip_next, 56, 0x14FFFFFF, "Próxima faixa", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                MediaBridgeService.skipNext(MainActivity.this);
            }
        });
    }

    private ImageView addMediaControl(LinearLayout row, int iconRes, int sizeDp, int bgColor,
                                      String contentDescription,
                                      View.OnClickListener listener) {
        ImageView btn = makeIcon(iconRes, sizeDp * 2 / 5, Color.WHITE);
        btn.setPadding(dp(sizeDp / 4), dp(sizeDp / 4), dp(sizeDp / 4), dp(sizeDp / 4));
        btn.setBackground(touchBg(bgColor, sizeDp / 2, 0x33FFFFFF, 1));
        btn.setOnClickListener(listener);
        makeTouchable(btn, contentDescription);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        lp.setMargins(dp(14), 0, dp(14), 0);
        row.addView(btn, lp);
        return btn;
    }

    private void buildAppsPanel(FrameLayout parent) {
        mAppsPanel = new LinearLayout(this);
        mAppsPanel.setOrientation(LinearLayout.VERTICAL);
        mAppsPanel.setPadding(dp(14), dp(12), dp(14), dp(12));
        mAppsPanel.setBackground(roundedBg(0xEE0B1220, 18, 0x22FFFFFF, 1));
        parent.addView(mAppsPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(10));

        TextView title = new TextView(this);
        title.setText("TODOS OS APPS  •  A dock mostra o ultimo app usado");
        title.setTextColor(COLOR_ACCENT);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mRamBadge = makePill("RAM", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(mRamBadge, R.drawable.ic_bolt, COLOR_ACCENT);
        makeTouchable(mRamBadge, "Memória livre. Toque para limpar processos em segundo plano");
        mRamBadge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                runTurboRamClean();
            }
        });
        header.addView(mRamBadge);

        TextView settingsBtn = makePill("Ajustes Android", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(settingsBtn, R.drawable.ic_tune, COLOR_TEXT_DIM);
        makeTouchable(settingsBtn, "Abrir ajustes do Android");
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_SETTINGS));
                } catch (Throwable ignored) {
                }
            }
        });
        header.addView(settingsBtn);

        TextView closeBtn = makePill("Fechar", 0x14FFFFFF, COLOR_TEXT);
        setPillIcon(closeBtn, R.drawable.ic_close, COLOR_TEXT_DIM);
        makeTouchable(closeBtn, "Fechar lista de apps");
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showPanel(false);
            }
        });
        header.addView(closeBtn);
        mAppsPanel.addView(header);

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        mAppsGrid = new GridLayout(this);
        mAppsGrid.setColumnCount(5);
        scroll.addView(mAppsGrid, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mAppsPanel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void showPanel(boolean showApps) {
        mShowingApps = showApps;
        mHomePanel.setVisibility(showApps ? View.GONE : View.VISIBLE);
        mAppsPanel.setVisibility(showApps ? View.VISIBLE : View.GONE);

        styleDockButton(mDockHomeBtn, !showApps);
        styleDockButton(mDockAppsBtn, showApps);

        if (showApps && mCachedApps.isEmpty()) {
            loadInstalledAppsAsync();
        }
    }

    private void applyTheme() {
        if (mNightMode) {
            mRootLayout.setBackgroundColor(0xFF070B14);
            mDockLayout.setBackgroundColor(0xFF0B1120);
            mTopBar.setBackgroundColor(0xCC0D1526);
            mClockText.setTextColor(Color.WHITE);
            mDateText.setTextColor(0xFF94A3B8);
            mThemeBtn.setText("Noite");
            setPillIcon(mThemeBtn, R.drawable.ic_moon, COLOR_TEXT);
            mNavCard.setBackground(gradientCard(0xFF111C33, 0xFF090F1C, 18, 0x2638BDF8));
            mMediaCard.setBackground(gradientCard(0xFF10233D, 0xFF0D111C, 18, 0x3338BDF8));
        } else {
            mRootLayout.setBackgroundColor(0xFF132238);
            mDockLayout.setBackgroundColor(0xFF0F1D30);
            mTopBar.setBackgroundColor(0xEE172A45);
            mClockText.setTextColor(Color.WHITE);
            mDateText.setTextColor(0xFFE2E8F0);
            mThemeBtn.setText("Dia");
            setPillIcon(mThemeBtn, R.drawable.ic_sun, COLOR_WARN);
            mNavCard.setBackground(gradientCard(0xFF1E3A5F, 0xFF112240, 18, 0x6638BDF8));
            mMediaCard.setBackground(gradientCard(0xFF1D4E79, 0xFF1E293B, 18, 0x6638BDF8));
        }
    }

    private void runTurboRamClean() {
        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return;

        long beforeMb = getAvailableRamMb(am);
        int cleaned = 0;
        List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
        if (procs != null) {
            for (ActivityManager.RunningAppProcessInfo p : procs) {
                if (p.pkgList == null) continue;
                for (String pkg : p.pkgList) {
                    if (isProtectedPackage(pkg)) continue;
                    try {
                        am.killBackgroundProcesses(pkg);
                        cleaned++;
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        System.gc();
        updateClockAndSystemInfo();
        long afterMb = getAvailableRamMb(am);
        long diff = Math.max(0, afterMb - beforeMb);
        Toast.makeText(this,
                "Turbo RAM: " + afterMb + " MB livres (+" + diff + " MB, " + cleaned + " processos limpos)",
                Toast.LENGTH_SHORT).show();
    }

    private boolean isProtectedPackage(String pkg) {
        return pkg == null
                || pkg.equals(getPackageName())
                || pkg.equals(PKG_WAZE)
                || pkg.equals(PKG_MAPS)
                || pkg.equals(PKG_RADAR_FREE)
                || pkg.equals(PKG_RADAR_PRO)
                || pkg.equals(PKG_APPLE_MUSIC)
                || pkg.equals(PKG_AMAZON_MUSIC)
                || pkg.equals(PKG_YOUTUBE)
                || pkg.equals(PKG_ZLINK)
                || pkg.startsWith("com.applepie.")
                || pkg.startsWith("com.tinker.")
                || pkg.startsWith("com.android.systemui")
                || pkg.startsWith("com.google.android.gms");
    }

    private long getAvailableRamMb(ActivityManager am) {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem / (1024L * 1024L);
    }

    private void updateClockAndSystemInfo() {
        Date now = new Date();
        mClockText.setText(mTimeFmt.format(now));
        mDateText.setText(mDateFmt.format(now).toUpperCase(Locale.ROOT));

        String netLabel = "Offline";
        int netBg = 0x22FBBF24;
        int netFg = COLOR_WARN;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm != null ? cm.getActiveNetworkInfo() : null;
            if (ni != null && ni.isConnected()) {
                if (ni.getType() == ConnectivityManager.TYPE_WIFI) {
                    netLabel = "Wi-Fi";
                    netBg = 0x2238BDF8;
                    netFg = COLOR_ACCENT;
                } else {
                    String carrier = "4G";
                    TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
                    if (tm != null && tm.getNetworkOperatorName() != null
                            && tm.getNetworkOperatorName().trim().length() > 0) {
                        carrier = tm.getNetworkOperatorName().trim();
                    }
                    netLabel = carrier + " 4G";
                    netBg = 0x2234D399;
                    netFg = COLOR_OK;
                }
            }
        } catch (Throwable ignored) {
        }
        mNetBadge.setText(netLabel);
        mNetBadge.setTextColor(netFg);
        mNetBadge.setBackground(touchBg(netBg, 16, netFg & 0x55FFFFFF, 1));
        setPillIcon(mNetBadge, R.drawable.ic_signal, netFg);

        ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            long avail = getAvailableRamMb(am);
            mRamBadge.setText("RAM " + avail + " MB");
        }
    }

    private void startGpsUpdates() {
        try {
            mLocationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
            if (mLocationManager != null) {
                if (mLocationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    mLocationManager.requestLocationUpdates(
                            LocationManager.GPS_PROVIDER, 1000L, 1f, this, Looper.getMainLooper());
                }
                if (mLocationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    mLocationManager.requestLocationUpdates(
                            LocationManager.NETWORK_PROVIDER, 5000L, 10f, this, Looper.getMainLooper());
                }
            }
        } catch (SecurityException se) {
            mGpsStatus.setText("Sem permissão GPS");
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onLocationChanged(Location location) {
        if (location == null) return;
        mGpsLocked = true;
        float speedMs = location.hasSpeed() ? location.getSpeed() : 0f;
        mCurrentSpeedKmh = Math.max(0f, speedMs * 3.6f);
        mSpeedValue.setText(String.valueOf(Math.round(mCurrentSpeedKmh)));
        int acc = Math.round(location.getAccuracy());
        mGpsStatus.setText("GPS OK (±" + acc + "m)");
        mGpsStatus.setTextColor(COLOR_OK);
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }

    @Override
    public void onProviderEnabled(String provider) {
        mGpsStatus.setText("GPS ativo");
    }

    @Override
    public void onProviderDisabled(String provider) {
        if (!mGpsLocked) {
            mGpsStatus.setText("GPS desligado");
        }
    }

    @Override
    public void onMediaUpdated(MediaBridgeService.MediaSnapshot snap) {
        if (snap == null) return;
        mCurrentMedia = snap;
        mActiveMediaPkg = snap.packageName;
        mMediaAppLabel.setText(snap.appLabel.toUpperCase(Locale.ROOT));
        mMediaTitle.setText(snap.title);
        mMediaArtist.setText(snap.artist);
        mMediaAlbum.setText(snap.album);
        mVideoTitleOverlay.setText(snap.title);
        mVideoChannelOverlay.setText(snap.artist + " • " + snap.appLabel);
        mPlayPauseBtn.setImageResource(snap.playing ? R.drawable.ic_pause : R.drawable.ic_play);

        if (snap.artwork != null) {
            mAlbumArtView.setImageBitmap(snap.artwork);
            mAlbumArtView.setVisibility(View.VISIBLE);
            mAlbumPlaceholder.setVisibility(View.GONE);
            mVideoThumbView.setImageBitmap(snap.artwork);
            mVideoThumbView.setVisibility(View.VISIBLE);
            mVideoPlaceholder.setVisibility(View.GONE);
        } else {
            mAlbumArtView.setVisibility(View.GONE);
            mAlbumPlaceholder.setVisibility(View.VISIBLE);
            mVideoThumbView.setVisibility(View.GONE);
            mVideoPlaceholder.setVisibility(View.VISIBLE);
        }

        // Detecta automaticamente se e app de video (YouTube, UniTV, Netflix, etc.)
        boolean isVid = isVideoPackage(snap.packageName);
        if (isVid != mIsCurrentMediaVideo) {
            mIsCurrentMediaVideo = isVid;
            mVideoToggleBtn.setVisibility(isVid ? View.VISIBLE : View.GONE);
            if (!isVid && mVideoModeActive) {
                setMediaCardMode(false);
            }
        }
        refreshMediaModeButtons();

        // Busca automatica da letra usando artista + faixa + album + duracao real (sincronia exata!)
        final String key = LyricsFetcher.makeKey(snap.artist, snap.title, snap.durationMs);
        if (!key.equals(mLastLyricsKey)) {
            mLastLyricsKey = key;
            mCurrentLyrics = null;
            mLyricOffsetMs = 0L;
            mLoadingLyrics = true;
            mLyricsTag.setText("LETRA AO VIVO");
            mLyricPrev.setText("");
            mLyricCurrent.setText("Buscando letra...");
            mLyricNext.setText("");
            LyricsFetcher.fetch(snap.artist, snap.title, snap.album, snap.durationMs, new LyricsFetcher.Callback() {
                @Override
                public void onLyricsLoaded(String cacheKey, LyricsFetcher.LyricsData data) {
                    if (!cacheKey.equals(mLastLyricsKey)) return;
                    mLoadingLyrics = false;
                    mCurrentLyrics = data;
                    updateMediaProgressUi();
                }
            });
        }

        updateMediaProgressUi();
    }

    private void updateMediaProgressUi() {
        MediaBridgeService.MediaSnapshot snap = mCurrentMedia;
        if (snap == null) return;

        long livePos = MediaBridgeService.getRealLivePositionMs();
        long dur = snap.durationMs;

        if (dur > 0L) {
            int permille = (int) Math.min(1000L, Math.max(0L, (livePos * 1000L) / dur));
            mMediaProgress.setIndeterminate(false);
            mMediaProgress.setProgress(permille);
            mMediaCurTime.setText(formatMs(livePos));
            mMediaDurTime.setText(formatMs(dur));
        } else {
            mMediaProgress.setIndeterminate(false);
            mMediaProgress.setProgress(0);
            mMediaCurTime.setText(livePos > 0L ? formatMs(livePos) : "0:00");
            mMediaDurTime.setText(snap.playing ? "AO VIVO" : "--:--");
        }

        updateLyricsDisplay(livePos, dur);
    }

    private void updateLyricsDisplay(long livePos, long dur) {
        if (!mShowLyrics || mLyricsContainer == null) return;
        if (mLoadingLyrics) return;

        LyricsFetcher.LyricsData data = mCurrentLyrics;
        if (data == null || data.isEmpty()) {
            mLyricsTag.setText("LETRA");
            mLyricPrev.setText("");
            mLyricCurrent.setText("Letra indisponível para esta faixa");
            mLyricNext.setText("Sincroniza automaticamente no Apple Music / Amazon / Spotify");
            return;
        }

        if (data.instrumental) {
            mLyricsTag.setText("INSTRUMENTAL");
            mLyricPrev.setText("");
            mLyricCurrent.setText("Faixa instrumental");
            mLyricNext.setText("");
            return;
        }

        String offsetSuffix = mLyricOffsetMs == 0L ? ""
                : String.format(Locale.US, " (%+.1fs)", mLyricOffsetMs / 1000.0);
        mLyricsTag.setText((data.synced ? "LETRA SINCRONIZADA" : "LETRA") + offsetSuffix);
        int idx = data.findActiveIndex(Math.max(0L, livePos + mLyricOffsetMs), dur);
        if (idx < 0 || idx >= data.lines.size()) return;

        String prev = idx > 0 ? data.lines.get(idx - 1).text : "";
        String curr = data.lines.get(idx).text;
        String next = (idx + 1) < data.lines.size() ? data.lines.get(idx + 1).text : "";

        mLyricPrev.setText(prev);
        mLyricCurrent.setText(curr);
        mLyricNext.setText(next);
    }

    private void setMediaCardMode(boolean videoMode) {
        mVideoModeActive = videoMode;
        mMusicContentGroup.setVisibility(videoMode ? View.GONE : View.VISIBLE);
        mVideoModeContainer.setVisibility(videoMode ? View.VISIBLE : View.GONE);
        refreshMediaModeButtons();
    }

    private void refreshMediaModeButtons() {
        if (mLyricsToggleBtn == null || mVideoToggleBtn == null) return;
        boolean lyrActive = !mVideoModeActive && mShowLyrics;
        mLyricsToggleBtn.setBackground(lyrActive
                ? touchBg(0x4D0284C7, 16, 0xAA38BDF8, 1)
                : touchBg(0x14FFFFFF, 16, 0x33FFFFFF, 1));
        mVideoToggleBtn.setBackground(mVideoModeActive
                ? touchBg(0x4D0284C7, 16, 0xAA38BDF8, 1)
                : touchBg(0x14FFFFFF, 16, 0x33FFFFFF, 1));
    }

    private void launchVideoInsideCardSlot() {
        int[] loc = new int[2];
        mVideoModeContainer.getLocationOnScreen(loc);
        int w = mVideoModeContainer.getWidth();
        int h = mVideoModeContainer.getHeight();
        Rect slotBounds;
        if (w > 120 && h > 100) {
            slotBounds = new Rect(loc[0], loc[1], loc[0] + w, loc[1] + h);
        } else {
            slotBounds = DockOverlayService.getContentBoundsPx(this);
        }
        DockOverlayService.launchAppInCustomBounds(
                this, mActiveMediaPkg, PKG_YOUTUBE, "Vídeo",
                slotBounds, mCustomPkg, mCustomLabel, mNightMode);
    }

    private static boolean isVideoPackage(String pkg) {
        if (pkg == null) return false;
        return PKG_YOUTUBE.equals(pkg)
                || "net.caktoplay.unitvplus".equals(pkg)
                || "com.netflix.mediaclient".equals(pkg)
                || "com.amazon.avod.thirdpartyclient".equals(pkg)
                || "com.disney.disneyplus".equals(pkg)
                || "com.globo.globotv".equals(pkg)
                || "tv.twitch.android.app".equals(pkg)
                || "org.videolan.vlc".equals(pkg);
    }

    private static String formatMs(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }

    @Override
    public void onNavUpdated(MediaBridgeService.NavSnapshot nav) {
        if (nav == null) return;
        mActiveNavPkg = nav.packageName;
        if (nav.active) {
            mNavInfoCard.setBackground(touchBg(0xCC0369A1, 14, 0xAA38BDF8, 1));
            mNavInfoSource.setText("TRAJETO AO VIVO • " + nav.sourceApp.toUpperCase(Locale.ROOT));
            mNavInfoSource.setTextColor(0xFFBAE6FD);
            mNavInfoPrimary.setText(nav.primaryText);
            mNavInfoSecondary.setText(nav.secondaryText);
        } else {
            mNavInfoCard.setBackground(touchBg(0x220284C7, 14, 0x4438BDF8, 1));
            mNavInfoSource.setText("TRAJETO • WAZE / GOOGLE MAPS");
            mNavInfoSource.setTextColor(COLOR_ACCENT);
            mNavInfoPrimary.setText("Nenhuma rota ativa");
            mNavInfoSecondary.setText("Inicie uma rota no Waze ou Maps para ver aqui");
        }
    }

    @Override
    public void onRadarUpdated(MediaBridgeService.RadarSnapshot radar) {
        if (radar == null) return;
        if (radar.alertActive) {
            // Vermelho SO aqui: alerta domina a home (card cresce, titulo gigante).
            mRadarInfoCard.setBackground(touchBg(0xFFB91C1C, 14, 0xDDFFFFFF, 1));
            mRadarInfoBadge.setText("ALERTA DE RADAR AGORA");
            mRadarInfoBadge.setTextColor(0xFFFEF08A);
            mRadarInfoTitle.setText(radar.title);
            mRadarInfoDetail.setText(radar.detail);
            mRadarBadge.setText("RADAR!");
            setPillIcon(mRadarBadge, R.drawable.ic_warning, Color.WHITE);
            mRadarBadge.setBackground(touchBg(0xDDDC2626, 16, 0xFFFFFFFF, 1));
            mRadarBadge.setTextColor(Color.WHITE);
            updateRadarLimitSign(radar.speedLimitKmh, true);
            setRadarDominant(true);
        } else if (radar.serviceRunning) {
            mRadarInfoCard.setBackground(touchBg(0x1434D399, 14, 0x5534D399, 1));
            mRadarInfoBadge.setText("MONITORANDO RADARES");
            mRadarInfoBadge.setTextColor(COLOR_OK);
            mRadarInfoTitle.setText(radar.title);
            mRadarInfoDetail.setText(radar.detail);
            mRadarBadge.setText("Radar ON");
            setPillIcon(mRadarBadge, R.drawable.ic_warning, COLOR_OK);
            mRadarBadge.setBackground(touchBg(0x1434D399, 16, 0x5534D399, 1));
            mRadarBadge.setTextColor(COLOR_OK);
            updateRadarLimitSign(0, false);
            setRadarDominant(false);
        } else {
            mRadarInfoCard.setBackground(touchBg(0x14FFFFFF, 14, 0x33FFFFFF, 1));
            mRadarInfoBadge.setText("ALERTA DE RADAR");
            mRadarInfoBadge.setTextColor(COLOR_TEXT_DIM);
            mRadarInfoTitle.setText("Sem alerta no momento");
            mRadarInfoDetail.setText("Toque aqui para abrir alertas de radar");
            boolean hasRadar = isInstalled(PKG_RADAR_FREE) || isInstalled(PKG_RADAR_PRO);
            mRadarBadge.setText(hasRadar ? "Radar" : "Sem radar");
            setPillIcon(mRadarBadge, R.drawable.ic_warning, COLOR_TEXT_DIM);
            mRadarBadge.setBackground(touchBg(0x14FFFFFF, 16, 0x33FFFFFF, 1));
            mRadarBadge.setTextColor(COLOR_TEXT);
            updateRadarLimitSign(0, false);
            setRadarDominant(false);
        }
    }

    /** Placa de limite do radar especifico; sem limite no alerta, nao inventa. */
    private void updateRadarLimitSign(int limitKmh, boolean dominant) {
        if (mRadarLimitSign == null) return;
        if (limitKmh > 0) {
            mRadarLimitSign.setText(limitKmh + "\nkm/h");
            mRadarLimitSign.setContentDescription("Limite de velocidade do radar: " + limitKmh + " km/h");
            int size = dp(dominant ? 92 : 76);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) mRadarLimitSign.getLayoutParams();
            lp.width = size;
            lp.height = size;
            mRadarLimitSign.setLayoutParams(lp);
            mRadarLimitSign.setTextSize(TypedValue.COMPLEX_UNIT_SP, dominant ? 30 : 26);
            mRadarLimitSign.setVisibility(View.VISIBLE);
        } else {
            mRadarLimitSign.setVisibility(View.GONE);
        }
    }

    /**
     * Alerta de radar dominante: a coluna de navegacao cresce (45 -> 52), o titulo
     * do radar vira o maior texto da home e a midia compacta (capa menor) SEM
     * esconder a letra sincronizada, que permanece sempre visivel.
     */
    private void setRadarDominant(boolean dominant) {
        LinearLayout.LayoutParams navLp = (LinearLayout.LayoutParams) mNavCard.getLayoutParams();
        LinearLayout.LayoutParams mediaLp = (LinearLayout.LayoutParams) mMediaCard.getLayoutParams();
        navLp.weight = dominant ? 52f : 45f;
        mediaLp.weight = dominant ? 48f : 55f;
        mNavCard.setLayoutParams(navLp);
        mMediaCard.setLayoutParams(mediaLp);

        mRadarInfoBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, dominant ? 15 : 12);
        mRadarInfoTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, dominant ? 32 : 20);
        mRadarInfoDetail.setTextSize(TypedValue.COMPLEX_UNIT_SP, dominant ? 17 : 15);
        mRadarInfoCard.setPadding(dp(14), dp(dominant ? 16 : 10), dp(14), dp(dominant ? 16 : 10));
        mSpeedValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, dominant ? 44 : 68);

        if (mArtFrame != null && mArtFrame.getTag() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams artLp = (LinearLayout.LayoutParams) mArtFrame.getTag();
            int artSize = dp(dominant ? 60 : 84);
            artLp.width = artSize;
            artLp.height = artSize;
            mArtFrame.setLayoutParams(artLp);
        }
    }

    private void loadInstalledAppsAsync() {
        mExecutor.execute(new Runnable() {
            @Override
            public void run() {
                PackageManager pm = getPackageManager();
                Intent query = new Intent(Intent.ACTION_MAIN, null);
                query.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = pm.queryIntentActivities(query, 0);
                final List<AppEntry> entries = new ArrayList<>();
                for (ResolveInfo ri : resolved) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName())) continue;
                    String label = String.valueOf(ri.loadLabel(pm));
                    Drawable icon = ri.loadIcon(pm);
                    entries.add(new AppEntry(label, pkg, icon));
                }
                Collections.sort(entries, new Comparator<AppEntry>() {
                    @Override
                    public int compare(AppEntry a, AppEntry b) {
                        return a.label.compareToIgnoreCase(b.label);
                    }
                });
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        mCachedApps = entries;
                        renderAppDrawer();
                    }
                });
            }
        });
    }

    private void renderAppDrawer() {
        mAppsGrid.removeAllViews();
        for (final AppEntry app : mCachedApps) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(dp(8), dp(10), dp(8), dp(8));
            boolean isPinned = app.packageName.equals(mCustomPkg);
            cell.setBackground(touchBg(
                    isPinned ? 0x330284C7 : 0x12FFFFFF, 14,
                    isPinned ? 0xAA38BDF8 : 0x1AFFFFFF, 1));
            makeTouchable(cell, "Abrir " + app.label);

            ImageView iv = new ImageView(this);
            iv.setImageDrawable(app.icon);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(44), dp(44)));

            TextView tv = new TextView(this);
            tv.setText(app.label);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(0, dp(6), 0, dp(4));
            cell.addView(tv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView pinBtn = new TextView(this);
            pinBtn.setText(isPinned ? "Na dock" : "Por na dock");
            pinBtn.setTextColor(isPinned ? Color.WHITE : COLOR_ACCENT);
            pinBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            pinBtn.setTypeface(Typeface.DEFAULT_BOLD);
            pinBtn.setGravity(Gravity.CENTER);
            pinBtn.setMinHeight(dp(48));
            pinBtn.setPadding(dp(10), dp(8), dp(10), dp(8));
            pinBtn.setBackground(touchBg(isPinned ? COLOR_ACCENT_DARK : 0x14FFFFFF, 10,
                    isPinned ? 0xAA38BDF8 : 0x3338BDF8, 1));
            setPillIcon(pinBtn, R.drawable.ic_star, isPinned ? Color.WHITE : COLOR_ACCENT);
            makeTouchable(pinBtn, (isPinned ? "Na dock agora: " : "Por na dock: ") + app.label);
            pinBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (LastAppSlot.isFixedOrSystem(app.packageName)) {
                        Toast.makeText(MainActivity.this,
                                app.label + " ja e fixo na barra", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    // Escolha manual vale ate o proximo app usado (slot segue o uso).
                    LastAppSlot.setManual(MainActivity.this, app.packageName, app.label);
                    refreshDockCustomSlot();
                    renderAppDrawer();
                    Toast.makeText(MainActivity.this,
                            app.label + " no atalho lateral (depois segue o ultimo app usado)",
                            Toast.LENGTH_SHORT).show();
                }
            });
            cell.addView(pinBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    launchPackageWithFallback(app.packageName, null, app.label);
                }
            });

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            glp.setMargins(dp(5), dp(5), dp(5), dp(5));
            mAppsGrid.addView(cell, glp);
        }
    }

    private String resolveRadarBotPackage() {
        if (isInstalled(PKG_RADAR_PRO)) return PKG_RADAR_PRO;
        return PKG_RADAR_FREE;
    }

    private boolean isInstalled(String pkg) {
        if (pkg == null) return false;
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Slot "ultimo app" da dock da home: icone real + rotulo curto. */
    private void refreshDockCustomSlot() {
        mCustomPkg = LastAppSlot.currentPkg(this);
        mCustomLabel = LastAppSlot.currentLabel(this);
        if (mDockCustomLabelView != null) mDockCustomLabelView.setText(mCustomLabel);
        if (mDockCustomWrapView != null) {
            mDockCustomWrapView.setContentDescription("Ultimo app usado: " + mCustomLabel);
        }
        if (mDockCustomIconView != null && !mCustomPkg.equals(mDockCustomIconPkg)) {
            mDockCustomIconPkg = mCustomPkg;
            Drawable icon = LastAppSlot.icon(this, mCustomPkg);
            if (icon != null) {
                mDockCustomIconView.setColorFilter(null);
                mDockCustomIconView.setImageDrawable(icon);
            } else {
                mDockCustomIconView.setImageResource(R.drawable.ic_star);
                mDockCustomIconView.setColorFilter(COLOR_ACCENT);
            }
        }
    }

    private void launchPackageWithFallback(String primary, String fallback, String label) {
        MediaBridgeService.cancelAutoReturnHome();
        DockOverlayService.launchAppInFrame(
                this, primary, fallback, label, mCustomPkg, mCustomLabel, mNightMode);
    }
}
