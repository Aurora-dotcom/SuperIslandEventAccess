package com.islandblock.superisland;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 通过 LSPosed 的 RemotePreferences 把设置页的屏蔽/桥接开关送到系统界面进程。
 * Hook 侧只能读；模块 App 侧通过 XposedService 可写。
 */
final class XposedPrefs {
    private static final String PREFS = "superisland";
    private static final String KEY_PREFER_NATIVE = "native_island_priority";
    private static final String KEY_THIRD_PARTY_APPS = "third_party_island_apps";
    private static final String KEY_SYSTEM_APPS_DISABLED = "system_island_disabled_apps";
    private static final String[] SYNC_KEYS = {
            KEY_PREFER_NATIVE,
            "bridge_live_activities",
            "bridge_voice",
            "close_island_on_headphone",
            "auto_close_dsh_tasks",
            "event_access_enabled",
            "event_notifications",
            "event_calls",
            "event_clocks",
            "event_recording",
            "event_screen_recording",
            "event_power",
            "event_audio",
            "event_switches"
    };

    private static volatile boolean initialized;
    private static volatile Context appContext;
    private static volatile SharedPreferences remotePrefs;
    private static volatile XposedService service;
    private static final AtomicBoolean REFRESH_PENDING = new AtomicBoolean(false);

    private XposedPrefs() {
    }

    static void init(Context context) {
        if (initialized || context == null) return;
        synchronized (XposedPrefs.class) {
            if (initialized) return;
            initialized = true;
            appContext = context.getApplicationContext();
            try {
                XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                    @Override
                    public void onServiceBind(XposedService bound) {
                        service = bound;
                        try {
                            remotePrefs = bound.getRemotePreferences(PREFS);
                            BridgeLog.i("lsposed remote preferences bound");
                            syncAll();
                        } catch (Throwable t) {
                            remotePrefs = null;
                            BridgeLog.e("lsposed remote preferences unavailable", t);
                        }
                    }

                    @Override
                    public void onServiceDied(XposedService died) {
                        if (service == died) {
                            service = null;
                            remotePrefs = null;
                            BridgeLog.i("lsposed remote preferences died");
                        }
                    }
                });
            } catch (Throwable t) {
                BridgeLog.e("lsposed service register failed", t);
            }
        }
    }

    static boolean isAvailable() {
        return remotePrefs != null;
    }

    /**
     * 同时写本地和远程偏好；远程服务尚未连接时先保存本地，待连接时自动同步。
     */
    static boolean setBoolean(String key, boolean enabled) {
        Context context = appContext;
        if (context == null) return false;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(key, enabled).apply();
        SharedPreferences remote = remotePrefs;
        if (remote == null) return false;
        try {
            remote.edit().putBoolean(key, enabled).apply();
            scheduleHookRefresh();
            return true;
        } catch (Throwable t) {
            BridgeLog.e("lsposed remote preferences write failed", t);
            return false;
        }
    }

    static boolean setStringSet(String key, Set<String> values) {
        Context context = appContext;
        if (context == null) return false;
        Set<String> copy = values == null ? new HashSet<String>() : new HashSet<String>(values);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putStringSet(key, copy).apply();
        SharedPreferences remote = remotePrefs;
        if (remote == null) return false;
        try {
            remote.edit().putStringSet(key, copy).apply();
            scheduleHookRefresh();
            return true;
        } catch (Throwable t) {
            BridgeLog.e("lsposed remote preferences write failed", t);
            return false;
        }
    }

    private static void syncAll() {
        Context context = appContext;
        SharedPreferences remote = remotePrefs;
        if (context == null || remote == null) return;
        try {
            SharedPreferences local = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            SharedPreferences.Editor editor = remote.edit();
            for (String key : SYNC_KEYS) {
                boolean defaultValue = !KEY_PREFER_NATIVE.equals(key);
                editor.putBoolean(key, local.getBoolean(key, defaultValue));
            }
            Set<String> thirdParty = local.getStringSet(
                    KEY_THIRD_PARTY_APPS, null);
            editor.putStringSet(KEY_THIRD_PARTY_APPS, thirdParty == null
                    ? new HashSet<String>() : new HashSet<String>(thirdParty));
            Set<String> systemDisabled = local.getStringSet(
                    KEY_SYSTEM_APPS_DISABLED, null);
            editor.putStringSet(KEY_SYSTEM_APPS_DISABLED, systemDisabled == null
                    ? new HashSet<String>() : new HashSet<String>(systemDisabled));
            editor.apply();
            scheduleHookRefresh();
        } catch (Throwable t) {
            BridgeLog.e("lsposed remote preferences sync failed", t);
        }
    }

    /**
     * RemotePreferences 的监听可能在部分 LSPosed 版本上不可靠；
     * 写入后主动让 SystemUI 内的桥接引擎重新读取设置并刷新当前卡片。
     */
    private static void scheduleHookRefresh() {
        if (!REFRESH_PENDING.compareAndSet(false, true)) return;
        Thread thread = new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                Thread.sleep(160L);
                connection = (HttpURLConnection) new URL(
                        "http://127.0.0.1:" + LocalLogServer.PORT + "/refresh")
                        .openConnection();
                connection.setConnectTimeout(400);
                connection.setReadTimeout(400);
                connection.setRequestMethod("GET");
                connection.getResponseCode();
            } catch (Throwable ignored) {
            } finally {
                try {
                    if (connection != null) connection.disconnect();
                } catch (Throwable ignored) {
                }
                REFRESH_PENDING.set(false);
            }
        }, "IslandBridgeRefresh");
        thread.setDaemon(true);
        thread.start();
    }
}
