package com.islandblock.superisland;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.astraisland.sdk.BuiltinSymbol;
import com.astraisland.sdk.EndReason;
import com.astraisland.sdk.IslandActivity;
import com.astraisland.sdk.IslandResult;

import java.nio.charset.StandardCharsets;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 把小米系统事件转成星河岛 SDK 内容，并管理仅 3 条的显示名额与 SDK 重连。
 */
final class BridgeEngine {
    static final String PREF_CLOSE_ON_HEADSET = "close_island_on_headphone";
    static final String PREF_PREFER_NATIVE = "native_island_priority";
    static final String PREF_THIRD_PARTY_APPS = "third_party_island_apps";
    static final String PREF_SYSTEM_APPS_DISABLED = "system_island_disabled_apps";
    static final String PREF_EVENT_ACCESS = "event_access_enabled";
    static final String PREF_EVENT_NOTIFICATIONS = "event_notifications";
    static final String PREF_EVENT_CALL = "event_calls";
    static final String PREF_EVENT_CLOCK = "event_clocks";
    static final String PREF_EVENT_RECORDING = "event_recording";
    static final String PREF_EVENT_SCREEN_RECORDING = "event_screen_recording";
    static final String PREF_EVENT_POWER = "event_power";
    static final String PREF_EVENT_AUDIO = "event_audio";
    static final String PREF_EVENT_SWITCHES = "event_switches";
    private static final long BLUETOOTH_NOTIFY_SHOW_MS = 1500L;
    private static final long BLUETOOTH_CONNECT_SUPPRESS_MS = 15000L;

    interface Listener {
        void requestActiveResync();
        void cancelNotification(String pkg, String key);
    }

    private static final String TAG = "BridgeEngine";
    private static final int MAX_ACTIVE = 3;

    private final Context app;
    private final Context launchContext;
    private final SharedPreferences prefs;
    private final Listener listener;
    private final ExecutorService io;
    private final Handler main;
    private final IslandHost host;

    private final Map<String, Item> desired = new HashMap<>();
    private final Map<String, Item> active = new HashMap<>();
    private final Set<String> ending = new HashSet<>();
    private final Map<String, Object> endingTokens = new HashMap<>();
    private final Map<String, Object> removalTokens = new HashMap<>();
    private final Set<String> recordingNotificationIds = new HashSet<>();
    private final Map<String, TravelState> travelStates = new HashMap<>();
    private final Set<String> bluetoothCardIds = new HashSet<>();
    private final Set<String> bluetoothAutoClosed = new HashSet<>();
    private final Map<String, Object> bluetoothTimerTokens = new HashMap<>();
    private long bluetoothSuppressUntilUptime;
    private boolean ready;
    private boolean destroyed;
    private boolean micActive;
    private int screenRecorderState;
    private long screenRecorderStartedAt;
    private PendingIntent screenRecorderStopServiceIntent;
    private PendingIntent screenRecorderSwitchIntent;
    private PendingIntent screenRecorderCloseIntent;
    private PendingIntent screenRecorderFolderIntent;
    private PendingIntent screenRecorderSettingsIntent;
    private long seqCounter;

    private static final class Item {
        final String id;
        final CardFactory.Built built;
        final long seq;
        final String pkg;
        final CardFactory.Kind kind;
        final int detailScore;
        final String prefKey;

        Item(String id, CardFactory.Built built, long seq, String pkg,
             CardFactory.Kind kind, int detailScore, String prefKey) {
            this.id = id;
            this.built = built;
            this.seq = seq;
            this.pkg = pkg;
            this.kind = kind;
            this.detailScore = detailScore;
            this.prefKey = prefKey;
        }
    }

    private static final class TravelState {
        final String id;
        final NotificationInfo info;
        final long departAt;
        final long closeAt;
        final Object timerToken = new Object();
        boolean departureHandled;
        boolean sourceRemoved;

        TravelState(String id, NotificationInfo info, long departAt, long closeAt) {
            this.id = id;
            this.info = info;
            this.departAt = departAt;
            this.closeAt = closeAt;
        }
    }

    BridgeEngine(Context context, Listener listener) {
        this(context, context, listener);
    }

