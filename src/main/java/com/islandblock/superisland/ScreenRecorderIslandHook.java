package com.islandblock.superisland;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Screen Recorder process hook.
 *
 * It reports the real recorder lifecycle to SystemUI. When the module's
 * "录屏上岛" setting is enabled, every overlay window explicitly added by the
 * Screen Recorder process is made transparent/non-touchable. The island then
 * provides the complete control surface (start/stop, recordings, settings,
 * close) by clicking the original hidden controls in the Screen Recorder
 * process, so behavior stays identical to the stock floating window.
 */
final class ScreenRecorderIslandHook {
    private static final String TAG = "SuperIslandRecorder";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final Object LOCK = new Object();
    private static final String PREFS = "superisland";
    private static final String KEY_EVENT_ACCESS = "event_access_enabled";
    private static final String KEY_SCREEN_RECORD = "event_screen_recording";
    private static final String SYSTEMUI_PACKAGE = "com.android.systemui";
    private static final int STOP_REQUEST_CODE = 0x53524953; // "SRIS"
    private static final int CONTROL_REQUEST_BASE = 0x53525000;

    // Resource ids in Screen Recorder 4.16.2.6.1; names are tried first.
    private static final int FALLBACK_SWITCH_ID = 0x7f0a0224;
    private static final int FALLBACK_FOLDER_ID = 0x7f0a0129;
    private static final int FALLBACK_SETTINGS_ID = 0x7f0a012a;
    private static final int FALLBACK_CLOSE_ID = 0x7f0a02a6;

    private static volatile XposedModule moduleRef;
    private static volatile SharedPreferences modulePrefs;
    private static Handler mainHandler;

    private static volatile boolean overlayActive;
    private static volatile boolean recordingActive;
    private static volatile long startedAtMillis;
    private static volatile Context appContext;
    private static volatile View overlayControlView;

    private static volatile BroadcastReceiver controlReceiver;
    private static volatile String controlToken;
    private static volatile PendingIntent switchIntent;
    private static volatile PendingIntent closeIntent;
    private static volatile PendingIntent folderIntent;
    private static volatile PendingIntent settingsIntent;
    private static volatile PendingIntent stopServiceIntent;

    private static final Runnable HEARTBEAT = new Runnable() {
        @Override
        public void run() {
            boolean active;
            synchronized (LOCK) {
                active = overlayActive || recordingActive;
            }
            if (!active) return;
            broadcastCurrentState();
            refreshHeartbeat();
        }
    };

    private ScreenRecorderIslandHook() {}

    static void install(XposedModule module, ClassLoader loader) {
        if (module == null || loader == null) return;
        if (!INSTALLED.compareAndSet(false, true)) return;

        try {
            moduleRef = module;
            try {
                modulePrefs = module.getRemotePreferences(PREFS);
            } catch (Throwable t) {
                module.log(Log.WARN, TAG, "remote prefs unavailable", t);
            }
            mainHandler = new Handler(Looper.getMainLooper());
            Class<?> recorderClass = Class.forName(
                    ScreenRecorderIsland.SERVICE_CLASS, false, loader);

            boolean startHooked = false;
            for (Method method : Service.class.getDeclaredMethods()) {
                if (!"startForeground".equals(method.getName())) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 2
                        && params[0] == int.class
                        && params[1] == Notification.class) {
                    hookStart(module, method, recorderClass);
                    startHooked = true;
                } else if (params.length == 3
                        && params[0] == int.class
                        && params[1] == Notification.class) {
                    hookStart(module, method, recorderClass);
                    startHooked = true;
                }
            }
            if (!startHooked) {
                INSTALLED.set(false);
                module.log(Log.WARN, TAG, "Service.startForeground not found");
                return;
            }

            for (Method method : Service.class.getDeclaredMethods()) {
                if (!"stopForeground".equals(method.getName())) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 1
                        && (params[0] == boolean.class || params[0] == int.class)) {
                    hookStop(module, method, recorderClass);
                }
            }

