package com.islandblock.superisland;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

/**
 * 屏蔽小米 HyperOS 超级岛的 LSPosed 模块。
 *
 * 只处理显示层：强制小米超级岛窗口处于临时隐藏状态，并拦截所有"恢复显示"调用。
 * 不修改通知、不删除 miui.focus.* 等通知参数，星流等模块仍可读取小米原生岛数据
 * 并在自己的星河岛中显示。
 */
public final class SuperIslandBlocker extends XposedModule {
    private static final String TAG = "SuperIslandBlock";
    private static final String SYSTEMUI = "com.android.systemui";
    private static final String PLUGIN = "miui.systemui.plugin";
    private static final String SETTINGS = "com.android.settings";
    private static final String SCREEN_RECORDER = "com.miui.screenrecorder";
    private static final String PREFS = "superisland";
    private static final String KEY_PREFER_NATIVE = "native_island_priority";

    private static final String CLS_STATE =
            "miui.systemui.dynamicisland.window.DynamicIslandWindowState";
    private static final String CLS_VIEW =
            "miui.systemui.dynamicisland.window.DynamicIslandWindowView";
    private static final String CLS_CONTROLLER =
            "miui.systemui.dynamicisland.window.DynamicIslandWindowViewController";
    private static final String CLS_CONTENT =
            "miui.systemui.dynamicisland.window.content.DynamicIslandContentView";
    private static final String CLS_PLUGIN_FACTORY =
            "com.android.systemui.shared.plugins.PluginInstance$PluginFactory";
    private static final String CLS_SYSTEMUI_APP =
            "com.android.systemui.application.impl.SystemUIApplicationImpl";
    private static final String CLS_SYSTEMUI_APP_LEGACY =
            "com.android.systemui.SystemUIApplication";
    private static final String CLS_NOTIFICATION_LISTENER =
            "com.android.systemui.statusbar.notification.MiuiNotificationListener";
    private static final String CLS_NOTIFICATION_LISTENER_LEGACY =
            "com.android.systemui.statusbar.NotificationListener";

    private final Set<Class<?>> hookedClasses = Collections.synchronizedSet(new HashSet<Class<?>>());

    private volatile Object controller;
    private volatile Method controllerStatusBarAppearance;
    private volatile Handler mainHandler;
    private volatile boolean hideScheduled = false;
    private volatile boolean bridgeUidHookInstalled = false;

