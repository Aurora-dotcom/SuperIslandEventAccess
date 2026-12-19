package com.islandblock.superisland;

import android.app.Application;

/**
 * 应用进程入口：初始化日志和 LSPosed RemotePreferences 服务监听。
 */
public final class BridgeApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        BridgeLog.init(this);
        XposedPrefs.init(this);
    }
}
