package com.umote.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.umote.remote.ir.IrCodeDatabase;
import com.umote.remote.ir.IrProfile;
import com.umote.remote.ir.IrProfileMigration;
import com.umote.remote.ir.IrProtocols;
import com.umote.remote.ir.IrResult;
import com.umote.remote.ir.IrTransmitter;
import com.umote.remote.ir.UniversalIrDatabase;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * U-Mote — one remote for every TV.
 *
 * Infrared is the primary control path: it works with the TV switched on or
 * off, needs no WiFi and no internet, and is the default on first launch
 * (phones with an IR blaster). WiFi is an optional, fully independent second
 * path — use either one, or both:
 *  - Roku players via the External Control Protocol (ECP)
 *  - TVs with a compatible Vestel SmartCenter/DIAL implementation
 *  - Android TV / Google TV models via Android TV Remote v2
 *  - Amazon Fire TV via its own network ADB service (ADB debugging enabled)
 *
 * IR offers a universal browser built from every TV map in Flipper-IRDB
 * (CC0-1.0), grouped by brand, plus curated maps with stronger evidence labels.
 * No manufacturer is selected implicitly: until the owner chooses a TV, the IR
 * keys are disabled. Only codes present in the selected map are emitted, and
 * Android can never confirm that the TV understood a command.
 */
public class MainActivity extends Activity implements AndroidTvClient.Listener {

    private enum SendResult { OK, FAIL, UNSUPPORTED, NO_IR }

    private static final String PREFS = "umote";
    private static final String KEY_HOST = "host";
    private static final String KEY_KIND = "kind";     // "vestel" | "atv" | "roku"
    private static final String KEY_NAME = "name";
    private static final String KEY_ACTIVE_DEVICE = "active_device_id";
    private static final String KEY_MAC = "mac";
    private static final String KEY_IR_PROFILE = "ir_profile";       // legacy (int index), migrated on first launch
    private static final String KEY_IR_PROFILE_ID = "ir_profile_id";
    private static final String KEY_FIRST_RUN_DONE = "first_run_done";
    private static final String KEY_UPDATE_DISMISSED = "update_dismissed";
    /** Version code whose release notes have already been shown after an update. */
    private static final String KEY_LAST_SEEN_VERSION = "last_seen_version_code";

    /**
     * The only funding link the app carries. Tapping the support strip opens this in
     * whatever browser the phone has; nothing in U-Mote is locked behind it.
     */
    private static final String SUPPORT_URL = "https://www.paypal.me/dlinacre16";
    private static final String KEY_MODE = "mode";
    private static final String KEY_LAYOUT_MODE = "layout_mode";
    private static final String KEY_THEME = "theme_id";

    private static final String MODE_AUTO = "auto";
    private static final String MODE_IR = "ir";
    private static final String MODE_WIFI = "wifi";

    static final int[] REMOTE_BUTTON_IDS = {
            R.id.btnPowerTop, R.id.btnSource, R.id.btnEpg, R.id.btnInfo, R.id.btnSubtitle,
            R.id.btnVolUp, R.id.btnVolDown, R.id.btnMute,
            R.id.btnChUp, R.id.btnChDown, R.id.btnLastCh,
            R.id.btnUp, R.id.btnDown, R.id.btnLeft, R.id.btnRight, R.id.btnOk,
            R.id.btnBack, R.id.btnHome, R.id.btnMenu, R.id.btnExit,
            R.id.btnNum0, R.id.btnNum1, R.id.btnNum2, R.id.btnNum3, R.id.btnNum4,
            R.id.btnNum5, R.id.btnNum6, R.id.btnNum7, R.id.btnNum8, R.id.btnNum9,
            R.id.btnSearch, R.id.btnSettings,
            R.id.btnRewind, R.id.btnPlayPause, R.id.btnStop, R.id.btnFastForward, R.id.btnRecord,
            R.id.btnRed, R.id.btnGreen, R.id.btnYellow, R.id.btnBlue,
            R.id.btnNetflix, R.id.btnYoutube, R.id.btnStremio, R.id.btnSmartTube,
    };
    static final String[] REMOTE_ACTIONS = RemoteActions.MAIN;

    interface ActionDispatchListener {
        void onActionDispatched(String action);
    }

    private volatile ActionDispatchListener actionDispatchListener;

    void setActionDispatchListenerForTest(ActionDispatchListener listener) {
        this.actionDispatchListener = listener;
    }

    private static final int COLOR_OK = 0xFF35D07F;
    private static final int COLOR_BUSY = 0xFFF5C518;
    private static final int COLOR_BAD = 0xFFFF5A4E;
    private static final int COLOR_IDLE = 0xFF5A6675;

    private static final long REPEAT_INITIAL_DELAY_MS = 300L;
    private static final long REPEAT_INTERVAL_MS = 95L;

    private final ExecutorService worker = Executors.newCachedThreadPool();
    private final ExecutorService keyWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService irWorker = Executors.newSingleThreadExecutor();
    private final Map<String, FireTvClient> fireTvPool = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, int[]> irPatternCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicInteger repeatGeneration =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable repeatTick;
    private boolean repeatFired;
    private View suppressClickView;
    private View activeRepeatView;
    private String activeRepeatAction;
    private boolean seekVolumeTrackingCancelled;
    private AlertDialog welcomeDialog;

    // Numbered Volume Up auto-find sweep (see showIrAutoScanDialog).
    private AlertDialog autoScanDialog;
    private List<IrAutoScan.Step> autoScanSteps = Collections.emptyList();
    private int autoScanSent;
    private boolean autoScanSweeping;
    private boolean autoScanSending;
    private TextView autoScanNumberView;
    private TextView autoScanTitleView;
    private TextView autoScanDetailView;
    private TextView autoScanProgressView;
    private LinearLayout autoScanRecentRow;
    private Button autoScanStartButton;
    private Button autoScanConfirmButton;
    private Button autoScanNextButton;
    private TextView autoScanVolumeNote;
    /** Phone media volume when the scan dialog opened, or -1 when it cannot be read. */
    private int autoScanVolumeAtOpen = -1;
    /** Last media volume the dialog already reported, so one change is not announced twice. */
    private int autoScanVolumeReported = -1;

    private SharedPreferences prefs;
    private CertStore certStore;
    private SecureTokenStore tokenStore;
    private AndroidTvClient atvClient;
    private VestelClient vestelClient;
    private RokuClient rokuClient;
    private FireTvClient fireTvClient;
    private SamsungTizenClient samsungClient;
    private LgWebOsClient lgClient;
    private SonyBraviaClient sonyClient;
    private DeviceStore deviceStore;
    private MacroStore macroStore;
    private RecentActionsStore recentActionsStore;
    private RemoteLayoutMode currentLayoutMode = RemoteLayoutMode.STANDARD;
    private ThemeManager.Theme currentTheme = ThemeManager.Theme.OBSIDIAN;
    private String activeDeviceId;
    private IrTransmitter irTx;
    private volatile String connectedKind = null;   // null | "vestel" | "atv" | "roku" | "firetv" | "samsung" | "lg" | "sony"
    private static final int REQUEST_LOCAL_NETWORK = 407;
    private static final int REQUEST_VOICE_RECOGNITION = 408;
    static final int REQUEST_INSTALL_UNKNOWN_APPS = 409;
    private Runnable pendingNetworkAction;
    private String pendingUpdateUrl;
    private volatile String connectedHost = null;
    private String pendingPairingHost = null;
    private AlertDialog pairingDialog;

    private ImageView statusDot;
    private TextView irChip;
    private TextView readyBadge;
    private TextView deviceLine1;
    private TextView deviceLine2;
    private LinearLayout rowQuickSwitch;
    private TextView statusText;
    private TextView textInputHint;
    private EditText inputIp;
    private Button btnConnect;
    private Button btnScan;
    private Button btnMode;
    private Button btnLayoutMode;
    private Button btnToggleToolsPill;
    private View panelConnectionTools;
    private SeekBar seekVolume;
    private float lastTouchX;
    private float lastTouchY;
    private boolean touchMoved;

    /** Centre of the relative volume slider; it is not a TV volume reading. */
    private static final int VOLUME_NUDGE_CENTER = 10;