            try {
                Method onDestroy = recorderClass.getDeclaredMethod("onDestroy");
                hookDestroy(module, onDestroy, recorderClass);
            } catch (Throwable ignored) {
            }
            try {
                Method onStartCommand = recorderClass.getDeclaredMethod(
                        "onStartCommand", Intent.class, int.class, int.class);
                hookStopCommand(module, onStartCommand, recorderClass);
            } catch (Throwable ignored) {
            }

            hookWindowManager(module, loader);
            module.log(Log.INFO, TAG, "screen recorder state hook installed");
        } catch (Throwable t) {
            INSTALLED.set(false);
            module.log(Log.WARN, TAG, "screen recorder hook install failed", t);
        }
    }

    // ------------------------------------------------------------------ lifecycle hooks

    private static void hookStart(XposedModule module, Method method, Class<?> recorderClass) {
        try {
            module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:recorder-start-" + method.getParameterCount())
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object self = chain.getThisObject();
                            if (recorderClass.isInstance(self) && self instanceof Context) {
                                onRecordingStarted((Context) self);
                            }
                        } catch (Throwable t) {
                            module.log(Log.WARN, TAG, "recorder start report failed", t);
                        }
                        return result;
                    });
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook startForeground failed", t);
        }
    }

    private static void hookStop(XposedModule module, Method method, Class<?> recorderClass) {
        try {
            module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:recorder-stop-" + method.getName()
                            + "-" + method.getParameterCount())
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object self = chain.getThisObject();
                            if (recorderClass.isInstance(self) && self instanceof Context) {
                                onRecordingStopped((Context) self);
                            }
                        } catch (Throwable t) {
                            module.log(Log.WARN, TAG, "recorder stop report failed", t);
                        }
                        return result;
                    });
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook " + method.getName() + " failed", t);
        }
    }

    private static void hookDestroy(XposedModule module, Method method, Class<?> recorderClass) {
        try {
            module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:recorder-destroy")
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object self = chain.getThisObject();
                            if (recorderClass.isInstance(self)) {
                                onServiceDestroyed();
                            }
                        } catch (Throwable t) {
                            module.log(Log.WARN, TAG, "recorder destroy report failed", t);
                        }
                        return result;
                    });
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook onDestroy failed", t);
        }
    }

    private static void hookStopCommand(XposedModule module, Method method, Class<?> recorderClass) {
        try {
            module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:recorder-stop-command")
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object self = chain.getThisObject();
                            Object arg = chain.getArgs().isEmpty() ? null : chain.getArgs().get(0);
                            if (recorderClass.isInstance(self) && self instanceof Context
                                    && arg instanceof Intent
                                    && ((Intent) arg).getBooleanExtra(
                                            ScreenRecorderIsland.EXTRA_STOP_RECORDING, false)) {
                                onRecordingStopped((Context) self);
                            }
                        } catch (Throwable t) {
                            module.log(Log.WARN, TAG, "recorder stop command report failed", t);
                        }
                        return result;
                    });
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook stop command failed", t);
        }
    }

    // ------------------------------------------------------------------ window hooks

    private static void hookWindowManager(XposedModule module, ClassLoader loader) {
        Class<?> wmi;
        try {
            wmi = Class.forName("android.view.WindowManagerImpl", false, loader);
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "WindowManagerImpl not found", t);
            return;
        }
        int count = 0;
        for (Method method : wmi.getDeclaredMethods()) {
            String name = method.getName();
            Class<?>[] params = method.getParameterTypes();
            if (("addView".equals(name) || "updateViewLayout".equals(name))
                    && params.length >= 2
                    && View.class.isAssignableFrom(params[0])
                    && ViewGroup.LayoutParams.class.isAssignableFrom(params[1])) {
                hookOverlayWindow(module, method, "addView".equals(name));
                count++;
            } else if (("removeView".equals(name) || "removeViewImmediate".equals(name))
                    && params.length == 1
                    && View.class.isAssignableFrom(params[0])) {
                hookRemoveWindow(module, method);
                count++;
            }
        }
        if (count == 0) {
            module.log(Log.WARN, TAG, "WindowManagerImpl addView methods not found");
        } else {
            module.log(Log.INFO, TAG, "overlay window hooks installed count=" + count);
        }
    }

    private static void hookOverlayWindow(XposedModule module, Method method, boolean adding) {
        try {
            module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:recorder-window-" + method.getName()
                            + "-" + method.getParameterCount())
                    .intercept(chain -> {
                        Object viewObject = chain.getArgs().isEmpty()
                                ? null : chain.getArgs().get(0);
                        WindowManager.LayoutParams params = windowParams(chain.getArgs());
                        boolean mainOverlay = isMainOverlay(viewObject, params);
                        Context context = viewObject instanceof View
                                ? ((View) viewObject).getContext() : null;
                        if (mainOverlay && context != null) {
                            ensureControlSetup(context);
                        }
                        if (params != null && isOverlayWindow(params)
                                && shouldReplaceOverlay()) {
                            hideWindow(params);
                        }
                        Object result;
                        try {
                            result = chain.proceed();
                        } catch (Throwable t) {
                            throw t;
                        }
                        if (adding && mainOverlay && viewObject instanceof View) {
                            onOverlayAdded((View) viewObject);
                        }
                        return result;
                    });
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook " + method.getName() + " failed", t);
        }
    }

    private static void hookRemoveWindow(XposedModule module, Method method) {
        try {
            module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:recorder-window-" + method.getName()
                            + "-" + method.getParameterCount())
                    .intercept(chain -> {
                        Object viewObject = chain.getArgs().isEmpty()
                                ? null : chain.getArgs().get(0);
                        Object result = chain.proceed();
                        if (viewObject instanceof View) {
                            onOverlayRemoved((View) viewObject);
                        }
                        return result;
                    });
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook " + method.getName() + " failed", t);
        }
    }

    private static WindowManager.LayoutParams windowParams(
            java.util.List<Object> args) {
        if (args == null || args.size() < 2) return null;
        Object params = args.get(1);
        return params instanceof WindowManager.LayoutParams
                ? (WindowManager.LayoutParams) params : null;
    }

    private static boolean isOverlayWindow(WindowManager.LayoutParams params) {
        int type = params.type;
        return type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                || type == WindowManager.LayoutParams.TYPE_PHONE
                || type == WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
                || type == WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY;
    }

    private static boolean isMainOverlay(Object viewObject, WindowManager.LayoutParams params) {
        if (params != null) {
            CharSequence title = params.getTitle();
            if (title != null && ScreenRecorderIsland.OVERLAY_TITLE.contentEquals(title)) {
                return true;
            }
        }
        if (viewObject instanceof View) {
            View view = (View) viewObject;
            Context context = view.getContext();
            if (context != null) {
                int id = context.getResources().getIdentifier(
                        "screen_record_switch", "id", ScreenRecorderIsland.PACKAGE);
                if (id == 0) id = FALLBACK_SWITCH_ID;
                if (id != 0 && view.findViewById(id) != null) return true;
            }
        }
        return false;
    }

    private static void hideWindow(WindowManager.LayoutParams params) {
        params.alpha = 0f;
        params.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
    }

    private static boolean shouldReplaceOverlay() {
        SharedPreferences prefs = modulePrefs;
        if (prefs == null) {
            try {
                XposedModule module = moduleRef;
                if (module != null) {
                    prefs = module.getRemotePreferences(PREFS);
                    modulePrefs = prefs;
                }
            } catch (Throwable ignored) {
            }
        }
        if (prefs == null) return true;
        try {
            return prefs.getBoolean(KEY_EVENT_ACCESS, true)
                    && prefs.getBoolean(KEY_SCREEN_RECORD, true);
        } catch (Throwable t) {
            return true;
        }
    }

    private static void onOverlayAdded(View view) {
        Context context = view.getContext();
        Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        synchronized (LOCK) {
            appContext = app;
            overlayActive = true;
            overlayControlView = view;
        }
        ensureControlSetup(context);
        refreshHeartbeat();
        broadcastCurrentState();
        XposedModule module = moduleRef;
        if (module != null) module.log(Log.INFO, TAG, "recorder control overlay attached");
    }

    private static void onOverlayRemoved(View view) {
        boolean changed = false;
        synchronized (LOCK) {
            if (overlayControlView == view) {
                overlayControlView = null;
                overlayActive = false;
                changed = true;
            }
        }
        if (!changed) return;
        refreshHeartbeat();
        broadcastCurrentState();
        XposedModule module = moduleRef;
        if (module != null) module.log(Log.INFO, TAG, "recorder control overlay removed");
    }

    // ------------------------------------------------------------------ state transitions

    private static void onRecordingStarted(Context context) {
        synchronized (LOCK) {
            if (recordingActive) return;
            Context app = context.getApplicationContext();
            if (appContext == null) appContext = app == null ? context : app;
            recordingActive = true;
            startedAtMillis = System.currentTimeMillis();
            stopServiceIntent = createStopIntent(appContext);
        }
        refreshHeartbeat();
        broadcastCurrentState();
    }

    private static void onRecordingStopped(Context context) {
        boolean changed;
        synchronized (LOCK) {
            changed = recordingActive;
            if (!changed) return;
            recordingActive = false;
            startedAtMillis = 0L;
            stopServiceIntent = null;
        }
        refreshHeartbeat();
        broadcastCurrentState();
    }

    private static void onServiceDestroyed() {
        synchronized (LOCK) {
            recordingActive = false;
            overlayActive = false;
            startedAtMillis = 0L;
            stopServiceIntent = null;
            overlayControlView = null;
        }
        refreshHeartbeat();
        broadcastCurrentState();
    }

    private static void refreshHeartbeat() {
        Handler handler = mainHandler;
        if (handler == null) return;
        boolean active;
        synchronized (LOCK) {
            active = overlayActive || recordingActive;
        }
        handler.removeCallbacks(HEARTBEAT);
        if (active) {
            handler.postDelayed(HEARTBEAT, ScreenRecorderIsland.HEARTBEAT_INTERVAL_MS);
        }
    }

    private static void broadcastCurrentState() {
        Context context;
        int state;
        long started;
        PendingIntent stop;
        PendingIntent sw;
        PendingIntent close;
        PendingIntent folder;
        PendingIntent settings;
        synchronized (LOCK) {
            context = appContext;
            state = recordingActive
                    ? ScreenRecorderIsland.STATE_RECORDING
                    : (overlayActive ? ScreenRecorderIsland.STATE_PREPARED
                    : ScreenRecorderIsland.STATE_IDLE);
            started = state == ScreenRecorderIsland.STATE_RECORDING
                    ? startedAtMillis : 0L;
            stop = state == ScreenRecorderIsland.STATE_RECORDING
                    ? stopServiceIntent : null;
            sw = state == ScreenRecorderIsland.STATE_IDLE ? null : switchIntent;
            close = state == ScreenRecorderIsland.STATE_IDLE ? null : closeIntent;
            folder = state == ScreenRecorderIsland.STATE_IDLE ? null : folderIntent;
            settings = state == ScreenRecorderIsland.STATE_IDLE ? null : settingsIntent;
        }
        if (context == null) return;
        try {
            Intent intent = new Intent(ScreenRecorderIsland.ACTION_STATE)
                    .setPackage(SYSTEMUI_PACKAGE);
            intent.putExtra(ScreenRecorderIsland.EXTRA_STATE, state);
            if (started > 0L) {
                intent.putExtra(ScreenRecorderIsland.EXTRA_STARTED_AT, started);
            }
            if (stop != null) {
                intent.putExtra(ScreenRecorderIsland.EXTRA_STOP_INTENT, stop);
            }
            putPending(intent, ScreenRecorderIsland.EXTRA_CONTROL_SWITCH, sw);
            putPending(intent, ScreenRecorderIsland.EXTRA_CONTROL_CLOSE, close);
            putPending(intent, ScreenRecorderIsland.EXTRA_CONTROL_FOLDER, folder);
            putPending(intent, ScreenRecorderIsland.EXTRA_CONTROL_SETTINGS, settings);
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {
        }
    }

    private static void putPending(Intent intent, String key, PendingIntent value) {
        if (value != null) intent.putExtra(key, value);
    }

    private static PendingIntent createStopIntent(Context context) {
        try {
            Intent stop = new Intent(ScreenRecorderIsland.RECORDER_SERVICE_ACTION);
            stop.setClassName(ScreenRecorderIsland.PACKAGE, ScreenRecorderIsland.SERVICE_CLASS);
            stop.putExtra(ScreenRecorderIsland.EXTRA_STOP_RECORDING, true);
            return PendingIntent.getService(context, STOP_REQUEST_CODE, stop,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ hidden control bridge

    private static boolean ensureControlSetup(Context context) {
        if (context == null) return false;
        Context app = context.getApplicationContext() == null
                ? context : context.getApplicationContext();
        synchronized (LOCK) {
            if (controlReceiver != null
                    && controlToken != null
                    && switchIntent != null
                    && closeIntent != null
                    && folderIntent != null
                    && settingsIntent != null) {
                if (appContext == null) appContext = app;
                return true;
            }
        }

        final String token = UUID.randomUUID().toString();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context receiverContext, Intent intent) {
                if (intent == null
                        || !ScreenRecorderIsland.ACTION_CONTROL.equals(intent.getAction())) {
                    return;
                }
                String incoming = intent.getStringExtra(ScreenRecorderIsland.EXTRA_CONTROL_TOKEN);
                if (incoming == null || !incoming.equals(controlToken)) return;
                String op = intent.getStringExtra(ScreenRecorderIsland.EXTRA_CONTROL_OP);
                if (op != null) {
                    Handler handler = mainHandler;
                    if (handler != null) {
                        handler.post(() -> performControl(op));
                    } else {
                        performControl(op);
                    }
                }
            }
        };
        try {
            app.registerReceiver(receiver,
                    new IntentFilter(ScreenRecorderIsland.ACTION_CONTROL),
                    Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            XposedModule module = moduleRef;
            if (module != null) module.log(Log.WARN, TAG, "register control receiver failed", t);
            return false;
        }

        PendingIntent sw = createControlIntent(app, token,
                ScreenRecorderIsland.OP_SWITCH, CONTROL_REQUEST_BASE + 1);
        PendingIntent close = createControlIntent(app, token,
                ScreenRecorderIsland.OP_CLOSE, CONTROL_REQUEST_BASE + 2);
        PendingIntent folder = createControlIntent(app, token,
                ScreenRecorderIsland.OP_FOLDER, CONTROL_REQUEST_BASE + 3);
        PendingIntent settings = createControlIntent(app, token,
                ScreenRecorderIsland.OP_SETTINGS, CONTROL_REQUEST_BASE + 4);
        boolean complete = sw != null && close != null && folder != null && settings != null;
        synchronized (LOCK) {
            controlToken = token;
            controlReceiver = receiver;
            switchIntent = sw;
            closeIntent = close;
            folderIntent = folder;
            settingsIntent = settings;
            appContext = app;
        }
        return complete;
    }

    private static PendingIntent createControlIntent(Context context, String token,
                                                     String op, int requestCode) {
        try {
            Intent intent = new Intent(ScreenRecorderIsland.ACTION_CONTROL)
                    .setPackage(ScreenRecorderIsland.PACKAGE);
            intent.putExtra(ScreenRecorderIsland.EXTRA_CONTROL_OP, op);
            intent.putExtra(ScreenRecorderIsland.EXTRA_CONTROL_TOKEN, token);
            return PendingIntent.getBroadcast(context, requestCode, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void performControl(String op) {
        View root = overlayControlView;
        if (root == null) return;
        String name;
        int fallback;
        switch (op) {
            case ScreenRecorderIsland.OP_SWITCH:
                name = "screen_record_switch";
                fallback = FALLBACK_SWITCH_ID;
                break;
            case ScreenRecorderIsland.OP_CLOSE:
                name = "time_close";
                fallback = FALLBACK_CLOSE_ID;
                break;
            case ScreenRecorderIsland.OP_FOLDER:
                name = "float_folder";
                fallback = FALLBACK_FOLDER_ID;
                break;
            case ScreenRecorderIsland.OP_SETTINGS:
                name = "float_settings";
                fallback = FALLBACK_SETTINGS_ID;
                break;
            default:
                return;
        }
        int id = root.getResources().getIdentifier(
                name, "id", ScreenRecorderIsland.PACKAGE);
        if (id == 0) id = fallback;
        View target = root.findViewById(id);
        if (target != null) target.performClick();
    }
}
