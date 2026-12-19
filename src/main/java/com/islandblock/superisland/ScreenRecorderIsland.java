package com.islandblock.superisland;

/**
 * Shared contract between the Screen Recorder process hook and SystemUI.
 */
final class ScreenRecorderIsland {
    static final String PACKAGE = "com.miui.screenrecorder";
    static final String SERVICE_CLASS =
            "com.miui.screenrecorder.service.RecorderService";
    static final String RECORDER_SERVICE_ACTION =
            "miui.intent.screenrecorder.RECORDER_SERVICE";
    static final String EXTRA_STOP_RECORDING = "stop_screenrecorder";

    static final String ACTION_STATE =
            "com.islandblock.superisland.action.SCREEN_RECORDER_STATE";
    static final String EXTRA_STATE = "state";
    static final int STATE_IDLE = 0;
    static final int STATE_PREPARED = 1;
    static final int STATE_RECORDING = 2;
    static final String EXTRA_STARTED_AT = "started_at";
    static final String EXTRA_STOP_INTENT = "stop_intent";
    static final String EXTRA_CONTROL_SWITCH = "control_switch";
    static final String EXTRA_CONTROL_CLOSE = "control_close";
    static final String EXTRA_CONTROL_FOLDER = "control_folder";
    static final String EXTRA_CONTROL_SETTINGS = "control_settings";

    static final String ACTION_CONTROL =
            "com.islandblock.superisland.action.SCREEN_RECORDER_CONTROL";
    static final String EXTRA_CONTROL_OP = "op";
    static final String EXTRA_CONTROL_TOKEN = "token";
    static final String OP_SWITCH = "switch";
    static final String OP_CLOSE = "close";
    static final String OP_FOLDER = "folder";
    static final String OP_SETTINGS = "settings";

    static final String OVERLAY_TITLE = "StableScreenRecorderCore";
    static final String ANIMATION_TITLE = "ScreenRecorderAnimation";

    static final String CARD_ID = "state:screen_record";
    static final long HEARTBEAT_INTERVAL_MS = 3000L;
    static final long HEARTBEAT_TIMEOUT_MS = 10000L;

    private ScreenRecorderIsland() {}
}
