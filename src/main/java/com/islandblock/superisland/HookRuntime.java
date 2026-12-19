package com.islandblock.superisland;

import android.Manifest;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import com.astraisland.sdk.BuiltinSymbol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 纯 SystemUI hook 版的桥接运行时：
 * - 在系统界面进程内启动星流 SDK 客户端（伪装成模块 App 的外部应用身份）
 * - 用系统界面的通知监听对象读取通知 / 活动通知
 * - 在系统界面进程中监听电量、音频设备、录音、手电筒和系统开关
 * - 不依赖后台 App、前台保活服务或通知使用权
 */
final class HookRuntime implements BridgeEngine.Listener {
    static final String OWN_PACKAGE = "com.islandblock.superisland";
    private static final String PREFS = "superisland";
    private static final String TAG = "HookRuntime";
    private static final String ACTION_TOGGLE_TORCH =
            "com.islandblock.superisland.action.TOGGLE_TORCH";
    private static final String DSH_PACKAGE = "io.github.ccch1mneyyy.dsh_app";
    private static final String KEY_AUTO_CLOSE_DSH = "auto_close_dsh_tasks";
    private static final long DSH_TASK_IDLE_MS = 30_000L;
    private static volatile HookRuntime instance;
    private static final AtomicBoolean REFRESH_PENDING = new AtomicBoolean(false);

    private final Context base;
    private final Handler mainHandler;
    private final BridgeEngine engine;
    private final LocalLogServer logServer;

    private final AudioManager audioManager;
    private final NotificationManager notificationManager;
    private final PowerManager powerManager;
    private final CameraManager cameraManager;
    private final SharedPreferences remotePrefs;

    private volatile NotificationListenerService listenerService;
    private BroadcastReceiver systemReceiver;
    private BroadcastReceiver batteryReceiver;
    private BroadcastReceiver bluetoothReceiver;
    private AudioDeviceCallback audioDeviceCallback;
    private AudioManager.AudioRecordingCallback audioRecordingCallback;
    private CameraManager.TorchCallback torchCallback;
    private boolean receiversRegistered;
    private boolean audioDeviceRegistered;
    private boolean audioRecordingRegistered;
    private boolean torchRegistered;
    private boolean batteryInit;
    private boolean lastCharging;
    private int lastBatteryLevel = -1;
    private int lastRingerMode = -1;
    private int lastInterruptionFilter = -1;
    private boolean lastAirplane;
    private boolean lastPowerSave;
    private boolean recordingActive;
    private final Set<Integer> knownAudioDevices = new HashSet<>();
    private final Map<String, Boolean> torchKnown = new HashMap<>();
    private String activeTorchCameraId;
    private PendingIntent torchToggleIntent;
    private BroadcastReceiver torchToggleReceiver;
    private BroadcastReceiver screenRecorderReceiver;
    private Runnable screenRecorderTimeout;
    private boolean screenRecorderBroadcastActive;
    private final Map<String, Runnable> dshTaskCleanups = new HashMap<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            (sharedPreferences, key) -> {
                if (isBridgePreferenceKey(key)) refreshBridgePolicy();
            };

    private HookRuntime(Context systemUiContext, SharedPreferences remotePrefs) {
        base = systemUiContext.getApplicationContext() == null
                ? systemUiContext : systemUiContext.getApplicationContext();
        mainHandler = new Handler(Looper.getMainLooper());
        BridgeLog.init(base);
        this.remotePrefs = remotePrefs;
        if (remotePrefs == null) {
            BridgeLog.i("remote preferences unavailable; bridge toggles use defaults");
        }
        EngineContext engineContext = new EngineContext(base, remotePrefs);
        audioManager = base.getSystemService(AudioManager.class);
        notificationManager = base.getSystemService(NotificationManager.class);
        powerManager = base.getSystemService(PowerManager.class);
        cameraManager = base.getSystemService(CameraManager.class);
        engine = new BridgeEngine(engineContext, base, this);
        registerBaseObservers();
        registerTorchToggleReceiver();
        registerPermissionCallbacks();
        registerScreenRecorderReceiver();
        LocalLogServer.setTestAction(HookRuntime::sendTestCard);
        LocalLogServer.setRefreshAction(HookRuntime::refreshBridgePolicy);
        registerPreferenceListener();
        logServer = LocalLogServer.getOrCreate();
        BridgeStatus.engineRunning = true;
        BridgeLog.i("hook runtime started in systemui");
    }

