package com.islandblock.superisland;

/**
 * 同进程内界面和后台服务共享的轻量状态。
 */
final class BridgeStatus {
    static volatile String sdkState = "未启动";
    static volatile boolean engineRunning = false;
    static volatile boolean listenerConnected = false;
    static volatile boolean keepAliveRunning = false;
    static volatile String lastEvent = "";
    static volatile String lastResult = "";

    private BridgeStatus() {
    }
}