    BridgeEngine(Context context, Context launchContext, Listener listener) {
        app = context.getApplicationContext();
        this.launchContext = launchContext;
        BridgeLog.init(app);
        this.listener = listener;
        prefs = app.getSharedPreferences("superisland", Context.MODE_PRIVATE);
        io = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "StarBridgeSDK");
            t.setDaemon(true);
            return t;
        });
        main = new Handler(Looper.getMainLooper());

        host = new StarIslandHost(app);

        host.setCallback(new IslandHost.Callback() {
            @Override
            public void onStateChanged(boolean nowReady) {
                BridgeStatus.sdkState = nowReady ? "READY" : "NOT_READY";
                BridgeLog.i("host state=" + BridgeStatus.sdkState);
                runIo(() -> onHostState(nowReady));
                if (nowReady) {
                    main.post(() -> {
                        if (listener != null) listener.requestActiveResync();
                    });
                }
            }

            @Override
            public void onAction(String activityId, String actionId) {
                BridgeLog.i("SDK action id=" + activityId + " action=" + actionId);
                runIo(() -> handleActionInternal(activityId, actionId));
            }

            @Override
            public void onEnded(String activityId, EndReason reason) {
                BridgeLog.i("SDK ended id=" + activityId + " reason=" + reason);
                runIo(() -> handleEndedInternal(activityId, reason));
            }

            @Override
            public void onDismissed(String activityId) {
                BridgeLog.i("SDK dismissed id=" + activityId);
            }

            @Override
            public void onExpanded(String activityId) {
                BridgeLog.i("SDK expanded id=" + activityId);
            }

            @Override
            public void onCollapsed(String activityId) {
                BridgeLog.i("SDK collapsed id=" + activityId);
            }

        });
        try {
            host.connect();
        } catch (Throwable t) {
            BridgeLog.e("island host connect failed", t);
        }
        BridgeStatus.engineRunning = true;
        BridgeLog.i("engine created host=" + host.getClass().getSimpleName()
                + " installed=" + host.isHostInstalled());
    }

    private void runIo(Runnable task) {
        if (destroyed) return;
        try {
            io.execute(() -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    BridgeLog.e("engine task failed", t);
                }
            });
        } catch (Throwable t) {
            BridgeLog.e("io submit failed", t);
        }
    }

    void onNativeIslandVisibilityChanged() {
        runIo(this::reconcile);
    }

    void requestReconcile() {
        runIo(this::reconcile);
    }

    private boolean eventAccessEnabled() {
        return prefs.getBoolean(PREF_EVENT_ACCESS, true);
    }

    private void onHostState(boolean nowReady) {
        if (nowReady) {
            // 星河岛重启后旧内容不保证还在，以当前 desired 和通知重同步为准。
            active.clear();
            clearEndingState();
        } else {
            active.clear();
            clearEndingState();
        }
        ready = nowReady;
        if (nowReady) reconcile();
    }

    void postNotification(NotificationInfo info) {
        if (info == null) return;
        runIo(() -> handleNotificationInternal(info));
    }

    void handleActiveNotifications(List<NotificationInfo> infos) {
        if (infos == null || infos.isEmpty()) return;
        List<NotificationInfo> copy = new ArrayList<>(infos);
        runIo(() -> {
            for (NotificationInfo info : copy) handleNotificationInternal(info);
        });
    }

    void postNotificationRemoved(String pkg, String key) {
        runIo(() -> {
            if (pkg == null || key == null) return;
            String id = idForNotification(pkg, key);
            scheduleNotificationRemoval(id, pkg, key);
        });
    }

    /**
     * 通话通知从“响铃”切到“通话中”时，小米会先移除旧通知、紧接着用同一个 key
     * 重新发布新通知。先等一小会儿，如果同一通知立刻回来就不结束卡片，避免
     * 来回结束/重挂导致通话卡消失。
     */
    private void scheduleNotificationRemoval(String id, String pkg, String key) {
        Object old = removalTokens.remove(id);
        if (old != null) main.removeCallbacksAndMessages(old);
        Object token = new Object();
        removalTokens.put(id, token);
        main.postAtTime(() -> runIo(() -> applyNotificationRemoval(id, pkg, key, token)),
                token, SystemClock.uptimeMillis() + 300L);
    }

    private void cancelPendingRemoval(String id) {
        Object token = removalTokens.remove(id);
        if (token != null) main.removeCallbacksAndMessages(token);
    }

    private void applyNotificationRemoval(String id, String pkg, String key, Object token) {
        if (removalTokens.get(id) != token) return;
        removalTokens.remove(id);
        BridgeLog.i("notification removed id=" + id + " pkg=" + pkg);
        if (isBluetoothPackage(pkg)) {
            Object timer = bluetoothTimerTokens.remove(id);
            if (timer != null) main.removeCallbacksAndMessages(timer);
            bluetoothCardIds.remove(id);
            bluetoothAutoClosed.remove(id);
        }
        TravelState travel = travelStates.get(id);
        if (travel != null) {
            // 上车后的展示由我们自己的计时器接管；源通知提前消失时不要让岛卡立刻消失。
            travel.sourceRemoved = true;
            BridgeLog.i("source train notification removed; keeping travel card id=" + id);
            return;
        }
        clearTravelState(id);
        desired.remove(id);
        if (recordingNotificationIds.remove(id)) refreshVoiceStateInternal();
        Item activeItem = active.get(id);
        if (activeItem != null) {
            endActive(id, false);
        }
        reconcile();
    }

    void showState(String id, String title, String subtitle, BuiltinSymbol symbol,
                   int rank, long dismissAfterMillis, String prefKey) {
        runIo(() -> showStateInternal(id, title, subtitle, symbol, rank,
                dismissAfterMillis, prefKey));
    }

    void hideState(String id) {
        runIo(() -> hideStateInternal(id));
    }

    /**
     * 屏幕录制进程直接上报的状态。待开始和录制中都会接管为星流岛卡片；
     * 不依赖通知栏，因此可以替代原生录屏悬浮窗。
     */
    void setScreenRecordingState(int state, long startedAtMillis,
                                 PendingIntent stopService,
                                 PendingIntent switchControl,
                                 PendingIntent closeControl,
                                 PendingIntent folderControl,
                                 PendingIntent settingsControl) {
        final int requestedState = state;
        runIo(() -> {
            int targetState = requestedState;
            if (targetState <= ScreenRecorderIsland.STATE_IDLE) {
                if (screenRecorderState == ScreenRecorderIsland.STATE_IDLE) return;
                screenRecorderState = ScreenRecorderIsland.STATE_IDLE;
                screenRecorderStartedAt = 0L;
                screenRecorderStopServiceIntent = null;
                screenRecorderSwitchIntent = null;
                screenRecorderCloseIntent = null;
                screenRecorderFolderIntent = null;
                screenRecorderSettingsIntent = null;
                hideStateInternal(ScreenRecorderIsland.CARD_ID);
                refreshVoiceStateInternal();
                BridgeLog.i("screen recording island stopped");
                return;
            }
            if (targetState > ScreenRecorderIsland.STATE_RECORDING) {
                targetState = ScreenRecorderIsland.STATE_RECORDING;
            }
            long started = targetState == ScreenRecorderIsland.STATE_RECORDING
                    ? (startedAtMillis > 0L ? startedAtMillis : System.currentTimeMillis())
                    : 0L;
            boolean same = screenRecorderState == targetState
                    && screenRecorderStartedAt == started
                    && (screenRecorderStopServiceIntent != null) == (stopService != null)
                    && (screenRecorderSwitchIntent != null) == (switchControl != null)
                    && (screenRecorderCloseIntent != null) == (closeControl != null)
                    && (screenRecorderFolderIntent != null) == (folderControl != null)
                    && (screenRecorderSettingsIntent != null) == (settingsControl != null);
            if (same) return;

            boolean wasActive = screenRecorderState != ScreenRecorderIsland.STATE_IDLE;
            screenRecorderState = targetState;
            screenRecorderStartedAt = started;
            screenRecorderStopServiceIntent = stopService;
            screenRecorderSwitchIntent = switchControl;
            screenRecorderCloseIntent = closeControl;
            screenRecorderFolderIntent = folderControl;
            screenRecorderSettingsIntent = settingsControl;
            if (!wasActive) removeScreenRecorderNotificationCardsInternal();

            CardFactory.Built built;
            if (targetState == ScreenRecorderIsland.STATE_RECORDING) {
                PendingIntent stop = stopService != null ? stopService : switchControl;
                built = CardFactory.buildScreenRecording(app, started, stop,
                        folderControl, settingsControl, closeControl);
                if (built != null) {
                    BridgeLog.i("event kind=RECORDING id=" + ScreenRecorderIsland.CARD_ID
                            + " pkg=" + ScreenRecorderIsland.PACKAGE);
                    BridgeStatus.lastEvent = "RECORDING · 屏幕录制 · 正在录屏";
                }
            } else {
                built = CardFactory.buildScreenRecordingReady(app, switchControl,
                        folderControl, settingsControl, closeControl);
                if (built != null) {
                    BridgeLog.i("screen recorder island ready");
                    BridgeStatus.lastEvent = "SCREEN_RECORDER · 屏幕录制 · 待开始";
                }
            }
            if (built != null) {
                putDesired(ScreenRecorderIsland.CARD_ID, built, null, null, 0,
                        PREF_EVENT_SCREEN_RECORDING);
            }
            refreshVoiceStateInternal();
        });
    }

    private void removeScreenRecorderNotificationCardsInternal() {
        List<String> removeIds = new ArrayList<>();
        for (Map.Entry<String, Item> entry : desired.entrySet()) {
            Item item = entry.getValue();
            if (item.pkg != null && ScreenRecorderIsland.PACKAGE.equals(item.pkg)) {
                removeIds.add(entry.getKey());
            }
        }
        if (removeIds.isEmpty()) return;
        for (String id : removeIds) {
            desired.remove(id);
            recordingNotificationIds.remove(id);
            if (active.containsKey(id)) endActive(id, false);
        }
        reconcile();
    }

    private void showStateInternal(String id, String title, String subtitle,
                                   BuiltinSymbol symbol, int rank, long dismissAfterMillis,
                                   String prefKey) {
        if (!eventAccessEnabled()
                || (prefKey != null && !prefs.getBoolean(prefKey, true))) {
            hideStateInternal(id);
            return;
        }
        if ("state:voice".equals(id) && hasRecordingNotificationInternal()) {
            hideStateInternal(id);
            return;
        }
        CardFactory.Built built;
        try {
            built = CardFactory.buildState(id, title, subtitle, symbol,
                    rank, dismissAfterMillis, true);
        } catch (Throwable t) {
            BridgeLog.e("showState build failed " + id, t);
            return;
        }
        putDesired(id, built, null, null, 0, prefKey);
    }

    private void hideStateInternal(String id) {
        desired.remove(id);
        if (active.containsKey(id)) endActive(id, false);
        reconcile();
    }

    /**
     * 手电筒常驻卡：开启期间显示 ToggleButton，关闭时结束。
     * 不复用 showState 的短时 dismissAfterMillis，因为开关需要一直可见到关闭为止。
     */
    void showTorchCard(PendingIntent toggleIntent) {
        runIo(() -> {
            if (!eventAccessEnabled()
                    || !prefs.getBoolean(PREF_EVENT_SWITCHES, true)) {
                hideStateInternal("state:torch");
                return;
            }
            CardFactory.Built built;
            try {
                built = CardFactory.buildTorch(app, toggleIntent);
            } catch (Throwable t) {
                BridgeLog.e("build torch card failed", t);
                return;
            }
            if (built == null) return;
            BridgeLog.i("event kind=TORCH id=state:torch");
            BridgeStatus.lastEvent = "TORCH · 手电筒 · 使用中";
            putDesired("state:torch", built, null, null, 0, PREF_EVENT_SWITCHES);
        });
    }

    void hideTorchCard() {
        runIo(() -> hideStateInternal("state:torch"));
    }

    /**
     * 麦克风状态回调。录音/录屏通知卡已经存在时不重复显示“语音服务”卡。
     */
    void setMicActive(boolean active) {
        runIo(() -> {
            micActive = active;
            refreshVoiceStateInternal();
        });
    }

    private boolean hasRecordingNotificationInternal() {
        for (String id : recordingNotificationIds) {
            Item item = desired.get(id);
            if (item != null
                    && (item.prefKey == null || prefs.getBoolean(item.prefKey, true))) {
                return true;
            }
        }
        if (screenRecorderState == ScreenRecorderIsland.STATE_RECORDING) {
            Item direct = desired.get(ScreenRecorderIsland.CARD_ID);
            if (direct != null
                    && (direct.prefKey == null || prefs.getBoolean(direct.prefKey, true))) {
                return true;
            }
        }
        return false;
    }

    private void refreshVoiceStateInternal() {
        if (micActive && !hasRecordingNotificationInternal()) {
            showStateInternal("state:voice", "语音服务", "麦克风正在使用",
                    BuiltinSymbol.MESSAGE, 60, 0, "bridge_voice");
        } else {
            hideStateInternal("state:voice");
        }
    }

    private void handleNotificationInternal(NotificationInfo info) {
        String pkg = info.pkg;
        if (pkg == null) return;
        if (pkg.equals(app.getPackageName()) || pkg.equals("com.astraflow.tool")) return;
        if ("com.android.systemui".equals(pkg) || "miui.systemui.plugin".equals(pkg)) return;
        // 屏幕录制进程直接上报状态时，不再让同一录屏的常驻通知重复出卡；
        // 非 ongoing 的“录制完成”通知也不应当被当成正在录屏。
        if (ScreenRecorderIsland.PACKAGE.equals(pkg)
                && (screenRecorderState != ScreenRecorderIsland.STATE_IDLE
                || !info.ongoing)) {
            return;
        }
        if (!eventAccessEnabled()) return;

        // 系统应用默认全部上岛但可逐个关闭；第三方应用默认关闭，需逐个允许。
        boolean systemLike = IconCache.isSystemLike(app, pkg);
        if ((systemLike && isSystemAppDisabled(pkg))
                || (!systemLike && !isThirdPartyAllowed(pkg))) {
            discardPolicyRejectedNotification(idForNotification(pkg, info.key));
            return;
        }
        CardFactory.Kind kind;
        String categoryKey;
        if (isCall(info)) {
            kind = CardFactory.Kind.CALL;
            categoryKey = PREF_EVENT_CALL;
        } else if (isClock(info)) {
            kind = CardFactory.Kind.CLOCK;
            categoryKey = PREF_EVENT_CLOCK;
        } else if (isRecording(info)) {
            kind = CardFactory.Kind.RECORDING;
            categoryKey = isScreenRecording(info)
                    ? PREF_EVENT_SCREEN_RECORDING : PREF_EVENT_RECORDING;
        } else if (isPersonalAssistantTravel(info)) {
            kind = CardFactory.Kind.TRAVEL;
            categoryKey = "bridge_live_activities";
        } else if (info.hasFocusExtras) {
            kind = CardFactory.Kind.LIVE;
            categoryKey = "bridge_live_activities";
        } else {
            kind = CardFactory.Kind.GENERIC;
            categoryKey = PREF_EVENT_NOTIFICATIONS;
        }
        if (!prefs.getBoolean(categoryKey, true)) {
            discardPolicyRejectedNotification(idForNotification(pkg, info.key));
            return;
        }

        String id = idForNotification(pkg, info.key);
        boolean bluetoothCard = isBluetoothPackage(pkg)
                && (kind == CardFactory.Kind.LIVE || kind == CardFactory.Kind.GENERIC);
        if (bluetoothCard && prefs.getBoolean(PREF_CLOSE_ON_HEADSET, true)) {
            if (bluetoothAutoClosed.contains(id)) {
                BridgeLog.i("bluetooth connection card stays dismissed id=" + id);
                return;
            }
            if (SystemClock.uptimeMillis() < bluetoothSuppressUntilUptime) {
                BridgeLog.i("bluetooth connection card suppressed after headphone connect id=" + id);
                return;
            }
        }
        CardFactory.Built built;
        try {
            built = CardFactory.buildNotification(app, info, kind, id);
        } catch (Throwable t) {
            BridgeLog.e("build notification failed " + pkg, t);
            return;
        }
        if (built == null) {
            clearTravelState(id);
            return;
        }
        if (kind == CardFactory.Kind.TRAVEL
                && built.travelCloseAtMillis > 0
                && System.currentTimeMillis() >= built.travelCloseAtMillis) {
            dropExpiredTravel(info, id);
            return;
        }

        // 同一通知在极短时间内被移除又重发时，取消待处理的移除，直接更新现有卡片。
        cancelPendingRemoval(id);
        BridgeLog.i("event kind=" + kind + " id=" + id + " pkg=" + pkg);
        if (kind == CardFactory.Kind.RECORDING) {
            recordingNotificationIds.add(id);
            refreshVoiceStateInternal();
        } else if (recordingNotificationIds.remove(id)) {
            refreshVoiceStateInternal();
        }
        String title = built.summary != null ? built.summary
                : (info.title == null ? "" : info.title);
        if (title.length() > 60) title = title.substring(0, 60);
        BridgeStatus.lastEvent = kind + " · " + IconCache.label(app, pkg) + " · " + title;
        putDesired(id, built, pkg, kind, detailScore(info, kind), categoryKey);
        if (kind == CardFactory.Kind.TRAVEL) {
            updateTravelState(id, info, built);
        } else {
            // 同一通知以前可能是火车行程卡；现在被改成普通/实时卡时，
            // 必须撤掉旧行程计时器，否则它会在之后误删当前卡片或取消原通知。
            clearTravelState(id);
            if (bluetoothCard) {
                bluetoothCardIds.add(id);
                if (prefs.getBoolean(PREF_CLOSE_ON_HEADSET, true)) {
                    scheduleBluetoothAutoClose(id);
                }
            }
        }
    }

    private void discardPolicyRejectedNotification(String id) {
        clearTravelState(id);
        boolean wasRecording = recordingNotificationIds.remove(id);
        boolean hadDesired = desired.remove(id) != null;
        Item activeItem = active.get(id);
        if (activeItem != null) {
            endActive(id, false);
        }
        if (wasRecording) {
            refreshVoiceStateInternal();
        }
        if (hadDesired || activeItem != null) {
            reconcile();
        }
    }

    private void updateTravelState(String id, NotificationInfo info,
                                   CardFactory.Built built) {
        clearTravelState(id);
        if (built == null || built.travelDepartAtMillis <= 0L
                || built.travelCloseAtMillis <= built.travelDepartAtMillis) {
            return;
        }
        TravelState state = new TravelState(id, info,
                built.travelDepartAtMillis, built.travelCloseAtMillis);
        state.departureHandled = System.currentTimeMillis() >= state.departAt;
        travelStates.put(id, state);
        scheduleTravelTimer(state);
    }

    private static boolean isBluetoothPackage(String pkg) {
        return "com.xiaomi.bluetooth".equals(pkg)
                || "com.android.bluetooth".equals(pkg);
    }

    /**
     * 蓝牙/耳机连接成功时由系统界面广播触发：立即收起已经出现的连接卡，
     * 并在短时间内屏蔽同一应用后续的更新，避免连接成功提示持续留在岛上。
     */
    void onHeadphoneConnectionSucceeded() {
        runIo(() -> {
            if (!prefs.getBoolean(PREF_CLOSE_ON_HEADSET, true)) return;
            bluetoothSuppressUntilUptime = Math.max(
                    bluetoothSuppressUntilUptime,
                    SystemClock.uptimeMillis() + BLUETOOTH_CONNECT_SUPPRESS_MS);
            ArrayList<String> ids = new ArrayList<>(bluetoothCardIds);
            for (String id : ids) {
                hideBluetoothCard(id);
            }
            hideStateInternal("state:audio");
            reconcile();
            BridgeLog.i("headphone connected; bluetooth connection island closed");
        });
    }

    private void scheduleBluetoothAutoClose(String id) {
        if (bluetoothAutoClosed.contains(id)
                || bluetoothTimerTokens.containsKey(id)) {
            return;
        }
        Object token = new Object();
        bluetoothTimerTokens.put(id, token);
        main.postAtTime(() -> runIo(() -> onBluetoothAutoClose(id, token)), token,
                SystemClock.uptimeMillis() + BLUETOOTH_NOTIFY_SHOW_MS);
    }

    private void onBluetoothAutoClose(String id, Object token) {
        if (bluetoothTimerTokens.get(id) != token) return;
        bluetoothTimerTokens.remove(id);
        hideBluetoothCard(id);
        reconcile();
        BridgeLog.i("bluetooth connection island auto-closed id=" + id);
    }

    private void hideBluetoothCard(String id) {
        Object token = bluetoothTimerTokens.remove(id);
        if (token != null) main.removeCallbacksAndMessages(token);
        bluetoothAutoClosed.add(id);
        desired.remove(id);
        Item activeItem = active.get(id);
        if (activeItem != null) {
            endActive(id, false);
        }
    }

    private void clearTravelState(String id) {
        TravelState state = travelStates.remove(id);
        if (state != null) main.removeCallbacksAndMessages(state.timerToken);
    }

    private void scheduleTravelTimer(TravelState state) {
        main.removeCallbacksAndMessages(state.timerToken);
        long now = System.currentTimeMillis();
        long nextAt;
        if (state.closeAt > 0L && now >= state.closeAt) {
            nextAt = now;
        } else if (!state.departureHandled) {
            nextAt = state.departAt > now ? state.departAt : now;
        } else if (state.closeAt > now) {
            nextAt = state.closeAt;
        } else {
            nextAt = now;
        }
        long delay = Math.max(0L, nextAt - now);
        main.postAtTime(() -> runIo(() -> onTravelTimer(state.id, state)),
                state.timerToken, SystemClock.uptimeMillis() + delay);
    }

    private void onTravelTimer(String id, TravelState expected) {
        TravelState state = travelStates.get(id);
        if (state != expected) return;
        if (!eventAccessEnabled()
                || !prefs.getBoolean("bridge_live_activities", true)) {
            clearTravelState(id);
            return;
        }
        long now = System.currentTimeMillis();
        if (state.closeAt > 0L && now >= state.closeAt) {
            closeTravel(state);
            return;
        }
        if (!state.departureHandled) {
            if (now < state.departAt) {
                scheduleTravelTimer(state);
                return;
            }
            CardFactory.Built rebuilt = null;
            try {
                rebuilt = CardFactory.buildNotification(
                        app, state.info, CardFactory.Kind.TRAVEL, state.id);
            } catch (Throwable t) {
                BridgeLog.e("travel boarded rebuild failed", t);
            }
            if (rebuilt != null && rebuilt.travelCloseAtMillis > 0L
                    && System.currentTimeMillis() >= rebuilt.travelCloseAtMillis) {
                closeTravel(state);
                return;
            }
            if (rebuilt != null) {
                putDesired(state.id, rebuilt, state.info.pkg,
                        CardFactory.Kind.TRAVEL,
                        detailScore(state.info, CardFactory.Kind.TRAVEL),
                        "bridge_live_activities");
                BridgeLog.i("travel boarded id=" + state.id);
            } else {
                BridgeLog.e("travel boarded rebuild returned null", null);
            }
            state.departureHandled = true;
        }
        scheduleTravelTimer(state);
    }

    private void closeTravel(TravelState state) {
        if (travelStates.get(state.id) != state) return;
        travelStates.remove(state.id);
        main.removeCallbacksAndMessages(state.timerToken);
        desired.remove(state.id);
        Item activeItem = active.get(state.id);
        if (activeItem != null) {
            endActive(state.id, false);
        }
        reconcile();
        if (!state.sourceRemoved && listener != null) {
            try {
                listener.cancelNotification(state.info.pkg, state.info.key);
            } catch (Throwable t) {
                BridgeLog.e("cancel closed travel notification failed", t);
            }
        }
        BridgeLog.i("travel card auto-closed id=" + state.id);
    }

    private void dropExpiredTravel(NotificationInfo info, String id) {
        clearTravelState(id);
        desired.remove(id);
        Item activeItem = active.get(id);
        if (activeItem != null) {
            endActive(id, false);
        }
        reconcile();
        if (listener != null) {
            try {
                listener.cancelNotification(info.pkg, info.key);
            } catch (Throwable t) {
                BridgeLog.e("cancel expired travel notification failed", t);
            }
        }
        BridgeLog.i("travel already closed, dropped id=" + id);
    }

    private void putDesired(String id, CardFactory.Built built) {
        putDesired(id, built, null, null, 0, null);
    }

    private void putDesired(String id, CardFactory.Built built, String pkg,
                            CardFactory.Kind kind, int detailScore) {
        putDesired(id, built, pkg, kind, detailScore, null);
    }

    private void putDesired(String id, CardFactory.Built built, String pkg,
                            CardFactory.Kind kind, int detailScore, String prefKey) {
        Item old = desired.get(id);
        if (old != null
                && old.built.signature.equals(built.signature)
                && old.kind == kind
                && (old.pkg == null ? pkg == null : old.pkg.equals(pkg))
                && old.detailScore == detailScore
                && (old.prefKey == null ? prefKey == null : old.prefKey.equals(prefKey))) {
            return;
        }
        Item item = new Item(id, built, ++seqCounter, pkg, kind, detailScore, prefKey);
        desired.put(id, item);
        reconcile();
    }

    private void handleEndedInternal(String id, EndReason reason) {
        cancelEndingFallback(id);
        active.remove(id);
        boolean self = ending.remove(id);
        if (!self && ready) {
            desired.remove(id);
            TravelState travel = travelStates.get(id);
            if (travel != null) travel.departureHandled = true;
            if (recordingNotificationIds.remove(id)) refreshVoiceStateInternal();
        }
        if (ready) reconcile();
    }

    private void handleActionInternal(String activityId, String actionId) {
        Item item = desired.get(activityId);
        if (item == null) {
            BridgeLog.i("action for unknown item " + activityId);
            return;
        }
        PendingIntent intent = item.built.actions.get(actionId);
        if (intent == null) {
            BridgeLog.i("action missing id=" + activityId + " action=" + actionId);
            return;
        }
        try {
            sendPendingIntent(intent);
            BridgeLog.i("action sent id=" + activityId + " action=" + actionId);
        } catch (Throwable t) {
            BridgeLog.e("action send failed id=" + activityId, t);
        }
    }

    /**
     * 原通知的 RemoteViews 点击会带 NEW_TASK 并允许后台启动 Activity；
     * 这里从 SystemUI 后台代为发送，必须带上同样的启动选项，否则目标页会被后台启动限制拦住。
     */
    private void sendPendingIntent(PendingIntent intent) throws Exception {
        ActivityOptions options = ActivityOptions.makeBasic();
        try {
            Method launchFlags = ActivityOptions.class.getDeclaredMethod(
                    "setPendingIntentLaunchFlags", int.class);
            launchFlags.setAccessible(true);
            launchFlags.invoke(options, Intent.FLAG_ACTIVITY_NEW_TASK);
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                options.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
            } catch (Throwable ignored) {
            }
        }
        Intent fill = new Intent();
        fill.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        launchContext.startIntentSender(intent.getIntentSender(), fill, 0, 0, 0,
                options.toBundle());
    }

    private void reconcile() {
        if (!ready || destroyed) return;
        if (!eventAccessEnabled()) {
            for (String id : new ArrayList<>(active.keySet())) {
                endActive(id, true);
            }
            return;
        }

        List<Item> candidates = new ArrayList<>();
        for (Item item : desired.values()) {
            if (!ending.contains(item.id)) candidates.add(item);
        }
        // 同一应用可能同时有普通通知、实时活动和通话/计时/录音/行程等通知。
        // 每个应用只保留优先级最高、信息最完整的一张卡，避免同应用出现两个岛。
        // 被隐藏的卡仍留在 desired 中，当前卡消失后会自动恢复。
        Map<String, Item> bestCards = new HashMap<>();
        for (Item item : candidates) {
            if (item.pkg == null || item.kind == null) continue;
            Item current = bestCards.get(item.pkg);
            if (current == null || isBetterNotification(item, current)) {
                bestCards.put(item.pkg, item);
            }
        }
        List<Item> filtered = new ArrayList<>(candidates.size());
        for (Item item : candidates) {
            if (item.pkg != null && item.kind != null) {
                Item best = bestCards.get(item.pkg);
                if (best == null || !best.id.equals(item.id)) continue;
            }
            filtered.add(item);
        }
        candidates = filtered;
        Set<String> allowedThirdParty = prefs.getStringSet(
                PREF_THIRD_PARTY_APPS, Collections.emptySet());
        Set<String> disabledSystem = prefs.getStringSet(
                PREF_SYSTEM_APPS_DISABLED, Collections.emptySet());
        List<Item> policyFiltered = new ArrayList<>(candidates.size());
        for (Item item : candidates) {
            if (item.pkg != null && item.kind != null) {
                if (IconCache.isSystemLike(app, item.pkg)) {
                    if (disabledSystem != null && disabledSystem.contains(item.pkg)) {
                        continue;
                    }
                } else if (allowedThirdParty == null
                        || !allowedThirdParty.contains(item.pkg)) {
                    continue;
                }
            }
            policyFiltered.add(item);
        }
        candidates = policyFiltered;
        List<Item> preferenceFiltered = new ArrayList<>(candidates.size());
        for (Item item : candidates) {
            if (item.prefKey != null && !prefs.getBoolean(item.prefKey, true)) {
                continue;
            }
            preferenceFiltered.add(item);
        }
        candidates = preferenceFiltered;
        if (prefs.getBoolean(PREF_PREFER_NATIVE, false)) {
            boolean tracking = NativeIslandVisibility.isTrackingAvailable();
            boolean unknownVisible = tracking && NativeIslandVisibility.hasUnknownVisible();
            List<Item> filteredNative = new ArrayList<>(candidates.size());
            for (Item item : candidates) {
                if (item.kind != null) {
                    if (!tracking || unknownVisible) continue;
                    if (item.pkg != null
                            && NativeIslandVisibility.isPackageVisible(item.pkg)) {
                        continue;
                    }
                }
                filteredNative.add(item);
            }
            candidates = filteredNative;
        }
        Collections.sort(candidates, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                if (a.built.rank != b.built.rank) {
                    return Integer.compare(b.built.rank, a.built.rank);
                }
                return Long.compare(b.seq, a.seq);
            }
        });
        List<Item> top = new ArrayList<>();
        for (Item item : candidates) {
            if (top.size() >= MAX_ACTIVE) break;
            top.add(item);
        }
        Set<String> topIds = new HashSet<>();
        for (Item item : top) topIds.add(item.id);

        for (String id : new ArrayList<>(active.keySet())) {
            if (!topIds.contains(id)) {
                endActive(id, true);
            }
        }

        for (Item item : top) {
            if (ending.contains(item.id)) continue;
            Item current = active.get(item.id);
            if (current != null) {
                if (current.built.signature.equals(item.built.signature)) continue;
                pace();
                IslandResult result = safeUpdate(item.built);
                logResult("update", item.id, result);
                if (accepted(result)) {
                    active.put(item.id, item);
                } else if (result == IslandResult.NOT_CONNECTED) {
                    return;
                }
                continue;
            }
            if (active.size() >= MAX_ACTIVE) break;
            pace();
            IslandResult result = safeStart(item.built);
            logResult("start", item.id, result);
            if (accepted(result)) {
                active.put(item.id, item);
            } else if (result == IslandResult.QUOTA_EXCEEDED || result == IslandResult.NOT_CONNECTED) {
                break;
            } else if (result == IslandResult.RATE_LIMITED) {
                break;
            } else if (result == IslandResult.INVALID) {
                desired.remove(item.id);
                BridgeLog.e("invalid activity removed " + item.id, null);
            } else if (result == IslandResult.SOURCE_DISABLED) {
                BridgeStatus.lastResult = "星流关闭了本应用的外部内容";
            } else if (result == IslandResult.NO_PERMISSION) {
                BridgeStatus.lastResult = "缺少星流 SDK 权限声明";
            }
        }
    }

    private void endActive(String id, boolean keepDesired) {
        Item item = active.remove(id);
        if (item == null) return;
        if (!keepDesired) desired.remove(id);
        ending.add(id);
        scheduleEndingFallback(id);
        pace();
        IslandResult result = safeEnd(id);
        logResult("end", id, result);
        if (result != IslandResult.OK && result != IslandResult.IMAGE_REJECTED) {
            ending.remove(id);
            cancelEndingFallback(id);
            if (result == IslandResult.NOT_CONNECTED) {
                ready = false;
            }
        }
    }

    /**
     * 星河岛偶尔不会回调 onEnded（例如通知被同一 key 的通知快速替换时），
     * 不能让 ending 永久挡住同 id 的下一张卡。否则通话中卡片会彻底消失。
     */
    private void scheduleEndingFallback(String id) {
        cancelEndingFallback(id);
        Object token = new Object();
        endingTokens.put(id, token);
        main.postAtTime(() -> runIo(() -> {
            if (endingTokens.get(id) != token) return;
            endingTokens.remove(id);
            if (ending.remove(id)) {
                BridgeLog.i("ending timeout id=" + id);
                if (ready) reconcile();
            }
        }), token, SystemClock.uptimeMillis() + 1200L);
    }

    private void cancelEndingFallback(String id) {
        Object token = endingTokens.remove(id);
        if (token != null) main.removeCallbacksAndMessages(token);
    }

    private void clearEndingState() {
        for (Object token : endingTokens.values()) {
            main.removeCallbacksAndMessages(token);
        }
        endingTokens.clear();
        ending.clear();
    }

    private void pace() {
        try {
            Thread.sleep(120L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private IslandResult safeStart(CardFactory.Built built) {
        try {
            return host.start(built.activity, built.rank);
        } catch (Throwable t) {
            BridgeLog.e("sdk start error", t);
            return IslandResult.INVALID;
        }
    }

    private IslandResult safeUpdate(CardFactory.Built built) {
        try {
            return host.update(built.activity, built.rank);
        } catch (Throwable t) {
            BridgeLog.e("sdk update error", t);
            return IslandResult.INVALID;
        }
    }

    private IslandResult safeEnd(String id) {
        try {
            return host.end(id);
        } catch (Throwable t) {
            BridgeLog.e("sdk end error", t);
            return IslandResult.INVALID;
        }
    }

    private boolean accepted(IslandResult result) {
        return result == IslandResult.OK || result == IslandResult.IMAGE_REJECTED;
    }

    private void logResult(String op, String id, IslandResult result) {
        BridgeLog.i("SDK " + op + " id=" + id + " -> " + result);
        if (result != null) BridgeStatus.lastResult = op + ":" + result.name();
    }

    private static boolean isBetterNotification(Item candidate, Item current) {
        if (candidate.built.rank != current.built.rank) {
            return candidate.built.rank > current.built.rank;
        }
        if (candidate.detailScore != current.detailScore) {
            return candidate.detailScore > current.detailScore;
        }
        return candidate.seq > current.seq;
    }

    private boolean isThirdPartyAllowed(String pkg) {
        if (pkg == null) return false;
        Set<String> allowed = prefs.getStringSet(
                PREF_THIRD_PARTY_APPS, Collections.emptySet());
        return allowed != null && allowed.contains(pkg);
    }

    private boolean isSystemAppDisabled(String pkg) {
        if (pkg == null) return false;
        Set<String> disabled = prefs.getStringSet(
                PREF_SYSTEM_APPS_DISABLED, Collections.emptySet());
        return disabled != null && disabled.contains(pkg);
    }

    /**
     * 粗略衡量一张通知能提供的展示信息量。优先按卡种类（实时活动 > 普通通知），
     * 同种类下保留标题/正文/焦点详情/按钮更多的通知，用于同应用多张通知卡去重。
     */
    private static int detailScore(NotificationInfo info, CardFactory.Kind kind) {
        if (info == null) return 0;
        int score = 0;
        if (info.title != null) score += Math.min(info.title.length(), 160);
        if (info.text != null) score += Math.min(info.text.length(), 320);
        if (info.hasFocusExtras) score += 120;
        if (info.focusParam != null) score += Math.min(info.focusParam.length(), 80);
        if (info.focusIslandExpand != null) score += 60;
        if (info.focusContent != null) score += 40;
        if (info.actions != null) score += Math.min(info.actions.length * 12, 36);
        if (info.bigContentView != null) score += 8;
        if (kind == CardFactory.Kind.LIVE) score += 20;
        return score;
    }

    private static boolean isCall(NotificationInfo info) {
        if (info.callLikely) return true;
        String p = info.pkg.toLowerCase(Locale.ROOT);
        if (!(p.contains("incall") || p.contains("dialer") || p.contains("telecom")
                || p.equals("com.android.phone") || p.contains("incallui"))) {
            return false;
        }
        String t = ((info.title == null ? "" : info.title) + " "
                + (info.text == null ? "" : info.text)).toLowerCase(Locale.ROOT);
        return t.contains("来电") || t.contains("通话") || t.contains("call");
    }

    /**
     * 智能助理的 12306 火车/航班提醒走 travel01 焦点通道；车次详情在
     * miui.focus.rv.island.expand 的 RemoteViews 中，不能只靠普通标题/正文。
     */
    private static boolean isPersonalAssistantTravel(NotificationInfo info) {
        if (!"com.miui.personalassistant".equals(info.pkg) || !info.hasFocusExtras) {
            return false;
        }
        String channel = info.focusChannel == null ? ""
                : info.focusChannel.toLowerCase(Locale.ROOT);
        if (channel.contains("travel")) return true;
        String haystack = ((info.title == null ? "" : info.title) + " "
                + (info.text == null ? "" : info.text) + " "
                + (info.focusParam == null ? "" : info.focusParam))
                .toLowerCase(Locale.ROOT);
        return haystack.contains("列车") || haystack.contains("铁路12306")
                || haystack.contains("检票口") || haystack.contains("travel01");
    }

    private static boolean isClock(NotificationInfo info) {
        if (Notification.CATEGORY_ALARM.equals(info.category)) return true;
        String p = info.pkg.toLowerCase(Locale.ROOT);
        return p.equals("com.android.deskclock") || p.contains("deskclock");
    }

    private static boolean isRecording(NotificationInfo info) {
        String p = info.pkg.toLowerCase(Locale.ROOT);
        if (p.contains("screenrecorder") || p.contains("soundrecorder")
                || p.equals("com.miui.screenrecorder")
                || p.equals("com.android.soundrecorder")) {
            return true;
        }
        String t = ((info.title == null ? "" : info.title) + " "
                + (info.text == null ? "" : info.text));
        return t.contains("屏幕录制") || t.contains("录屏") || t.contains("正在录音");
    }

    private static boolean isScreenRecording(NotificationInfo info) {
        String p = info.pkg.toLowerCase(Locale.ROOT);
        if (p.contains("screenrecorder")) return true;
        String t = ((info.title == null ? "" : info.title) + " "
                + (info.text == null ? "" : info.text));
        return t.contains("屏幕录制") || t.contains("录屏");
    }

    /**
     * 系统界面/系统界面插件自己的焦点通知通常对应手电筒、计时等
     * 小米原生状态。桥接已经有自己的状态卡；再转发一遍会在星河岛形成双卡。
     */
    private static boolean isPlatformFocusPackage(String pkg) {
        return "com.android.systemui".equals(pkg) || "miui.systemui.plugin".equals(pkg);
    }

    private static String idForNotification(String pkg, String key) {
        String raw = pkg + "\u0000" + key;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] hash = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder("n:");
            for (int i = 0; i < 10; i++) {
                sb.append(String.format(Locale.US, "%02x", hash[i] & 0xff));
            }
            return sb.toString();
        } catch (Throwable t) {
            return "n:" + Integer.toHexString(raw.hashCode());
        }
    }

    void shutdown() {
        if (destroyed) return;
        destroyed = true;
        BridgeStatus.engineRunning = false;
        try {
            io.execute(() -> {
                try {
                    host.disconnect();
                } catch (Throwable t) {
                    BridgeLog.e("disconnect failed", t);
                }
            });
        } catch (Throwable ignored) {
        }
        io.shutdown();
    }
}