    static boolean isStarted() {
        return instance != null;
    }

    static boolean isRemotePrefsAvailable() {
        HookRuntime runtime = instance;
        return runtime != null && runtime.remotePrefs != null;
    }

    private void registerPreferenceListener() {
        if (remotePrefs == null) return;
        try {
            remotePrefs.registerOnSharedPreferenceChangeListener(prefsListener);
        } catch (Throwable t) {
            BridgeLog.e("register remote prefs listener failed", t);
        }
    }

    private static boolean isBridgePreferenceKey(String key) {
        return key != null && (key.startsWith("bridge_")
                || key.startsWith("event_")
                || BridgeEngine.PREF_PREFER_NATIVE.equals(key)
                || BridgeEngine.PREF_CLOSE_ON_HEADSET.equals(key)
                || BridgeEngine.PREF_THIRD_PARTY_APPS.equals(key)
                || BridgeEngine.PREF_SYSTEM_APPS_DISABLED.equals(key)
                || KEY_AUTO_CLOSE_DSH.equals(key));
    }

    /**
     * 设置变化后重新读取当前活动通知，使第三方允许列表、实时活动开关等
     * 立即影响已存在的卡片，而不必等待下一条通知或重启系统界面。
     */
    static void refreshBridgePolicy() {
        if (!REFRESH_PENDING.compareAndSet(false, true)) return;
        HookRuntime runtime = instance;
        if (runtime == null) {
            REFRESH_PENDING.set(false);
            return;
        }
        runtime.mainHandler.postDelayed(() -> {
            REFRESH_PENDING.set(false);
            HookRuntime current = instance;
            if (current == null || current.engine == null) return;
            current.requestActiveResync();
            current.engine.requestReconcile();
        }, 120L);
    }

    static void notifyNativeIslandVisibilityChanged() {
        HookRuntime runtime = instance;
        if (runtime == null || runtime.engine == null) return;
        runtime.engine.onNativeIslandVisibilityChanged();
    }

    static void start(Context context, SharedPreferences remotePrefs) {
        if (context == null) return;
        if (instance != null) return;
        BridgeLog.i("HookRuntime.start");
        synchronized (HookRuntime.class) {
            if (instance != null) return;
            instance = new HookRuntime(context, remotePrefs);
        }
    }

    static void attachListener(NotificationListenerService service) {
        HookRuntime runtime = instance;
        if (runtime == null || service == null) return;
        try {
            runtime.attach(service);
        } catch (Throwable t) {
            BridgeLog.e("attach notification listener failed", t);
        }
    }

    static void listenerConnected(NotificationListenerService service) {
        HookRuntime runtime = instance;
        if (runtime == null) return;
        BridgeStatus.listenerConnected = true;
        try {
            runtime.attach(service);
        } catch (Throwable t) {
            BridgeLog.e("listener connected handling failed", t);
        }
    }

    static void listenerDisconnected() {
        BridgeStatus.listenerConnected = false;
        HookRuntime runtime = instance;
        if (runtime != null) {
            runtime.listenerService = null;
            runtime.clearDshTaskCleanups();
            BridgeLog.i("notification listener disconnected");
        }
    }

    static void postNotification(StatusBarNotification sbn) {
        HookRuntime runtime = instance;
        if (runtime == null || sbn == null) return;
        try {
            NotificationInfo info = NotificationInfo.from(sbn);
            if (info == null) return;
            if (runtime.consumePlatformTorchFocus(sbn, info)) return;
            runtime.engine.postNotification(info);
            runtime.scheduleDshTaskAutoClose(sbn, info);
        } catch (Throwable t) {
            BridgeLog.e("process notification failed", t);
        }
    }

    static void removeNotification(StatusBarNotification sbn) {
        HookRuntime runtime = instance;
        if (runtime == null || sbn == null) return;
        try {
            runtime.cancelDshTaskAutoClose(sbn.getKey());
            runtime.engine.postNotificationRemoved(sbn.getPackageName(), sbn.getKey());
        } catch (Throwable t) {
            BridgeLog.e("remove notification failed", t);
        }
    }

    private void scheduleDshTaskAutoClose(StatusBarNotification sbn, NotificationInfo info) {
        if (sbn == null || info == null) return;
        if (!DSH_PACKAGE.equals(info.pkg) || !info.hasFocusExtras) return;
        if (!autoCloseDshTasksEnabled()) return;
        if (!dshBridgeAllowed()) return;
        final String key = sbn.getKey();
        mainHandler.post(() -> scheduleDshTaskAutoCloseOnMain(key));
    }