    /**
     * Keeps the header clear of the status bar and the bottom row clear of the
     * navigation bar.
     *
     * <p>From Android 15 (API 35) the system draws every app edge to edge when it
     * targets SDK 35 or newer, and the legacy opt-out is ignored from API 36, so the
     * layout - written for a window that fitted the system bars - had its top brand bar
     * underneath the clock and its SOURCE / LAST row underneath the navigation buttons.
     * The insets are added as padding on the scroll view, which is the view that spans
     * the window.</p>
     *
     * <p>Older versions still fit the window, so they are left untouched: padding them
     * would push the same layout down twice.</p>
     */
    private void applySystemBarInsets() {
        if (Build.VERSION.SDK_INT < 35) {
            return;
        }
        final View root = findViewById(R.id.rootScroll);
        if (root == null) {
            return;
        }
        final int baseLeft = root.getPaddingLeft();
        final int baseTop = root.getPaddingTop();
        final int baseRight = root.getPaddingRight();
        final int baseBottom = root.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            final android.graphics.Insets bars = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(baseLeft + bars.left, baseTop + bars.top,
                    baseRight + bars.right, baseBottom + bars.bottom);
            return insets;
        });
        root.requestApplyInsets();
    }

    /**
     * The header offers one free-app ask: open the project's PayPal page. It is a plain
     * browser intent — no in-app purchase, no account, no entitlement. If the phone has
     * nothing that can open an https link (or the device policy blocks it), the URL is
     * shown instead of the tap doing nothing.
     */
    private void wireSupportStrip() {
        View support = findViewById(R.id.cardSupport);
        if (support != null) {
            support.setOnClickListener(v -> openUrl(SUPPORT_URL));
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        applySystemBarInsets();
        wireSupportStrip();
        registerBackHandling();

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        LocalNetwork.setPermissionChecker(this::hasLocalNetworkAccess);

        certStore = new CertStore(this);
        tokenStore = new SecureTokenStore(this);
        atvClient = new AndroidTvClient(this, this);
        samsungClient = new SamsungTizenClient(certStore, tokenStore);
        lgClient = new LgWebOsClient(certStore, tokenStore);
        sonyClient = new SonyBraviaClient(tokenStore);
        irTx = new IrTransmitter(this);
        deviceStore = new DeviceStore(this);
        macroStore = new MacroStore(this);
        recentActionsStore = new RecentActionsStore(this);
        activeDeviceId = prefs.getString(KEY_ACTIVE_DEVICE, null);
        currentTheme = ThemeManager.Theme.fromId(prefs.getString(KEY_THEME, null));
        try {
            currentLayoutMode = RemoteLayoutMode.valueOf(
                    prefs.getString(KEY_LAYOUT_MODE, RemoteLayoutMode.STANDARD.name()));
        } catch (IllegalArgumentException ignored) {
            currentLayoutMode = RemoteLayoutMode.STANDARD;
        }
        loadUniversalDatabase();
        migrateLegacyIrProfile();

        bindViews();
        wireRemoteButtons();
        wireUtilityButtons();
        wireTouchpadSurface();
        applyTheme(currentTheme);
        updateIrChip();
        updateModeButton();
        applyLayoutMode(currentLayoutMode);
        refreshIrKeyAvailability();
        refreshQuickSwitchBar();

        // A relative nudge, not a volume state: U-Mote cannot read TV volume over
        // IR or CEC, so the thumb snaps back to the middle after each gesture.
        seekVolume.setMax(VOLUME_NUDGE_CENTER * 2);
        seekVolume.setProgress(VOLUME_NUDGE_CENTER);
        seekVolume.setContentDescription("Volume nudge; drag right for louder, left for quieter");
        seekVolume.setOnTouchListener((v, event) -> {
            int ev = event.getActionMasked();
            if (ev == MotionEvent.ACTION_DOWN) {
                seekVolumeTrackingCancelled = false;
                if (v.getParent() != null) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }
            } else if (ev == MotionEvent.ACTION_CANCEL) {
                seekVolumeTrackingCancelled = true;
                seekVolume.setProgress(VOLUME_NUDGE_CENTER);
            }
            return false;
        });
        seekVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) { }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                seekVolumeTrackingCancelled = false;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (seekVolumeTrackingCancelled) {
                    seekVolumeTrackingCancelled = false;
                    seekBar.setProgress(VOLUME_NUDGE_CENTER);
                    return;
                }
                int delta = seekBar.getProgress() - VOLUME_NUDGE_CENTER;
                seekBar.setProgress(VOLUME_NUDGE_CENTER);
                if (delta != 0) {
                    int steps = Math.min(Math.abs(delta), 12);
                    sendRelativeVolume(delta > 0 ? "vol_up" : "vol_down", steps);
                }
            }
        });

        inputIp.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_NULL) {
                connectTapped();
                return true;
            }
            return false;
        });

        ensureSavedWifiClientBound();
        String savedHost = prefs.getString(KEY_HOST, null);
        if (savedHost != null) {
            inputIp.setText(savedHost);
            // Network access may have been revoked since the last launch.
            if (hasLocalNetworkAccess()) {
                connectTo(savedHost, prefs.getString(KEY_KIND, null), true);
            } else {
                updateIdleHint();
            }
        } else {
            updateIdleHint();
        }

        // Clean any staged update APK from private cache after a previous update.
        InAppUpdater.cleanOldStagingFiles(this);

        // Sideload build — silently check for a newer release on every launch.
        checkForUpdates(false);
        ui.postDelayed(this::maybeShowFirstRunSetup, 250);
        ui.postDelayed(this::maybeShowWhatsNew, 700);
    }

    /**
     * The TOOLS drawer is drawn over the remote, not a separate screen, so Back has to
     * close it before it can leave the app — otherwise the only way out of an open drawer
     * is to find its HIDE button again.
     *
     * <p>Both back paths are wired on purpose. Apps targeting Android 15+ are routed through
     * the predictive-back dispatcher, which never calls {@link #onBackPressed()}; older
     * releases only know the legacy callback. Whichever one the platform uses, it lands in
     * {@link #handleBack()}.</p>
     */
    private void registerBackHandling() {
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
    }

    private void handleBack() {
        if (panelConnectionTools != null && panelConnectionTools.getVisibility() == View.VISIBLE) {
            toggleToolsDrawer(false);
            return;
        }
        finish(); // what the platform's default back does on this single-screen app
    }

    /**
     * Legacy path, still used below API 33 and by any release that does not route back
     * through the predictive dispatcher. Suppresses the AndroidX migration lint check
     * because this build deliberately carries no AndroidX: {@link #registerBackHandling()}
     * covers modern devices with the platform's own callback.
     */
    @Override
    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("GestureBackNavigation")
    public void onBackPressed() {
        handleBack();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ensureSavedWifiClientBound();
        refreshQuickSwitchBar();
        refreshIrKeyAvailability();
    }

    @Override
    protected void onPause() {
        stopRepeat();
        // Never keep firing Volume Up bursts while the app is in the background.
        pauseAutoScanSweep();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopRepeat();
        ui.removeCallbacks(autoScanTick);
        if (autoScanDialog != null && autoScanDialog.isShowing()) {
            autoScanDialog.dismiss();
            autoScanDialog = null;
        }
        if (welcomeDialog != null && welcomeDialog.isShowing()) {
            welcomeDialog.dismiss();
            welcomeDialog = null;
        }
        atvClient.shutdown();
        if (samsungClient != null) samsungClient.close();
        if (lgClient != null) lgClient.close();
        if (fireTvClient != null) fireTvClient.disconnect();
        for (FireTvClient c : fireTvPool.values()) {
            c.disconnect();
        }
        fireTvPool.clear();
        keyWorker.shutdownNow();
        irWorker.shutdownNow();
        worker.shutdownNow();
        super.onDestroy();
    }

    // ---------------- view wiring ----------------

    private String getAppVersionName() {
        try {
            android.content.pm.PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (info.versionName != null && !info.versionName.isEmpty()) {
                return info.versionName;
            }
        } catch (Exception ignored) { }
        return "2.6.1";
    }

    private void bindViews() {
        statusDot = findViewById(R.id.statusDot);
        irChip = findViewById(R.id.irChip);
        readyBadge = findViewById(R.id.readyBadge);
        deviceLine1 = findViewById(R.id.deviceLine1);
        deviceLine2 = findViewById(R.id.deviceLine2);
        rowQuickSwitch = findViewById(R.id.rowQuickSwitch);
        statusText = findViewById(R.id.statusText);
        textInputHint = findViewById(R.id.textInputHint);
        inputIp = findViewById(R.id.inputIp);
        btnConnect = findViewById(R.id.btnConnect);
        btnScan = findViewById(R.id.btnScan);
        btnMode = findViewById(R.id.btnMode);
        btnLayoutMode = findViewById(R.id.btnLayoutMode);
        btnToggleToolsPill = findViewById(R.id.btnToggleToolsPill);
        panelConnectionTools = findViewById(R.id.panelConnectionTools);
        seekVolume = findViewById(R.id.seekVolume);
        TextView brandTitleText = findViewById(R.id.brandTitleText);
        if (brandTitleText != null) {
            final String ver = getAppVersionName();
            brandTitleText.setText("U-MOTE  v" + ver);
            brandTitleText.setOnClickListener(v -> {
                Toast.makeText(this, "U-Mote v" + ver + " — checking for updates…", Toast.LENGTH_SHORT).show();
                checkForUpdates(true);
            });
        }
    }

    private void startRepeat(View view, String action) {
        stopRepeat();
        repeatFired = false;
        activeRepeatView = view;
        activeRepeatAction = action;
        final int gen = repeatGeneration.incrementAndGet();
        tapFeedback(view);
        sendAction(action);
        repeatTick = new Runnable() {
            @Override
            public void run() {
                if (repeatGeneration.get() != gen
                        || activeRepeatView != view
                        || !action.equals(activeRepeatAction)) {
                    return;
                }
                repeatFired = true;
                tapFeedback(view);
                sendAction(action);
                ui.postDelayed(this, REPEAT_INTERVAL_MS);
            }
        };
        ui.postDelayed(repeatTick, REPEAT_INITIAL_DELAY_MS);
    }

    private void stopRepeat() {
        repeatGeneration.incrementAndGet();
        if (repeatTick != null) {
            ui.removeCallbacks(repeatTick);
            repeatTick = null;
        }
        repeatFired = false;
        activeRepeatView = null;
        activeRepeatAction = null;
    }

    private void wireRemoteButtons() {
        View.OnClickListener listener = v -> {
            if (suppressClickView == v) {
                suppressClickView = null;
                return;
            }
            suppressClickView = null;
            Object tag = v.getTag();
            if (tag instanceof String) {
                String action = (String) tag;
                stopRepeat();
                tapFeedback(v);
                sendAction(action);
            }
        };
        for (int i = 0; i < REMOTE_BUTTON_IDS.length; i++) {
            View button = findViewById(REMOTE_BUTTON_IDS[i]);
            String action = REMOTE_ACTIONS[i];
            button.setTag(action);
            button.setOnClickListener(listener);
            if (RemoteActions.isHoldable(action)) {
                button.setOnTouchListener((v, event) -> {
                    int ev = event.getActionMasked();
                    if (ev == MotionEvent.ACTION_DOWN) {
                        if (v.getParent() != null) {
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        suppressClickView = null;
                        v.setPressed(true);
                        startRepeat(v, action);
                        return true;
                    }
                    if (ev == MotionEvent.ACTION_UP) {
                        v.setPressed(false);
                        stopRepeat();
                        suppressClickView = v;
                        try {
                            v.performClick();
                        } finally {
                            suppressClickView = null;
                        }
                        return true;
                    }
                    if (ev == MotionEvent.ACTION_CANCEL) {
                        v.setPressed(false);
                        suppressClickView = null;
                        stopRepeat();
                        return true;
                    }
                    return false;
                });
            }
        }

        findViewById(R.id.btnSendText).setOnClickListener(v -> sendTypedText());
    }


    private void wireUtilityButtons() {
        btnConnect.setOnClickListener(v -> connectTapped());
        // (button availability is refreshed from updateIdleHint / onConnected / onDisconnected)
        findViewById(R.id.btnScan).setOnClickListener(v -> scanTapped());
        findViewById(R.id.btnPair).setOnClickListener(v -> linkTapped());
        findViewById(R.id.btnWol).setOnClickListener(v -> wolTapped());
        findViewById(R.id.btnForget).setOnClickListener(v -> forgetTapped());
        findViewById(R.id.btnFindRemote).setOnClickListener(v -> showWelcomeDialog());
        findViewById(R.id.btnCheckUpdates).setOnClickListener(v -> checkForUpdates(true));
        findViewById(R.id.btnRemotes).setOnClickListener(v -> showRemotePicker());
        findViewById(R.id.btnMoreKeys).setOnClickListener(v -> showMoreKeys());
        findViewById(R.id.btnTestVolume).setOnClickListener(v -> testCurrentVolume());
        findViewById(R.id.btnAbout).setOnClickListener(v -> showAbout());
        findViewById(R.id.btnDevices).setOnClickListener(v -> showDevices());
        btnMode.setOnClickListener(v -> cycleModeTapped());
        findViewById(R.id.btnDiagnostics).setOnClickListener(v -> showDiagnostics());
        if (irChip != null) {
            irChip.setOnClickListener(v -> showDiagnostics());
        }
        View.OnClickListener heroClick = v -> {
            ensureSavedWifiClientBound();
            if (!isWifiActive()
                    && (deviceStore == null || deviceStore.all().isEmpty())
                    && IrCodeDatabase.isNoProfile(currentIrProfile())) {
                showWelcomeDialog();
            } else {
                showDevices();
            }
        };
        if (deviceLine1 != null) deviceLine1.setOnClickListener(heroClick);
        if (deviceLine2 != null) deviceLine2.setOnClickListener(heroClick);
        if (readyBadge != null) readyBadge.setOnClickListener(heroClick);
        if (btnLayoutMode != null) {
            btnLayoutMode.setOnClickListener(v -> showLayoutModeDialog());
        }
        View btnMacros = findViewById(R.id.btnMacros);
        if (btnMacros != null) {
            btnMacros.setOnClickListener(v -> showMacrosDialog());
        }
        View btnVoice = findViewById(R.id.btnVoice);
        if (btnVoice != null) {
            btnVoice.setOnClickListener(v -> startVoiceInput());
        }
        View btnTheme = findViewById(R.id.btnTheme);
        if (btnTheme != null) {
            btnTheme.setOnClickListener(v -> showThemeDialog());
        }
        View btnToggleTools = findViewById(R.id.btnToggleTools);
        if (btnToggleTools != null) {
            btnToggleTools.setOnClickListener(v -> toggleToolsDrawer(null));
        }
        if (btnToggleToolsPill != null) {
            btnToggleToolsPill.setOnClickListener(v -> toggleToolsDrawer(null));
        }
    }

    private void toggleToolsDrawer(Boolean forceOpen) {
        if (panelConnectionTools == null) return;
        boolean show = forceOpen != null
                ? forceOpen
                : panelConnectionTools.getVisibility() != View.VISIBLE;
        panelConnectionTools.setVisibility(show ? View.VISIBLE : View.GONE);
        if (btnToggleToolsPill != null) {
            btnToggleToolsPill.setText(show ? "HIDE \u25B4" : "TOOLS \u25BE");
        }
        applyLayoutMode(currentLayoutMode);
    }

    private void wireTouchpadSurface() {
        View surface = findViewById(R.id.touchpadSurface);
        if (surface == null) return;
        surface.setOnTouchListener((v, event) -> {
            if (!hasLocalNetworkAccess()) {
                withLocalNetworkAccess(() -> { });
                return true;
            }
            if (!"lg".equals(connectedKind) || lgClient == null || !lgClient.isPointerSocketReady()) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastTouchX = event.getX();
                    lastTouchY = event.getY();
                    touchMoved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int dx = Math.round(event.getX() - lastTouchX);
                    int dy = Math.round(event.getY() - lastTouchY);
                    if (Math.abs(dx) >= 2 || Math.abs(dy) >= 2) {
                        touchMoved = true;
                        lastTouchX = event.getX();
                        lastTouchY = event.getY();
                        worker.execute(() -> lgClient.movePointer(dx, dy));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (!touchMoved) {
                        tapFeedback(v);
                        worker.execute(() -> lgClient.clickPointer());
                    }
                    return true;
                default:
                    return false;
            }
        });
    }

    private static void tapFeedback(View view) {
        try {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        } catch (RuntimeException ignored) {
            // haptics are a nicety; never let them break a key press
        }
    }


    // ---------------- connection logic ----------------

    private void connectTapped() {
        String host = inputIp.getText().toString().trim();
        if (host.isEmpty()) {
            Toast.makeText(this, "Enter your TV's IP address first (or tap SCAN)", Toast.LENGTH_LONG).show();
            return;
        }
        withLocalNetworkAccess(() -> connectTo(host, null, false));
    }

    /**
     * Immediately binds the active Wi-Fi controller and persists the selected TV
     * BEFORE the network handshake finishes, so accepting an on-TV pairing/ADB prompt
     * and pressing a remote button always routes to the selected TV and never triggers
     * the setup wizard dialog.
     */
    private synchronized void bindWifiClientImmediate(String host, String rawKind, String nameHint) {
        if (host == null || host.isEmpty() || rawKind == null || rawKind.isEmpty()) return;
        String kind = "androidtv".equals(rawKind) ? "atv" : rawKind;
        connectedHost = host;
        connectedKind = kind;
        markFirstRunDone();
        if ("firetv".equals(kind)) {
            fireTvClient = getOrCreateFireTvClient(host);
            String title = (nameHint != null && !nameHint.isEmpty()) ? nameHint : fireTvClient.displayTitle();
            persistDevice(host, "firetv", title);
        } else if ("vestel".equals(kind)) {
            if (vestelClient == null || !host.equals(vestelClient.getHost())) {
                vestelClient = new VestelClient(host, "http://" + host + ":56791/apps/");
            }
            persistDevice(host, "vestel", nameHint != null ? nameHint : "Vestel-built Smart TV");
        } else if ("roku".equals(kind)) {
            if (rokuClient == null || !host.equals(rokuClient.getHost())) {
                rokuClient = new RokuClient(host);
            }
            persistDevice(host, "roku", nameHint != null ? nameHint : "Roku");
        } else if ("samsung".equals(kind)) {
            samsungClient.configure(host, SamsungTizenClient.PORT_WSS, true);
            persistDevice(host, "samsung", nameHint != null ? nameHint : "Samsung Smart TV");
        } else if ("lg".equals(kind)) {
            lgClient.configure(host, LgWebOsClient.PORT_WSS, true);
            persistDevice(host, "lg", nameHint != null ? nameHint : "LG webOS TV");
        } else if ("sony".equals(kind)) {
            sonyClient.configure(host, SonyBraviaClient.DEFAULT_PORT);
            persistDevice(host, "sony", nameHint != null ? nameHint : "Sony BRAVIA");
        } else if ("atv".equals(kind)) {
            pendingPairingHost = host;
            persistDevice(host, "atv", nameHint != null ? nameHint : "Android TV");
        }
    }

    /**
     * Ensures that if the user has already saved or selected a Wi-Fi TV in prefs or
     * DeviceStore, the corresponding Wi-Fi client is bound so remote buttons are
     * immediately active and never fall back to the first-run setup dialog.
     */
    private synchronized void ensureSavedWifiClientBound() {
        if (connectedKind != null && connectedHost != null) {
            if ("firetv".equals(connectedKind) && fireTvClient == null) {
                fireTvClient = getOrCreateFireTvClient(connectedHost);
            } else if ("vestel".equals(connectedKind) && vestelClient == null) {
                vestelClient = new VestelClient(connectedHost, "http://" + connectedHost + ":56791/apps/");
            } else if ("roku".equals(connectedKind) && rokuClient == null) {
                rokuClient = new RokuClient(connectedHost);
            }
            return;
        }
        if (deviceStore != null && activeDeviceId != null) {
            DeviceStore.Entry active = deviceStore.byId(activeDeviceId);
            if (active != null && active.host != null && !active.host.isEmpty()
                    && active.kind != null && !active.kind.isEmpty()) {
                bindWifiClientImmediate(active.host, active.kind, active.name);
                return;
            }
        }
        if (prefs != null) {
            String savedHost = prefs.getString(KEY_HOST, null);
            String savedKind = prefs.getString(KEY_KIND, null);
            String savedName = prefs.getString(KEY_NAME, null);
            if (savedHost != null && !savedHost.isEmpty() && savedKind != null && !savedKind.isEmpty()) {
                bindWifiClientImmediate(savedHost, savedKind, savedName);
                return;
            }
        }
        if (deviceStore != null) {
            List<DeviceStore.Entry> all = deviceStore.all();
            if (!all.isEmpty()) {
                DeviceStore.Entry first = all.get(0);
                if (first.host != null && !first.host.isEmpty() && first.kind != null && !first.kind.isEmpty()) {
                    bindWifiClientImmediate(first.host, first.kind, first.name);
                }
            }
        }
    }

    private void connectTo(String rawHost, String kindHint, boolean silent) {
        if (!hasLocalNetworkAccess()) {
            postStatus("Grant local network access to reach a TV over WiFi",
                    COLOR_BAD, false, null);
            return;
        }
        String cleanHost = normaliseManualHost(rawHost);
        if (cleanHost == null) {
            postStatus("Enter the TV's private IP address, e.g. 192.168.1.50",
                    COLOR_BAD, false, null);
            return;
        }
        final String host = cleanHost;
        if (kindHint != null && !kindHint.isEmpty()) {
            bindWifiClientImmediate(host, kindHint, prefs.getString(KEY_NAME, null));
            refreshIrKeyAvailability();
            refreshQuickSwitchBar();
        }
        setStatus("Connecting to " + host + "…", COLOR_BUSY, true);
        worker.execute(() -> {
            String kind = kindHint != null ? ("androidtv".equals(kindHint) ? "atv" : kindHint) : null;
            if (kind == null) {
                kind = detectKind(host);
            }
            final String resolvedKind = kind;
            if (resolvedKind == null) {
                postStatus("TV not reachable at " + host + " — is it on and on WiFi?", COLOR_BAD, false, null);
                return;
            }
            bindWifiClientImmediate(host, resolvedKind, prefs.getString(KEY_NAME, null));
            ui.post(() -> {
                refreshIrKeyAvailability();
                refreshQuickSwitchBar();
            });
            if ("vestel".equals(resolvedKind)) {
                String appUrl = VestelClient.probeAppUrl(host);
                vestelClient = new VestelClient(host, appUrl);
                connectedKind = "vestel";
                connectedHost = host;
                String savedName = prefs.getString(KEY_NAME, null);
                final String vTitle = (savedName != null && !savedName.trim().isEmpty())
                        ? savedName.trim()
                        : VestelClient.fetchFriendlyName(host);
                persistDevice(host, "vestel", vTitle);
                final boolean portOpen = VestelClient.isAnyRemotePortOpen(host);
                if (portOpen) {
                    postStatus("Connected — " + vTitle + " at " + host, COLOR_OK, false,
                            () -> {
                                updateConnectedUi(host, vTitle, host);
                                tintDot(COLOR_OK);
                            });
                } else {
                    postStatus(vTitle + " (" + host + ") — enable Virtual Remote in TV Settings",
                            COLOR_BUSY, false, () -> {
                                updateConnectedUi(host, vTitle, host);
                                tintDot(COLOR_BUSY);
                                if (!silent) {
                                    showVestelHelpDialog(host, vTitle);
                                }
                            });
                }
            } else if ("roku".equals(resolvedKind)) {
                RokuClient roku = new RokuClient(host);
                rokuClient = roku;
                connectedKind = "roku";
                connectedHost = host;
                if (!roku.connect()) {
                    postStatus("Roku found at " + host + " — press any button once the TV is awake",
                            COLOR_BUSY, false, () -> updateConnectedUi(host, "Roku TV", host));
                    return;
                }
                String displayTitle = roku.getDisplayTitle();
                persistDevice(host, "roku", displayTitle);
                String model = roku.getModelName();
                String title = (model != null && !displayTitle.contains(model))
                        ? displayTitle + " (" + model + ")" : displayTitle;
                postStatus("Connected — " + title, COLOR_OK, false, () -> {
                    updateConnectedUi(host, title, host);
                    tintDot(COLOR_OK);
                });
            } else if ("firetv".equals(resolvedKind)) {
                FireTvClient fire = getOrCreateFireTvClient(host);
                fire.setNameHint(prefs.getString(KEY_NAME, null));
                fireTvClient = fire;
                connectedKind = "firetv";
                connectedHost = host;
                String initialTitle = fire.displayTitle();
                persistDevice(host, "firetv", initialTitle);
                if (!fire.connect()) {
                    String err = fire.failureHint();
                    final boolean awaitingPrompt =
                            fire.connectionState() == NetworkController.ConnectionState.PAIRING_REQUIRED;
                    int dot = awaitingPrompt ? COLOR_BUSY : COLOR_BAD;
                    postStatus(err, dot, false, () -> {
                        updateFireTvStateUi(host, fire);
                        if (!silent) {
                            showFireTvAdbHelpDialog(host);
                        }
                    });
                    return;
                }
                String title = fire.displayTitle();
                persistDevice(host, "firetv", title);
                postStatus("Connected — " + title, COLOR_OK, false, () -> {
                    updateConnectedUi(host, title, host);
                    tintDot(COLOR_OK);
                });
            } else if ("samsung".equals(resolvedKind)) {
                postStatus("Connecting to Samsung TV… Accept 'U-Mote' on the TV if prompted.",
                        COLOR_BUSY, true, null);
                samsungClient.configure(host, SamsungTizenClient.PORT_WSS, true);
                if (!samsungClient.connectOrPair(true)) {
                    // Fallback to plain WS 8001 on older Tizen models
                    samsungClient.configure(host, SamsungTizenClient.PORT_WS, false);
                    if (!samsungClient.connectOrPair(true)) {
                        // Fallback to Samsung Legacy TCP 55000 (2010–2015 J/H/F/E/D/C series)
                        samsungClient.configure(host, SamsungTizenClient.PORT_LEGACY, false);
                        if (!samsungClient.connectOrPair(true)) {
                            postStatus(samsungClient.lastError(), COLOR_BAD, false, null);
                            return;
                        }
                    }
                }
                connectedKind = "samsung";
                connectedHost = host;
                if (!samsungClient.getMacAddress().isEmpty()) {
                    prefs.edit().putString(KEY_MAC, samsungClient.getMacAddress()).apply();
                }
                String model = samsungClient.getModelName();
                String title = model == null || model.isEmpty()
                        ? "Samsung Smart TV" : "Samsung TV (" + model + ")";
                persistDevice(host, "samsung", title);
                postStatus("Connected — " + title, COLOR_OK, true, () -> {
                    updateConnectedUi(host, title, host);
                    tintDot(COLOR_OK);
                });
            } else if ("lg".equals(resolvedKind)) {
                postStatus("Connecting to LG webOS TV… Accept the pairing prompt on the TV if shown.",
                        COLOR_BUSY, true, null);
                lgClient.configure(host, LgWebOsClient.PORT_WSS, true);
                if (!lgClient.connectOrPair(true)) {
                    // Fallback to plain WS 3000 on older webOS firmware
                    lgClient.configure(host, LgWebOsClient.PORT_WS, false);
                    if (!lgClient.connectOrPair(true)) {
                        postStatus(lgClient.lastError(), COLOR_BAD, false, null);
                        return;
                    }
                }
                connectedKind = "lg";
                connectedHost = host;
                String title = "LG webOS TV";
                persistDevice(host, "lg", title);
                postStatus("Connected — " + title, COLOR_OK, true, () -> {
                    updateConnectedUi(host, title, host);
                    tintDot(COLOR_OK);
                });
            } else if ("sony".equals(resolvedKind)) {
                sonyClient.configure(host, SonyBraviaClient.DEFAULT_PORT);
                connectedKind = "sony";
                connectedHost = host;
                try {
                    SonyBraviaClient.SystemInfo info = sonyClient.fetchSystemInformation();
                    if (!info.macAddr.isEmpty()) {
                        prefs.edit().putString(KEY_MAC, info.macAddr).apply();
                    }
                    sonyClient.refreshRemoteControllerInfo();
                    String title = info.model.isEmpty() ? "Sony BRAVIA" : "Sony BRAVIA (" + info.model + ")";
                    persistDevice(host, "sony", title);
                    postStatus("Connected — " + title, COLOR_OK, true, () -> {
                        updateConnectedUi(host, title, host);
                        tintDot(COLOR_OK);
                        if (!sonyClient.hasPsk()) {
                            showSonyPskDialog(host);
                        }
                    });
                } catch (IOException e) {
                    persistDevice(host, "sony", "Sony BRAVIA");
                    postStatus(sonyClient.lastError().isEmpty() ? e.getMessage() : sonyClient.lastError(),
                            COLOR_BUSY, false, () -> {
                                updateConnectedUi(host, "Sony BRAVIA (PSK required)", host);
                                showSonyPskDialog(host);
                            });
                }
            } else { // atv
                connectedHost = host;
                pendingPairingHost = host;
                connectedKind = "atv";
                persistDevice(host, "atv", prefs.getString(KEY_NAME, null));
                atvClient.connect(host); // callbacks update the UI (or auto-start pairing if unpaired)
            }
        });
    }

    /** Probe well-known ports; returns "atv", "samsung", "lg", "sony", "vestel", "roku", "firetv" or null. */
    private String detectKind(String host) {
        if (isPortOpen(host, 6466) || isPortOpen(host, 6467)) {
            return "atv"; // Android TV Remote v2 remote/pairing service
        }
        if (isPortOpen(host, SamsungTizenClient.PORT_WSS)
                || isPortOpen(host, SamsungTizenClient.PORT_WS)
                || isPortOpen(host, SamsungTizenClient.PORT_LEGACY)) {
            return "samsung";
        }
        if (isPortOpen(host, LgWebOsClient.PORT_WSS)
                || isPortOpen(host, LgWebOsClient.PORT_WS)) {
            return "lg"; // LG webOS SSAP
        }
        if (isPortOpen(host, 56791) || isPortOpen(host, 56789)
                || isPortOpen(host, 56792) || isPortOpen(host, 56790)
                || isPortOpen(host, 12345) || isPortOpen(host, 1986)) {
            return "vestel"; // Vestel / JVC / TiVo OS SmartCenter remote service
        }
        if (isPortOpen(host, RokuClient.PORT)) {
            return "roku"; // Roku ECP; verified by connect() before being trusted
        }
        if (isPortOpen(host, FireTvClient.DEFAULT_PORT)) {
            return "firetv"; // Fire OS network ADB; handshake proves it is really ADB
        }
        if (isPortOpen(host, 8009) || isPortOpen(host, 8008)) {
            VestelClient.DiscoveryResult dial = VestelClient.probeDialPort(host, 8009);
            if (dial == null) {
                dial = VestelClient.probeDialPort(host, 8008);
            }
            if (dial != null && dial.kind != null) {
                if (dial.name != null && !dial.name.isEmpty()) {
                    prefs.edit().putString(KEY_NAME, dial.name).apply();
                }
                return "androidtv".equals(dial.kind) ? "atv" : dial.kind;
            }
        }
        if (isPortOpen(host, SonyBraviaClient.DEFAULT_PORT)) {
            try {
                SonyBraviaClient probe = new SonyBraviaClient(tokenStore);
                probe.configure(host, SonyBraviaClient.DEFAULT_PORT);
                probe.fetchSystemInformation();
                return "sony";
            } catch (IOException e) {
                if (e.getMessage() != null && e.getMessage().contains("Sony")) {
                    return "sony";
                }
            }
        }
        return null;
    }

    private void showFireTvAdbHelpDialog(String host) {
        if (isFinishing()) return;
        String msg = "To control a JVC Fire TV, Toshiba Fire TV, or Amazon Fire TV over Wi-Fi:\n\n"
                + "1. On the TV open Settings:\n"
                + "   \u2022 JVC / Toshiba / Smart Fire TV Edition: Settings \u2192 Device & Software \u2192 About\n"
                + "   \u2022 Fire TV Cube / Stick: Settings \u2192 My Fire TV \u2192 About\n\n"
                + "2. Highlight 'Your TV' / device name and press OK 7 times until 'You are now a developer' appears.\n\n"
                + "3. Press Back, open Developer Options, and turn ADB Debugging ON.\n\n"
                + "4. Tap RETRY CONNECTION below, then tick 'Always allow from this computer' and select Allow on the TV screen.\n\n"
                + (irAvailable() ? "Tip: If your phone has an IR blaster, tap USE INFRARED below to control the TV immediately without changing TV settings." : "");
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Connect Fire TV (" + host + ")")
                .setMessage(msg)
                .setPositiveButton("RETRY CONNECTION", (d, w) -> connectTo(host, "firetv", false))
                .setNegativeButton("CLOSE", null);
        if (irAvailable()) {
            builder.setNeutralButton("USE INFRARED", (d, w) -> {
                prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                updateModeButton();
                showRemotePicker();
            });
        }
        AlertDialog dialog = builder.create();
        styleDarkDialog(dialog);
        dialog.show();
    }

    private void showVestelHelpDialog(String host, String title) {
        if (isFinishing()) return;
        String msg = "We found " + title + " at " + host + ", but its Virtual Remote socket is currently closed.\n\n"
                + "To enable Wi-Fi control on a JVC / Vestel Smart TV:\n"
                + "1. Press Menu / Settings on the TV.\n"
                + "2. Open Settings \u2192 System \u2192 More (or Settings \u2192 Network / Devices).\n"
                + "3. Set 'Virtual Remote' (or 'Mobile App Control') to Enabled.\n"
                + "4. Tap RETRY CONNECTION below.\n\n"
                + (irAvailable() ? "Or tap USE JVC INFRARED below to control the TV right now using your phone's IR blaster." : "");
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle("Enable Virtual Remote (" + host + ")")
                .setMessage(msg)
                .setPositiveButton("RETRY CONNECTION", (d, w) -> connectTo(host, "vestel", false))
                .setNegativeButton("CLOSE", null);
        if (irAvailable()) {
            builder.setNeutralButton("USE JVC INFRARED", (d, w) -> {
                prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                updateModeButton();
                showRemotePicker();
            });
        }
        AlertDialog dialog = builder.create();
        styleDarkDialog(dialog);
        dialog.show();
    }

    /** Only a bare private/link-local IP or local hostname; never a public URL. */
    private static String normaliseManualHost(String raw) {
        if (raw == null) return null;
        String host = raw.trim();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        if (host.isEmpty() || host.indexOf('/') >= 0 || host.indexOf('@') >= 0
                || host.indexOf(' ') >= 0 || host.contains("://")) {
            return null;
        }
        return LocalNetwork.isLocalHost(host) ? host : null;
    }

    private static boolean isPortOpen(String host, int port) {
        if (!LocalNetwork.isLocalHost(host)) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1500);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void persistDevice(String host, String kind, String name) {
        DeviceStore.Entry existing = deviceStore.byHost(host, kind);
        String resolvedName = (existing != null && existing.name != null && !existing.name.trim().isEmpty())
                ? existing.name
                : name;
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_HOST, host)
                .putString(KEY_KIND, kind)
                .putBoolean(KEY_FIRST_RUN_DONE, true)
                .putBoolean(KEY_SETUP_WIZARD_V233_DONE, true);
        if (resolvedName != null) {
            editor.putString(KEY_NAME, resolvedName);
        }
        if (MODE_IR.equals(prefs.getString(KEY_MODE, MODE_AUTO))) {
            editor.putString(KEY_MODE, MODE_AUTO);
        }
        DeviceStore.Entry entry = deviceStore.upsert(host, kind, resolvedName, null);
        activeDeviceId = entry.id;
        editor.putString(KEY_ACTIVE_DEVICE, entry.id);
        editor.apply();
    }

    private void updateConnectedUi(String host, String title, String subtitle) {
        if (MODE_IR.equals(currentMode())) {
            prefs.edit().putString(KEY_MODE, MODE_AUTO).apply();
        }
        updateModeButton();
        DeviceStore.Entry entry = activeDeviceId != null ? deviceStore.byId(activeDeviceId) : null;
        String displayTitle = title;
        if (entry != null) {
            String base = (entry.name != null && !entry.name.isEmpty()) ? entry.name : title;
            displayTitle = (entry.room != null && !entry.room.isEmpty())
                    ? (entry.room + " \u00B7 " + base)
                    : base;
        }
        deviceLine1.setText(displayTitle);
        boolean multipleTvs = deviceStore != null && deviceStore.all().size() > 1;
        deviceLine2.setText(subtitle + (multipleTvs ? "  \u00B7  Connected  \u00B7  tap a TV pill below to switch" : "  \u00B7  Connected"));
        btnConnect.setText("RECONNECT");
        if (btnScan != null) {
            btnScan.setText("PAIRED");
        }
        updateReadyBadge("READY", COLOR_OK);
        refreshIrKeyAvailability();
        refreshQuickSwitchBar();
    }

    private void updateFireTvStateUi(String host, FireTvClient client) {
        if (client == null) return;
        NetworkController.ConnectionState st = client.connectionState();
        String title = client.displayTitle();
        DeviceStore.Entry entry = activeDeviceId != null && deviceStore != null
                ? deviceStore.byId(activeDeviceId) : null;
        if (entry != null && entry.name != null && !entry.name.isEmpty()) {
            title = (entry.room != null && !entry.room.isEmpty())
                    ? (entry.room + " \u00B7 " + entry.name)
                    : entry.name;
        }
        deviceLine1.setText(title);
        deviceLine2.setText(host + "  \u00B7  " + st.label);
        btnConnect.setText("RECONNECT");
        switch (st) {
            case CONNECTED:
                updateReadyBadge("READY", COLOR_OK);
                tintDot(COLOR_OK);
                break;
            case CONNECTING:
            case RECONNECTING:
                updateReadyBadge(st.label.toUpperCase(Locale.US), COLOR_BUSY);
                tintDot(COLOR_BUSY);
                break;
            case PAIRING_REQUIRED:
                updateReadyBadge("PAIRING", COLOR_BUSY);
                tintDot(COLOR_BUSY);
                break;
            case CONNECTION_LOST:
                updateReadyBadge("LOST", COLOR_BAD);
                tintDot(COLOR_BAD);
                break;
            case FAILED:
            case ERROR:
                updateReadyBadge("FAILED", COLOR_BAD);
                tintDot(COLOR_BAD);
                break;
            case DISCONNECTED:
            default:
                updateReadyBadge("OFFLINE", COLOR_IDLE);
                tintDot(COLOR_IDLE);
                break;
        }
        refreshIrKeyAvailability();
        refreshQuickSwitchBar();
    }

    private synchronized FireTvClient getOrCreateFireTvClient(final String host) {
        FireTvClient client = fireTvPool.get(host);
        if (client == null) {
            client = new FireTvClient(this, host);
            final FireTvClient created = client;
            created.setStateListener((state, message) -> ui.post(() -> {
                if (host.equals(connectedHost) && "firetv".equals(connectedKind)) {
                    if (message != null && !message.isEmpty()) {
                        statusText.setText(message);
                    }
                    updateFireTvStateUi(host, created);
                }
            }));
            fireTvPool.put(host, client);
        }
        return client;
    }

    /**
     * Renders one-tap TV switcher pills inside the Hero Card when 2+ TVs are saved,
     * allowing instant switching between Downstairs and Upstairs TVs without opening a dialog.
     */
    private void refreshQuickSwitchBar() {
        if (rowQuickSwitch == null || deviceStore == null) return;
        final List<DeviceStore.Entry> entries = deviceStore.all();
        if (entries.size() < 2) {
            rowQuickSwitch.setVisibility(View.GONE);
            rowQuickSwitch.removeAllViews();
            return;
        }
        rowQuickSwitch.removeAllViews();
        rowQuickSwitch.setVisibility(View.VISIBLE);
        final float dp = getResources().getDisplayMetrics().density;
        int limit = Math.min(entries.size(), 3);
        for (int i = 0; i < limit; i++) {
            final DeviceStore.Entry e = entries.get(i);
            boolean isActive = (activeDeviceId != null && activeDeviceId.equals(e.id))
                    || (connectedHost != null && connectedHost.equals(e.host));
            Button pill = new Button(this);
            pill.setAllCaps(false);
            pill.setSingleLine(true);
            pill.setEllipsize(android.text.TextUtils.TruncateAt.END);
            String label = (e.room != null && !e.room.isEmpty())
                    ? e.room + " \u00B7 " + e.title()
                    : e.title();
            pill.setText((isActive ? "\u25CF " : "\u25CB ") + label);
            pill.setTextSize(10.5f);
            pill.setTypeface(null, android.graphics.Typeface.BOLD);
            pill.setTextColor(isActive ? COLOR_OK : 0xFF9AA6B5);
            pill.setBackgroundResource(isActive ? R.drawable.bg_pill_ready : R.drawable.btn_dpad);
            pill.setMinHeight(0);
            pill.setMinWidth(0);
            pill.setPadding((int) (10 * dp), 0, (int) (10 * dp), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, (int) (30 * dp), 1f);
            if (i > 0) {
                lp.leftMargin = (int) (6 * dp);
            }
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> {
                tapFeedback(v);
                activeDeviceId = e.id;
                inputIp.setText(e.host);
                prefs.edit().putString(KEY_ACTIVE_DEVICE, e.id).apply();
                if (e.irProfileId != null) {
                    prefs.edit().putString(KEY_IR_PROFILE_ID, e.irProfileId).apply();
                }
                refreshQuickSwitchBar();
                withLocalNetworkAccess(() -> connectTo(e.host, e.kind, false));
            });
            pill.setOnLongClickListener(v -> {
                showDevices();
                return true;
            });
            rowQuickSwitch.addView(pill);
        }
    }

    private void updateReadyBadge(String text, int textColor) {
        if (readyBadge == null) return;
        readyBadge.setText(text);
        readyBadge.setTextColor(textColor);
    }

    private void setStatus(String message, int dotColor, boolean busy) {
        deviceLine2.setText(message);
        tintDot(dotColor);
        statusText.setText(message);
        if (busy) {
            updateReadyBadge("BUSY", COLOR_BUSY);
        } else if (dotColor == COLOR_OK) {
            updateReadyBadge("READY", COLOR_OK);
        } else if (dotColor == COLOR_BAD) {
            updateReadyBadge("CHECK", COLOR_BAD);
        }
    }

    private void postStatus(String message, int dotColor, boolean busy, Runnable extra) {
        ui.post(() -> {
            setStatus(message, dotColor, busy);
            if (extra != null) {
                extra.run();
            }
        });
    }

    private void tintDot(int color) {
        statusDot.setColorFilter(color, android.graphics.PorterDuff.Mode.SRC_IN);
    }

    // ---------------- remote actions ----------------

    private void sendAction(String action) {
        ActionDispatchListener testListener = this.actionDispatchListener;
        if (testListener != null) {
            testListener.onActionDispatched(action);
        }
        ensureSavedWifiClientBound();
        if (!hasConfiguredWifiTarget() && IrCodeDatabase.isNoProfile(currentIrProfile())) {
            stopRepeat();
            setStatus("Tap FIND TV or REMOTES above to connect your TV first", COLOR_BUSY, false);
            return;
        }
        keyWorker.execute(() -> performAction(action, true, false));
    }

    /** Extra keys are IR-profile functions, so they explicitly use the IR path. */
    private void sendIrAction(String action) {
        keyWorker.execute(() -> performAction(action, true, true));
    }

    private SendResult performAction(String action, boolean announce) {
        return performAction(action, announce, false);
    }

    /**
     * Sends one action and optionally reports it. Runs on a worker thread.
     * Never invents a key: an action the selected profile does not map is
     * reported as unsupported and nothing is transmitted.
     */
    private SendResult performAction(String action, boolean announce, boolean forceIr) {
        try {
            return dispatchAction(action, announce, forceIr);
        } catch (RuntimeException e) {
            if (announce) {
                postStatus("\u2717 " + RemoteActions.label(currentIrProfile(), action) + " — internal error ("
                                + e.getClass().getSimpleName() + ")",
                        COLOR_BAD, false, null);
            }
            return SendResult.FAIL;
        }
    }

    /** Does the actual routing; callers get a contained failure via performAction(). */
    private SendResult dispatchAction(String action, boolean announce, boolean forceIr) {
        String label = RemoteActions.label(currentIrProfile(), action);
        boolean isApp = RemoteActions.isAppShortcut(action);
        boolean wifiAvailable = hasConfiguredWifiTarget();
        boolean hasIrProfile = irAvailable() && !IrCodeDatabase.isNoProfile(currentIrProfile());
        String mode = currentMode();
        boolean useWifi;
        if (forceIr) {
            useWifi = false;
        } else if (MODE_WIFI.equals(mode)) {
            useWifi = true;
        } else if (MODE_IR.equals(mode)) {
            // Only force IR if the phone actually has IR hardware and an active IR profile;
            // otherwise if a Wi-Fi TV is configured, route over Wi-Fi so keys work.
            useWifi = !hasIrProfile && wifiAvailable;
        } else {
            useWifi = wifiAvailable && (isApp ? wifiSupportsApp(action) : (wifiSupports(action) || !hasIrProfile));
        }

        if (useWifi && !hasLocalNetworkAccess()) {
            if (announce) {
                postStatus("Local network access was revoked — tap SCAN to allow it again",
                        COLOR_BAD, false, null);
                ui.post(this::scanTapped);
            }
            return SendResult.FAIL;
        }
        if (!forceIr && MODE_WIFI.equals(mode) && !wifiAvailable) {
            if (announce) {
                postStatus("WiFi mode but not connected — tap SCAN (or cycle MODE)",
                        COLOR_BUSY, false, null);
            }
            return SendResult.FAIL;
        }
        if (isApp && !useWifi && !currentIrProfile().supports(action)) {
            if (announce) {
                postStatus("\u2717 " + label + " — no app-launch key in this remote", COLOR_BUSY, false, null);
            }
            return SendResult.FAIL;
        }

        SendResult result;
        boolean viaIr = false;
        if (isApp && useWifi) {
            result = sendApp(action) ? SendResult.OK : SendResult.FAIL;
        } else if (isApp) {
            result = sendIr(action);
            viaIr = true;
        } else if (useWifi && "vestel".equals(connectedKind) && vestelClient != null) {
            Integer code = Keys.vestelCode(action);
            result = code == null ? SendResult.UNSUPPORTED
                    : (vestelClient.sendKey(code) ? SendResult.OK : SendResult.FAIL);
        } else if (useWifi && "atv".equals(connectedKind)) {
            Integer code = Keys.androidTvCode(action);
            result = code == null ? SendResult.UNSUPPORTED
                    : (atvClient.sendKey(code) ? SendResult.OK : SendResult.FAIL);
        } else if (useWifi && "roku".equals(connectedKind) && rokuClient != null) {
            result = rokuClient.sendKey(action) ? SendResult.OK : SendResult.FAIL;
        } else if (useWifi && "firetv".equals(connectedKind) && fireTvClient != null) {
            result = fireTvClient.sendKey(action) ? SendResult.OK : SendResult.FAIL;
        } else if (useWifi && "samsung".equals(connectedKind) && samsungClient != null) {
            if (!samsungClient.supportsAction(action)) {
                result = SendResult.UNSUPPORTED;
            } else {
                result = samsungClient.sendAction(action) ? SendResult.OK : SendResult.FAIL;
            }
        } else if (useWifi && "lg".equals(connectedKind) && lgClient != null) {
            if (!lgClient.supportsAction(action)) {
                result = SendResult.UNSUPPORTED;
            } else {
                result = lgClient.sendAction(action) ? SendResult.OK : SendResult.FAIL;
            }
        } else if (useWifi && "sony".equals(connectedKind) && sonyClient != null) {
            if (!sonyClient.supportsAction(action)) {
                result = SendResult.UNSUPPORTED;
            } else {
                result = sonyClient.sendAction(action) ? SendResult.OK : SendResult.FAIL;
            }
        } else {
            result = sendIr(action);
            viaIr = true;
        }

        if (result == SendResult.OK && recentActionsStore != null) {
            recentActionsStore.recordAction(action);
        }

        if (announce) {
            String message;
            int color;
            switch (result) {
                case OK:
                    message = "\u2713 " + label + " sent" + (viaIr ? " (IR)" : "");
                    color = COLOR_OK;
                    break;
                case UNSUPPORTED:
                    message = label + " isn't mapped in this remote's profile";
                    color = COLOR_BUSY;
                    break;
                case NO_IR:
                    message = "No IR blaster on this phone — connect to the TV over WiFi instead";
                    color = COLOR_BAD;
                    break;
                default:
                    String detail = lastSendFailureDetail(viaIr);
                    message = "\u2717 " + label + " — " + (detail != null && !detail.isEmpty()
                            ? detail
                            : ("not sent" + (viaIr ? " (IR)" : "")));
                    color = COLOR_BAD;
            }
            final boolean okWifi = (result == SendResult.OK && !viaIr && connectedHost != null);
            postStatus(message, color, false, okWifi ? () -> {
                if ("firetv".equals(connectedKind) && fireTvClient != null) {
                    updateConnectedUi(connectedHost, fireTvClient.displayTitle(), connectedHost);
                }
            } : () -> {
                if ("firetv".equals(connectedKind) && fireTvClient != null && connectedHost != null) {
                    updateFireTvStateUi(connectedHost, fireTvClient);
                }
            });
        }
        return result;
    }

    private String lastSendFailureDetail(boolean viaIr) {
        if (viaIr) {
            return irTx != null ? irTx.lastDetail() : null;
        }
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            return vestelClient.lastError();
        }
        if ("roku".equals(connectedKind) && rokuClient != null) {
            return rokuClient.lastError();
        }
        if ("samsung".equals(connectedKind) && samsungClient != null) {
            return samsungClient.lastError();
        }
        if ("lg".equals(connectedKind) && lgClient != null) {
            return lgClient.lastError();
        }
        if ("sony".equals(connectedKind) && sonyClient != null) {
            return sonyClient.lastError();
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) {
            return fireTvClient.failureHint();
        }
        return null;
    }

    private boolean sendApp(String app) {
        if (!hasLocalNetworkAccess()) {
            return false;
        }
        if ("roku".equals(connectedKind) && rokuClient != null) {
            // Only channels the Roku itself listed are launched, by their real id.
            return rokuClient.launchApp(app);
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) {
            return fireTvClient.launchApp(app);
        }
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            if ("netflix".equals(app)) return vestelClient.launchApp("Netflix");
            if ("youtube".equals(app)) return vestelClient.launchApp("YouTube");
            return false;
        }
        if ("atv".equals(connectedKind) && atvClient.isConnected()) {
            String link;
            switch (app) {
                case "netflix":
                    link = "market://launch?id=com.netflix.ninja";
                    break;
                case "youtube":
                    link = "market://launch?id=com.google.android.youtube.tv";
                    break;
                case "stremio":
                    link = "market://launch?id=com.stremio.one";
                    break;
                case "smarttube":
                    link = "market://launch?id=com.liskovsoft.smarttubetv.beta";
                    break;
                default:
                    return false;
            }
            return atvClient.launchAppNow(link);
        }
        if ("samsung".equals(connectedKind) && samsungClient != null) {
            return samsungClient.launchApp(app);
        }
        if ("lg".equals(connectedKind) && lgClient != null) {
            return lgClient.launchApp(app);
        }
        if ("sony".equals(connectedKind) && sonyClient != null) {
            return sonyClient.launchApp(app);
        }
        return false; // IR can't launch apps
    }

    private SendResult sendIr(String action) {
        return sendIrFor(currentIrProfile(), action);
    }

    /** Sends one action with an explicit profile; used by setup so the tested map is the one reported. */
    private SendResult sendIrFor(IrProfile profile, String action) {
        if (!irAvailable()) {
            return SendResult.NO_IR;
        }
        if (!profile.supports(action)) {
            return SendResult.UNSUPPORTED; // profile has no mapping — never invent a code
        }
        String cacheKey = profile.id + ":" + action;
        int[] pattern = irPatternCache.get(cacheKey);
        if (pattern == null) {
            try {
                // Uses the per-key custom code captured for this action, not a guessed address.
                pattern = IrProtocols.encode(profile, action);
                irPatternCache.put(cacheKey, pattern);
            } catch (IllegalArgumentException e) {
                return SendResult.FAIL;
            }
        }
        return irTx.send(IrProtocols.carrierFor(profile, action), pattern) == IrResult.OK
                ? SendResult.OK : SendResult.FAIL;
    }

    private void sendRelativeVolume(String action, int steps) {
        final int gen = repeatGeneration.incrementAndGet();
        keyWorker.execute(() -> {
            // Sequential on this worker: abort immediately if another button is pressed
            // or if a step fails.
            for (int i = 0; i < steps; i++) {
                if (repeatGeneration.get() != gen) {
                    return;
                }
                SendResult res = performAction(action, i == steps - 1);
                if (res != SendResult.OK) {
                    return;
                }
            }
        });
    }

    private void sendTypedText() {
        final EditText input = findViewById(R.id.inputText);
        final String text = input.getText().toString();
        if (text.isEmpty()) {
            return;
        }
        if (!hasLocalNetworkAccess()) {
            postStatus("Local network permission is required to send text over WiFi",
                    COLOR_BAD, false, null);
            withLocalNetworkAccess(this::sendTypedText);
            return;
        }
        if (!isWifiActive() || connectedKind == null) {
            setStatus("Connect to a WiFi TV that supports text entry first", COLOR_BAD, false);
            return;
        }
        TextInputValidator.ValidationResult validation =
                TextInputValidator.validate(connectedKind, text);
        if (!validation.valid) {
            // Do NOT clear input.getText() when validation fails!
            setStatus(validation.message, COLOR_BAD, false);
            Toast.makeText(this, validation.message, Toast.LENGTH_LONG).show();
            return;
        }
        final String kind = connectedKind;
        worker.execute(() -> {
            boolean ok;
            String failDetail;
            switch (kind) {
                case "atv":
                    ok = atvClient.sendTextNow(text);
                    failDetail = "Android TV did not accept the text (session disconnected)";
                    break;
                case "roku":
                    ok = rokuClient != null && rokuClient.isConnected() && rokuClient.sendLiteral(text);
                    failDetail = "Text was not accepted by the Roku";
                    break;
                case "firetv":
                    ok = fireTvClient != null && fireTvClient.sendText(text);
                    failDetail = "Fire TV did not accept the text";
                    break;
                case "samsung":
                    ok = samsungClient != null && samsungClient.sendText(text);
                    failDetail = samsungClient != null && !samsungClient.lastError().isEmpty()
                            ? samsungClient.lastError() : "Samsung TV did not accept the text";
                    break;
                case "lg":
                    ok = lgClient != null && lgClient.sendText(text);
                    failDetail = lgClient != null && !lgClient.lastError().isEmpty()
                            ? lgClient.lastError() : "LG webOS TV did not accept the text";
                    break;
                case "sony":
                    ok = sonyClient != null && sonyClient.sendText(text);
                    failDetail = sonyClient != null && !sonyClient.lastError().isEmpty()
                            ? sonyClient.lastError() : "Sony BRAVIA did not accept the text";
                    break;
                default:
                    ok = false;
                    failDetail = "Text entry is not supported for this TV";
                    break;
            }
            final boolean sentOk = ok;
            final String finalMsg = sentOk ? "\u2713 Text sent to TV" : "\u2717 " + failDetail;
            postStatus(finalMsg, sentOk ? COLOR_OK : COLOR_BAD, false, () -> {
                if (sentOk) {
                    input.setText("");
                }
            });
        });
    }

    // ---------------- scan / pair / wol / forget ----------------

    private void scanTapped() {
        withLocalNetworkAccess(() -> {
            inputIp.clearFocus();
            final float dp = getResources().getDisplayMetrics().density;
            LinearLayout box = new LinearLayout(this);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            int pad = (int) (22 * dp);
            box.setPadding(pad, pad, pad, pad);

            android.widget.ProgressBar spinner = new android.widget.ProgressBar(this);
            box.addView(spinner, new LinearLayout.LayoutParams((int) (42 * dp), (int) (42 * dp)));

            TextView title = new TextView(this);
            title.setText("Scanning your Wi-Fi…");
            title.setTextColor(0xFFF2F4F8);
            title.setTextSize(18f);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setPadding(0, (int) (14 * dp), 0, (int) (4 * dp));
            box.addView(title);

            TextView sub = new TextView(this);
            sub.setText("Probing SSDP, mDNS & local /24 subnet for Samsung, LG, Sony, Android TV, Fire TV, Roku & JVC / Vestel TVs…");
            sub.setTextColor(0xFF9AA6B5);
            sub.setTextSize(12.5f);
            sub.setGravity(android.view.Gravity.CENTER);
            box.addView(sub);

            final LinearLayout liveFoundBox = new LinearLayout(this);
            liveFoundBox.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lfp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lfp.topMargin = (int) (12 * dp);
            liveFoundBox.setLayoutParams(lfp);
            box.addView(liveFoundBox);

            final AlertDialog progressDialog = new AlertDialog.Builder(this)
                    .setView(box)
                    .setCancelable(true)
                    .create();
            styleDarkDialog(progressDialog);
            progressDialog.show();

            final boolean[] pickedEarly = {false};
            new DiscoveryManager(this).discoverProgressive(
                    partial -> {
                        if (pickedEarly[0] || !progressDialog.isShowing() || partial == null || partial.isEmpty()) {
                            return;
                        }
                        title.setText("Found " + partial.size() + (partial.size() == 1 ? " TV — tap to connect!" : " TVs — tap to connect!"));
                        liveFoundBox.removeAllViews();
                        for (final DiscoveryManager.Device d : partial) {
                            Button btn = new Button(this);
                            btn.setAllCaps(false);
                            btn.setBackgroundResource(R.drawable.bg_pill_ready);
                            btn.setTextColor(COLOR_OK);
                            btn.setTextSize(12.5f);
                            btn.setTypeface(null, android.graphics.Typeface.BOLD);
                            btn.setText("\u2713 " + d.displayName() + " (" + d.host + ")");
                            btn.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (8 * dp));
                            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                            bp.bottomMargin = (int) (6 * dp);
                            btn.setLayoutParams(bp);
                            btn.setOnClickListener(v -> {
                                pickedEarly[0] = true;
                                progressDialog.dismiss();
                                String kind = "androidtv".equals(d.kind) ? "atv" : d.kind;
                                if (d.name != null) prefs.edit().putString(KEY_NAME, d.name).apply();
                                if (d.mac != null) prefs.edit().putString(KEY_MAC, d.mac).apply();
                                prefs.edit().putString(KEY_KIND, kind).apply();
                                if (inputIp != null) inputIp.setText(d.host);
                                connectTo(d.host, kind, false);
                            });
                            liveFoundBox.addView(btn);
                        }
                    },
                    devices -> {
                        if (pickedEarly[0]) return;
                        if (progressDialog.isShowing()) {
                            progressDialog.dismiss();
                        }
                        showDevicePicker(devices);
                    });
        });
    }

    /**
     * Android 17 (API 37) enforces {@code android.permission.ACCESS_LOCAL_NETWORK}
     * as a runtime permission. U-Mote targets API 37 and gates every local-network
     * operation (discovery, connect, pairing, button presses, volume, app launch,
     * text entry, touchpad, and Wake-on-LAN) through this check and
     * {@link LocalNetwork#requirePermission()}. Infrared remains completely
     * independent of network permission.
     */
    private boolean hasLocalNetworkAccess() {
        if (Build.VERSION.SDK_INT < 37) return true;
        return checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK")
                == PackageManager.PERMISSION_GRANTED;
    }

    private void withLocalNetworkAccess(Runnable action) {
        if (hasLocalNetworkAccess()) {
            action.run();
            return;
        }
        if (Build.VERSION.SDK_INT < 37) {
            action.run();
            return;
        }
        pendingNetworkAction = action;
        requestPermissions(new String[]{"android.permission.ACCESS_LOCAL_NETWORK"},
                REQUEST_LOCAL_NETWORK);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_LOCAL_NETWORK) return;
        Runnable action = pendingNetworkAction;
        pendingNetworkAction = null;
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (granted && action != null) {
            action.run();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Local network access needed")
                .setMessage("Android needs permission to find TVs on your WiFi. "
                        + "You can grant it in Settings → Apps → U-Mote → Permissions, "
                        + "or keep using infrared, which needs no network permission.")
                .setPositiveButton("Open settings", (d, w) -> {
                    try {
                        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName())));
                    } catch (Exception ignored) { }
                })
                .setNegativeButton("Use infrared", null)
                .show();
    }

    /** Saved TVs, names, rooms and remembered IR profiles; no cloud sync. */
    private void showDevices() {
        List<DeviceStore.Entry> entries = deviceStore.all();
        if (entries.isEmpty()) {
            showWelcomeDialog();
            return;
        }
        final float dp = getResources().getDisplayMetrics().density;
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * dp);
        layout.setPadding(pad, pad, pad, pad);

        TextView headerTitle = new TextView(this);
        headerTitle.setText("My TVs & Remotes");
        headerTitle.setTextColor(0xFFF2F4F8);
        headerTitle.setTextSize(22f);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        layout.addView(headerTitle);

        TextView headerSub = new TextView(this);
        headerSub.setText("Tap a saved TV to connect, or long-press to rename, set room, or forget");
        headerSub.setTextColor(0xFF9AA6B5);
        headerSub.setTextSize(12f);
        headerSub.setPadding(0, (int) (2 * dp), 0, (int) (12 * dp));
        layout.addView(headerSub);

        List<String> titles = new ArrayList<>();
        List<String> subtitles = new ArrayList<>();
        for (DeviceStore.Entry e : entries) {
            String active = e.id.equals(activeDeviceId) ? "\u25CF  " : "";
            titles.add(active + e.title());
            subtitles.add(e.subtitle());
        }
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight((int) (6 * dp));
        list.setAdapter(new TwoLineAdapter(titles, subtitles));
        layout.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (280 * dp)));

        Button setupBtn = new Button(this);
        setupBtn.setBackgroundResource(R.drawable.btn_accent);
        setupBtn.setText("+ ADD / SET UP ANOTHER TV");
        setupBtn.setTextColor(0xFFFFFFFF);
        setupBtn.setTextSize(12.5f);
        setupBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (44 * dp));
        sLp.topMargin = (int) (12 * dp);
        setupBtn.setLayoutParams(sLp);
        layout.addView(setupBtn);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(layout)
                .setNegativeButton("Close", null)
                .create();
        setupBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showWelcomeDialog();
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            DeviceStore.Entry e = entries.get(position);
            dialog.dismiss();
            activeDeviceId = e.id;
            inputIp.setText(e.host);
            prefs.edit().putString(KEY_ACTIVE_DEVICE, e.id).apply();
            if (e.irProfileId != null) {
                prefs.edit().putString(KEY_IR_PROFILE_ID, e.irProfileId).apply();
            }
            withLocalNetworkAccess(() -> connectTo(e.host, e.kind, false));
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            DeviceStore.Entry e = entries.get(position);
            showDeviceActions(dialog, e);
            return true;
        });
        styleDarkDialog(dialog);
        dialog.show();
    }

    private void showDeviceActions(AlertDialog parent, DeviceStore.Entry entry) {
        String favLabel = entry.favourite ? "Remove from Favourites (\u2605)" : "Mark as Favourite (\u2606)";
        String[] actions = {favLabel, "Rename TV", "Set room", "Forget this TV"};
        new AlertDialog.Builder(this)
                .setTitle(entry.title())
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        deviceStore.toggleFavourite(entry.id);
                        refreshQuickSwitchBar();
                        parent.dismiss();
                        showDevices();
                        return;
                    }
                    if (which == 1 || which == 2) {
                        final boolean isRename = which == 1;
                        EditText input = new EditText(this);
                        input.setSingleLine(true);
                        input.setText(isRename ? entry.name : entry.room);
                        input.setHint(isRename ? "e.g. Downstairs Fire TV Cube" : "e.g. Downstairs");
                        new AlertDialog.Builder(this)
                                .setTitle(isRename ? "Rename TV" : "Room")
                                .setView(input)
                                .setPositiveButton("Save", (bd, bw) -> {
                                    String value = input.getText().toString().trim();
                                    if (isRename) deviceStore.rename(entry.id, value);
                                    else deviceStore.setRoom(entry.id, value);
                                    if (entry.id.equals(activeDeviceId)) {
                                        DeviceStore.Entry updated = deviceStore.byId(entry.id);
                                        if (updated != null) {
                                            String display = (updated.room != null && !updated.room.isEmpty())
                                                    ? updated.room + " \u00B7 " + updated.title()
                                                    : updated.title();
                                            deviceLine1.setText(display);
                                        }
                                    }
                                    refreshQuickSwitchBar();
                                    parent.dismiss();
                                    showDevices();
                                })
                                .setNegativeButton("Cancel", null)
                                .show();
                        return;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle("Forget " + entry.title() + "?")
                            .setMessage("This removes the saved TV and its pinned certificate/token. "
                                    + "The TV itself is not changed. You can pair it again later.")
                            .setPositiveButton("Forget", (fd, fw) -> {
                                deviceStore.remove(entry.id);
                                atvClient.clearPin(entry.host);
                                if (tokenStore != null) {
                                    tokenStore.clearSecret(SamsungTizenClient.SECRET_KIND, entry.host);
                                    tokenStore.clearSecret(LgWebOsClient.SECRET_KIND, entry.host);
                                    tokenStore.clearSecret(SonyBraviaClient.SECRET_KIND, entry.host);
                                }
                                if (entry.id.equals(activeDeviceId)) {
                                    forgetTapped();
                                }
                                refreshQuickSwitchBar();
                                parent.dismiss();
                                showDevices();
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Friendly fallback that always offers a next step instead of a dead end. */
    private void showNotFoundDialog() {
        showFindTvDialog(new ArrayList<>());
    }

    private void showDevicePicker(List<DiscoveryManager.Device> devices) {
        showFindTvDialog(devices);
    }

    /**
     * Styled dark-card "Find my TV" dialog matching docs/screenshots/find-tv.svg.
     */
    private void showFindTvDialog(final List<DiscoveryManager.Device> devices) {
        final float dp = getResources().getDisplayMetrics().density;
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setBackgroundColor(0xFF10141B);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * dp);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView backBtn = new TextView(this);
        backBtn.setText("\u2039  BACK");
        backBtn.setTextColor(0xFF2F81F7);
        backBtn.setTextSize(12f);
        backBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(backBtn);

        TextView title = new TextView(this);
        title.setText("Find my TV");
        title.setTextColor(0xFFF2F4F8);
        title.setTextSize(24f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, (int) (6 * dp), 0, 0);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Same Wi-Fi \u00B7 no account \u00B7 no cloud");
        subtitle.setTextColor(0xFF9AA6B5);
        subtitle.setTextSize(13f);
        subtitle.setPadding(0, (int) (2 * dp), 0, (int) (12 * dp));
        root.addView(subtitle);

        // Status banner card
        LinearLayout statusCard = new LinearLayout(this);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        statusCard.setBackgroundResource(R.drawable.bg_status_card);
        int cardPad = (int) (14 * dp);
        statusCard.setPadding(cardPad, (int) (10 * dp), cardPad, (int) (10 * dp));
        TextView sTitle = new TextView(this);
        sTitle.setText(devices.isEmpty()
                ? "No TV responded to the broadcast scan"
                : ("Found " + devices.size() + (devices.size() == 1 ? " television on your Wi-Fi" : " televisions on your Wi-Fi")));
        sTitle.setTextColor(0xFFF2F4F8);
        sTitle.setTextSize(13f);
        sTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        statusCard.addView(sTitle);
        TextView sSub = new TextView(this);
        sSub.setText(devices.isEmpty()
                ? "mDNS + SSDP \u00B7 Make sure the TV is awake and on the same Wi-Fi network"
                : "mDNS + SSDP \u00B7 read-only probes \u00B7 tap your TV to connect");
        sSub.setTextColor(0xFF9AA6B5);
        sSub.setTextSize(11f);
        statusCard.addView(sSub);
        root.addView(statusCard);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(scroll)
                .create();
        backBtn.setOnClickListener(v -> dialog.dismiss());

        List<DiscoveryManager.Device> sortedDevices = new ArrayList<>(devices);
        Collections.sort(sortedDevices, (a, b) -> {
            boolean aJvc = a.displayName().toLowerCase(Locale.ROOT).contains("jvc")
                    || (a.brand != null && a.brand.toLowerCase(Locale.ROOT).contains("jvc"));
            boolean bJvc = b.displayName().toLowerCase(Locale.ROOT).contains("jvc")
                    || (b.brand != null && b.brand.toLowerCase(Locale.ROOT).contains("jvc"));
            if (aJvc != bJvc) return aJvc ? -1 : 1;
            boolean aSpecific = a.name != null && !a.name.contains("Amazon /")
                    && !a.name.equals("Android TV / Google TV");
            boolean bSpecific = b.name != null && !b.name.contains("Amazon /")
                    && !b.name.equals("Android TV / Google TV");
            if (aSpecific != bSpecific) return aSpecific ? -1 : 1;
            return a.displayName().compareToIgnoreCase(b.displayName());
        });

        for (final DiscoveryManager.Device d : sortedDevices) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_status_card);
            card.setPadding(cardPad, (int) (12 * dp), cardPad, (int) (12 * dp));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = (int) (10 * dp);
            card.setLayoutParams(lp);

            TextView dName = new TextView(this);
            dName.setText(d.displayName());
            dName.setTextColor(0xFFF2F4F8);
            dName.setTextSize(15f);
            dName.setTypeface(null, android.graphics.Typeface.BOLD);
            card.addView(dName);

            TextView dKind = new TextView(this);
            dKind.setText(d.kindLabel().toUpperCase(Locale.US));
            int badgeColor = "roku".equals(d.kind) || "lg".equals(d.kind) ? 0xFFC9A7FF
                    : ("firetv".equals(d.kind) ? 0xFFF5C518
                    : ("vestel".equals(d.kind) || "sony".equals(d.kind) ? 0xFF35D07F : 0xFF79B8FF));
            dKind.setTextColor(badgeColor);
            dKind.setTextSize(10f);
            dKind.setTypeface(null, android.graphics.Typeface.BOLD);
            dKind.setPadding(0, (int) (2 * dp), 0, 0);
            card.addView(dKind);

            TextView dHost = new TextView(this);
            String hostDetail = d.host
                    + (d.method != null && !d.method.isEmpty() ? "  \u00B7  " + d.method : "")
                    + (d.mac != null && !d.mac.isEmpty() ? "  \u00B7  " + d.mac : "");
            dHost.setText(hostDetail);
            dHost.setTextColor(0xFF9AA6B5);
            dHost.setTextSize(11.5f);
            dHost.setPadding(0, (int) (2 * dp), 0, 0);
            card.addView(dHost);

            if (d.requirement != null && !d.requirement.isEmpty()) {
                TextView dReq = new TextView(this);
                dReq.setText(d.requirement);
                dReq.setTextColor(0xFF73839A);
                dReq.setTextSize(10.5f);
                dReq.setPadding(0, (int) (2 * dp), 0, 0);
                card.addView(dReq);
            }

            final Runnable connectThisTv = () -> {
                if (d.mac != null) {
                    prefs.edit().putString(KEY_MAC, d.mac).apply();
                }
                prefs.edit().putString(KEY_NAME, d.displayName()).apply();
                String kind = "androidtv".equals(d.kind) ? "atv" : d.kind;
                prefs.edit().putString(KEY_KIND, kind).apply();
                inputIp.setText(d.host);
                dialog.dismiss();
                withLocalNetworkAccess(() -> connectTo(d.host, kind, false));
            };

            if (sortedDevices.size() > 1) {
                LinearLayout actionRow = new LinearLayout(this);
                actionRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                arLp.topMargin = (int) (8 * dp);
                actionRow.setLayoutParams(arLp);

                Button btnPick = new Button(this);
                btnPick.setBackgroundResource(R.drawable.btn_accent);
                btnPick.setText("CONNECT THIS TV");
                btnPick.setTextColor(0xFFFFFFFF);
                btnPick.setTextSize(10.5f);
                btnPick.setTypeface(null, android.graphics.Typeface.BOLD);
                btnPick.setOnClickListener(v -> connectThisTv.run());
                LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, (int) (34 * dp), 1.2f);
                pLp.rightMargin = (int) (6 * dp);
                actionRow.addView(btnPick, pLp);

                Button btnIdentify = new Button(this);
                btnIdentify.setBackgroundResource(R.drawable.btn_round);
                btnIdentify.setText("TEST VOL + (IDENTIFY)");
                btnIdentify.setTextColor(0xFFF2F4F8);
                btnIdentify.setTextSize(10f);
                btnIdentify.setOnClickListener(v -> {
                    Toast.makeText(this, "Testing Volume + on " + d.displayName() + " (" + d.host + ")…",
                            Toast.LENGTH_SHORT).show();
                    identifyDiscoveredTv(d);
                });
                LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(0, (int) (34 * dp), 1f);
                actionRow.addView(btnIdentify, iLp);
                card.addView(actionRow);
            }

            card.setOnClickListener(v -> connectThisTv.run());
            root.addView(card);
        }

        // Primary CTA: USE INFRARED INSTEAD (matches find-tv.svg)
        Button useIrBtn = new Button(this);
        useIrBtn.setBackgroundResource(R.drawable.btn_accent);
        useIrBtn.setText("USE INFRARED INSTEAD\nNo Wi-Fi, pairing or TV network setting");
        useIrBtn.setAllCaps(false);
        useIrBtn.setTextColor(0xFFFFFFFF);
        useIrBtn.setTextSize(12.5f);
        useIrBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        useIrBtn.setPadding(cardPad, (int) (12 * dp), cardPad, (int) (12 * dp));
        LinearLayout.LayoutParams irLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        irLp.topMargin = (int) (16 * dp);
        useIrBtn.setLayoutParams(irLp);
        useIrBtn.setOnClickListener(v -> {
            dialog.dismiss();
            prefs.edit().putString(KEY_MODE, MODE_IR).apply();
            updateModeButton();
            if (irAvailable()) {
                showRemotePicker();
            } else {
                showNoIrDialog();
            }
        });
        root.addView(useIrBtn);

        // Secondary action row: Scan Again & Enter IP Address
        LinearLayout bottomRow = new LinearLayout(this);
        bottomRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = (int) (10 * dp);
        bottomRow.setLayoutParams(rowLp);

        Button btnRescan = new Button(this);
        btnRescan.setBackgroundResource(R.drawable.btn_round);
        btnRescan.setText("SCAN AGAIN");
        btnRescan.setTextColor(0xFFF2F4F8);
        btnRescan.setTextSize(11f);
        btnRescan.setOnClickListener(v -> {
            dialog.dismiss();
            scanTapped();
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, (int) (42 * dp), 1f);
        b1.rightMargin = (int) (6 * dp);
        bottomRow.addView(btnRescan, b1);

        Button btnManualIp = new Button(this);
        btnManualIp.setBackgroundResource(R.drawable.btn_round);
        btnManualIp.setText("ENTER IP ADDRESS");
        btnManualIp.setTextColor(0xFFF2F4F8);
        btnManualIp.setTextSize(11f);
        btnManualIp.setOnClickListener(v -> {
            dialog.dismiss();
            showManualIpDialog();
        });
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, (int) (42 * dp), 1f);
        bottomRow.addView(btnManualIp, b2);
        root.addView(bottomRow);

        TextView foot = new TextView(this);
        foot.setText("Discovery never sends Power or changes TV settings.");
        foot.setTextColor(0xFF73839A);
        foot.setTextSize(10.5f);
        foot.setGravity(android.view.Gravity.CENTER);
        foot.setPadding(0, (int) (12 * dp), 0, 0);
        root.addView(foot);

        styleDarkDialog(dialog);
        dialog.show();
    }

    /**
     * Sends a harmless Volume Up test command (or triggers the pairing/ADB prompt)
     * on a candidate discovered TV so that in a shared house with multiple TVs on
     * the same Wi-Fi, the user can immediately see which physical TV responds.
     */
    private void identifyDiscoveredTv(final DiscoveryManager.Device d) {
        if (d == null || d.host == null) return;
        withLocalNetworkAccess(() -> worker.execute(() -> {
            String host = d.host;
            String kind = "androidtv".equals(d.kind) ? "atv" : d.kind;
            boolean ok = false;
            String note = "";
            if ("vestel".equals(kind)) {
                String appUrl = d.appUrl != null ? d.appUrl : VestelClient.probeAppUrl(host);
                VestelClient vc = new VestelClient(host, appUrl != null ? appUrl : "http://" + host + ":56791/apps/");
                Integer code = Keys.vestelCode("vol_up");
                ok = code != null && vc.sendKey(code);
                note = vc.lastError();
            } else if ("roku".equals(kind)) {
                RokuClient rc = new RokuClient(host);
                rc.connect();
                ok = rc.sendKey("vol_up");
                note = rc.lastError();
            } else if ("firetv".equals(kind)) {
                FireTvClient fc = getOrCreateFireTvClient(host);
                fc.setNameHint(d.displayName());
                if (fc.connect()) {
                    ok = fc.sendKey("vol_up");
                    note = fc.lastError();
                } else {
                    note = fc.failureHint();
                    if (fc.connectionState() != NetworkController.ConnectionState.PAIRING_REQUIRED) {
                        ui.post(() -> showFireTvAdbHelpDialog(host));
                    }
                }
            } else {
                ui.post(() -> connectTo(host, kind, false));
                return;
            }
            final boolean sent = ok;
            final String detail = note;
            ui.post(() -> {
                if (sent) {
                    Toast.makeText(this,
                            "\u2713 Volume + sent to " + d.displayName() + " (" + host + ") — check if the TV volume bar appeared!",
                            Toast.LENGTH_LONG).show();
                } else if (detail != null && !detail.isEmpty()) {
                    Toast.makeText(this, d.displayName() + ": " + detail, Toast.LENGTH_LONG).show();
                }
            });
        }));
    }

    private void linkTapped() {
        final String host = inputIp.getText().toString().trim().isEmpty()
                ? prefs.getString(KEY_HOST, null)
                : inputIp.getText().toString().trim();
        if (host == null) {
            Toast.makeText(this, "Enter the TV's IP address first (or tap SCAN)", Toast.LENGTH_LONG).show();
            return;
        }
        String cleanHost = normaliseManualHost(host);
        if (cleanHost == null) {
            Toast.makeText(this, "Enter the TV's private IP address, e.g. 192.168.1.50",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String pairHost = cleanHost;
        pendingPairingHost = pairHost;
        withLocalNetworkAccess(() -> {
            String[] linkOptions = {
                    "Android TV / Google TV (6-digit code)",
                    "Samsung Smart TV (Tizen on-screen prompt)",
                    "LG webOS Smart TV (SSAP on-screen prompt)",
                    "Sony BRAVIA (Pre-Shared Key / PSK)"
            };
            new AlertDialog.Builder(this)
                    .setTitle("Link TV at " + pairHost)
                    .setItems(linkOptions, (d, which) -> {
                        if (which == 0) {
                            Toast.makeText(this, "Linking with Android TV at " + pairHost + "…", Toast.LENGTH_SHORT).show();
                            atvClient.startPairing(pairHost, "U-Mote");
                        } else if (which == 1) {
                            connectTo(pairHost, "samsung", false);
                        } else if (which == 2) {
                            connectTo(pairHost, "lg", false);
                        } else {
                            sonyClient.configure(pairHost, SonyBraviaClient.DEFAULT_PORT);
                            showSonyPskDialog(pairHost);
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });
    }

    private void showSonyPskDialog(final String host) {
        final EditText pskInput = new EditText(this);
        pskInput.setHint("Pre-Shared Key (e.g. 0000)");
        pskInput.setSingleLine(true);
        pskInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pskInput.setPadding(40, 20, 40, 20);
        new AlertDialog.Builder(this)
                .setTitle("Sony BRAVIA Pre-Shared Key")
                .setMessage("On your Sony TV open Settings → Network → Home Network Setup → "
                        + "IP Control, set Authentication to 'Normal and Pre-Shared Key', and "
                        + "enter the Pre-Shared Key below. It is stored encrypted in Android "
                        + "Keystore and never logged.")
                .setView(pskInput)
                .setPositiveButton("Save & Connect", (d, w) -> {
                    String psk = pskInput.getText().toString().trim();
                    sonyClient.configure(host, SonyBraviaClient.DEFAULT_PORT);
                    sonyClient.savePsk(psk);
                    withLocalNetworkAccess(() -> connectTo(host, "sony", false));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showPairingCodeDialog() {
        dismissPairingDialog();
        final EditText codeInput = new EditText(this);
        codeInput.setHint("e.g. a1b2c3");
        codeInput.setSingleLine(true);
        codeInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        codeInput.setPadding(40, 20, 40, 20);
        pairingDialog = new AlertDialog.Builder(this)
                .setTitle("Enter the code shown on your TV")
                .setMessage("Your TV should now be displaying a 6-digit code.\nType it in below to link this phone.")
                .setView(codeInput)
                .setNegativeButton("Cancel", (d, w) -> atvClient.cancelPairing())
                .setPositiveButton("Pair", null) // wired below so the dialog doesn't auto-dismiss
                .create();
        pairingDialog.setOnShowListener(d -> {
            Button pair = pairingDialog.getButton(AlertDialog.BUTTON_POSITIVE);
            pair.setOnClickListener(v -> {
                String code = codeInput.getText().toString().trim();
                atvClient.submitPairingCode(code);
                pair.setEnabled(false);
                pair.setText("Pairing…");
            });
        });
        pairingDialog.show();
    }

    private void dismissPairingDialog() {
        if (pairingDialog != null && pairingDialog.isShowing()) {
            pairingDialog.dismiss();
        }
        pairingDialog = null;
    }

    private void wolTapped() {
        if (!hasLocalNetworkAccess()) {
            withLocalNetworkAccess(this::wolTapped);
            return;
        }
        String mac = prefs.getString(KEY_MAC, null);
        if (mac != null) {
            boolean sent = WakeOnLan.send(mac);
            Toast.makeText(this, sent
                    ? "Wake-on-LAN packet sent to " + mac
                    : "Could not send Wake-on-LAN packet", Toast.LENGTH_LONG).show();
            return;
        }
        // ask for the MAC once
        final EditText macInput = new EditText(this);
        macInput.setHint("AA:BB:CC:DD:EE:FF");
        macInput.setSingleLine(true);
        macInput.setPadding(40, 20, 40, 20);
        new AlertDialog.Builder(this)
                .setTitle("TV's MAC address")
                .setMessage("Enter your TV's MAC address (Settings → Network) to enable Wake-on-LAN.")
                .setView(macInput)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save & send", (d, w) -> {
                    String value = macInput.getText().toString().trim();
                    if (!WakeOnLan.isValidMac(value)) {
                        Toast.makeText(this, "That does not look like a MAC address", Toast.LENGTH_LONG).show();
                        return;
                    }
                    prefs.edit().putString(KEY_MAC, value.toUpperCase(Locale.US)).apply();
                    if (!hasLocalNetworkAccess()) {
                        withLocalNetworkAccess(this::wolTapped);
                        return;
                    }
                    boolean sent = WakeOnLan.send(value);
                    Toast.makeText(this, sent ? "Wake-on-LAN packet sent" : "Send failed", Toast.LENGTH_LONG).show();
                })
                .show();
    }

    private void forgetTapped() {
        String oldHost = connectedHost;
        vestelClient = null;
        rokuClient = null;
        if (fireTvClient != null) fireTvClient.disconnect();
        fireTvClient = null;
        if (samsungClient != null) samsungClient.forgetPairing();
        if (lgClient != null) lgClient.forgetPairing();
        if (sonyClient != null) sonyClient.clearPsk();
        connectedKind = null;
        connectedHost = null;
        atvClient.disconnect();
        if (oldHost != null) {
            // Forgetting a TV also forgets its pinned certificate and encrypted token/PSK,
            // so a replacement TV at the same address is not locked out by the old pin.
            atvClient.clearPin(oldHost);
            if (tokenStore != null) {
                tokenStore.clearSecret(SamsungTizenClient.SECRET_KIND, oldHost);
                tokenStore.clearSecret(LgWebOsClient.SECRET_KIND, oldHost);
                tokenStore.clearSecret(SonyBraviaClient.SECRET_KIND, oldHost);
            }
        }
        if (activeDeviceId != null) {
            deviceStore.remove(activeDeviceId);
            activeDeviceId = null;
        }
        prefs.edit().remove(KEY_HOST).remove(KEY_KIND).remove(KEY_NAME)
                .remove(KEY_ACTIVE_DEVICE).apply();
        deviceLine1.setText("No TV connected");
        deviceLine2.setText("Tap SCAN or enter your TV's IP");
        updateIdleHint();
        btnConnect.setText("CONNECT");
        tintDot(COLOR_IDLE);
        inputIp.setText("");
    }

    // ---------------- WiFi vs IR mode helpers ----------------

    /**
     * Dim and disable keys the active path cannot send. An unavailable or
     * unmapped key must never look pressable: the button's enabled state is
     * the same decision performAction() will make when it runs.
     */
    private void refreshIrKeyAvailability() {
        IrProfile profile = currentIrProfile();
        String mode = currentMode();
        boolean wifiUp = hasConfiguredWifiTarget();
        boolean hasIrProfile = irAvailable() && !IrCodeDatabase.isNoProfile(profile);
        boolean unconfigured = !wifiUp && !hasIrProfile;
        boolean wifiModeWithoutLink = MODE_WIFI.equals(mode) && !wifiUp && !hasIrProfile;
        boolean irRoute = hasIrProfile && (MODE_IR.equals(mode) || (MODE_AUTO.equals(mode) && !wifiUp));
        for (int i = 0; i < REMOTE_BUTTON_IDS.length; i++) {
            View button = findViewById(REMOTE_BUTTON_IDS[i]);
            if (button == null) {
                continue;
            }
            String action = REMOTE_ACTIONS[i];
            boolean appShortcut = RemoteActions.isAppShortcut(action);
            boolean supported;
            if (unconfigured) {
                supported = true;
            } else if (wifiModeWithoutLink) {
                supported = false; // nothing can be sent until SCAN/LINK succeeds
            } else if (appShortcut) {
                // IR cannot launch apps. Only network protocols with verified app
                // launch support offer app buttons.
                supported = wifiUp && wifiSupportsApp(action);
            } else if (irRoute) {
                supported = hasIrProfile && profile.supports(action);
            } else {
                supported = (wifiUp && wifiSupports(action))
                        || (MODE_AUTO.equals(mode) && hasIrProfile && profile.supports(action));
            }
            button.setEnabled(supported);
            button.setAlpha(supported ? 1.0f : 0.42f);
        }
        if (seekVolume != null) {
            boolean volumeAvailable = unconfigured || (!wifiModeWithoutLink
                    && (irRoute ? (hasIrProfile && profile.supports("vol_up"))
                                : ((wifiUp && wifiSupports("vol_up"))
                                    || (MODE_AUTO.equals(mode) && hasIrProfile && profile.supports("vol_up")))));
            seekVolume.setEnabled(volumeAvailable);
            seekVolume.setAlpha(volumeAvailable ? 1.0f : 0.35f);
        }
        NetworkController.Capabilities caps = activeCapabilities();
        boolean textSupported = wifiUp && caps.textInput;
        View inputText = findViewById(R.id.inputText);
        View btnSendText = findViewById(R.id.btnSendText);
        if (inputText != null) {
            inputText.setEnabled(textSupported);
            inputText.setAlpha(textSupported ? 1.0f : 0.45f);
        }
        if (btnSendText != null) {
            btnSendText.setEnabled(textSupported);
            btnSendText.setAlpha(textSupported ? 1.0f : 0.45f);
        }
        if (textInputHint != null) {
            textInputHint.setText(wifiUp
                    ? TextInputValidator.constraintHint(connectedKind)
                    : "Text entry requires a WiFi TV connection that supports keyboard input");
        }
        applyLayoutMode(currentLayoutMode);
    }

    private boolean wifiSupportsApp(String action) {
        if ("atv".equals(connectedKind)) return true;
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            return "netflix".equals(action) || "youtube".equals(action);
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) return true;
        if ("roku".equals(connectedKind) && rokuClient != null) {
            return rokuClient.supports(action);
        }
        if ("samsung".equals(connectedKind) && samsungClient != null) {
            return samsungClient.capabilities().supportsApp(action);
        }
        if ("lg".equals(connectedKind) && lgClient != null) {
            return lgClient.capabilities().supportsApp(action);
        }
        if ("sony".equals(connectedKind) && sonyClient != null) {
            return sonyClient.capabilities().supportsApp(action);
        }
        return false;
    }

    /** Whether the linked WiFi client maps this action, so the pad matches the router. */
    private boolean wifiSupports(String action) {
        if ("vestel".equals(connectedKind)) {
            return Keys.vestelCode(action) != null;
        }
        if ("atv".equals(connectedKind)) {
            return Keys.androidTvCode(action) != null;
        }
        if ("roku".equals(connectedKind) && rokuClient != null) {
            return rokuClient.supports(action);
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) {
            return fireTvClient.supports(action);
        }
        if ("samsung".equals(connectedKind) && samsungClient != null) {
            return samsungClient.supportsAction(action);
        }
        if ("lg".equals(connectedKind) && lgClient != null) {
            return lgClient.supportsAction(action);
        }
        if ("sony".equals(connectedKind) && sonyClient != null) {
            return sonyClient.supportsAction(action);
        }
        return false;
    }

    /**
     * True only when a Wi-Fi TV controller is genuinely connected (or stateless-ready).
     * Never returns true merely because a {@link FireTvClient} object exists.
     */
    private boolean isWifiActive() {
        ensureSavedWifiClientBound();
        if ("vestel".equals(connectedKind) && vestelClient != null) {
            return true;
        }
        if ("roku".equals(connectedKind) && rokuClient != null) {
            return rokuClient.isConnected();
        }
        if ("firetv".equals(connectedKind) && fireTvClient != null) {
            return fireTvClient.isConnected();
        }
        if ("samsung".equals(connectedKind) && samsungClient != null) {
            return samsungClient.connectionState() == NetworkController.ConnectionState.CONNECTED;
        }
        if ("lg".equals(connectedKind) && lgClient != null) {
            return lgClient.connectionState() == NetworkController.ConnectionState.CONNECTED;
        }
        if ("sony".equals(connectedKind) && sonyClient != null) {
            return sonyClient.connectionState() == NetworkController.ConnectionState.STATELESS_READY;
        }
        return "atv".equals(connectedKind) && atvClient != null && atvClient.isConnected();
    }

    /**
     * True when the user has selected/saved a Wi-Fi TV target so button presses
     * can connect or reconnect on demand without falling back to the setup wizard.
     */
    private boolean hasConfiguredWifiTarget() {
        ensureSavedWifiClientBound();
        if ("vestel".equals(connectedKind) && vestelClient != null) return true;
        if ("roku".equals(connectedKind) && rokuClient != null) return true;
        if ("firetv".equals(connectedKind) && fireTvClient != null) return true;
        if ("samsung".equals(connectedKind) && samsungClient != null) {
            return !samsungClient.getHost().isEmpty();
        }
        if ("lg".equals(connectedKind) && lgClient != null) {
            return !lgClient.getHost().isEmpty();
        }
        if ("sony".equals(connectedKind) && sonyClient != null) {
            return !sonyClient.getHost().isEmpty();
        }
        return "atv".equals(connectedKind) && connectedHost != null;
    }

    private NetworkController.Capabilities activeCapabilities() {
        boolean lgPtr = lgClient != null && lgClient.isPointerSocketReady();
        boolean sonyPsk = sonyClient != null && sonyClient.hasPsk();
        return ManufacturerSupport.capabilitiesFor(
                hasConfiguredWifiTarget() ? connectedKind : "ir",
                true,
                lgPtr,
                sonyPsk);
    }

    // ---------------- UX: Layout modes, Macros, Voice, Themes ----------------

    private void applyLayoutMode(RemoteLayoutMode requested) {
        List<RemoteLayoutMode> available =
                RemoteLayoutMode.availableModes(hasConfiguredWifiTarget(), activeCapabilities());
        RemoteLayoutMode mode = available.contains(requested) ? requested : RemoteLayoutMode.STANDARD;
        this.currentLayoutMode = mode;
        if (btnLayoutMode != null) {
            btnLayoutMode.setText("LAYOUT: " + mode.title.toUpperCase(Locale.US));
        }

        boolean showTop = mode == RemoteLayoutMode.STANDARD || mode == RemoteLayoutMode.COMPACT;
        boolean showVolDpad = mode == RemoteLayoutMode.STANDARD
                || mode == RemoteLayoutMode.COMPACT
                || mode == RemoteLayoutMode.KEYBOARD;
        boolean showTouchpad = mode == RemoteLayoutMode.TOUCHPAD
                && isWifiActive() && activeCapabilities().pointerTouchpad;
        boolean showNav = mode != RemoteLayoutMode.NUMPAD;
        boolean showNumpad = mode == RemoteLayoutMode.STANDARD || mode == RemoteLayoutMode.NUMPAD;
        boolean showMedia = mode == RemoteLayoutMode.STANDARD || mode == RemoteLayoutMode.MEDIA;
        boolean showColours = mode == RemoteLayoutMode.STANDARD;
        boolean showApps = mode == RemoteLayoutMode.STANDARD || mode == RemoteLayoutMode.MEDIA;
        boolean showText = mode == RemoteLayoutMode.STANDARD || mode == RemoteLayoutMode.KEYBOARD;

        boolean toolsOpen = panelConnectionTools != null
                && panelConnectionTools.getVisibility() == View.VISIBLE;
        boolean showSecondaryDeck = toolsOpen
                || mode == RemoteLayoutMode.NUMPAD
                || mode == RemoteLayoutMode.MEDIA
                || mode == RemoteLayoutMode.KEYBOARD;
        setViewVisible(R.id.panelSecondaryControls, showSecondaryDeck);
        setViewVisible(R.id.rowTopFunctions, showTop);
        setViewVisible(R.id.rowVolDpadCh, showVolDpad);
        setViewVisible(R.id.touchpadContainer, showTouchpad);
        setViewVisible(R.id.rowVolumeSlider, mode != RemoteLayoutMode.NUMPAD);
        setViewVisible(R.id.rowNav, showNav);
        setViewVisible(R.id.numberPad, showNumpad);
        setViewVisible(R.id.rowMedia, showMedia);
        setViewVisible(R.id.rowColours, showColours);
        setViewVisible(R.id.rowApps, showApps);
        setViewVisible(R.id.rowTextInput, showText);
        setViewVisible(R.id.textInputHint, showText);
    }

    private void setViewVisible(int viewId, boolean visible) {
        View v = findViewById(viewId);
        if (v != null) {
            v.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void showLayoutModeDialog() {
        final List<RemoteLayoutMode> modes =
                RemoteLayoutMode.availableModes(isWifiActive(), activeCapabilities());
        List<String> titles = new ArrayList<>();
        List<String> subtitles = new ArrayList<>();
        for (RemoteLayoutMode m : modes) {
            titles.add((m == currentLayoutMode ? "\u25CF  " : "\u25CB  ") + m.title);
            subtitles.add(m.description);
        }
        new AlertDialog.Builder(this)
                .setTitle("Remote layout mode")
                .setAdapter(new TwoLineAdapter(titles, subtitles), (d, which) -> {
                    RemoteLayoutMode chosen = modes.get(which);
                    prefs.edit().putString(KEY_LAYOUT_MODE, chosen.name()).apply();
                    applyLayoutMode(chosen);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showMacrosDialog() {
        final List<MacroStore.Macro> macros = macroStore.all();
        final MacroStore.ActionSupportCheck supportCheck = action -> {
            boolean wifiUp = isWifiActive();
            String mode = currentMode();
            boolean irRoute = MODE_IR.equals(mode) || (MODE_AUTO.equals(mode) && !wifiUp);
            return irRoute ? (irAvailable() && currentIrProfile().supports(action))
                    : (wifiUp && wifiSupports(action));
        };

        List<String> titles = new ArrayList<>();
        List<String> subtitles = new ArrayList<>();
        for (MacroStore.Macro m : macros) {
            List<String> missing = m.unsupportedActions(supportCheck);
            String badge = m.isDisruptive() ? " \u00B7 confirms before running" : "";
            if (!missing.isEmpty()) {
                badge += " \u00B7 unmapped: " + missing.get(0);
            }
            titles.add(m.name + badge);
            subtitles.add(m.previewText());
        }

        ListView list = new ListView(this);
        list.setAdapter(new TwoLineAdapter(titles, subtitles));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Macros & Quick Actions")
                .setView(list)
                .setPositiveButton("New Macro", (d, w) -> showCreateMacroDialog())
                .setNeutralButton("Recent / Favourites", (d, w) -> showRecentAndFavouritesDialog())
                .setNegativeButton("Close", null)
                .show();

        list.setOnItemClickListener((parent, view, position, id) -> {
            MacroStore.Macro macro = macros.get(position);
            dialog.dismiss();
            runMacroWithChecks(macro, supportCheck);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            MacroStore.Macro macro = macros.get(position);
            new AlertDialog.Builder(this)
                    .setTitle("Delete macro '" + macro.name + "'?")
                    .setMessage(macro.previewText())
                    .setPositiveButton("Delete", (dd, ww) -> {
                        macroStore.remove(macro.id);
                        dialog.dismiss();
                        showMacrosDialog();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
            return true;
        });
    }

    private void runMacroWithChecks(final MacroStore.Macro macro,
                                    MacroStore.ActionSupportCheck supportCheck) {
        List<String> missing = macro.unsupportedActions(supportCheck);
        if (!missing.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("Macro contains unsupported commands")
                    .setMessage("The active TV/remote does not support: " + missing
                            + "\n\nSteps: " + macro.previewText())
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        if (macro.isDisruptive()) {
            new AlertDialog.Builder(this)
                    .setTitle("Run '" + macro.name + "'?")
                    .setMessage("This macro includes a disruptive command (Power, Input, Exit or Record):\n\n"
                            + macro.previewText())
                    .setPositiveButton("Run Macro", (d, w) -> executeMacroSteps(macro))
                    .setNegativeButton("Cancel", null)
                    .show();
        } else {
            executeMacroSteps(macro);
        }
    }

    private void executeMacroSteps(final MacroStore.Macro macro) {
        postStatus("Running macro: " + macro.name + "…", COLOR_BUSY, true, null);
        worker.execute(() -> {
            for (int i = 0; i < macro.steps.size(); i++) {
                MacroStore.Step step = macro.steps.get(i);
                SendResult res = performAction(step.action, false);
                if (res != SendResult.OK) {
                    postStatus("\u2717 Macro stopped at step " + (i + 1) + " ("
                            + Keys.label(step.action) + ")", COLOR_BAD, false, null);
                    return;
                }
                if (i < macro.steps.size() - 1) {
                    try {
                        Thread.sleep(step.delayMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
            postStatus("\u2713 Macro finished: " + macro.name, COLOR_OK, false, null);
        });
    }

    private void showCreateMacroDialog() {
        final String[] candidateActions = {
                "source", "up", "down", "left", "right", "ok", "back", "home",
                "menu", "vol_up", "vol_down", "mute", "ch_up", "ch_down",
                "subtitle", "info", "epg", "play_pause", "power"
        };
        final List<MacroStore.Step> chosenSteps = new ArrayList<>();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 20, 40, 20);
        final EditText nameInput = new EditText(this);
        nameInput.setHint("Macro name (e.g. HDMI 2)");
        nameInput.setSingleLine(true);
        box.addView(nameInput);
        final TextView preview = new TextView(this);
        preview.setText("Tap 'Add Step' to build your macro sequence.");
        preview.setPadding(0, 20, 0, 10);
        box.addView(preview);
        Button btnAddStep = new Button(this);
        btnAddStep.setText("+ Add Command Step");
        box.addView(btnAddStep);

        btnAddStep.setOnClickListener(v -> {
            String[] labels = new String[candidateActions.length];
            for (int i = 0; i < candidateActions.length; i++) {
                labels[i] = Keys.label(candidateActions[i]) + " (" + candidateActions[i] + ")";
            }
            new AlertDialog.Builder(this)
                    .setTitle("Choose command step")
                    .setItems(labels, (d, which) -> {
                        chosenSteps.add(new MacroStore.Step(
                                candidateActions[which], MacroStore.DEFAULT_DELAY_MS));
                        MacroStore.Macro temp = new MacroStore.Macro("tmp", "Preview", chosenSteps);
                        preview.setText(temp.previewText());
                    })
                    .show();
        });

        new AlertDialog.Builder(this)
                .setTitle("Create Custom Macro")
                .setView(box)
                .setPositiveButton("Save Macro", (d, w) -> {
                    if (chosenSteps.isEmpty()) {
                        Toast.makeText(this, "Add at least one step first", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String name = nameInput.getText().toString().trim();
                    macroStore.add(name.isEmpty() ? "Custom Macro" : name, chosenSteps);
                    showMacrosDialog();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showRecentAndFavouritesDialog() {
        final List<String> actions = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        List<String> subtitles = new ArrayList<>();
        for (String fav : recentActionsStore.favouriteActions()) {
            actions.add(fav);
            titles.add("\u2605 " + Keys.label(fav));
            subtitles.add("Pinned favourite command \u00B7 long-press to unpin");
        }
        for (String rec : recentActionsStore.recentActions()) {
            if (!actions.contains(rec)) {
                actions.add(rec);
                titles.add(Keys.label(rec));
                subtitles.add("Recently sent command \u00B7 long-press to pin as favourite");
            }
        }
        if (actions.isEmpty()) {
            Toast.makeText(this, "No recent or favourite commands yet — press any remote button first",
                    Toast.LENGTH_LONG).show();
            return;
        }
        ListView list = new ListView(this);
        list.setAdapter(new TwoLineAdapter(titles, subtitles));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Recent & Favourite Commands")
                .setView(list)
                .setNegativeButton("Close", null)
                .show();
        list.setOnItemClickListener((p, v, pos, id) -> {
            dialog.dismiss();
            sendAction(actions.get(pos));
        });
        list.setOnItemLongClickListener((p, v, pos, id) -> {
            boolean nowFav = recentActionsStore.toggleFavourite(actions.get(pos));
            Toast.makeText(this, (nowFav ? "Pinned " : "Unpinned ") + Keys.label(actions.get(pos)),
                    Toast.LENGTH_SHORT).show();
            dialog.dismiss();
            showRecentAndFavouritesDialog();
            return true;
        });
    }

    private void startVoiceInput() {
        try {
            Intent intent = new Intent("android.speech.action.RECOGNIZE_SPEECH");
            intent.putExtra("android.speech.extra.LANGUAGE_MODEL", "free_form");
            intent.putExtra("android.speech.extra.PROMPT",
                    "Say a remote command (e.g. 'Volume Up', 'Mute', 'Home') or 'Type ...'");
            startActivityForResult(intent, REQUEST_VOICE_RECOGNITION);
        } catch (Exception e) {
            Toast.makeText(this, "Android speech recognition is not installed on this device",
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_INSTALL_UNKNOWN_APPS) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || getPackageManager().canRequestPackageInstalls()) {
                InAppUpdater.launchSystemPackageInstaller(this, pendingUpdateUrl);
            }
            return;
        }
        if (requestCode != REQUEST_VOICE_RECOGNITION || resultCode != RESULT_OK || data == null) {
            return;
        }
        ArrayList<String> matches = data.getStringArrayListExtra("android.speech.extra.RESULTS");
        if (matches == null || matches.isEmpty()) return;
        final VoiceInputHelper.VoiceResolution res = VoiceInputHelper.resolve(matches.get(0));
        if (res.kind == VoiceInputHelper.IntentKind.REMOTE_ACTION) {
            if (res.requiresConfirmation) {
                new AlertDialog.Builder(this)
                        .setTitle("Confirm spoken command")
                        .setMessage("Send '" + Keys.label(res.actionOrText) + "' to the TV?")
                        .setPositiveButton("Send", (d, w) -> sendAction(res.actionOrText))
                        .setNegativeButton("Cancel", null)
                        .show();
            } else {
                sendAction(res.actionOrText);
            }
        } else if (res.kind == VoiceInputHelper.IntentKind.TEXT_ENTRY) {
            EditText input = findViewById(R.id.inputText);
            if (input != null) {
                input.setText(res.actionOrText);
                sendTypedText();
            }
        }
    }

    private void showThemeDialog() {
        final ThemeManager.Theme[] themes = ThemeManager.Theme.values();
        String[] labels = new String[themes.length];
        for (int i = 0; i < themes.length; i++) {
            ThemeManager.Theme t = themes[i];
            double ratio = ThemeManager.contrastRatio(t.primaryTextColor, t.surfaceColor);
            labels[i] = (t == currentTheme ? "\u25CF  " : "\u25CB  ") + t.label
                    + String.format(Locale.US, " (contrast %.1f:1)", ratio);
        }
        new AlertDialog.Builder(this)
                .setTitle("Accessible Theme")
                .setItems(labels, (d, which) -> {
                    currentTheme = themes[which];
                    prefs.edit().putString(KEY_THEME, currentTheme.id).apply();
                    applyTheme(currentTheme);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void applyTheme(ThemeManager.Theme theme) {
        if (theme == null) return;
        View root = findViewById(R.id.rootScroll);
        if (root != null) root.setBackgroundColor(theme.backgroundColor);
        if (deviceLine1 != null) deviceLine1.setTextColor(theme.primaryTextColor);
        if (deviceLine2 != null) deviceLine2.setTextColor(theme.secondaryTextColor);
        if (statusText != null) statusText.setTextColor(theme.secondaryTextColor);
        if (textInputHint != null) textInputHint.setTextColor(theme.secondaryTextColor);
    }

    private boolean irAvailable() {
        return irTx != null && irTx.isAvailable();
    }

    /** Loads the packaged Flipper-IRDB maps; a failure leaves the curated maps usable. */
    private void loadUniversalDatabase() {
        try (InputStream input = getAssets().open(UniversalIrDatabase.ASSET)) {
            IrCodeDatabase.loadUniversal(input);
        } catch (IOException | RuntimeException e) {
            // Never block first run on the optional universal catalogue.
        }
    }

    private IrProfile currentIrProfile() {
        return IrCodeDatabase.byId(prefs.getString(KEY_IR_PROFILE_ID, null));
    }

    private String irProfileLabel() {
        return currentIrProfile().label;
    }

    /** Persist the selected IR profile id and refresh dependent UI. */
    private void saveIrProfile(String profileId) {
        SharedPreferences.Editor editor = prefs.edit().putString(KEY_IR_PROFILE_ID, profileId);
        if (profileId != null && !profileId.trim().isEmpty()
                && !IrCodeDatabase.NO_PROFILE_ID.equals(profileId.trim())) {
            editor.putBoolean(KEY_FIRST_RUN_DONE, true)
                  .putBoolean(KEY_SETUP_WIZARD_V233_DONE, true);
        }
        editor.apply();
        if (activeDeviceId != null) deviceStore.setIrProfile(activeDeviceId, profileId);
        refreshIrKeyAvailability();
    }

    /**
     * Migrate saved IDs safely; only discard explicitly retired profiles from
     * {@link IrProfileMigration#RETIRED_PROFILE_IDS}. Never silently delete
     * valid or unrecognised profile IDs.
     */
    private void migrateLegacyIrProfile() {
        String persistedId = prefs.getString(KEY_IR_PROFILE_ID, null);
        if (persistedId != null) {
            String migrated = IrProfileMigration.migrateSavedProfileId(persistedId);
            if (migrated != null) {
                if (!migrated.equals(persistedId)) {
                    prefs.edit().putString(KEY_IR_PROFILE_ID, migrated).apply();
                }
                return;
            }
            prefs.edit().remove(KEY_IR_PROFILE_ID).apply();
        }
        if (!prefs.contains(KEY_IR_PROFILE)) return;
        int legacy = prefs.getInt(KEY_IR_PROFILE, -1);
        String migratedId = IrProfileMigration.fromLegacyIndex(legacy);
        android.content.SharedPreferences.Editor editor = prefs.edit().remove(KEY_IR_PROFILE);
        if (migratedId != null) editor.putString(KEY_IR_PROFILE_ID, migratedId);
        editor.apply();
    }

    /** Status line shown whenever the TV is not reachable over WiFi. */
    private void updateIdleHint() {
        updateIrChip();
        updateModeButton();
        refreshIrKeyAvailability();
        if (isWifiActive()) {
            return; // don't overwrite the connected state line
        }
        if (btnScan != null) {
            btnScan.setText("FIND TV");
        }
        String mode = currentMode();
        IrProfile profile = currentIrProfile();
        boolean chosen = !IrCodeDatabase.isNoProfile(profile);
        if (MODE_WIFI.equals(mode)) {
            deviceLine1.setText("No TV connected");
            deviceLine2.setText("Wi-Fi mode \u00B7 tap FIND TV to scan your network");
            statusText.setText("Wi-Fi only — tap FIND TV or enter your TV's IP");
            updateReadyBadge("WIFI", 0xFF79B8FF);
            tintDot(COLOR_IDLE);
        } else if (chosen && irAvailable()) {
            deviceLine1.setText(profile.label);
            deviceLine2.setText(IrProtocols.protocolName(profile)
                    + "  \u00B7  " + String.format(Locale.US, "%.1f kHz", profile.carrier / 1000.0)
                    + "  \u00B7  " + profile.commands.size() + " keys");
            statusText.setText("IR ready \u00B7 " + profile.label);
            updateReadyBadge("READY", COLOR_OK);
            tintDot(COLOR_OK);
        } else if (!irAvailable()) {
            deviceLine1.setText("No TV connected");
            deviceLine2.setText("No IR blaster on this phone \u00B7 tap FIND TV for Wi-Fi");
            statusText.setText("Tap FIND TV to control your TV over Wi-Fi");
            updateReadyBadge("WIFI", 0xFF79B8FF);
            tintDot(COLOR_IDLE);
        } else {
            deviceLine1.setText("Choose your TV");
            deviceLine2.setText("397 IR maps \u00B7 117 brands \u00B7 tap REMOTES below");
            statusText.setText("No TV chosen — tap REMOTES to pick your brand");
            updateReadyBadge("SETUP", 0xFF79B8FF);
            tintDot(COLOR_IDLE);
        }
    }

    private String currentMode() {
        String m = prefs.getString(KEY_MODE, MODE_AUTO); // AUTO uses WiFi when connected, IR otherwise
        return MODE_IR.equals(m) || MODE_WIFI.equals(m) || MODE_AUTO.equals(m) ? m : MODE_AUTO;
    }

    private void updateIrChip() {
        if (irChip == null) {
            return;
        }
        if (irAvailable()) {
            irChip.setText("IR \u2713");
            irChip.setTextColor(0xFF79B8FF);
        } else {
            irChip.setText("NO IR");
            irChip.setTextColor(COLOR_IDLE);
        }
    }

    private void updateModeButton() {
        if (btnMode != null) {
            btnMode.setText("MODE: " + currentMode().toUpperCase(Locale.US));
        }
    }

    private void cycleModeTapped() {
        String next = MODE_IR.equals(currentMode()) ? MODE_WIFI
                : (MODE_WIFI.equals(currentMode()) ? MODE_AUTO : MODE_IR);
        prefs.edit().putString(KEY_MODE, next).apply();
        updateModeButton();
        String toast;
        if (MODE_IR.equals(next)) {
            toast = irAvailable()
                    ? "IR mode — every mapped button uses infrared (default)"
                    : "IR mode selected, but this phone has no IR blaster — nothing will be sent";
        } else if (MODE_WIFI.equals(next)) {
            toast = "WiFi mode — buttons use WiFi only";
        } else {
            toast = "Auto — WiFi when connected, IR otherwise";
        }
        Toast.makeText(this, toast, Toast.LENGTH_LONG).show();
        updateIdleHint();
        refreshIrKeyAvailability();
    }

    // ---------------- IR setup + diagnostics (never auto-confirms) ----------------

    /** The FIND REMOTE button opens the explicit brand browser; no brand is assumed. */
    private void findRemoteTapped() {
        if (!irAvailable()) {
            showNoIrDialog();
            return;
        }
        showRemotePicker();
    }

    // ---------------- first-run setup (detect → test → ask) ----------------

    static final String KEY_SETUP_WIZARD_V233_DONE = "setup_wizard_v233_done";

    /**
     * Pure helper determining whether the startup setup wizard should be skipped.
     * Respects both legacy {@code first_run_done} and {@code setup_wizard_v233_done},
     * as well as any saved Wi-Fi TV, saved {@link DeviceStore} entry, or selected IR profile.
     */
    static boolean shouldSkipFirstRunSetup(boolean firstRunDone,
                                           boolean v233WizardDone,
                                           String savedHost,
                                           int savedDeviceCount,
                                           String irProfileId) {
        if (firstRunDone || v233WizardDone) {
            return true;
        }
        if (savedHost != null && !savedHost.trim().isEmpty()) {
            return true;
        }
        if (savedDeviceCount > 0) {
            return true;
        }
        return irProfileId != null
                && !irProfileId.trim().isEmpty()
                && !IrCodeDatabase.NO_PROFILE_ID.equals(irProfileId.trim())
                && !IrProfileMigration.isRetiredProfileId(irProfileId);
    }

    private void markFirstRunDone() {
        prefs.edit()
                .putBoolean(KEY_FIRST_RUN_DONE, true)
                .putBoolean(KEY_SETUP_WIZARD_V233_DONE, true)
                .apply();
    }

    private void maybeShowFirstRunSetup() {
        if (isFinishing()) {
            return;
        }
        boolean legacyDone = prefs.getBoolean(KEY_FIRST_RUN_DONE, false);
        boolean wizardSeen = prefs.getBoolean(KEY_SETUP_WIZARD_V233_DONE, false);
        if (legacyDone && !wizardSeen) {
            // Migrate legacy first_run_done to setup_wizard_v233_done without losing state.
            prefs.edit().putBoolean(KEY_SETUP_WIZARD_V233_DONE, true).apply();
            wizardSeen = true;
        }
        String savedHost = prefs.getString(KEY_HOST, null);
        int savedDevices = deviceStore != null ? deviceStore.all().size() : 0;
        String irProfileId = prefs.getString(KEY_IR_PROFILE_ID, null);
        if (shouldSkipFirstRunSetup(legacyDone, wizardSeen, savedHost, savedDevices, irProfileId)) {
            if (!legacyDone || !wizardSeen) {
                markFirstRunDone();
            }
            return;
        }
        showWelcomeDialog();
    }

    /**
     * After an update, say once what changed. Deliberately thin: three lines, the version
     * from the build itself, no claim about a TV, and the same support link as the header.
     * A fresh install skips it — the welcome wizard already explains the app — and it never
     * repeats for a version code it has already covered.
     */
    private void maybeShowWhatsNew() {
        if (isFinishing() || prefs == null) {
            return;
        }
        final int seen = prefs.getInt(KEY_LAST_SEEN_VERSION, 0);
        if (seen >= BuildConfig.VERSION_CODE) {
            return;
        }
        if (!prefs.getBoolean(KEY_FIRST_RUN_DONE, false)) {
            return; // the welcome wizard is the first-run explanation
        }
        if (welcomeDialog != null && welcomeDialog.isShowing()) {
            return; // try again next launch rather than stacking two dialogs
        }
        prefs.edit().putInt(KEY_LAST_SEEN_VERSION, BuildConfig.VERSION_CODE).apply();
        final String message = "Every button on the remote is now at least 44dp tall, so it is "
                + "easier to hit in the dark.\n\n"
                + "Back now closes the TOOLS panel instead of leaving the app.\n\n"
                + "This screen is new too: after an update it says what changed, once.\n\n"
                + "U-Mote is free, with no ads and no account. The \u2665 SHOW SUPPORT link on the "
                + "remote screen is the only thing it asks for.\n\n"
                + "Nothing here claims any TV was tested — the evidence labels in the app and the "
                + "README are the honest record of what has and has not been verified.";
        new AlertDialog.Builder(this)
                .setTitle("New in U-Mote " + BuildConfig.VERSION_NAME)
                .setMessage(message)
                .setPositiveButton("\u2665 Support", (d, w) -> openUrl(SUPPORT_URL))
                .setNegativeButton("Close", null)
                .show();
    }

    private void styleDarkDialog(AlertDialog dialog) {
        if (dialog == null || dialog.getWindow() == null) return;
        dialog.getWindow().setBackgroundDrawableResource(R.drawable.bg_dialog_surface);
    }

    /**
     * Guided Startup Setup Wizard: detects phone hardware (IR blaster & Wi-Fi),
     * offers 1-tap Wi-Fi Smart TV discovery, manual IP entry, and 1-tap Infrared
     * brand selection. Guarded by {@link #welcomeDialog} so duplicate instances
     * cannot be opened simultaneously.
     */
    private void showWelcomeDialog() {
        if (isFinishing()) {
            return;
        }
        if (welcomeDialog != null && welcomeDialog.isShowing()) {
            return;
        }
        final float dp = getResources().getDisplayMetrics().density;
        View content = getLayoutInflater().inflate(R.layout.dialog_welcome, null, false);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(content)
                .setCancelable(true)
                .create();
        this.welcomeDialog = dialog;
        dialog.setOnDismissListener(d -> {
            if (welcomeDialog == dialog) {
                welcomeDialog = null;
            }
        });
        dialog.setOnCancelListener(d -> markFirstRunDone());

        TextView irBadge = content.findViewById(R.id.welcomeIrBadge);
        TextView irStatusText = content.findViewById(R.id.welcomeIrStatusText);
        if (irBadge != null && irStatusText != null) {
            if (irAvailable()) {
                irBadge.setText("IR READY \u2713");
                irBadge.setTextColor(0xFF3FB950);
                irBadge.setBackgroundResource(R.drawable.bg_pill_ready);
                irStatusText.setText("\u2713 Built-in IR blaster detected  \u00B7  \u2713 Wi-Fi Smart TV discovery ready\n"
                        + "Pick Option 1 for Smart TVs on Wi-Fi, or Option 2 for instant Infrared control.");
            } else {
                irBadge.setText("WI-FI MODE");
                irBadge.setTextColor(0xFF79B8FF);
                irBadge.setBackgroundResource(R.drawable.bg_pill_blue);
                irStatusText.setText("No built-in IR blaster on this phone \u2014 use Option 1 below to scan your Wi-Fi or enter your Smart TV's IP address.");
            }
        }

        // Populate quick-pick brand chips inside Option 2
        LinearLayout chipsRow = content.findViewById(R.id.welcomeBrandChipsContainer);
        if (chipsRow != null) {
            String[] popularBrands = {
                    "Samsung", "LG", "Sony", "JVC", "Bush", "Panasonic",
                    "Philips", "Hisense", "TCL", "Toshiba", "Hitachi", "Sky"
            };
            for (final String brand : popularBrands) {
                Button chip = new Button(this);
                chip.setBackgroundResource(R.drawable.bg_pill_blue);
                chip.setText(brand);
                chip.setAllCaps(false);
                chip.setTextColor(0xFF79B8FF);
                chip.setTextSize(11f);
                chip.setTypeface(null, android.graphics.Typeface.BOLD);
                chip.setMinWidth(0);
                chip.setMinHeight(0);
                chip.setPadding((int) (12 * dp), (int) (6 * dp), (int) (12 * dp), (int) (6 * dp));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, (int) (30 * dp));
                lp.rightMargin = (int) (6 * dp);
                chip.setLayoutParams(lp);
                chip.setOnClickListener(v -> {
                    markFirstRunDone();
                    dialog.dismiss();
                    prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                    updateModeButton();
                    if (!irAvailable()) {
                        showNoIrDialog();
                    } else {
                        openBrandFromWizard(brand);
                    }
                });
                chipsRow.addView(chip);
            }
        }

        content.findViewById(R.id.welcomeFindTv).setOnClickListener(v -> {
            markFirstRunDone();
            dialog.dismiss();
            scanTapped();
        });
        View autoFindBtn = content.findViewById(R.id.welcomeAutoFind);
        if (autoFindBtn != null) {
            autoFindBtn.setOnClickListener(v -> {
                markFirstRunDone();
                dialog.dismiss();
                prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                updateModeButton();
                if (!irAvailable()) {
                    showNoIrDialog();
                } else {
                    showIrAutoScanDialog();
                }
            });
        }
        View enterIpBtn = content.findViewById(R.id.welcomeEnterIp);
        if (enterIpBtn != null) {
            enterIpBtn.setOnClickListener(v -> {
                markFirstRunDone();
                dialog.dismiss();
                showManualIpDialog();
            });
        }
        content.findViewById(R.id.welcomeUseIr).setOnClickListener(v -> {
            markFirstRunDone();
            dialog.dismiss();
            prefs.edit().putString(KEY_MODE, MODE_IR).apply();
            updateModeButton();
            if (!irAvailable()) {
                showNoIrDialog();
            } else {
                showRemotePicker();
            }
        });
        content.findViewById(R.id.welcomeSkip).setOnClickListener(v -> {
            markFirstRunDone();
            dialog.dismiss();
            Toast.makeText(this, "Tap FIND TV, REMOTES, or the top card anytime to set up your TV",
                    Toast.LENGTH_SHORT).show();
        });

        final LinearLayout discoveredBox = content.findViewById(R.id.welcomeDiscoveredContainer);
        if (discoveredBox != null && hasLocalNetworkAccess()) {
            DiscoveryManager.Callback renderFound = found -> {
                if (isFinishing() || !dialog.isShowing() || found == null || found.isEmpty()) {
                    return;
                }
                discoveredBox.removeAllViews();
                discoveredBox.setVisibility(View.VISIBLE);
                for (final DiscoveryManager.Device d : found) {
                    Button connectBtn = new Button(this);
                    connectBtn.setAllCaps(false);
                    connectBtn.setBackgroundResource(R.drawable.bg_pill_ready);
                    connectBtn.setTextColor(COLOR_OK);
                    connectBtn.setTextSize(12f);
                    connectBtn.setTypeface(null, android.graphics.Typeface.BOLD);
                    connectBtn.setText("\u2713 Connect: " + d.displayName() + " (" + d.host + ")");
                    connectBtn.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (8 * dp));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    blp.bottomMargin = (int) (6 * dp);
                    connectBtn.setLayoutParams(blp);
                    connectBtn.setOnClickListener(v -> {
                        markFirstRunDone();
                        dialog.dismiss();
                        String kind = "androidtv".equals(d.kind) ? "atv" : d.kind;
                        if (d.name != null) prefs.edit().putString(KEY_NAME, d.name).apply();
                        if (d.mac != null) prefs.edit().putString(KEY_MAC, d.mac).apply();
                        prefs.edit().putString(KEY_KIND, kind).apply();
                        if (inputIp != null) inputIp.setText(d.host);
                        withLocalNetworkAccess(() -> connectTo(d.host, kind, false));
                    });
                    discoveredBox.addView(connectBtn);
                }
                if (found.size() >= 2) {
                    Button saveAllBtn = new Button(this);
                    saveAllBtn.setAllCaps(false);
                    saveAllBtn.setBackgroundResource(R.drawable.bg_pill_blue);
                    saveAllBtn.setTextColor(0xFF79B8FF);
                    saveAllBtn.setTextSize(11.5f);
                    saveAllBtn.setTypeface(null, android.graphics.Typeface.BOLD);
                    saveAllBtn.setText("\u2728 Save All " + found.size() + " TVs to Quick Switcher Bar");
                    saveAllBtn.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (8 * dp));
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    saveAllBtn.setLayoutParams(slp);
                    saveAllBtn.setOnClickListener(v -> {
                        markFirstRunDone();
                        dialog.dismiss();
                        for (DiscoveryManager.Device d : found) {
                            String kind = "androidtv".equals(d.kind) ? "atv" : d.kind;
                            deviceStore.upsert(d.host, kind, d.displayName(), d.brand);
                        }
                        DiscoveryManager.Device primary = found.get(0);
                        String primaryKind = "androidtv".equals(primary.kind) ? "atv" : primary.kind;
                        if (inputIp != null) inputIp.setText(primary.host);
                        refreshQuickSwitchBar();
                        withLocalNetworkAccess(() -> connectTo(primary.host, primaryKind, false));
                    });
                    discoveredBox.addView(saveAllBtn);
                }
            };
            new DiscoveryManager(this).discoverProgressive(renderFound, renderFound);
        }

        styleDarkDialog(dialog);
        dialog.show();
    }

    private void openBrandFromWizard(String targetBrand) {
        List<IrProfile> matched = new ArrayList<>();
        String resolvedBrand = targetBrand;
        for (IrProfile p : IrCodeDatabase.available()) {
            String b = brandOf(p);
            if (b.equalsIgnoreCase(targetBrand)
                    || p.label.toLowerCase(Locale.US).contains(targetBrand.toLowerCase(Locale.US))) {
                matched.add(p);
                if (b.equalsIgnoreCase(targetBrand)) {
                    resolvedBrand = b;
                }
            }
        }
        if (!matched.isEmpty()) {
            showRemotePickerForBrand(resolvedBrand, matched);
        } else {
            showRemotePicker();
        }
    }

    /**
     * Direct dark-styled Manual IP & Brand Selector modal so users never have to hunt
     * inside the gear drawer to type their TV's IP address.
     */
    private void showManualIpDialog() {
        final float dp = getResources().getDisplayMetrics().density;
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setBackgroundResource(R.drawable.bg_dialog_surface);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * dp);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView backBtn = new TextView(this);
        backBtn.setText("\u2039  BACK TO SETUP");
        backBtn.setTextColor(0xFF2F81F7);
        backBtn.setTextSize(12f);
        backBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(backBtn);

        TextView title = new TextView(this);
        title.setText("Connect by IP Address");
        title.setTextColor(0xFFF2F4F8);
        title.setTextSize(22f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, (int) (6 * dp), 0, 0);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Find your TV's IP in TV Settings \u2192 Network \u2192 Status / About");
        sub.setTextColor(0xFF9AA6B5);
        sub.setTextSize(12.5f);
        sub.setPadding(0, (int) (2 * dp), 0, (int) (12 * dp));
        root.addView(sub);

        final EditText ipBox = new EditText(this);
        ipBox.setBackgroundResource(R.drawable.bg_status_card);
        ipBox.setTextColor(0xFFF2F4F8);
        ipBox.setHintTextColor(0xFF73839A);
        ipBox.setHint("e.g. 192.168.1.50");
        ipBox.setSingleLine(true);
        ipBox.setTextSize(15f);
        ipBox.setPadding((int) (14 * dp), (int) (12 * dp), (int) (14 * dp), (int) (12 * dp));
        String existing = inputIp != null ? inputIp.getText().toString().trim() : "";
        if (!existing.isEmpty()) {
            ipBox.setText(existing);
        } else {
            List<String> localIps = DiscoveryManager.localIpv4Addresses();
            if (!localIps.isEmpty()) {
                String lip = localIps.get(0);
                int lastDot = lip.lastIndexOf('.');
                if (lastDot > 0) {
                    ipBox.setText(lip.substring(0, lastDot + 1));
                    ipBox.setSelection(ipBox.getText().length());
                }
            }
        }
        root.addView(ipBox);

        TextView kindLabel = new TextView(this);
        kindLabel.setText("TV BRAND / SYSTEM (OPTIONAL)");
        kindLabel.setTextColor(0xFF9AA6B5);
        kindLabel.setTextSize(10.5f);
        kindLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        kindLabel.setPadding(0, (int) (14 * dp), 0, (int) (6 * dp));
        root.addView(kindLabel);

        final String[] kindIds = {null, "vestel", "samsung", "lg", "sony", "atv", "roku", "firetv"};
        final String[] kindTitles = {
                "Auto-detect TV protocol (Recommended)",
                "JVC / Vestel / Bush / Hitachi / Toshiba (SmartCenter / TiVo)",
                "Samsung Smart TV (Tizen)",
                "LG Smart TV (webOS)",
                "Sony BRAVIA",
                "Android TV / Google TV",
                "Roku TV / Streaming Stick",
                "Amazon Fire TV"
        };
        final int[] selectedIdx = {0};

        final Button kindSelector = new Button(this);
        kindSelector.setBackgroundResource(R.drawable.bg_status_card);
        kindSelector.setTextColor(0xFFF2F4F8);
        kindSelector.setAllCaps(false);
        kindSelector.setTextSize(12.5f);
        kindSelector.setText(kindTitles[0] + "  \u25BE");
        kindSelector.setPadding((int) (14 * dp), (int) (10 * dp), (int) (14 * dp), (int) (10 * dp));
        kindSelector.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Select TV Brand / System")
                .setItems(kindTitles, (d, which) -> {
                    selectedIdx[0] = which;
                    kindSelector.setText(kindTitles[which] + "  \u25BE");
                })
                .show());
        root.addView(kindSelector);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(scroll)
                .create();
        backBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showWelcomeDialog();
        });

        Button connectNow = new Button(this);
        connectNow.setBackgroundResource(R.drawable.btn_accent);
        connectNow.setText("CONNECT TO TV");
        connectNow.setTextColor(0xFFFFFFFF);
        connectNow.setTextSize(13.5f);
        connectNow.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (46 * dp));
        cLp.topMargin = (int) (16 * dp);
        connectNow.setLayoutParams(cLp);
        connectNow.setOnClickListener(v -> {
            String raw = ipBox.getText().toString().trim();
            String clean = normaliseManualHost(raw);
            if (clean == null) {
                Toast.makeText(this, "Enter a complete local IP address, e.g. 192.168.1.50",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (inputIp != null) inputIp.setText(clean);
            final String chosenKind = kindIds[selectedIdx[0]];
            dialog.dismiss();
            withLocalNetworkAccess(() -> connectTo(clean, chosenKind, false));
        });
        root.addView(connectNow);

        styleDarkDialog(dialog);
        dialog.show();
    }

    /** Explicit, non-scary path for phones that genuinely have no IR emitter. */
    private void showNoIrDialog() {
        new AlertDialog.Builder(this)
                .setTitle("No infrared transmitter")
                .setMessage("Your phone doesn't have a built-in infrared transmitter, so it "
                        + "can't send IR. That's normal on most recent phones.\n\n"
                        + "Wi-Fi control still works for Android TV / Google TV, Roku, Fire TV "
                        + "and Vestel-built TVs that are on the same network.")
                .setPositiveButton("Find my TV", (d, w) -> scanTapped())
                .setNegativeButton("Not now", null)
                .show();
    }

    private void maybeShowIrSetup() {
        if (!irAvailable()) {
            showNoIrDialog();
            return;
        }
        IrProfile profile = currentIrProfile();
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(IrCodeDatabase.isNoProfile(profile) ? "Choose your TV" : "Infrared ready")
                .setMessage("Your phone can send IR:\n\n"
                        + irTx.capabilities().report()
                        + "\n\nChoose your TV's brand and model. Every map shows where its codes "
                        + "came from before you commit, and the app sends a Volume + test before "
                        + "saving it."
                        + "\n\nDon't know the model? AUTO-FIND tries every IR map with a harmless "
                        + "Volume Up burst and numbers each one, so the number that moves the "
                        + "volume is the remote that works.")
                .setPositiveButton(IrCodeDatabase.isNoProfile(profile)
                                ? "Choose my TV" : "Send VOLUME + test",
                        (d, w) -> {
                            markFirstRunDone();
                            if (IrCodeDatabase.isNoProfile(profile)) {
                                showRemotePicker();
                            } else {
                                testVolumeFor(profile);
                            }
                        })
                .setNeutralButton("Auto-find by VOL +",
                        (d, w) -> {
                            markFirstRunDone();
                            prefs.edit().putString(KEY_MODE, MODE_IR).apply();
                            updateModeButton();
                            showIrAutoScanDialog();
                        })
                .setNegativeButton(IrCodeDatabase.isNoProfile(profile) ? "Skip for now" : "Choose another TV",
                        (d, w) -> {
                            markFirstRunDone();
                            if (!IrCodeDatabase.isNoProfile(profile)) showRemotePicker();
                        })
                .setOnCancelListener(d -> { /* flag left unset — ask again next launch */ });
        builder.show();
    }

    // ---------------- remote picker / extra keys / about ----------------

    /** Two-step browser: brand, then the Flipper-IRDB remote maps for that brand (matches choose-tv.svg). */
    private void showRemotePicker() {
        final float dp = getResources().getDisplayMetrics().density;
        final List<IrProfile> profiles = IrCodeDatabase.available();
        final Map<String, List<IrProfile>> groups = new java.util.TreeMap<>();
        for (IrProfile p : profiles) {
            String brand = brandOf(p);
            List<IrProfile> list = groups.get(brand);
            if (list == null) {
                list = new ArrayList<>();
                groups.put(brand, list);
            }
            list.add(p);
            // Cross-list shared UK JVC / Vestel Freeview Play & Fire TV Edition IR maps under JVC
            // so owners of modern JVC Smart TVs, Freeview Play sets, and JVC Fire TV Edition sets
            // have all 47-key RC5, NECext 0x7D02, and NEC 0x08 maps right inside the JVC brand group.
            if ("bush-bush-tv-dled32287hdcntdfvp-018".equals(p.id)
                    || "toshiba-toshiba-firetv-v2-367".equals(p.id)
                    || "bush-bush-tv-vl32hdled-019".equals(p.id)) {
                List<IrProfile> jvcList = groups.get("JVC");
                if (jvcList == null) {
                    jvcList = new ArrayList<>();
                    groups.put("JVC", jvcList);
                }
                if (!jvcList.contains(p)) {
                    jvcList.add(p);
                }
            }
        }

        final List<String> brands = new ArrayList<>();
        final List<List<IrProfile>> brandProfiles = new ArrayList<>();
        // Alphabetical; no brand is preselected or promoted.
        for (Map.Entry<String, List<IrProfile>> entry : groups.entrySet()) {
            brands.add(entry.getKey());
            brandProfiles.add(entry.getValue());
        }

        final List<String> titles = new ArrayList<>();
        final List<String> subtitles = new ArrayList<>();
        final List<String> visibleBrands = new ArrayList<>();
        final List<List<IrProfile>> visibleProfiles = new ArrayList<>();

        final IrBrowserFilter.ControlFilter[] activeControlFilter =
                {IrBrowserFilter.ControlFilter.ALL};
        final IrBrowserFilter.ProtocolFamilyFilter[] activeProtocolFilter =
                {IrBrowserFilter.ProtocolFamilyFilter.ALL};

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xFF10141B);
        int pad = (int) (16 * dp);
        layout.setPadding(pad, pad, pad, pad);

        TextView backBtn = new TextView(this);
        backBtn.setText("\u2039  BACK");
        backBtn.setTextColor(0xFF2F81F7);
        backBtn.setTextSize(12f);
        backBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        layout.addView(backBtn);

        TextView headerTitle = new TextView(this);
        headerTitle.setText("Choose your TV");
        headerTitle.setTextColor(0xFFF2F4F8);
        headerTitle.setTextSize(24f);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        headerTitle.setPadding(0, (int) (4 * dp), 0, 0);
        layout.addView(headerTitle);

        TextView headerSub = new TextView(this);
        headerSub.setText(profiles.size() + " maps \u00B7 " + brands.size() + " brands \u00B7 no brand preselected");
        headerSub.setTextColor(0xFF9AA6B5);
        headerSub.setTextSize(12.5f);
        headerSub.setPadding(0, (int) (2 * dp), 0, (int) (10 * dp));
        layout.addView(headerSub);

        EditText search = new EditText(this);
        search.setHint("\uD83D\uDD0D  Search brands, models or protocols");
        search.setHintTextColor(0xFF9AA6B5);
        search.setTextColor(0xFFF2F4F8);
        search.setTextSize(13.5f);
        search.setSingleLine(true);
        search.setBackgroundResource(R.drawable.bg_status_card);
        search.setPadding((int) (14 * dp), (int) (10 * dp), (int) (14 * dp), (int) (10 * dp));
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        layout.addView(search);

        // Info callout banner (matches "Nothing is chosen for you" in choose-tv.svg)
        LinearLayout callout = new LinearLayout(this);
        callout.setOrientation(LinearLayout.VERTICAL);
        callout.setBackgroundResource(R.drawable.bg_pill_blue);
        callout.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (8 * dp));
        LinearLayout.LayoutParams calloutLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        calloutLp.topMargin = (int) (8 * dp);
        callout.setLayoutParams(calloutLp);
        TextView cTitle = new TextView(this);
        cTitle.setText("Nothing is chosen for you");
        cTitle.setTextColor(0xFF79B8FF);
        cTitle.setTextSize(11.5f);
        cTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        callout.addView(cTitle);
        TextView cSub = new TextView(this);
        cSub.setText("Pick the brand printed on your remote or TV.");
        cSub.setTextColor(0xFF9AA6B5);
        cSub.setTextSize(10.5f);
        callout.addView(cSub);
        layout.addView(callout);

        // Numbered Volume Up auto-find: the seamless path when the model is unknown.
        final AlertDialog[] brandsDialogHolder = new AlertDialog[1];
        Button autoFindBtn = new Button(this);
        autoFindBtn.setAllCaps(false);
        autoFindBtn.setBackgroundResource(R.drawable.bg_pill_ready);
        autoFindBtn.setTextColor(0xFF0B1220);
        autoFindBtn.setTextSize(12.5f);
        autoFindBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        autoFindBtn.setText("\u26A1  AUTO-FIND BY VOLUME UP \u2014 try every map, numbered");
        LinearLayout.LayoutParams autoFindLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (44 * dp));
        autoFindLp.topMargin = (int) (8 * dp);
        autoFindBtn.setLayoutParams(autoFindLp);
        autoFindBtn.setOnClickListener(v -> {
            if (brandsDialogHolder[0] != null) {
                brandsDialogHolder[0].dismiss();
            }
            showIrAutoScanDialog();
        });
        layout.addView(autoFindBtn);

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams filterRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        filterRowLp.topMargin = (int) (8 * dp);
        filterRowLp.bottomMargin = (int) (6 * dp);
        filterRow.setLayoutParams(filterRowLp);

        final Button btnControlFilter = new Button(this);
        btnControlFilter.setBackgroundResource(R.drawable.btn_round);
        btnControlFilter.setTextColor(0xFFF2F4F8);
        btnControlFilter.setText("Controls: All");
        btnControlFilter.setAllCaps(false);
        btnControlFilter.setTextSize(11f);
        final Button btnProtoFilter = new Button(this);
        btnProtoFilter.setBackgroundResource(R.drawable.btn_round);
        btnProtoFilter.setTextColor(0xFFF2F4F8);
        btnProtoFilter.setText("Protocol: All");
        btnProtoFilter.setAllCaps(false);
        btnProtoFilter.setTextSize(11f);
        LinearLayout.LayoutParams f1 = new LinearLayout.LayoutParams(0, (int) (36 * dp), 1f);
        f1.rightMargin = (int) (6 * dp);
        LinearLayout.LayoutParams f2 = new LinearLayout.LayoutParams(0, (int) (36 * dp), 1f);
        filterRow.addView(btnControlFilter, f1);
        filterRow.addView(btnProtoFilter, f2);
        layout.addView(filterRow);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight((int) (6 * dp));
        int listHeight = (int) (360 * dp);
        layout.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, listHeight));
        final TwoLineAdapter adapter = new TwoLineAdapter(titles, subtitles);
        list.setAdapter(adapter);

        Runnable refill = () -> {
            String query = search.getText().toString().trim().toLowerCase(Locale.US);
            titles.clear();
            subtitles.clear();
            visibleBrands.clear();
            visibleProfiles.clear();
            for (int i = 0; i < brands.size(); i++) {
                String brand = brands.get(i);
                List<IrProfile> filtered = IrBrowserFilter.filter(
                        brandProfiles.get(i),
                        brand.toLowerCase(Locale.US).contains(query) ? "" : query,
                        activeControlFilter[0],
                        activeProtocolFilter[0]);
                if (filtered.isEmpty()) continue;
                int count = filtered.size();
                boolean hasMixed = false;
                boolean hasVol = false;
                for (IrProfile fp : filtered) {
                    if (IrBrowserFilter.isMixedProtocol(fp)) hasMixed = true;
                    if (fp.supports("vol_up")) hasVol = true;
                }
                titles.add(brand);
                subtitles.add(count + (count == 1 ? " map" : " maps")
                        + (hasVol ? " \u00B7 has volume keys" : "")
                        + (hasMixed ? " \u00B7 some mix protocols" : ""));
                visibleBrands.add(brand);
                visibleProfiles.add(filtered);
            }
            adapter.notifyDataSetChanged();
        };
        refill.run();

        btnControlFilter.setOnClickListener(v -> {
            final IrBrowserFilter.ControlFilter[] vals = IrBrowserFilter.ControlFilter.values();
            String[] names = new String[vals.length];
            for (int i = 0; i < vals.length; i++) names[i] = vals[i].label;
            new AlertDialog.Builder(this)
                    .setTitle("Filter by required controls")
                    .setItems(names, (d, which) -> {
                        activeControlFilter[0] = vals[which];
                        btnControlFilter.setText("Controls: " + vals[which].label);
                        refill.run();
                    })
                    .show();
        });
        btnProtoFilter.setOnClickListener(v -> {
            final IrBrowserFilter.ProtocolFamilyFilter[] vals =
                    IrBrowserFilter.ProtocolFamilyFilter.values();
            String[] names = new String[vals.length];
            for (int i = 0; i < vals.length; i++) names[i] = vals[i].label;
            new AlertDialog.Builder(this)
                    .setTitle("Filter by IR protocol family")
                    .setItems(names, (d, which) -> {
                        activeProtocolFilter[0] = vals[which];
                        btnProtoFilter.setText("Protocol: " + vals[which].label);
                        refill.run();
                    })
                    .show();
        });

        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refill.run(); }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });

        final AlertDialog brandsDialog = new AlertDialog.Builder(this)
                .setView(layout)
                .create();
        brandsDialogHolder[0] = brandsDialog;
        backBtn.setOnClickListener(v -> brandsDialog.dismiss());
        list.setOnItemClickListener((parent, view, position, id) -> {
            brandsDialog.dismiss();
            showRemotePickerForBrand(visibleBrands.get(position), visibleProfiles.get(position));
        });
        styleDarkDialog(brandsDialog);
        brandsDialog.show();
    }

    private void showRemotePickerForBrand(String brand, final List<IrProfile> profiles) {
        final float dp = getResources().getDisplayMetrics().density;
        final List<IrProfile> sortedProfiles = IrBrowserFilter.sortForBrand(profiles);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xFF10141B);
        int pad = (int) (16 * dp);
        layout.setPadding(pad, pad, pad, pad);

        TextView backBtn = new TextView(this);
        backBtn.setText("\u2039  BACK TO BRANDS");
        backBtn.setTextColor(0xFF2F81F7);
        backBtn.setTextSize(12f);
        backBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        layout.addView(backBtn);

        TextView headerTitle = new TextView(this);
        headerTitle.setText(brand);
        headerTitle.setTextColor(0xFFF2F4F8);
        headerTitle.setTextSize(24f);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        headerTitle.setPadding(0, (int) (4 * dp), 0, 0);
        layout.addView(headerTitle);

        TextView headerSub = new TextView(this);
        headerSub.setText(sortedProfiles.size() + (sortedProfiles.size() == 1 ? " remote map" : " remote maps")
                + " \u00B7 \u2605 starred maps at top work across most " + brand + " TV models");
        headerSub.setTextColor(0xFF9AA6B5);
        headerSub.setTextSize(12.5f);
        headerSub.setPadding(0, (int) (2 * dp), 0, (int) (8 * dp));
        layout.addView(headerSub);

        if ("Samsung".equalsIgnoreCase(brand)) {
            LinearLayout tipCard = new LinearLayout(this);
            tipCard.setOrientation(LinearLayout.VERTICAL);
            tipCard.setBackgroundResource(R.drawable.bg_pill_blue);
            tipCard.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (8 * dp));
            LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tipLp.bottomMargin = (int) (8 * dp);
            tipCard.setLayoutParams(tipLp);
            TextView tipTitle = new TextView(this);
            tipTitle.setText("Have a Samsung UE40J5 / J-Series / K / TU / QLED TV?");
            tipTitle.setTextColor(0xFF79B8FF);
            tipTitle.setTextSize(11.5f);
            tipTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            tipCard.addView(tipTitle);
            TextView tipBody = new TextView(this);
            tipBody.setText("Almost all Samsung TVs share the universal Samsung32 (0x07) IR code set. Pick the top \u2605 Universal & J-Series map below!");
            tipBody.setTextColor(0xFF9AA6B5);
            tipBody.setTextSize(10.5f);
            tipCard.addView(tipBody);
            layout.addView(tipCard);
        } else if ("JVC".equalsIgnoreCase(brand)) {
            LinearLayout tipCard = new LinearLayout(this);
            tipCard.setOrientation(LinearLayout.VERTICAL);
            tipCard.setBackgroundResource(R.drawable.bg_pill_blue);
            tipCard.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (8 * dp));
            LinearLayout.LayoutParams tipLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tipLp.bottomMargin = (int) (8 * dp);
            tipCard.setLayoutParams(tipLp);
            TextView tipTitle = new TextView(this);
            tipTitle.setText("Which JVC TV do you have?");
            tipTitle.setTextColor(0xFF79B8FF);
            tipTitle.setTextSize(11.5f);
            tipTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            tipCard.addView(tipTitle);
            TextView tipBody = new TextView(this);
            tipBody.setText("\u2022 Classic JVC TV: pick \u2605 JVC TV \u00B7 classic 16-bit (RMT-JR01)\n"
                    + "\u2022 UK JVC Smart TV / Freeview Play: pick \u2605 UK Smart TV & Freeview Play (RC5)\n"
                    + "\u2022 JVC Fire TV Edition: pick \u2605 Fire TV Edition (NECext) — or tap FIND TV on the main screen to connect over Wi-Fi!");
            tipBody.setTextColor(0xFF9AA6B5);
            tipBody.setTextSize(10.5f);
            tipCard.addView(tipBody);
            layout.addView(tipCard);
        }

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(layout)
                .create();

        if (!sortedProfiles.isEmpty()) {
            final IrProfile topRecommended = sortedProfiles.get(0);
            Button oneTapUseBtn = new Button(this);
            oneTapUseBtn.setAllCaps(false);
            oneTapUseBtn.setBackgroundResource(R.drawable.btn_accent);
            oneTapUseBtn.setTextColor(0xFFFFFFFF);
            oneTapUseBtn.setTextSize(12.5f);
            oneTapUseBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            oneTapUseBtn.setText("\u2713 Use Recommended " + brand + " Remote Now (1-Tap)");
            LinearLayout.LayoutParams oneLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, (int) (42 * dp));
            oneLp.bottomMargin = (int) (8 * dp);
            oneTapUseBtn.setLayoutParams(oneLp);
            oneTapUseBtn.setOnClickListener(v -> {
                dialog.dismiss();
                saveIrProfile(topRecommended.id);
                updateIdleHint();
                Toast.makeText(this, "\u2713 Activated " + IrBrowserFilter.displayTitle(topRecommended),
                        Toast.LENGTH_SHORT).show();
            });
            layout.addView(oneTapUseBtn);
        }

        Button brandAutoFind = new Button(this);
        brandAutoFind.setAllCaps(false);
        brandAutoFind.setBackgroundResource(R.drawable.bg_pill_ready);
        brandAutoFind.setTextColor(0xFF0B1220);
        brandAutoFind.setTextSize(11.5f);
        brandAutoFind.setTypeface(null, android.graphics.Typeface.BOLD);
        brandAutoFind.setText("\u26A1  NOT SURE? AUTO-FIND BY VOLUME UP (NUMBERED)");
        LinearLayout.LayoutParams brandAutoLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (40 * dp));
        brandAutoLp.bottomMargin = (int) (8 * dp);
        brandAutoFind.setLayoutParams(brandAutoLp);
        brandAutoFind.setOnClickListener(v -> {
            dialog.dismiss();
            showIrAutoScanDialog();
        });
        layout.addView(brandAutoFind);

        final EditText brandSearch = new EditText(this);
        brandSearch.setHint("\uD83D\uDD0D  Filter " + brand + " models (e.g. UE40J5, BN59, QLED)…");
        brandSearch.setHintTextColor(0xFF9AA6B5);
        brandSearch.setTextColor(0xFFF2F4F8);
        brandSearch.setTextSize(13f);
        brandSearch.setSingleLine(true);
        brandSearch.setBackgroundResource(R.drawable.bg_status_card);
        brandSearch.setPadding((int) (12 * dp), (int) (9 * dp), (int) (12 * dp), (int) (9 * dp));
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bsLp.bottomMargin = (int) (8 * dp);
        brandSearch.setLayoutParams(bsLp);
        layout.addView(brandSearch);

        final List<String> titles = new ArrayList<>();
        final List<String> subtitles = new ArrayList<>();
        final List<IrProfile> shownProfiles = new ArrayList<>();
        final String currentId = currentIrProfile().id;

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight((int) (6 * dp));
        final TwoLineAdapter adapter = new TwoLineAdapter(titles, subtitles);
        list.setAdapter(adapter);
        layout.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (320 * dp)));

        final Runnable refillBrand = () -> {
            String q = brandSearch.getText().toString().trim().toLowerCase(Locale.ROOT);
            titles.clear();
            subtitles.clear();
            shownProfiles.clear();
            for (IrProfile p : sortedProfiles) {
                if (!q.isEmpty() && !IrBrowserFilter.matchesQuery(p, q)) continue;
                shownProfiles.add(p);
                titles.add((p.id.equals(currentId) ? "\u25CF  " : "") + IrBrowserFilter.displayTitle(p));
                StringBuilder line = new StringBuilder();
                line.append(IrBrowserFilter.protocolSummaryBadge(p)).append(" \u00B7 ");
                line.append(p.commands.size()).append(" keys \u00B7 ");
                if (IrBrowserFilter.isFeaturedMap(p)) {
                    line.append("recommended universal map");
                } else if (p.status == IrProfile.Status.PHYSICALLY_VERIFIED) {
                    line.append("physically verified");
                } else if (p.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED) {
                    line.append("capture-backed");
                } else if (p.status == IrProfile.Status.SOURCED_IMPLEMENTED_TESTED) {
                    line.append("Flipper-IRDB / LIRC");
                } else {
                    line.append("unverified");
                }
                if (IrBrowserFilter.isMixedProtocol(p)) {
                    line.append(" \u00B7 mixed codes");
                }
                if (!p.supports("vol_up")) {
                    line.append(" \u00B7 no volume key");
                }
                subtitles.add(line.toString());
            }
            adapter.notifyDataSetChanged();
        };
        refillBrand.run();

        brandSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { refillBrand.run(); }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        backBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showRemotePicker();
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < shownProfiles.size()) {
                dialog.dismiss();
                chooseProfile(shownProfiles.get(position));
            }
        });
        styleDarkDialog(dialog);
        dialog.show();
    }

    /** Source folder is the brand in Flipper-IRDB; no brand receives special treatment. */
    private static String brandOf(IrProfile profile) {
        return IrBrowserFilter.brandOf(profile);
    }

    /**
     * Styled dark-card IR Map Detail & Volume Up test screen matching docs/screenshots/ir-map.svg.
     */
    private void chooseProfile(final IrProfile profile) {
        final float dp = getResources().getDisplayMetrics().density;
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setBackgroundColor(0xFF10141B);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * dp);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView backBtn = new TextView(this);
        backBtn.setText("\u2039  BACK");
        backBtn.setTextColor(0xFF2F81F7);
        backBtn.setTextSize(12f);
        backBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(backBtn);

        TextView title = new TextView(this);
        title.setText(profile.label);
        title.setTextColor(0xFFF2F4F8);
        title.setTextSize(23f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, (int) (4 * dp), 0, 0);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Infrared map \u00B7 " + profile.commands.size() + " actions \u00B7 "
                + profile.distinctAddressCount()
                + (profile.distinctAddressCount() == 1 ? " custom code" : " custom codes"));
        sub.setTextColor(0xFF9AA6B5);
        sub.setTextSize(12.5f);
        sub.setPadding(0, (int) (2 * dp), 0, (int) (10 * dp));
        root.addView(sub);

        // Status pill badges row (CAPTURE-BACKED / N ACTIONS / MIXED CODES)
        LinearLayout badgeRow = new LinearLayout(this);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView b1 = new TextView(this);
        b1.setBackgroundResource(R.drawable.bg_pill_ready);
        b1.setText(profile.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED
                ? "CAPTURE-BACKED" : "DB-SOURCED");
        b1.setTextColor(0xFF35D07F);
        b1.setTextSize(9.5f);
        b1.setTypeface(null, android.graphics.Typeface.BOLD);
        b1.setPadding((int) (10 * dp), (int) (5 * dp), (int) (10 * dp), (int) (5 * dp));
        badgeRow.addView(b1);

        TextView b2 = new TextView(this);
        b2.setBackgroundResource(R.drawable.bg_pill_blue);
        b2.setText(profile.commands.size() + " ACTIONS");
        b2.setTextColor(0xFF79B8FF);
        b2.setTextSize(9.5f);
        b2.setTypeface(null, android.graphics.Typeface.BOLD);
        b2.setPadding((int) (10 * dp), (int) (5 * dp), (int) (10 * dp), (int) (5 * dp));
        LinearLayout.LayoutParams b2Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        b2Lp.leftMargin = (int) (6 * dp);
        badgeRow.addView(b2, b2Lp);

        TextView b3 = new TextView(this);
        b3.setBackgroundResource(R.drawable.bg_pill_blue);
        b3.setText(IrBrowserFilter.isMixedProtocol(profile)
                ? "MIXED CODES"
                : IrProtocols.protocolName(profile).toUpperCase(Locale.US));
        b3.setTextColor(0xFFC9A7FF);
        b3.setTextSize(9.5f);
        b3.setTypeface(null, android.graphics.Typeface.BOLD);
        b3.setPadding((int) (10 * dp), (int) (5 * dp), (int) (10 * dp), (int) (5 * dp));
        LinearLayout.LayoutParams b3Lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        b3Lp.leftMargin = (int) (6 * dp);
        badgeRow.addView(b3, b3Lp);
        root.addView(badgeRow);

        // Evidence card (matches "What the evidence means" in ir-map.svg)
        LinearLayout evCard = new LinearLayout(this);
        evCard.setOrientation(LinearLayout.VERTICAL);
        evCard.setBackgroundResource(R.drawable.bg_status_card);
        int cardPad = (int) (14 * dp);
        evCard.setPadding(cardPad, (int) (12 * dp), cardPad, (int) (12 * dp));
        LinearLayout.LayoutParams evLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        evLp.topMargin = (int) (12 * dp);
        evCard.setLayoutParams(evLp);

        TextView evTitle = new TextView(this);
        evTitle.setText("What the evidence means");
        evTitle.setTextColor(0xFFF2F4F8);
        evTitle.setTextSize(12.5f);
        evTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        evCard.addView(evTitle);

        TextView evBody = new TextView(this);
        evBody.setText(profile.notes);
        evBody.setTextColor(0xFF9AA6B5);
        evBody.setTextSize(11f);
        evBody.setPadding(0, (int) (4 * dp), 0, 0);
        evCard.addView(evBody);
        root.addView(evCard);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(scroll)
                .create();
        backBtn.setOnClickListener(v -> {
            dialog.dismiss();
            showRemotePicker();
        });

        // TEST VOL + card (matches ir-map.svg)
        boolean canTest = irAvailable() && profile.supports("vol_up");
        if (canTest) {
            LinearLayout testCard = new LinearLayout(this);
            testCard.setOrientation(LinearLayout.VERTICAL);
            testCard.setGravity(android.view.Gravity.CENTER);
            testCard.setBackgroundResource(R.drawable.bg_pill_blue);
            testCard.setPadding(cardPad, (int) (14 * dp), cardPad, (int) (14 * dp));
            LinearLayout.LayoutParams testLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            testLp.topMargin = (int) (12 * dp);
            testCard.setLayoutParams(testLp);

            TextView tTitle = new TextView(this);
            tTitle.setText("TEST VOL +");
            tTitle.setTextColor(0xFF79B8FF);
            tTitle.setTextSize(16f);
            tTitle.setTypeface(null, android.graphics.Typeface.BOLD);
            tTitle.setGravity(android.view.Gravity.CENTER);
            testCard.addView(tTitle);

            TextView tSub1 = new TextView(this);
            tSub1.setText("Sends one harmless Volume Up burst");
            tSub1.setTextColor(0xFFAAB7C8);
            tSub1.setTextSize(11f);
            tSub1.setGravity(android.view.Gravity.CENTER);
            testCard.addView(tSub1);

            TextView tSub2 = new TextView(this);
            tSub2.setText("No automatic sweep. No other key is sent.");
            tSub2.setTextColor(0xFF73839A);
            tSub2.setTextSize(10f);
            tSub2.setGravity(android.view.Gravity.CENTER);
            testCard.addView(tSub2);

            testCard.setOnClickListener(v -> {
                dialog.dismiss();
                testVolumeThenConfirm(profile);
            });
            root.addView(testCard);
        }

        // USE THIS REMOTE button
        Button useBtn = new Button(this);
        useBtn.setBackgroundResource(R.drawable.btn_accent);
        useBtn.setText("USE THIS REMOTE");
        useBtn.setTextColor(0xFFFFFFFF);
        useBtn.setTextSize(13f);
        useBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams useLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (44 * dp));
        useLp.topMargin = (int) (10 * dp);
        useBtn.setLayoutParams(useLp);
        useBtn.setOnClickListener(v -> {
            dialog.dismiss();
            saveChosenProfile(profile);
        });
        root.addView(useBtn);

        // KEYS IN THIS MAP section (matches ir-map.svg; tapping a key tests it live!)
        TextView keysHead = new TextView(this);
        keysHead.setText("KEYS IN THIS MAP (TAP ANY KEY TO TEST)");
        keysHead.setTextColor(0xFF9AA6B5);
        keysHead.setTextSize(10f);
        keysHead.setTypeface(null, android.graphics.Typeface.BOLD);
        keysHead.setPadding(0, (int) (14 * dp), 0, (int) (6 * dp));
        root.addView(keysHead);

        for (final String action : profile.commands.keySet()) {
            LinearLayout keyRow = new LinearLayout(this);
            keyRow.setOrientation(LinearLayout.HORIZONTAL);
            keyRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            keyRow.setBackgroundResource(R.drawable.bg_status_card);
            keyRow.setPadding(cardPad, (int) (10 * dp), cardPad, (int) (10 * dp));
            LinearLayout.LayoutParams kLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            kLp.bottomMargin = (int) (6 * dp);
            keyRow.setLayoutParams(kLp);

            TextView kName = new TextView(this);
            kName.setText(RemoteActions.label(profile, action).toUpperCase(Locale.US));
            kName.setTextColor(0xFFF2F4F8);
            kName.setTextSize(12f);
            kName.setTypeface(null, android.graphics.Typeface.BOLD);
            keyRow.addView(kName, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView kMeta = new TextView(this);
            kMeta.setText(IrProtocols.protocolName(profile, action) + " \u00B7 0x"
                    + RemoteActions.hex(profile.command(action)));
            kMeta.setTextColor(0xFF73839A);
            kMeta.setTextSize(10f);
            keyRow.addView(kMeta);

            keyRow.setOnClickListener(v -> {
                tapFeedback(v);
                worker.execute(() -> {
                    SendResult res = sendIrFor(profile, action);
                    ui.post(() -> Toast.makeText(this,
                            res == SendResult.OK
                                    ? ("\u2713 Sent " + RemoteActions.label(profile, action) + " (" + profile.label + ")")
                                    : ("\u2717 Could not send: " + irTx.lastDetail()),
                            Toast.LENGTH_SHORT).show());
                });
            });
            keyRow.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setTitle("IR Key Waveform Inspector")
                        .setMessage(IrBrowserFilter.inspectKeyWaveform(profile, action))
                        .setPositiveButton("Close", null)
                        .show();
                return true;
            });
            root.addView(keyRow);
        }

        styleDarkDialog(dialog);
        dialog.show();
    }

    private void saveChosenProfile(IrProfile profile) {
        saveIrProfile(profile.id);
        updateIdleHint();
        Toast.makeText(this, "Using " + profile.label, Toast.LENGTH_SHORT).show();
    }

    /**
     * One harmless Volume Up burst, then an explicit confirmation. Nothing is
     * saved unless the owner says the TV responded.
     */
    private void testVolumeThenConfirm(IrProfile profile) {
        postStatus("Sending VOLUME + test (" + profile.label + ")…", COLOR_BUSY, true, null);
        worker.execute(() -> {
            SendResult result = sendIrFor(profile, "vol_up");
            ui.post(() -> {
                if (result != SendResult.OK) {
                    String why = irTx != null ? irTx.lastDetail() : String.valueOf(result);
                    postStatus("\u2717 Test not sent (" + result + ") — " + why,
                            COLOR_BAD, false, null);
                    new AlertDialog.Builder(this)
                            .setTitle("Test could not be sent")
                            .setMessage("The IR transmitter did not accept the pattern:\n"
                                    + why + "\n\nCheck DIAGNOSTICS, then choose another remote.")
                            .setPositiveButton("Choose another", (d, w) -> showRemotePicker())
                            .setNegativeButton("Cancel", null)
                            .show();
                    return;
                }
                new AlertDialog.Builder(this)
                        .setTitle("Did the TV respond?")
                        .setMessage("A VOLUME + burst was sent using:\n" + profile.label
                                + "\n\nCheck the TV's on-screen volume bar. U-Mote never saves "
                                + "a code only because it transmitted one.")
                        .setPositiveButton("Yes — save this remote", (d, w) -> saveChosenProfile(profile))
                        .setNegativeButton("No — choose another", (d, w) -> showRemotePicker())
                        .setNeutralButton("Not now", null)
                        .show();
            });
        });
    }

    private void testCurrentVolume() {
        IrProfile profile = currentIrProfile();
        if (!irAvailable()) {
            new AlertDialog.Builder(this)
                    .setTitle("No IR blaster detected")
                    .setMessage("This phone cannot emit infrared, so there is nothing to test. "
                            + "Use SCAN or LINK TV for the Wi-Fi paths instead.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        if (IrCodeDatabase.isNoProfile(profile)) {
            new AlertDialog.Builder(this)
                    .setTitle("Choose your TV first")
                    .setMessage("No remote is selected yet, so there is no code to test. Pick your "
                            + "TV's brand and model and U-Mote will offer a Volume + test.")
                    .setPositiveButton("Choose my TV", (d, w) -> showRemotePicker())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        if (!profile.supports("vol_up")) {
            new AlertDialog.Builder(this)
                    .setTitle("No volume key in this map")
                    .setMessage(profile.label + " does not include a sourced Volume Up command, "
                            + "so a safe test cannot be sent. Choose another remote with REMOTES.")
                    .setPositiveButton("Choose remote", (d, w) -> showRemotePicker())
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        testVolumeFor(profile);
    }

    /** Sends only the harmless Volume Up test for a profile; never power. */
    private void testVolumeFor(IrProfile profile) {
        if (profile == null || !profile.supports("vol_up")) return;
        postStatus("Sending VOLUME + test (" + profile.label + ")\u2026", COLOR_BUSY, true, null);
        worker.execute(() -> {
            try {
                IrResult result = irTx.send(IrProtocols.carrierFor(profile, "vol_up"),
                        IrProtocols.encode(profile, "vol_up"));
                postStatus(result == IrResult.OK
                                ? "\u2713 VOLUME + sent (IR) — check the TV's volume bar"
                                : "\u2717 Test not sent — see DIAGNOSTICS",
                        result == IrResult.OK ? COLOR_OK : COLOR_BAD, false, null);
            } catch (IllegalArgumentException e) {
                postStatus("\u2717 Test could not be encoded — see DIAGNOSTICS", COLOR_BAD, false, null);
            }
        });
    }

    // ---------------- IR auto-find: numbered Volume Up sweep ----------------

    private static final long AUTO_SCAN_INTERVAL_MS = 1800L;

    private final Runnable autoScanTick = new Runnable() {
        @Override
        public void run() {
            if (!autoScanSweeping) return;
            if (autoScanSending) {
                ui.postDelayed(this, 400);
                return;
            }
            if (autoScanSent >= autoScanSteps.size()) {
                pauseAutoScanSweep();
                if (autoScanProgressView != null) {
                    autoScanProgressView.setText("Every numbered step has been tried. "
                            + "If the volume never moved, your TV may need a map with a different "
                            + "Volume Up code — try the brand list instead.");
                }
                return;
            }
            sendAutoScanStep(autoScanSent + 1);
            ui.postDelayed(this, AUTO_SCAN_INTERVAL_MS);
        }
    };

    /**
     * Auto-find: sends one harmless Volume Up burst per numbered step across
     * every IR map that carries a Volume Up code, sweeping automatically or one
     * press at a time, and saves the map the owner confirms.
     *
     * <p>Seamless by design: the number on screen is the only thing a person has
     * to remember ("64 made the volume go up"). Maps that send an identical
     * Volume Up burst share one step, so the sweep is under a hundred steps
     * instead of four hundred, and confirming a step lets the owner pick which
     * of the sharing maps is theirs.</p>
     */
    private void showIrAutoScanDialog() {
        if (autoScanDialog != null && autoScanDialog.isShowing()) {
            return;
        }
        if (!irAvailable()) {
            showNoIrDialog();
            return;
        }
        final List<IrAutoScan.Step> steps = IrAutoScan.steps();
        if (steps.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle("No testable IR maps")
                    .setMessage("None of the installed IR maps carries a Volume Up code, so an "
                            + "automatic Volume Up scan cannot run. Reload the app's IR database "
                            + "and try again.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        autoScanSteps = steps;
        autoScanSent = 0;
        autoScanSweeping = false;
        autoScanSending = false;

        final float dp = getResources().getDisplayMetrics().density;
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setBackgroundColor(0xFF10141B);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * dp);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        TextView kicker = new TextView(this);
        kicker.setText("IR AUTO-FIND  ·  VOLUME UP ONLY");
        kicker.setTextColor(0xFF79B8FF);
        kicker.setTextSize(10f);
        kicker.setTypeface(null, android.graphics.Typeface.BOLD);
        kicker.setLetterSpacing(0.12f);
        root.addView(kicker);

        TextView title = new TextView(this);
        title.setText("Let the TV tell us");
        title.setTextColor(0xFFF2F4F8);
        title.setTextSize(23f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setPadding(0, (int) (4 * dp), 0, 0);
        root.addView(title);

        TextView intro = new TextView(this);
        intro.setText("Point the phone at the TV. U-Mote tries every IR map in turn, one "
                + "harmless Volume Up burst at a time, and numbers each attempt. When the "
                + "volume jumps, tap the green button with that number — only Volume Up is "
                + "ever sent, and nothing is saved until you confirm.");
        intro.setTextColor(0xFF9AA6B5);
        intro.setTextSize(12.5f);
        intro.setLineSpacing((int) (2 * dp), 1f);
        intro.setPadding(0, (int) (4 * dp), 0, (int) (12 * dp));
        root.addView(intro);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_status_card);
        int cardPad = (int) (14 * dp);
        card.setPadding(cardPad, (int) (12 * dp), cardPad, (int) (12 * dp));
        root.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        autoScanNumberView = new TextView(this);
        autoScanNumberView.setText(IrAutoScan.progressLabel(0, steps.size()));
        autoScanNumberView.setTextColor(0xFFF2F4F8);
        autoScanNumberView.setTextSize(30f);
        autoScanNumberView.setTypeface(null, android.graphics.Typeface.BOLD);
        autoScanNumberView.setLetterSpacing(0.02f);
        card.addView(autoScanNumberView);

        autoScanTitleView = new TextView(this);
        autoScanTitleView.setText("Press START, or tap SEND NEXT to try map #1");
        autoScanTitleView.setTextColor(0xFFC9D4E2);
        autoScanTitleView.setTextSize(13f);
        autoScanTitleView.setPadding(0, (int) (2 * dp), 0, 0);
        card.addView(autoScanTitleView);

        autoScanDetailView = new TextView(this);
        autoScanDetailView.setText(IrAutoScan.summary(steps.size(), IrAutoScan.mapsSupportingVolumeUp())
                + ". Maps that send the same Volume Up code share one number.");
        autoScanDetailView.setTextColor(0xFF9AA6B5);
        autoScanDetailView.setTextSize(11.5f);
        autoScanDetailView.setLineSpacing((int) (2 * dp), 1f);
        autoScanDetailView.setPadding(0, (int) (6 * dp), 0, 0);
        card.addView(autoScanDetailView);

        autoScanProgressView = new TextView(this);
        autoScanProgressView.setText("Nothing sent yet.");
        autoScanProgressView.setTextColor(0xFF79B8FF);
        autoScanProgressView.setTextSize(11.5f);
        autoScanProgressView.setTypeface(null, android.graphics.Typeface.BOLD);
        autoScanProgressView.setPadding(0, (int) (8 * dp), 0, 0);
        card.addView(autoScanProgressView);

        autoScanRecentRow = new LinearLayout(this);
        autoScanRecentRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams recentLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        recentLp.topMargin = (int) (10 * dp);
        autoScanRecentRow.setLayoutParams(recentLp);
        card.addView(autoScanRecentRow);

        autoScanConfirmButton = new Button(this);
        autoScanConfirmButton.setAllCaps(false);
        autoScanConfirmButton.setBackgroundResource(R.drawable.bg_pill_ready);
        autoScanConfirmButton.setTextColor(0xFF0B1220);
        autoScanConfirmButton.setTextSize(14f);
        autoScanConfirmButton.setTypeface(null, android.graphics.Typeface.BOLD);
        autoScanConfirmButton.setText("VOLUME WENT UP");
        autoScanConfirmButton.setEnabled(false);
        autoScanConfirmButton.setAlpha(0.45f);
        LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (52 * dp));
        confirmLp.topMargin = (int) (12 * dp);
        autoScanConfirmButton.setLayoutParams(confirmLp);
        autoScanConfirmButton.setOnClickListener(v -> {
            int number = Math.max(autoScanSent, 1);
            if (number >= 1 && number <= autoScanSteps.size()) {
                showAutoScanMatches(autoScanSteps.get(number - 1));
            }
        });
        root.addView(autoScanConfirmButton);

        autoScanStartButton = new Button(this);
        autoScanStartButton.setAllCaps(false);
        autoScanStartButton.setBackgroundResource(R.drawable.btn_accent);
        autoScanStartButton.setTextColor(0xFFFFFFFF);
        autoScanStartButton.setTextSize(13.5f);
        autoScanStartButton.setTypeface(null, android.graphics.Typeface.BOLD);
        autoScanStartButton.setText("\u25B6  AUTO-SWEEP EVERY 1.8 s");
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (48 * dp));
        startLp.topMargin = (int) (10 * dp);
        autoScanStartButton.setLayoutParams(startLp);
        autoScanStartButton.setOnClickListener(v -> {
            if (autoScanSweeping) {
                pauseAutoScanSweep();
                autoScanProgressView.setText("Sweep paused at #" + Math.max(autoScanSent, 0)
                        + ". Press START to continue, or SEND NEXT for one step.");
            } else {
                resumeAutoScanSweep();
            }
        });
        root.addView(autoScanStartButton);

        final Button nextButton = new Button(this);
        autoScanNextButton = nextButton;
        nextButton.setAllCaps(false);
        nextButton.setBackgroundResource(R.drawable.btn_find_tv_hero);
        nextButton.setTextColor(0xFF79B8FF);
        nextButton.setTextSize(12.5f);
        nextButton.setTypeface(null, android.graphics.Typeface.BOLD);
        nextButton.setText("SEND NEXT VOL +  (#1)");
        LinearLayout.LayoutParams nextLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (44 * dp));
        nextLp.topMargin = (int) (8 * dp);
        nextButton.setLayoutParams(nextLp);
        nextButton.setOnClickListener(v -> {
            pauseAutoScanSweep();
            sendAutoScanStep(autoScanSent + 1);
        });
        root.addView(nextButton);

        TextView hint = new TextView(this);
        hint.setText("Tip: while this dialog is open, VOLUME UP steps the sweep instead of the "
                + "media volume \u2014 that intercept is what makes the key work here. U-Mote cannot "
                + "promise every phone obeys it, so it watches your phone's media volume and says "
                + "below if it moves. Only Volume Up is transmitted to the TV.");
        hint.setTextColor(0xFF9AA6B5);
        hint.setTextSize(11f);
        hint.setLineSpacing((int) (2 * dp), 1f);
        hint.setPadding(0, (int) (10 * dp), 0, 0);
        root.addView(hint);

        // The handset's own volume step cannot be predicted from code, so it is observed:
        // this line stays hidden until the media volume actually differs from what it was
        // when the dialog opened, and then says what happened in plain words.
        autoScanVolumeNote = new TextView(this);
        autoScanVolumeNote.setTextColor(0xFFF5C518);
        autoScanVolumeNote.setTextSize(11f);
        autoScanVolumeNote.setLineSpacing((int) (2 * dp), 1f);
        autoScanVolumeNote.setPadding(0, (int) (8 * dp), 0, 0);
        autoScanVolumeNote.setVisibility(View.GONE);
        root.addView(autoScanVolumeNote);

        TextView closeBtn = new TextView(this);
        closeBtn.setText("CLOSE");
        closeBtn.setTextColor(0xFF2F81F7);
        closeBtn.setTextSize(12f);
        closeBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        closeBtn.setGravity(android.view.Gravity.CENTER);
        closeBtn.setPadding(0, (int) (14 * dp), 0, (int) (4 * dp));
        root.addView(closeBtn);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(scroll)
                .create();
        this.autoScanDialog = dialog;
        dialog.setOnDismissListener(d -> {
            pauseAutoScanSweep();
            if (autoScanDialog == dialog) {
                autoScanDialog = null;
            }
            autoScanNumberView = null;
            autoScanTitleView = null;
            autoScanDetailView = null;
            autoScanProgressView = null;
            autoScanRecentRow = null;
            autoScanStartButton = null;
            autoScanConfirmButton = null;
            autoScanNextButton = null;
            autoScanVolumeNote = null;
            autoScanVolumeAtOpen = -1;
            autoScanVolumeReported = -1;
        });
        // The rocker walks the sweep. Whether the phone also applies its own volume step
        // before this listener sees the key is device behaviour, so no comment here claims it does not.
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode != android.view.KeyEvent.KEYCODE_VOLUME_UP) {
                return false; // VOLUME DOWN is left alone, so it still changes the phone's volume
            }
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                pauseAutoScanSweep();
                sendAutoScanStep(autoScanSent + 1);
                reportHandsetVolumeChange();
            }
            return true; // consumed: the rocker drives the sweep rather than the media volume
        });
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        styleDarkDialog(dialog);
        dialog.show();
        autoScanVolumeAtOpen = readMediaVolume();
        autoScanVolumeReported = autoScanVolumeAtOpen;
        refreshAutoScanRecent();
    }

    /**
     * Reads the phone's media volume, or -1 when it cannot be read. Nothing here needs a
     * permission: it is the app's own audio stream query, used only to describe what the
     * handset did while the scan dialog was open.
     */
    private int readMediaVolume() {
        try {
            android.media.AudioManager audio =
                    (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audio == null) {
                return -1;
            }
            return audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * The scan dialog consumes VOLUME UP, but whether the phone also applies its own volume
     * step before the dialog sees the key is device behaviour. Instead of claiming it cannot
     * happen, this reports it when it does. The volume is never changed back: a user who
     * turned the phone down meant it.
     */
    private void reportHandsetVolumeChange() {
        if (autoScanVolumeAtOpen < 0 || autoScanVolumeNote == null) {
            return;
        }
        int now = readMediaVolume();
        if (now < 0 || now == autoScanVolumeReported) {
            return;
        }
        autoScanVolumeReported = now;
        autoScanVolumeNote.setText("Heads-up: your phone's media volume moved from "
                + autoScanVolumeAtOpen + " to " + now + " while the sweep was running. That is the "
                + "handset's own volume step, not the sweep \u2014 U-Mote sent only Volume Up to the TV.");
        autoScanVolumeNote.setVisibility(View.VISIBLE);
    }

    private void resumeAutoScanSweep() {
        if (autoScanSteps.isEmpty()) return;
        autoScanSweeping = true;
        if (autoScanStartButton != null) {
            autoScanStartButton.setText("\u23F8  PAUSE AUTO-SWEEP");
        }
        ui.removeCallbacks(autoScanTick);
        ui.post(autoScanTick);
    }

    private void pauseAutoScanSweep() {
        autoScanSweeping = false;
        ui.removeCallbacks(autoScanTick);
        if (autoScanStartButton != null) {
            autoScanStartButton.setText("\u25B6  AUTO-SWEEP EVERY 1.8 s");
        }
    }

    /** Sends step {@code number} (1-based) and shows it as the number to remember. */
    private void sendAutoScanStep(final int number) {
        if (autoScanSteps.isEmpty() || autoScanSending) return;
        if (number > autoScanSteps.size()) {
            pauseAutoScanSweep();
            if (autoScanProgressView != null) {
                autoScanProgressView.setText("Every numbered step has been tried.");
            }
            return;
        }
        final int clamped = Math.max(1, number);
        final IrAutoScan.Step step = autoScanSteps.get(clamped - 1);
        autoScanSending = true;
        if (autoScanNumberView != null) {
            autoScanNumberView.setText(autoScanStepHeadline(step));
        }
        if (autoScanTitleView != null) {
            autoScanTitleView.setText("Sending " + step.title() + "\u2026");
        }
        if (autoScanDetailView != null) {
            autoScanDetailView.setText(step.mapsSummary() + "  " + step.codeSummary());
        }
        worker.execute(() -> {
            final SendResult result = sendIrFor(step.primary, IrAutoScan.TEST_ACTION);
            final String detail = irTx != null ? irTx.lastDetail() : "";
            ui.post(() -> {
                autoScanSending = false;
                if (autoScanDialog == null || !autoScanDialog.isShowing()) {
                    return;
                }
                if (result != SendResult.OK) {
                    pauseAutoScanSweep();
                    if (autoScanTitleView != null) {
                        autoScanTitleView.setText(step.title());
                    }
                    if (autoScanProgressView != null) {
                        autoScanProgressView.setText("\u2717 #" + step.number
                                + " was not transmitted (" + result + ")"
                                + (detail == null || detail.isEmpty() ? "" : " — " + detail));
                        autoScanProgressView.setTextColor(COLOR_BAD);
                    }
                    postStatus("\u2717 Auto-find could not send #" + step.number
                            + " — see DIAGNOSTICS", COLOR_BAD, false, null);
                    return;
                }
                autoScanSent = Math.max(autoScanSent, step.number);
                if (autoScanNumberView != null) {
                    autoScanNumberView.setText(autoScanStepHeadline(step));
                }
                if (autoScanTitleView != null) {
                    autoScanTitleView.setText(step.title());
                }
                if (autoScanDetailView != null) {
                    autoScanDetailView.setText(step.mapsSummary() + "  " + step.codeSummary());
                }
                if (autoScanProgressView != null) {
                    autoScanProgressView.setTextColor(0xFF79B8FF);
                    autoScanProgressView.setText(IrAutoScan.triedLabel(step)
                            + "  \u00B7  watch the TV's volume");
                }
                if (autoScanConfirmButton != null) {
                    autoScanConfirmButton.setEnabled(true);
                    autoScanConfirmButton.setAlpha(1f);
                    autoScanConfirmButton.setText(IrAutoScan.confirmLabel(step.number));
                }
                if (autoScanNextButton != null) {
                    autoScanNextButton.setText("SEND NEXT VOL +  (#"
                            + Math.min(step.number + 1, autoScanSteps.size()) + ")");
                }
                refreshAutoScanRecent();
            });
        });
    }

    private String autoScanStepHeadline(IrAutoScan.Step step) {
        return IrAutoScan.stepHeadline(step, autoScanSteps.size());
    }

    /** Last few numbered attempts, so a one-step reaction delay is never a dead end. */
    private void refreshAutoScanRecent() {
        if (autoScanRecentRow == null) return;
        autoScanRecentRow.removeAllViews();
        List<IrAutoScan.Step> recent = IrAutoScan.recent(autoScanSteps, autoScanSent, 3);
        if (recent.isEmpty()) return;
        final float dp = getResources().getDisplayMetrics().density;
        TextView label = new TextView(this);
        label.setText("WAS IT ONE OF THESE? ");
        label.setTextColor(0xFF9AA6B5);
        label.setTextSize(9.5f);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setGravity(android.view.Gravity.CENTER_VERTICAL);
        autoScanRecentRow.addView(label);
        for (final IrAutoScan.Step step : recent) {
            Button chip = new Button(this);
            chip.setAllCaps(false);
            chip.setBackgroundResource(R.drawable.bg_pill_blue);
            chip.setTextColor(0xFF79B8FF);
            chip.setTextSize(10.5f);
            chip.setTypeface(null, android.graphics.Typeface.BOLD);
            chip.setText(IrAutoScan.shortLabel(step));
            chip.setMinWidth(0);
            chip.setMinHeight(0);
            chip.setPadding((int) (10 * dp), 0, (int) (10 * dp), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, (int) (30 * dp));
            lp.rightMargin = (int) (6 * dp);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(v -> showAutoScanMatches(step));
            autoScanRecentRow.addView(chip);
        }
    }

    /**
     * Confirms a numbered step. When several maps send the identical Volume Up
     * burst the owner picks the one whose brand/model matches their TV.
     */
    private void showAutoScanMatches(final IrAutoScan.Step step) {
        if (step == null) return;
        pauseAutoScanSweep();
        if (step.maps.size() == 1) {
            confirmAutoScanMap(step, step.primary);
            return;
        }
        final IrProfile[] choices = step.maps.toArray(new IrProfile[0]);
        String[] items = new String[choices.length];
        for (int i = 0; i < choices.length; i++) {
            IrProfile p = choices[i];
            items[i] = IrBrowserFilter.brandOf(p) + " \u00B7 " + p.label
                    + "  (" + p.commands.size() + " keys)";
        }
        new AlertDialog.Builder(this)
                .setTitle("Map #" + step.number + " works \u2014 which TV is it?")
                .setMessage(step.maps.size() + " IR maps send the same Volume Up code. Pick the "
                        + "brand and model printed on your TV or remote; U-Mote saves all of that "
                        + "map's keys.")
                .setItems(items, (d, which) -> confirmAutoScanMap(step, choices[which]))
                .setNegativeButton("Back", null)
                .show();
    }

    private void confirmAutoScanMap(final IrAutoScan.Step step, final IrProfile profile) {
        if (profile == null) return;
        pauseAutoScanSweep();
        saveChosenProfile(profile);
        prefs.edit().putString(KEY_MODE, MODE_IR).apply();
        updateModeButton();
        updateIdleHint();
        if (autoScanDialog != null && autoScanDialog.isShowing()) {
            autoScanDialog.dismiss();
        }
        postStatus("\u2713 Auto-find #" + step.number + " confirmed \u2014 " + profile.label,
                COLOR_OK, false, null);
        new AlertDialog.Builder(this)
                .setTitle("Remote saved \u2014 map #" + step.number)
                .setMessage("The TV answered Volume Up from map #" + step.number + ":\n\n"
                        + profile.label + "\n"
                        + IrBrowserFilter.protocolSummaryBadge(profile) + "\n\n"
                        + "Every key in that map is now on the remote. Only Volume Up was sent "
                        + "during the scan, and no other code was guessed from it.")
                .setPositiveButton("Send VOLUME + again", (d, w) -> testVolumeFor(profile))
                .setNegativeButton("Done", null)
                .show();
    }

    /** Profile-driven sheet for extra IR keys + quick toggle for the secondary control deck. */
    private void showMoreKeys() {
        final float dp = getResources().getDisplayMetrics().density;
        final IrProfile profile = currentIrProfile();
        final List<String> actions = (!IrCodeDatabase.isNoProfile(profile) && irAvailable())
                ? RemoteActions.moreKeysFor(profile)
                : new ArrayList<>();

        if (actions.isEmpty()) {
            View sec = findViewById(R.id.panelSecondaryControls);
            if (sec != null) {
                boolean nowVisible = sec.getVisibility() != View.VISIBLE;
                sec.setVisibility(nowVisible ? View.VISIBLE : View.GONE);
                Toast.makeText(this,
                        nowVisible
                                ? "Showing Media, Colour, App & Keyboard controls below"
                                : "Hidden secondary controls",
                        Toast.LENGTH_SHORT).show();
                if (nowVisible) {
                    View scroll = findViewById(R.id.rootScroll);
                    if (scroll instanceof android.widget.ScrollView) {
                        scroll.post(() -> ((android.widget.ScrollView) scroll).smoothScrollTo(0, sec.getTop()));
                    }
                }
            }
            return;
        }

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * dp);
        layout.setPadding(pad, pad, pad, pad);

        TextView headerTitle = new TextView(this);
        headerTitle.setText("More keys \u00B7 " + profile.label);
        headerTitle.setTextColor(0xFFF2F4F8);
        headerTitle.setTextSize(20f);
        headerTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        layout.addView(headerTitle);

        TextView headerSub = new TextView(this);
        headerSub.setText("Tap any key to send via IR, or long-press to inspect its waveform");
        headerSub.setTextColor(0xFF9AA6B5);
        headerSub.setTextSize(12f);
        headerSub.setPadding(0, (int) (2 * dp), 0, (int) (10 * dp));
        layout.addView(headerSub);

        Button toggleDeckBtn = new Button(this);
        toggleDeckBtn.setBackgroundResource(R.drawable.btn_find_tv_hero);
        toggleDeckBtn.setText("TOGGLE ON-SCREEN MEDIA & COLOUR DECK");
        toggleDeckBtn.setTextColor(0xFF79B8FF);
        toggleDeckBtn.setTextSize(11f);
        toggleDeckBtn.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams deckLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (38 * dp));
        deckLp.bottomMargin = (int) (10 * dp);
        toggleDeckBtn.setLayoutParams(deckLp);
        layout.addView(toggleDeckBtn);

        List<String> titles = new ArrayList<>();
        List<String> subtitles = new ArrayList<>();
        for (String action : actions) {
            titles.add(RemoteActions.label(profile, action));
            subtitles.add(RemoteActions.detail(profile, action));
        }
        final ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight((int) (6 * dp));
        list.setAdapter(new TwoLineAdapter(titles, subtitles));
        layout.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (int) (360 * dp)));

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(layout)
                .setNegativeButton("Close", null)
                .create();
        toggleDeckBtn.setOnClickListener(v -> {
            dialog.dismiss();
            View sec = findViewById(R.id.panelSecondaryControls);
            if (sec != null) {
                boolean nowVisible = sec.getVisibility() != View.VISIBLE;
                sec.setVisibility(nowVisible ? View.VISIBLE : View.GONE);
            }
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            tapFeedback(view);
            String action = actions.get(position);
            sendIrAction(action);
            Toast.makeText(this, RemoteActions.label(profile, action) + " \u2192 " + profile.label,
                    Toast.LENGTH_SHORT).show();
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            String action = actions.get(position);
            new AlertDialog.Builder(this)
                    .setTitle("IR Key Waveform Inspector")
                    .setMessage(IrBrowserFilter.inspectKeyWaveform(profile, action))
                    .setPositiveButton("Send IR Key", (d, w) -> sendIrAction(action))
                    .setNegativeButton("Close", null)
                    .show();
            return true;
        });
        styleDarkDialog(dialog);
        dialog.show();
    }

    private void showAbout() {
        int captured = 0;
        int sourced = 0;
        for (IrProfile p : IrCodeDatabase.all()) {
            if (p.status == IrProfile.Status.CAPTURED_IMPLEMENTED_TESTED) captured++;
            if (p.status == IrProfile.Status.SOURCED_IMPLEMENTED_TESTED) sourced++;
        }
        int universal = IrCodeDatabase.universal().size();
        String message = "U-Mote v" + BuildConfig.VERSION_NAME + "\n\n"
                + "One remote for every TV. Infrared is the primary path: no Wi-Fi, account or "
                + "pairing is needed. Android TV, Fire TV, Roku and Vestel-built TVs also work over Wi-Fi.\n\n"
                + captured + " curated capture-based, " + sourced + " curated database-sourced, and "
                + universal + " Flipper-IRDB community remote maps. No brand is selected for you. "
                + "The setup test sends Volume Up only; Power is never used for setup.\n\n"
                + "IR is one-way. A successful send only proves Android accepted the pattern; "
                + "the TV is the final judge. No physical TV verification is claimed.\n\n"
                + "Sources: named manufacturer protocol documents, Flipper-IRDB (CC0-1.0), "
                + "and the LIRC remotes database. Details are in docs/REMOTES.md.";
        new AlertDialog.Builder(this)
                .setTitle("About U-Mote")
                .setMessage(message)
                .setPositiveButton("Website", (d, w) -> openUrl("https://u-mote.vercel.app"))
                .setNeutralButton("GitHub", (d, w) -> openUrl("https://github.com/DLinacre/u-mote"))
                .setNegativeButton("Close", null)
                .show();
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show();
        }
    }

    /** Simple two-line list adapter used by the remote picker and extra-key sheet. */
    private final class TwoLineAdapter extends android.widget.BaseAdapter {
        private final List<String> titles;
        private final List<String> subtitles;

        TwoLineAdapter(List<String> titles, List<String> subtitles) {
            this.titles = titles;
            this.subtitles = subtitles;
        }

        @Override
        public int getCount() {
            return titles.size();
        }

        @Override
        public Object getItem(int position) {
            return titles.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, android.view.ViewGroup parent) {
            final float dp = getResources().getDisplayMetrics().density;
            LinearLayout card;
            TextView title;
            TextView subtitle;
            if (convertView instanceof LinearLayout && convertView.getTag() instanceof TextView[]) {
                card = (LinearLayout) convertView;
                TextView[] refs = (TextView[]) convertView.getTag();
                title = refs[0];
                subtitle = refs[1];
            } else {
                card = new LinearLayout(MainActivity.this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(android.view.Gravity.CENTER_VERTICAL);
                card.setBackgroundResource(R.drawable.bg_status_card);
                int hPad = (int) (14 * dp);
                int vPad = (int) (11 * dp);
                card.setPadding(hPad, vPad, hPad, vPad);

                LinearLayout textCol = new LinearLayout(MainActivity.this);
                textCol.setOrientation(LinearLayout.VERTICAL);

                title = new TextView(MainActivity.this);
                title.setTextColor(0xFFF2F4F8);
                title.setTextSize(15f);
                title.setTypeface(null, android.graphics.Typeface.BOLD);
                textCol.addView(title);

                subtitle = new TextView(MainActivity.this);
                subtitle.setTextColor(0xFF9AA6B5);
                subtitle.setTextSize(11.5f);
                subtitle.setPadding(0, (int) (2 * dp), 0, 0);
                textCol.addView(subtitle);

                card.addView(textCol, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                TextView chevron = new TextView(MainActivity.this);
                chevron.setText("\u203A");
                chevron.setTextColor(0xFF9AA6B5);
                chevron.setTextSize(20f);
                chevron.setPadding((int) (8 * dp), 0, 0, 0);
                card.addView(chevron);

                card.setTag(new TextView[]{title, subtitle});
            }
            title.setText(titles.get(position));
            subtitle.setText(subtitles.get(position));
            return card;
        }
    }

    // ---------------- diagnostics ----------------

    private void showDiagnostics() {
        IrProfile p = currentIrProfile();
        StringBuilder sb = new StringBuilder(1024);
        sb.append("— IR hardware (detected now) —\n").append(irTx.capabilities().report());
        sb.append("\n— Selected remote —\n").append(p.label).append('\n');
        sb.append("Evidence: ").append(p.status.label()).append('\n');
        String source = p.source;
        int url = source.indexOf("http");
        if (url > 0) source = source.substring(0, url);
        int separator = source.indexOf(" | ");
        if (separator > 0) source = source.substring(0, separator);
        sb.append("Source: ").append(source.trim()).append('\n');
        sb.append("Protocol: ").append(IrProtocols.protocolName(p))
                .append(p.commandProtocols.isEmpty() ? "" : " (+ per-key overrides)")
                .append(" · carrier ").append(p.carrier).append(" Hz\n");
        int captured = 0;
        for (String action : p.commands.keySet()) {
            if (p.evidenceFor(action).contains("capture")) captured++;
        }
        sb.append("Keys mapped: ").append(p.commands.size())
                .append(" (").append(captured).append(" from hardware capture, ")
                .append(p.commands.size() - captured).append(" from named remote databases, ")
                .append("all encoder-tested, none physically tested for U-Mote)\n");
        sb.append("Custom/address bytes: 0x").append(RemoteActions.hex(p.address));
        for (Integer override : new java.util.LinkedHashSet<>(p.commandAddresses.values())) {
            sb.append(", 0x").append(RemoteActions.hex(override));
        }
        sb.append('\n');
        sb.append("Automatic search: ")
                .append(p.isSafeSearchCandidate() ? "Volume Up only" : "not eligible")
                .append('\n');
        sb.append("Mode: ").append(currentMode().toUpperCase(Locale.US))
                .append(isWifiActive() ? " · Wi-Fi linked (" + connectedKind + ")" : " · Wi-Fi not linked")
                .append(" · Layout: ").append(currentLayoutMode.title).append('\n');
        sb.append("Local Network Permission (API 37): ")
                .append(hasLocalNetworkAccess() ? "GRANTED" : "NOT GRANTED (IR unaffected)").append('\n');
        sb.append("Keystore Key Protection: ")
                .append(certStore != null && certStore.isKeystoreMigrated()
                        ? "AndroidKeyStore AES-256-GCM active (no plaintext key on disk)"
                        : "Initialised on demand").append('\n');
        if (isWifiActive()) {
            NetworkController.Capabilities caps = activeCapabilities();
            sb.append("\n— Active Network Controller —\n")
                    .append(caps.displayName).append(" (").append(caps.protocolId).append(")\n")
                    .append("Discovery: ").append(caps.discoveryMethod.description).append('\n')
                    .append("Auth: ").append(caps.pairingModel.description).append('\n')
                    .append("Capabilities: keys=").append(caps.supportedActions.size())
                    .append(", text=").append(caps.textInput)
                    .append(", apps=").append(caps.appLaunch)
                    .append(", pointerTouchpad=").append(caps.pointerTouchpad).append('\n');
        }
        sb.append("\n— What Android last said —\n")
                .append(irTx.lastResult()).append(": ").append(irTx.lastDetail()).append('\n');
        sb.append("\nHonest limit: a successful send only proves Android accepted the frame. "
                + "No app can ask the TV whether it understood — the TV is the final judge. "
                + "If VOLUME + did nothing, use REMOTES or FIND MY TV to try another code set.");
        String redactedReport = DiagnosticsBuilder.redactSecrets(sb.toString());
        new AlertDialog.Builder(this)
                .setTitle("U-Mote Diagnostics")
                .setMessage(redactedReport)
                .setPositiveButton("Send VOLUME + test", (d, w) -> testCurrentVolume())
                .setNeutralButton("More keys", (d, w) -> showMoreKeys())
                .setNegativeButton("Close", null)
                .show();
    }


    // ---------------- update check ----------------

    private void checkForUpdates(boolean userInitiated) {
        UpdateChecker.check(BuildConfig.VERSION_CODE, (status, info) -> {
            if (status == UpdateChecker.STATUS_AVAILABLE) {
                if (!userInitiated && info != null
                        && prefs.getInt(KEY_UPDATE_DISMISSED, 0) >= info.versionCode) {
                    return; // already declined this release
                }
                showUpdateDialog(info);
            } else if (userInitiated) {
                if (status == UpdateChecker.STATUS_UP_TO_DATE) {
                    Toast.makeText(this, "You're on the latest version (v" + BuildConfig.VERSION_NAME + ")",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "Couldn't check for updates (offline?)", Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void showUpdateDialog(UpdateChecker.Info info) {
        final String name = info.versionName == null || info.versionName.isEmpty()
                ? String.valueOf(info.versionCode) : info.versionName;
        String notes = info.notes == null || info.notes.isEmpty() ? "" : info.notes + "\n\n";
        final String integrity;
        if (info.hasPublishedDigest()) {
            integrity = "The download is verified against the release's published SHA-256 ("
                    + UpdateIntegrity.shortDigest(info.sha256) + ") before anything is installed.";
        } else if (UpdateIntegrity.isUnusableDigest(info.sha256)) {
            integrity = "This release publishes a SHA-256 that this build cannot read ("
                    + UpdateIntegrity.shortDigest(info.sha256) + "), so the update will stop rather "
                    + "than install unverified — get it from the release page instead.";
        } else {
            integrity = "This release does not publish a SHA-256; Android's package signature check still applies.";
        }
        new AlertDialog.Builder(this)
                .setTitle("Update available — v" + name)
                .setMessage("You're on v" + BuildConfig.VERSION_NAME + ".\n\n" + notes
                        + "Tap Update Now to download and install directly from U-Mote's private cache — "
                        + "it updates in-place, keeps all your saved TVs & pairings, and leaves zero APK files in your Downloads folder.\n\n"
                        + integrity)
                .setPositiveButton("Update Now", (d, w) -> {
                    prefs.edit().putInt(KEY_UPDATE_DISMISSED, info.versionCode).apply();
                    String url = info.downloadUrl != null ? info.downloadUrl : UpdateChecker.APK_FALLBACK_URL;
                    pendingUpdateUrl = url;
                    InAppUpdater.downloadAndInstall(this, url, name, info.sha256);
                })
                .setNegativeButton("Later", (d, w) ->
                        prefs.edit().putInt(KEY_UPDATE_DISMISSED, info.versionCode).apply())
                .show();
    }

    // ---------------- AndroidTvClient.Listener ----------------

    @Override
    public void onConnected() {
        // called on the main thread
        String mac = atvClient.getMacAddress();
        if (mac != null) {
            prefs.edit().putString(KEY_MAC, mac).apply();
        }
        if (MODE_IR.equals(currentMode())) {
            prefs.edit().putString(KEY_MODE, MODE_AUTO).apply();
        }
        updateModeButton();
        String host = connectedHost != null ? connectedHost : prefs.getString(KEY_HOST, "?");
        deviceLine1.setText("Android TV");
        deviceLine2.setText(host + "  •  linked");
        statusText.setText("✓ Connected to Android TV");
        btnConnect.setText("RECONNECT");
        if (btnScan != null) {
            btnScan.setText("PAIRED");
        }
        updateReadyBadge("READY", COLOR_OK);
        tintDot(COLOR_OK);
        deviceLine1.setTag("atv");
        refreshIrKeyAvailability();
    }

    @Override
    public void onDisconnected(String reason) {
        ui.post(() -> {
            if ("Disconnected".equals(reason)) {
                tintDot(COLOR_IDLE);
                statusText.setText("Not connected");
                deviceLine2.setText("Tap SCAN or enter your TV's IP");
                refreshIrKeyAvailability();
                return;
            }
            tintDot(COLOR_BAD);
            deviceLine2.setText(reason);
            statusText.setText(reason.contains("Cannot reach")
                    ? reason + " — tap LINK TV to pair (Android TV)"
                    : reason);
        });
    }

    @Override
    public void onPairingCodeRequested() {
        showPairingCodeDialog();
    }

    @Override
    public void onPairingSucceeded() {
        dismissPairingDialog();
        String host = pendingPairingHost;
        persistDevice(host, "atv", null);
        connectedHost = host;
        connectedKind = "atv";
        Toast.makeText(this, "TV linked! Connecting…", Toast.LENGTH_SHORT).show();
        statusText.setText("✓ TV linked — connecting…");
        atvClient.connect(host);
    }

    @Override
    public void onPairingFailed(String reason) {
        dismissPairingDialog();
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show();
        statusText.setText("Link failed: " + reason);
        tintDot(COLOR_BAD);
    }
}