    /**
     * 默认屏蔽原生超级岛、只显示星流卡。只有用户明确开启「原生岛优先」
     * 后才保留原生岛，并由桥接侧隐藏同应用的星流重复卡。
     */
    private boolean isBlockEnabled() {
        try {
            SharedPreferences prefs = getRemotePreferences(PREFS);
            if (prefs == null) return true;
            if (!prefs.getBoolean("event_access_enabled", true)) return false;
            return !prefs.getBoolean(KEY_PREFER_NATIVE, false);
        } catch (Throwable t) {
            return true;
        }
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        if (SETTINGS.equals(param.getPackageName())) {
            SettingsEntryHook.install(this, param.getDefaultClassLoader());
            return;
        }
        if (SCREEN_RECORDER.equals(param.getPackageName())) {
            ScreenRecorderIslandHook.install(this, param.getDefaultClassLoader());
            return;
        }
        if (!isTarget(param.getPackageName())) return;
        ClassLoader loader = param.getDefaultClassLoader();
        install(loader);
        if (SYSTEMUI.equals(param.getPackageName())) {
            hookPluginFactory(loader);
            try {
                LocalLogServer.startProbe();
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "start hook probe server failed", t);
            }
        }
        log(Log.INFO, TAG, "package loaded: " + param.getPackageName());
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (SETTINGS.equals(param.getPackageName())) {
            SettingsEntryHook.install(this, param.getClassLoader());
            return;
        }
        if (SCREEN_RECORDER.equals(param.getPackageName())) {
            ScreenRecorderIslandHook.install(this, param.getClassLoader());
            return;
        }
        if (!isTarget(param.getPackageName())) return;
        ClassLoader loader = param.getClassLoader();
        install(loader);
        if (SYSTEMUI.equals(param.getPackageName())) {
            hookPluginFactory(loader);
            try {
                LocalLogServer.startProbe();
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "start hook probe server failed", t);
            }
        }
    }

    private static boolean isTarget(String pkg) {
        return SYSTEMUI.equals(pkg) || PLUGIN.equals(pkg);
    }

    private void install(ClassLoader loader) {
        if (loader == null) return;
        try {
            hookIslandState(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook island state failed", t);
        }
        try {
            hookIslandView(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook island view failed", t);
        }
        try {
            hookIslandController(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook island controller failed", t);
        }
        try {
            hookIslandContentVisibility(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook island content visibility failed", t);
        }
        try {
            hookSystemUiApplication(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook systemui application failed", t);
        }
        try {
            hookNotificationListener(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook notification listener failed", t);
        }
        try {
            hookCameraManager(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook camera manager failed", t);
        }
        try {
            hookActiveNotificationReads(loader);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook active notification reads failed", t);
        }
        try {
            BridgeLog.i("native island mode="
                    + (isBlockEnabled() ? "block" : "native-priority"));
        } catch (Throwable ignored) {
        }
    }

    private Class<?> findClass(ClassLoader loader, String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- state

    private void hookIslandState(ClassLoader loader) {
        Class<?> state = findClass(loader, CLS_STATE);
        if (state == null || !hookedClasses.add(state)) return;
        int count = 0;
        try {
            for (Method method : state.getDeclaredMethods()) {
                String name = method.getName();
                if ("isTempHidden".equals(name) && method.getParameterCount() == 1
                        && method.getReturnType() == boolean.class) {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> isBlockEnabled() ? Boolean.TRUE : chain.proceed());
                    count++;
                    log(Log.INFO, TAG, "hooked " + CLS_STATE + "#isTempHidden");
                } else if ("updateStatusBarDisappearance".equals(name)
                        && method.getParameterCount() == 1
                        && method.getParameterTypes()[0] == boolean.class) {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> isBlockEnabled()
                                    ? chain.proceed(new Object[]{Boolean.TRUE})
                                    : chain.proceed());
                    count++;
                    log(Log.INFO, TAG, "hooked " + CLS_STATE + "#updateStatusBarDisappearance");
                }
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install state hooks failed", t);
        }
        if (count == 0) {
            hookedClasses.remove(state);
            log(Log.WARN, TAG, "no usable hooks on " + CLS_STATE);
        }
    }

    // ---------------------------------------------------------------- view

    private void hookIslandView(ClassLoader loader) {
        Class<?> view = findClass(loader, CLS_VIEW);
        if (view == null || !hookedClasses.add(view)) return;
        boolean ok = false;
        try {
            for (Method method : view.getDeclaredMethods()) {
                if (!"onIslandTempHide".equals(method.getName())
                        || method.getParameterCount() != 2) {
                    continue;
                }
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            if (!isBlockEnabled()) return chain.proceed();
                            List<Object> args = chain.getArgs();
                            Object[] newArgs = args.toArray(new Object[0]);
                            newArgs[0] = Boolean.TRUE;
                            return chain.proceed(newArgs);
                        });
                ok = true;
                log(Log.INFO, TAG, "hooked " + CLS_VIEW + "#onIslandTempHide");
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install view hooks failed", t);
        }
        if (!ok) {
            hookedClasses.remove(view);
            log(Log.WARN, TAG, "onIslandTempHide not found in " + CLS_VIEW);
        }
    }

    // ---------------------------------------------------------- content visibility

    /**
     * 记录原生超级岛当前显示的应用。系统界面的 DynamicIslandContentView 在
     * showIslandLayout / hideIslandLayout 时会给出当前岛内容；从岛数据里的
     * miui.sbn（或 miui.pkg.name）取出包名，供 BridgeEngine 隐藏同应用的星流卡。
     */
    private void hookIslandContentVisibility(ClassLoader loader) {
        Class<?> content = findClass(loader, CLS_CONTENT);
        if (content == null || !hookedClasses.add(content)) return;
        int count = 0;
        try {
            for (Method method : content.getDeclaredMethods()) {
                if (method.getParameterCount() != 0) continue;
                final boolean show = "showIslandLayout".equals(method.getName());
                final boolean hide = "hideIslandLayout".equals(method.getName());
                if (!show && !hide) continue;
                try {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object view = chain.getThisObject();
                                String pkg = show ? nativeIslandPackage(view) : null;
                                Object result = chain.proceed();
                                try {
                                    if (show) {
                                        if (pkg == null) pkg = nativeIslandPackage(view);
                                        if (NativeIslandVisibility.show(view, pkg)) {
                                            BridgeLog.i("native island show pkg=" + pkg);
                                        }
                                    } else {
                                        if (NativeIslandVisibility.hide(view)) {
                                            BridgeLog.i("native island hide t="
                                                    + (view == null ? "null"
                                                    : view.getClass().getSimpleName()));
                                        }
                                    }
                                } catch (Throwable t) {
                                    log(Log.WARN, TAG, "native island visibility update failed: " + t);
                                }
                                return result;
                            });
                    count++;
                    log(Log.INFO, TAG, "hooked " + CLS_CONTENT + "#" + method.getName());
                } catch (Throwable t) {
                    log(Log.WARN, TAG, "hook content method failed " + method.getName(), t);
                }
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install content visibility hooks failed", t);
        }
        if (count > 0) {
            NativeIslandVisibility.setTrackingAvailable(true);
            BridgeLog.i("native island visibility available");
            HookRuntime.notifyNativeIslandVisibilityChanged();
        } else {
            hookedClasses.remove(content);
            log(Log.WARN, TAG, "no content visibility hooks found");
        }
    }

    private static String nativeIslandPackage(Object view) {
        if (view == null) return null;
        try {
            Object data = invokeNoArg(view, "getCurrentIslandData");
            if (data == null) {
                Object state = invokeNoArg(view, "getState");
                if (state != null) {
                    data = invokeNoArg(state, "getCurrentIslandData");
                    if (data == null) data = invokeNoArg(state, "getIslandData");
                }
            }
            Bundle extras = null;
            if (data != null) {
                Object raw = invokeNoArg(data, "getExtras");
                if (raw instanceof Bundle) extras = (Bundle) raw;
                if (extras == null) {
                    Object pkg = invokeNoArg(data, "getPackageName");
                    if (pkg instanceof String && !((String) pkg).isEmpty()) return (String) pkg;
                }
            }
            if (extras == null) {
                Object raw = invokeNoArg(view, "getExtras");
                if (raw instanceof Bundle) extras = (Bundle) raw;
            }
            if (extras != null) {
                try {
                    StatusBarNotification sbn = extras.getParcelable(
                            "miui.sbn", StatusBarNotification.class);
                    if (sbn != null) return sbn.getPackageName();
                } catch (Throwable ignored) {
                }
                String pkg = extras.getString("hyperisland_source_pkg");
                if (pkg == null) pkg = extras.getString("miui.pkg.name");
                if (pkg == null) pkg = extras.getString("miui.sbn.pkg");
                if (pkg != null && !pkg.trim().isEmpty()) return pkg.trim();
            }
            Object pkg = invokeNoArg(view, "getPackageName");
            if (pkg instanceof String && !((String) pkg).isEmpty()) return (String) pkg;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Object invokeNoArg(Object target, String name) {
        if (target == null) return null;
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Method method = type.getDeclaredMethod(name);
                method.setAccessible(true);
                return method.invoke(target);
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- controller

    private void hookIslandController(ClassLoader loader) {
        Class<?> controllerClass = findClass(loader, CLS_CONTROLLER);
        if (controllerClass == null || !hookedClasses.add(controllerClass)) return;
        boolean hooked = false;
        try {
            for (Method method : controllerClass.getDeclaredMethods()) {
                String name = method.getName();
                if ("statusBarAppearance".equals(name) && method.getParameterCount() == 1
                        && method.getParameterTypes()[0] == boolean.class) {
                    method.setAccessible(true);
                    controllerStatusBarAppearance = method;
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                noteController(chain.getThisObject());
                                return isBlockEnabled()
                                        ? chain.proceed(new Object[]{Boolean.TRUE})
                                        : chain.proceed();
                            });
                    hooked = true;
                    log(Log.INFO, TAG, "hooked " + CLS_CONTROLLER + "#statusBarAppearance");
                } else if ("start".equals(name) && method.getParameterCount() == 0) {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                noteController(chain.getThisObject());
                                if (isBlockEnabled()) scheduleHide();
                                return result;
                            });
                    hooked = true;
                    log(Log.INFO, TAG, "hooked " + CLS_CONTROLLER + "#start");
                }
            }
            for (Constructor<?> ctor : controllerClass.getDeclaredConstructors()) {
                try {
                    hook(ctor).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                noteController(chain.getThisObject());
                                return result;
                            });
                    hooked = true;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install controller hooks failed", t);
        }
        if (!hooked) {
            hookedClasses.remove(controllerClass);
            log(Log.WARN, TAG, "no usable hooks on " + CLS_CONTROLLER);
        }
    }

    private void noteController(Object instance) {
        if (instance == null) return;
        controller = instance;
    }

    // ------------------------------------------------------------ bridge hooks

    /**
     * 星流自带的手电筒状态卡没有开关。通过拦截外部模块对
     * CameraManager.registerTorchCallback 的注册，只让系统界面自身及本模块的
     * 回调生效；星流这类外部卡不再生成，改由桥接的带 ToggleButton 手电筒卡接管。
     */
    private void hookCameraManager(ClassLoader loader) {
        Class<?> cameraManager = findClass(loader, "android.hardware.camera2.CameraManager");
        if (cameraManager == null || !hookedClasses.add(cameraManager)) return;
        int count = 0;
        try {
            for (Method method : cameraManager.getDeclaredMethods()) {
                if (!"registerTorchCallback".equals(method.getName())
                        || method.getParameterCount() < 1) {
                    continue;
                }
                Class<?> first = method.getParameterTypes()[0];
                if (first == null || !first.getName().endsWith("TorchCallback")) continue;
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            try {
                                Object callback = chain.getArgs().get(0);
                                if (callback != null) {
                                    String callbackClass = callback.getClass().getName();
                                    if (!isAllowedTorchCallback(callbackClass)
                                            && isSystemStatesEnabled()) {
                                        BridgeLog.i("blocked external torch callback "
                                                + callbackClass);
                                        return null;
                                    }
                                }
                            } catch (Throwable t) {
                                log(Log.WARN, TAG, "torch callback filter failed: " + t);
                            }
                            return chain.proceed();
                        });
                count++;
                log(Log.INFO, TAG, "hooked CameraManager#registerTorchCallback");
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install torch callback filter failed", t);
        }
        if (count == 0) log(Log.WARN, TAG, "registerTorchCallback not found");
    }

    private boolean isSystemStatesEnabled() {
        try {
            SharedPreferences prefs = getRemotePreferences(PREFS);
            return prefs == null
                    || (prefs.getBoolean("event_access_enabled", true)
                    && prefs.getBoolean("event_switches", true));
        } catch (Throwable t) {
            return true;
        }
    }

    private static boolean isAllowedTorchCallback(String className) {
        if (className == null) return true;
        return className.startsWith("com.islandblock.superisland")
                || className.startsWith("com.android.")
                || className.startsWith("android.")
                || className.startsWith("miui.")
                || className.startsWith("com.miui.")
                || className.startsWith("com.xiaomi.")
                || className.startsWith("com.google.android.");
    }

    /**
     * 系统界面启动时星流会从活动通知列表恢复原生卡片；
     * 这里同样在返回前清洗标题和 miui.focus JSON，让恢复出来的卡片也不要显示 HTML。
     */
    private void hookActiveNotificationReads(ClassLoader loader) {
        Class<?> service = findClass(loader,
                "android.service.notification.NotificationListenerService");
        if (service == null || !hookedClasses.add(service)) return;
        int count = 0;
        try {
            for (Method method : service.getDeclaredMethods()) {
                if (!"getActiveNotifications".equals(method.getName())) continue;
                if (method.getReturnType() != StatusBarNotification[].class) continue;
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            try {
                                if (result instanceof StatusBarNotification[]) {
                                    for (StatusBarNotification sbn :
                                            (StatusBarNotification[]) result) {
                                        TextSanitizer.sanitizePostedNotification(sbn);
                                    }
                                }
                            } catch (Throwable t) {
                                log(Log.WARN, TAG,
                                        "sanitize active notification failed: " + t);
                            }
                            return result;
                        });
                count++;
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "install active notification filter failed", t);
        }
        if (count == 0) {
            log(Log.WARN, TAG, "NotificationListenerService#getActiveNotifications not found");
        } else {
            log(Log.INFO, TAG, "hooked NotificationListenerService#getActiveNotifications");
        }
    }

    private void hookSystemUiApplication(ClassLoader loader) {
        for (String className : new String[]{CLS_SYSTEMUI_APP, CLS_SYSTEMUI_APP_LEGACY}) {
            Class<?> application = findClass(loader, className);
            if (application == null || !hookedClasses.add(application)) continue;
            boolean found = false;
            try {
                for (Method method : application.getDeclaredMethods()) {
                    if (!"onCreate".equals(method.getName())
                            || method.getParameterCount() != 0) {
                        continue;
                    }
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                try {
                                    Object self = chain.getThisObject();
                                    if (self instanceof Context) startBridge((Context) self);
                                } catch (Throwable t) {
                                    log(Log.ERROR, TAG, "start bridge in systemui app failed", t);
                                }
                                return result;
                            });
                    found = true;
                    log(Log.INFO, TAG, "hooked " + className + "#onCreate");
                }
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "hook " + className + " failed", t);
            }
            if (!found) log(Log.WARN, TAG, className + "#onCreate not found");
            BridgeLog.i("hook " + className + "#onCreate count=" + (found ? 1 : 0));
        }
    }

    private void hookNotificationListener(ClassLoader loader) {
        hookNotificationListenerClass(loader, CLS_NOTIFICATION_LISTENER);
        hookNotificationListenerClass(loader, CLS_NOTIFICATION_LISTENER_LEGACY);
    }

    private void hookNotificationListenerClass(ClassLoader loader, String className) {
        Class<?> listener = findClass(loader, className);
        if (listener == null || !hookedClasses.add(listener)) return;
        int count = 0;
        try {
            for (Method method : listener.getDeclaredMethods()) {
                String name = method.getName();
                int params = method.getParameterCount();
                boolean notificationArg = params >= 1
                        && method.getParameterTypes()[0] == StatusBarNotification.class;
                if ("onNotificationPosted".equals(name) && notificationArg) {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object postedArg = null;
                                try {
                                    postedArg = chain.getArgs().get(0);
                                    if (postedArg instanceof StatusBarNotification) {
                                        // 在星流、系统原生卡片处理之前，先把通知里的
                                        // 原始 HTML（如淘宝外卖 <font>）清洗成可读文字。
                                        TextSanitizer.sanitizePostedNotification(
                                                (StatusBarNotification) postedArg);
                                    }
                                } catch (Throwable t) {
                                    log(Log.WARN, TAG,
                                            "sanitize posted notification failed: " + t);
                                }
                                Object result = chain.proceed();
                                try {
                                    NotificationListenerService service =
                                            asNotificationListener(chain.getThisObject());
                                    if (service != null) {
                                        startBridge(service);
                                        HookRuntime.attachListener(service);
                                        if (postedArg instanceof StatusBarNotification) {
                                            HookRuntime.postNotification(
                                                    (StatusBarNotification) postedArg);
                                        }
                                    }
                                } catch (Throwable t) {
                                    log(Log.ERROR, TAG, "notification posted bridge failed", t);
                                }
                                return result;
                            });
                    count++;
            log(Log.INFO, TAG, "hooked NotificationListener#onNotificationPosted");
                } else if ("onNotificationRemoved".equals(name) && notificationArg) {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                try {
                                    NotificationListenerService service =
                                            asNotificationListener(chain.getThisObject());
                                    if (service != null) {
                                        startBridge(service);
                                        HookRuntime.attachListener(service);
                                        Object arg = chain.getArgs().get(0);
                                        if (arg instanceof StatusBarNotification) {
                                            HookRuntime.removeNotification(
                                                    (StatusBarNotification) arg);
                                        }
                                    }
                                } catch (Throwable t) {
                                    log(Log.ERROR, TAG, "notification removed bridge failed", t);
                                }
                                return result;
                            });
                    count++;
                    log(Log.INFO, TAG, "hooked NotificationListener#onNotificationRemoved");
                } else if ("onListenerConnected".equals(name) && params == 0) {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                try {
                                    NotificationListenerService service =
                                            asNotificationListener(chain.getThisObject());
                                    if (service != null) {
                                        startBridge(service);
                                        HookRuntime.listenerConnected(service);
                                    }
                                } catch (Throwable t) {
                                    log(Log.ERROR, TAG, "listener connected bridge failed", t);
                                }
                                return result;
                            });
                    count++;
                    log(Log.INFO, TAG, "hooked NotificationListener#onListenerConnected");
                } else if ("onListenerDisconnected".equals(name) && params == 0) {
                    hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                try {
                                    HookRuntime.listenerDisconnected();
                                } catch (Throwable ignored) {
                                }
                                return result;
                            });
                    count++;
                    log(Log.INFO, TAG, "hooked NotificationListener#onListenerDisconnected");
                }
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook NotificationListener failed", t);
        }
        if (count == 0) {
            log(Log.WARN, TAG, "no bridge notification hooks installed");
        }
        BridgeLog.i("hook listener " + className + " methods=" + count);
    }

    private static NotificationListenerService asNotificationListener(Object instance) {
        if (instance instanceof NotificationListenerService) {
            return (NotificationListenerService) instance;
        }
        return null;
    }

    private void startBridge(Context context) {
        if (context == null) return;
        if (!bridgeUidHookInstalled) {
            try {
                installPackageOwnershipHook(context);
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "install package ownership hook failed", t);
            }
        }
        if (HookRuntime.isStarted()) return;
        BridgeLog.i("startBridge from " + context.getClass().getName());
        SharedPreferences prefs = null;
        try {
            prefs = getRemotePreferences(PREFS);
        } catch (Throwable t) {
            log(Log.WARN, TAG, "read remote preferences failed: " + t);
        }
        try {
            HookRuntime.start(context, prefs);
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "start hook bridge runtime failed", t);
            BridgeLog.e("startBridge failed", t);
        }
    }

    /**
     * 星流会话校验 Binder 调用者 UID 是否拥有 source 包。桥接实际运行在系统界面
     * 进程，因此仅在星流协议栈查询自己 UID 的包列表时，把模块包加入结果。
     */
    private void installPackageOwnershipHook(Context context) {
        if (bridgeUidHookInstalled) return;
        Class<?> pmClass = context.getPackageManager().getClass();
        Method method = findMethodInHierarchy(pmClass, "getPackagesForUid", int.class);
        if (method == null) {
            log(Log.WARN, TAG, "getPackagesForUid method not found");
            return;
        }
        hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        if (result instanceof String[]) {
                            Object arg = chain.getArgs().get(0);
                            if (arg instanceof Integer
                                    && ((Integer) arg) == android.os.Process.myUid()
                                    && HookRuntime.isStarCaller()) {
                                return HookRuntime.withOwnPackage((String[]) result);
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    return result;
                });
        bridgeUidHookInstalled = true;
        log(Log.INFO, TAG, "hooked PackageManager#getPackagesForUid for star bridge");
    }

    private static Method findMethodInHierarchy(Class<?> clazz, String name,
                                                Class<?>... params) {
        for (Class<?> current = clazz; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredMethod(name, params);
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    private void scheduleHide() {
        if (hideScheduled) return;
        Handler handler = handler();
        if (handler == null) return;
        hideScheduled = true;
        handler.postDelayed(() -> {
            hideScheduled = false;
            hideNow();
        }, 800L);
    }

    private void hideNow() {
        if (!isBlockEnabled()) return;
        Object instance = controller;
        Method method = controllerStatusBarAppearance;
        if (instance == null || method == null) return;
        try {
            method.invoke(instance, Boolean.TRUE);
            log(Log.INFO, TAG, "forced island hidden");
        } catch (Throwable t) {
            log(Log.WARN, TAG, "force hide failed: " + t);
        }
    }

    private Handler handler() {
        Handler h = mainHandler;
        if (h != null) return h;
        try {
            h = new Handler(Looper.getMainLooper());
            mainHandler = h;
            return h;
        } catch (Throwable t) {
            return null;
        }
    }

    // ---------------------------------------------------------------- plugin loader

    private void hookPluginFactory(ClassLoader loader) {
        Class<?> factory = findClass(loader, CLS_PLUGIN_FACTORY);
        if (factory == null || !hookedClasses.add(factory)) return;
        try {
            for (Method method : factory.getDeclaredMethods()) {
                if (!"createPluginContext".equals(method.getName())) continue;
                hook(method).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            if (result instanceof Context) {
                                ClassLoader pluginLoader = ((Context) result).getClassLoader();
                                if (pluginLoader != null && pluginLoader != loader) {
                                    install(pluginLoader);
                                }
                            }
                            return result;
                        });
                log(Log.INFO, TAG, "hooked PluginFactory#createPluginContext");
            }
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "hook plugin factory failed", t);
        }
    }
}