    private void scheduleDshTaskAutoCloseOnMain(final String key) {
        if (key == null) return;
        Runnable previous = dshTaskCleanups.remove(key);
        if (previous != null) mainHandler.removeCallbacks(previous);
        Runnable cleanup = new Runnable() {
            @Override
            public void run() {
                dshTaskCleanups.remove(key);
                if (!autoCloseDshTasksEnabled() || !dshBridgeAllowed()) return;
                NotificationListenerService service = listenerService;
                if (service == null) return;
                try {
                    service.cancelNotification(key);
                    BridgeLog.i("auto-cancelled idle DSH task notification");
                } catch (Throwable t) {
                    BridgeLog.e("cancel idle DSH task notification failed", t);
                }
            }
        };
        dshTaskCleanups.put(key, cleanup);
        mainHandler.postDelayed(cleanup, DSH_TASK_IDLE_MS);
    }

    private void cancelDshTaskAutoClose(final String key) {
        if (key == null) return;
        mainHandler.post(() -> {
            Runnable cleanup = dshTaskCleanups.remove(key);
            if (cleanup != null) mainHandler.removeCallbacks(cleanup);
        });
    }

    private void clearDshTaskCleanups() {
        mainHandler.post(() -> {
            for (Runnable cleanup : dshTaskCleanups.values()) {
                mainHandler.removeCallbacks(cleanup);
            }
            dshTaskCleanups.clear();
        });
    }

