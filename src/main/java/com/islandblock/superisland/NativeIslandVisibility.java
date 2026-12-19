package com.islandblock.superisland;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 系统界面进程内共享“当前原生超级岛正在显示哪些应用”的状态。
 *
 * SuperIslandBlocker 在原生岛内容显示/隐藏时更新；BridgeEngine 在原生岛优先
 * 模式下据此隐藏同应用的星流桥接卡，从而避免两个岛同时出现。无法解析包名时
 * 计入 unknown，桥接侧会保守地隐藏所有通知卡。
 */
final class NativeIslandVisibility {
    private static final String UNKNOWN = "\u0000unknown";
    private static final Object LOCK = new Object();
    private static final IdentityHashMap<Object, String> VISIBLE_VIEWS = new IdentityHashMap<>();
    private static final Map<String, Integer> COUNTS = new HashMap<>();
    private static volatile boolean trackingAvailable = false;

    private NativeIslandVisibility() {
    }

    static void setTrackingAvailable(boolean available) {
        trackingAvailable = available;
    }

    static boolean isTrackingAvailable() {
        return trackingAvailable;
    }

    static boolean show(Object view, String pkg) {
        if (view == null) return false;
        String key = pkg == null || pkg.isEmpty() ? UNKNOWN : pkg;
        boolean changed = false;
        synchronized (LOCK) {
            String previous = VISIBLE_VIEWS.put(view, key);
            if (previous != null && previous.equals(key)) return false;
            if (previous != null) {
                decrementLocked(previous);
            }
            incrementLocked(key);
            changed = true;
        }
        if (changed) notifyBridge();
        return changed;
    }

    static boolean hide(Object view) {
        if (view == null) return false;
        boolean changed = false;
        synchronized (LOCK) {
            String previous = VISIBLE_VIEWS.remove(view);
            if (previous != null) {
                decrementLocked(previous);
                changed = true;
            }
        }
        if (changed) notifyBridge();
        return changed;
    }

    static boolean isPackageVisible(String pkg) {
        if (pkg == null) return false;
        synchronized (LOCK) {
            Integer count = COUNTS.get(pkg);
            return count != null && count > 0;
        }
    }

    static boolean hasUnknownVisible() {
        synchronized (LOCK) {
            Integer count = COUNTS.get(UNKNOWN);
            return count != null && count > 0;
        }
    }

    private static void incrementLocked(String key) {
        Integer count = COUNTS.get(key);
        COUNTS.put(key, count == null ? 1 : count + 1);
    }

    private static void decrementLocked(String key) {
        Integer count = COUNTS.get(key);
        if (count == null) return;
        if (count <= 1) {
            COUNTS.remove(key);
        } else {
            COUNTS.put(key, count - 1);
        }
    }

    private static void notifyBridge() {
        try {
            HookRuntime.notifyNativeIslandVisibilityChanged();
        } catch (Throwable ignored) {
        }
    }
}