    private boolean autoCloseDshTasksEnabled() {
        try {
            if (!eventAccessEnabled()) return false;
            if (!bridgeLiveEnabled()) return false;
            if (remotePrefs != null) {
                return remotePrefs.getBoolean(KEY_AUTO_CLOSE_DSH, true);
            }
            return base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean(KEY_AUTO_CLOSE_DSH, true);
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * 自动收起 DSH 任务通知只应在 DSH Go 已被允许上岛时生效；
     * 否则一个未接入的第三方应用也会被后台撤掉通知。
     */
    private boolean dshBridgeAllowed() {
        try {
            if (IconCache.isSystemLike(base, DSH_PACKAGE)) return true;
            SharedPreferences prefs = remotePrefs;
            if (prefs == null) {
                prefs = base.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            }
            Set<String> allowed = prefs.getStringSet(
                    BridgeEngine.PREF_THIRD_PARTY_APPS, null);
            return allowed != null && allowed.contains(DSH_PACKAGE);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean bridgeLiveEnabled() {
        try {
            if (remotePrefs != null) {
                return remotePrefs.getBoolean("bridge_live_activities", true);
            }
            return base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean("bridge_live_activities", true);
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * 原厂的手电筒焦点卡会由星流等监听者显示，但它不带原厂开关。
     * 我们的桥接手电筒卡已带 ToggleButton，因此识别到平台自己的
     * 手电筒焦点通知后撤销它，避免两个卡片同时出现。
     */
    private boolean consumePlatformTorchFocus(StatusBarNotification sbn,
                                              NotificationInfo info) {
        if (sbn == null || info == null || !info.hasFocusExtras) return false;
        if (!isPlatformFocusPackage(info.pkg)) return false;
        if (!isTorchFocus(info)) return false;
        if (!torchRegistered || torchToggleIntent == null || !systemStatesEnabled()) {
            return false;
        }
        NotificationListenerService service = listenerService;
        if (service == null) return false;
        try {
            service.cancelNotification(sbn.getKey());
            BridgeLog.i("cancelled platform torch focus pkg=" + info.pkg);
        } catch (Throwable t) {
            BridgeLog.e("cancel platform torch focus failed", t);
        }
        // 无论撤销是否成功，都不再把平台焦点卡当作桥接通知处理。
        return true;
    }

    private static boolean isPlatformFocusPackage(String pkg) {
        return "com.android.systemui".equals(pkg) || "miui.systemui.plugin".equals(pkg);
    }

    private static boolean isTorchFocus(NotificationInfo info) {
        String text = ((info.title == null ? "" : info.title) + " "
                + (info.text == null ? "" : info.text) + " "
                + (info.focusParam == null ? "" : info.focusParam))
                .toLowerCase(Locale.ROOT);
        return text.contains("手电筒") || text.contains("flashlight")
                || text.contains("torch");
    }

    private boolean systemStatesEnabled() {
        try {
            if (remotePrefs != null) {
                return remotePrefs.getBoolean("event_access_enabled", true)
                        && remotePrefs.getBoolean("event_switches", true);
            }
            return base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean("event_access_enabled", true)
                    && base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean("event_switches", true);
        } catch (Throwable t) {
            return true;
        }
    }

    private boolean eventAccessEnabled() {
        try {
            if (remotePrefs != null) {
                return remotePrefs.getBoolean("event_access_enabled", true);
            }
            return base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getBoolean("event_access_enabled", true);
        } catch (Throwable t) {
            return true;
        }
    }

    static boolean sendTestCard() {
        HookRuntime runtime = instance;
        if (runtime == null || runtime.engine == null) return false;
        runtime.engine.showState("state:test", "超级岛桥接测试",
                "岛卡片显示已生效", BuiltinSymbol.CHECK,
                100, 15000, null);
        return true;
    }

    private void attach(NotificationListenerService service) {
        NotificationListenerService previous = listenerService;
        listenerService = service;
        BridgeStatus.listenerConnected = true;
        if (previous == service) return;
        BridgeLog.i("notification listener attached");
        requestActiveResync();
    }

    @Override
    public void requestActiveResync() {
        NotificationListenerService service = listenerService;
        if (service == null) return;
        mainHandler.post(() -> {
            try {
                StatusBarNotification[] active = service.getActiveNotifications();
                if (active == null) return;
                List<NotificationInfo> infos = new ArrayList<>();
                for (StatusBarNotification sbn : active) {
                    NotificationInfo info = NotificationInfo.from(sbn);
                    if (info != null) {
                        infos.add(info);
                        scheduleDshTaskAutoClose(sbn, info);
                    }
                }
                engine.handleActiveNotifications(infos);
            } catch (Throwable t) {
                BridgeLog.e("active notification sync failed", t);
            }
        });
    }

    @Override
    public void cancelNotification(String pkg, String key) {
        if (key == null) return;
        final NotificationListenerService service = listenerService;
        if (service == null) return;
        mainHandler.post(() -> {
            try {
                service.cancelNotification(key);
                BridgeLog.i("cancelled closed travel notification pkg=" + pkg);
            } catch (Throwable t) {
                BridgeLog.e("cancel closed travel notification failed", t);
            }
        });
    }

    // --------------------------------------------------------------- sys state

    private void registerBaseObservers() {
        if (receiversRegistered) return;
        receiversRegistered = true;

        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                processBattery(intent);
            }
        };
        Intent batterySticky = null;
        try {
            batterySticky = base.registerReceiver(batteryReceiver,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            BridgeLog.e("register battery receiver failed", t);
        }
        if (batterySticky != null) processBattery(batterySticky);

        systemReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent != null) handleSystemBroadcast(intent);
            }
        };
        IntentFilter systemFilter = new IntentFilter();
        systemFilter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        systemFilter.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        systemFilter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        systemFilter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        try {
            base.registerReceiver(systemReceiver, systemFilter, Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            BridgeLog.e("register system receiver failed", t);
        }

        bluetoothReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) return;
                String action = intent.getAction();
                if (!BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)
                        && !BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                    return;
                }
                int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    engine.onHeadphoneConnectionSucceeded();
                }
            }
        };
        IntentFilter bluetoothFilter = new IntentFilter();
        bluetoothFilter.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        bluetoothFilter.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        try {
            base.registerReceiver(bluetoothReceiver, bluetoothFilter,
                    Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            BridgeLog.e("register bluetooth receiver failed", t);
        }

        lastRingerMode = audioManager == null ? -1 : audioManager.getRingerMode();
        lastInterruptionFilter = readInterruptionFilter();
        try {
            lastAirplane = Settings.Global.getInt(base.getContentResolver(),
                    Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        } catch (Throwable t) {
            lastAirplane = false;
        }
        lastPowerSave = powerManager != null && powerManager.isPowerSaveMode();

        audioDeviceCallback = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                if (addedDevices == null) return;
                for (AudioDeviceInfo device : addedDevices) {
                    int id = device.getId();
                    if (knownAudioDevices.contains(id)) continue;
                    knownAudioDevices.add(id);
                    if (isExternalAudioDevice(device.getType())) {
                        showAudioDevice("音频设备已连接", device);
                    }
                }
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                if (removedDevices == null) return;
                for (AudioDeviceInfo device : removedDevices) {
                    int id = device.getId();
                    knownAudioDevices.remove(id);
                    if (isExternalAudioDevice(device.getType())) {
                        showAudioDevice("音频设备已断开", device);
                    }
                }
            }
        };
        if (audioManager != null) {
            try {
                for (AudioDeviceInfo device : audioManager.getDevices(
                        AudioManager.GET_DEVICES_OUTPUTS)) {
                    knownAudioDevices.add(device.getId());
                }
                audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler);
                audioDeviceRegistered = true;
            } catch (Throwable t) {
                BridgeLog.e("register audio device callback failed", t);
            }
        }
    }

    private void registerPermissionCallbacks() {
        if (base.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
            registerAudioRecording();
        } else {
            BridgeLog.i("RECORD_AUDIO not granted to systemui; voice detection disabled");
        }
        if (base.checkSelfPermission(Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            registerTorch();
        } else {
            BridgeLog.i("CAMERA not granted to systemui; torch detection disabled");
        }
    }

    private void registerAudioRecording() {
        if (audioRecordingRegistered || audioManager == null) return;
        audioRecordingCallback = new AudioManager.AudioRecordingCallback() {
            @Override
            public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                setRecordingActive(configs != null && !configs.isEmpty());
            }
        };
        try {
            audioManager.registerAudioRecordingCallback(audioRecordingCallback, mainHandler);
            audioRecordingRegistered = true;
            try {
                List<AudioRecordingConfiguration> current =
                        audioManager.getActiveRecordingConfigurations();
                setRecordingActive(current != null && !current.isEmpty());
            } catch (Throwable ignored) {
            }
            BridgeLog.i("audio recording callback registered");
        } catch (Throwable t) {
            BridgeLog.e("register audio recording callback failed", t);
        }
    }

    private void registerTorch() {
        if (torchRegistered || cameraManager == null) return;
        torchCallback = new CameraManager.TorchCallback() {
            @Override
            public void onTorchModeChanged(String cameraId, boolean enabled) {
                torchKnown.put(cameraId, enabled);
                refreshTorchState();
            }

            @Override
            public void onTorchModeUnavailable(String cameraId) {
                torchKnown.remove(cameraId);
                refreshTorchState();
            }
        };
        try {
            cameraManager.registerTorchCallback(torchCallback, mainHandler);
            torchRegistered = true;
            BridgeLog.i("torch callback registered");
        } catch (Throwable t) {
            BridgeLog.e("register torch callback failed", t);
        }
    }

    private void registerTorchToggleReceiver() {
        try {
            Intent intent = new Intent(ACTION_TOGGLE_TORCH)
                    .setPackage(base.getPackageName());
            torchToggleIntent = PendingIntent.getBroadcast(base, 0x54524f54, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            torchToggleReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    BridgeLog.i("torch toggle broadcast received");
                    toggleTorchFromCard();
                }
            };
            base.registerReceiver(torchToggleReceiver,
                    new IntentFilter(ACTION_TOGGLE_TORCH), Context.RECEIVER_EXPORTED);
            BridgeLog.i("torch toggle receiver registered");
        } catch (Throwable t) {
            BridgeLog.e("register torch toggle receiver failed", t);
        }
    }

    private void registerScreenRecorderReceiver() {
        if (screenRecorderReceiver != null) return;
        screenRecorderTimeout = new Runnable() {
            @Override
            public void run() {
                if (!screenRecorderBroadcastActive) return;
                screenRecorderBroadcastActive = false;
                engine.setScreenRecordingState(
                        ScreenRecorderIsland.STATE_IDLE, 0L,
                        null, null, null, null, null);
                BridgeLog.i("screen recorder heartbeat timeout");
            }
        };
        screenRecorderReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null
                        || !ScreenRecorderIsland.ACTION_STATE.equals(intent.getAction())) {
                    return;
                }
                if (Build.VERSION.SDK_INT >= 34) {
                    String sender = getSentFromPackage();
                    if (sender != null && !ScreenRecorderIsland.PACKAGE.equals(sender)) {
                        return;
                    }
                }
                int state = intent.getIntExtra(
                        ScreenRecorderIsland.EXTRA_STATE,
                        ScreenRecorderIsland.STATE_IDLE);
                if (state <= ScreenRecorderIsland.STATE_IDLE) {
                    boolean wasActive = screenRecorderBroadcastActive;
                    screenRecorderBroadcastActive = false;
                    mainHandler.removeCallbacks(screenRecorderTimeout);
                    engine.setScreenRecordingState(
                            ScreenRecorderIsland.STATE_IDLE, 0L,
                            null, null, null, null, null);
                    if (wasActive) {
                        BridgeLog.i("screen recorder island stopped");
                    }
                    return;
                }
                if (state > ScreenRecorderIsland.STATE_RECORDING) {
                    state = ScreenRecorderIsland.STATE_RECORDING;
                }
                boolean wasActive = screenRecorderBroadcastActive;
                long startedAt = intent.getLongExtra(
                        ScreenRecorderIsland.EXTRA_STARTED_AT, 0L);
                if (state == ScreenRecorderIsland.STATE_RECORDING && startedAt <= 0L) {
                    startedAt = System.currentTimeMillis();
                }
                PendingIntent stopService = pendingExtra(
                        intent, ScreenRecorderIsland.EXTRA_STOP_INTENT);
                PendingIntent switchControl = pendingExtra(
                        intent, ScreenRecorderIsland.EXTRA_CONTROL_SWITCH);
                PendingIntent closeControl = pendingExtra(
                        intent, ScreenRecorderIsland.EXTRA_CONTROL_CLOSE);
                PendingIntent folderControl = pendingExtra(
                        intent, ScreenRecorderIsland.EXTRA_CONTROL_FOLDER);
                PendingIntent settingsControl = pendingExtra(
                        intent, ScreenRecorderIsland.EXTRA_CONTROL_SETTINGS);
                screenRecorderBroadcastActive = true;
                mainHandler.removeCallbacks(screenRecorderTimeout);
                mainHandler.postDelayed(screenRecorderTimeout,
                        ScreenRecorderIsland.HEARTBEAT_TIMEOUT_MS);
                engine.setScreenRecordingState(state, startedAt, stopService,
                        switchControl, closeControl, folderControl, settingsControl);
                if (!wasActive) {
                    BridgeLog.i("screen recorder island active state=" + state);
                }
            }
        };
        try {
            base.registerReceiver(screenRecorderReceiver,
                    new IntentFilter(ScreenRecorderIsland.ACTION_STATE),
                    Context.RECEIVER_EXPORTED);
            BridgeLog.i("screen recorder receiver registered");
        } catch (Throwable t) {
            BridgeLog.e("register screen recorder receiver failed", t);
        }
    }

    private static PendingIntent pendingExtra(Intent intent, String key) {
        try {
            return intent.getParcelableExtra(key, PendingIntent.class);
        } catch (Throwable t) {
            return null;
        }
    }

    private void refreshTorchState() {
        String active = null;
        for (Map.Entry<String, Boolean> entry : torchKnown.entrySet()) {
            if (Boolean.TRUE.equals(entry.getValue())) {
                active = entry.getKey();
                break;
            }
        }
        activeTorchCameraId = active;
        if (active != null && torchToggleIntent != null) {
            engine.showTorchCard(torchToggleIntent);
        } else {
            engine.hideTorchCard();
        }
    }

    private void toggleTorchFromCard() {
        if (cameraManager == null) return;
        String id = activeTorchCameraId;
        if (id == null) {
            for (Map.Entry<String, Boolean> entry : torchKnown.entrySet()) {
                if (Boolean.TRUE.equals(entry.getValue())) {
                    id = entry.getKey();
                    break;
                }
            }
        }
        if (id == null) {
            BridgeLog.i("torch toggle without active camera");
            return;
        }
        boolean enabled = Boolean.TRUE.equals(torchKnown.get(id));
        try {
            cameraManager.setTorchMode(id, !enabled);
            BridgeLog.i("torch toggled from card camera=" + id + " enable=" + (!enabled));
        } catch (Throwable t) {
            BridgeLog.e("torch toggle from card failed", t);
        }
    }

    private void setRecordingActive(boolean active) {
        if (recordingActive == active) return;
        recordingActive = active;
        engine.setMicActive(active);
    }

    private void processBattery(Intent intent) {
        if (intent == null) return;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        int percent = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
        boolean charging = plugged != 0;
        if (!batteryInit) {
            batteryInit = true;
            lastCharging = charging;
            lastBatteryLevel = percent;
            return;
        }
        if (charging != lastCharging) {
            engine.showState("state:power",
                    charging ? "已连接电源" : "已断开电源",
                    percent >= 0 ? "电量 " + percent + "%" : null,
                    charging ? BuiltinSymbol.BOLT : BuiltinSymbol.BATTERY,
                    45, 4500, BridgeEngine.PREF_EVENT_POWER);
        }
        if (!charging && percent >= 0 && percent <= 20 && lastBatteryLevel > 20) {
            engine.showState("state:low_battery", "电量不足",
                    "剩余 " + percent + "%", BuiltinSymbol.BATTERY,
                    55, 6000, BridgeEngine.PREF_EVENT_POWER);
        }
        if (charging && percent >= 100 && lastBatteryLevel >= 0 && lastBatteryLevel < 100) {
            engine.showState("state:full", "已充满", "电量 100%",
                    BuiltinSymbol.BATTERY, 45, 4500, BridgeEngine.PREF_EVENT_POWER);
        }
        lastCharging = charging;
        lastBatteryLevel = percent;
    }

    private void handleSystemBroadcast(Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(action)) {
            int mode = intent.getIntExtra(AudioManager.EXTRA_RINGER_MODE, -1);
            if (mode < 0 && audioManager != null) mode = audioManager.getRingerMode();
            if (mode < 0) return;
            if (lastRingerMode != -1 && mode == lastRingerMode) return;
            lastRingerMode = mode;
            String title;
            if (mode == AudioManager.RINGER_MODE_SILENT) title = "静音模式已开启";
            else if (mode == AudioManager.RINGER_MODE_VIBRATE) title = "振动模式已开启";
            else title = "已恢复响铃";
            engine.showState("state:ringer", title, null, BuiltinSymbol.INFO,
                    35, 3500, BridgeEngine.PREF_EVENT_SWITCHES);
        } else if (NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED.equals(action)) {
            int filter = readInterruptionFilter();
            if (filter < 0) filter = intent.getIntExtra(
                    NotificationManager.EXTRA_NOTIFICATION_POLICY, -1);
            if (filter < 0) return;
            if (lastInterruptionFilter != -1 && filter == lastInterruptionFilter) return;
            lastInterruptionFilter = filter;
            String title;
            if (filter == NotificationManager.INTERRUPTION_FILTER_NONE) title = "勿扰模式已开启";
            else if (filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY) title = "仅允许优先通知";
            else if (filter == NotificationManager.INTERRUPTION_FILTER_ALARMS) title = "仅允许闹钟通知";
            else if (filter == NotificationManager.INTERRUPTION_FILTER_ALL) title = "勿扰模式已关闭";
            else title = "通知模式已更改";
            engine.showState("state:dnd", title, null, BuiltinSymbol.INFO,
                    35, 4000, BridgeEngine.PREF_EVENT_SWITCHES);
        } else if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(action)) {
            boolean on;
            try {
                on = Settings.Global.getInt(base.getContentResolver(),
                        Settings.Global.AIRPLANE_MODE_ON, lastAirplane ? 1 : 0) != 0;
            } catch (Throwable t) {
                on = !lastAirplane;
            }
            if (on == lastAirplane) return;
            lastAirplane = on;
            engine.showState("state:airplane", on ? "飞行模式已开启" : "飞行模式已关闭",
                    null, BuiltinSymbol.INFO, 35, 3500, BridgeEngine.PREF_EVENT_SWITCHES);
        } else if (PowerManager.ACTION_POWER_SAVE_MODE_CHANGED.equals(action)) {
            boolean on = powerManager != null && powerManager.isPowerSaveMode();
            if (on == lastPowerSave) return;
            lastPowerSave = on;
            engine.showState("state:powersave", on ? "省电模式已开启" : "省电模式已关闭",
                    null, BuiltinSymbol.BATTERY, 35, 3500, BridgeEngine.PREF_EVENT_SWITCHES);
        }
    }

    private int readInterruptionFilter() {
        try {
            if (notificationManager != null) {
                return notificationManager.getCurrentInterruptionFilter();
            }
        } catch (Throwable ignored) {
        }
        try {
            int zen = Settings.Global.getInt(base.getContentResolver(), "zen_mode", 0);
            switch (zen) {
                case 1:
                    return NotificationManager.INTERRUPTION_FILTER_PRIORITY;
                case 2:
                    return NotificationManager.INTERRUPTION_FILTER_NONE;
                case 3:
                    return NotificationManager.INTERRUPTION_FILTER_ALARMS;
                default:
                    return NotificationManager.INTERRUPTION_FILTER_ALL;
            }
        } catch (Throwable t) {
            return -1;
        }
    }

    private boolean isExternalAudioDevice(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:
            case AudioDeviceInfo.TYPE_TELEPHONY:
                return false;
            default:
                return true;
        }
    }

    private void showAudioDevice(String title, AudioDeviceInfo device) {
        if (title != null && title.contains("已连接")
                && isHeadphoneDevice(device) && headphoneCloseEnabled()) {
            // 耳机连接成功时不在岛上停留，直接把音频状态卡收起。
            engine.hideState("state:audio");
            BridgeLog.i("skip headphone connection island");
            return;
        }
        String detail = audioDeviceLabel(device);
        BuiltinSymbol symbol = BuiltinSymbol.HEADPHONES;
        if (device != null) {
            int type = device.getType();
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                    || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                    || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                    || type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    || type == AudioDeviceInfo.TYPE_BLE_BROADCAST) {
                symbol = BuiltinSymbol.BLUETOOTH;
            }
        }
        engine.showState("state:audio", title, detail, symbol,
                40, 4500, BridgeEngine.PREF_EVENT_AUDIO);
    }

    private boolean headphoneCloseEnabled() {
        if (remotePrefs != null) {
            try {
                return remotePrefs.getBoolean(BridgeEngine.PREF_CLOSE_ON_HEADSET, true);
            } catch (Throwable ignored) {
            }
        }
        return base.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(BridgeEngine.PREF_CLOSE_ON_HEADSET, true);
    }

    private static boolean isHeadphoneDevice(AudioDeviceInfo device) {
        if (device == null) return false;
        switch (device.getType()) {
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
            case AudioDeviceInfo.TYPE_BLE_HEADSET:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
            case AudioDeviceInfo.TYPE_HEARING_AID:
                return true;
            default:
                return false;
        }
    }

    private String audioDeviceLabel(AudioDeviceInfo device) {
        if (device == null) return null;
        int type = device.getType();
        String kind;
        if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES) {
            kind = "有线耳机";
        } else if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                || type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                || type == AudioDeviceInfo.TYPE_BLE_BROADCAST) {
            kind = "蓝牙音频设备";
        } else if (type == AudioDeviceInfo.TYPE_USB_HEADSET
                || type == AudioDeviceInfo.TYPE_USB_DEVICE) {
            kind = "USB 音频设备";
        } else if (type == AudioDeviceInfo.TYPE_HDMI
                || type == AudioDeviceInfo.TYPE_HDMI_ARC
                || type == AudioDeviceInfo.TYPE_HDMI_EARC) {
            kind = "HDMI 音频设备";
        } else if (type == AudioDeviceInfo.TYPE_DOCK
                || type == AudioDeviceInfo.TYPE_DOCK_ANALOG) {
            kind = "底座音频设备";
        } else if (type == AudioDeviceInfo.TYPE_HEARING_AID) {
            kind = "助听设备";
        } else {
            kind = "音频设备";
        }
        CharSequence product = null;
        try {
            product = device.getProductName();
        } catch (Throwable ignored) {
        }
        if (product != null && product.length() > 0) {
            return kind + " · " + product;
        }
        return kind;
    }

    // ------------------------------------------------------------- identity

    static boolean isStarCaller() {
        try {
            for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
                String cls = e.getClassName();
                if (cls.startsWith("com.astraisland.") || cls.startsWith("com.astraflow.")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static String[] withOwnPackage(String[] packages) {
        if (packages == null) return new String[]{OWN_PACKAGE};
        for (String p : packages) {
            if (OWN_PACKAGE.equals(p)) return packages;
        }
        String[] result = new String[packages.length + 1];
        System.arraycopy(packages, 0, result, 0, packages.length);
        result[packages.length] = OWN_PACKAGE;
        return result;
    }

    /**
     * 让星流 SDK 以为自己仍是模块 App 的进程（用于通过星流会话的 UID 归属校验），
     * 但所有实际 API 调用仍由系统界面进程执行。
     */
    private static final class EngineContext extends ContextWrapper {
        private final SharedPreferences remotePrefs;

        EngineContext(Context base, SharedPreferences remotePrefs) {
            super(base);
            this.remotePrefs = remotePrefs;
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public String getPackageName() {
            return OWN_PACKAGE;
        }

        @Override
        public String getOpPackageName() {
            return OWN_PACKAGE;
        }

        @Override
        public SharedPreferences getSharedPreferences(String name, int mode) {
            if (PREFS.equals(name) && remotePrefs != null) return remotePrefs;
            return super.getSharedPreferences(name, mode);
        }
    }
}
