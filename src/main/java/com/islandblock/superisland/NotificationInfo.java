package com.islandblock.superisland;

import android.app.Notification;
import android.app.PendingIntent;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.widget.RemoteViews;

/**
 * 通知在回调时拍下的快照，避免把 Notification 对象带到其它线程。
 */
final class NotificationInfo {
    final String key;
    final String pkg;
    final String title;
    final String text;
    final String category;
    final String template;
    final String focusParam;
    final String focusChannel;
    final RemoteViews focusIslandExpand;
    final RemoteViews focusContent;
    final RemoteViews contentView;
    final RemoteViews bigContentView;
    final boolean hasFocusExtras;
    final boolean callLikely;
    final boolean chronometer;
    final boolean chronometerCountDown;
    final boolean ongoing;
    final int progress;
    final int progressMax;
    final boolean progressIndeterminate;
    final long when;
    final long postTime;
    final int visibility;
    final int flags;
    final Notification.Action[] actions;
    final PendingIntent contentIntent;

    private NotificationInfo(String key, String pkg, String title, String text,
                             String category, String template, String focusParam,
                             String focusChannel, RemoteViews focusIslandExpand,
                             RemoteViews focusContent, RemoteViews contentView,
                             RemoteViews bigContentView,
                             boolean hasFocusExtras, boolean callLikely,
                             boolean chronometer, boolean chronometerCountDown,
                             boolean ongoing, int progress, int progressMax,
                             boolean progressIndeterminate, long when, long postTime,
                             int visibility, int flags,
                             Notification.Action[] actions, PendingIntent contentIntent) {
        this.key = key;
        this.pkg = pkg;
        this.title = title;
        this.text = text;
        this.category = category;
        this.template = template;
        this.focusParam = focusParam;
        this.focusChannel = focusChannel;
        this.focusIslandExpand = focusIslandExpand;
        this.focusContent = focusContent;
        this.contentView = contentView;
        this.bigContentView = bigContentView;
        this.hasFocusExtras = hasFocusExtras;
        this.callLikely = callLikely;
        this.chronometer = chronometer;
        this.chronometerCountDown = chronometerCountDown;
        this.ongoing = ongoing;
        this.progress = progress;
        this.progressMax = progressMax;
        this.progressIndeterminate = progressIndeterminate;
        this.when = when;
        this.postTime = postTime;
        this.visibility = visibility;
        this.flags = flags;
        this.actions = actions;
        this.contentIntent = contentIntent;
    }

    static NotificationInfo from(StatusBarNotification sbn) {
        if (sbn == null) return null;
        try {
            Notification n = sbn.getNotification();
            if (n == null) return null;
            Bundle extras = n.extras;
            if (extras == null) extras = new Bundle();

            String title = text(extras.getCharSequence(Notification.EXTRA_TITLE));
            if (title == null) title = text(extras.getCharSequence(Notification.EXTRA_TITLE_BIG));
            String body = text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
            if (body == null) body = text(extras.getCharSequence(Notification.EXTRA_TEXT));
            if (body == null) body = text(extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
            if (body == null) body = text(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));

            String focusParam = null;
            String focusChannel = null;
            RemoteViews focusIslandExpand = null;
            RemoteViews focusContent = null;
            boolean hasFocus = false;
            try {
                focusParam = extras.getString("miui.focus.param");
                if (focusParam != null) hasFocus = true;
                focusChannel = extras.getString("miui.focus.param.channeltype");
                focusIslandExpand = remoteViews(extras, "miui.focus.rv.island.expand");
                focusContent = remoteViews(extras, "miui.focus.rv");
                if (focusContent == null) {
                    focusContent = remoteViews(extras, "miui.focus.rvNight");
                }
                for (String k : extras.keySet()) {
                    if (k != null && k.startsWith("miui.focus")) {
                        hasFocus = true;
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }

            String category = n.category;
            String template = null;
            try {
                template = extras.getString(Notification.EXTRA_TEMPLATE);
            } catch (Throwable ignored) {
            }
            boolean callLikely = Notification.CATEGORY_CALL.equals(category)
                    || (template != null && template.contains("CallStyle"))
                    || extras.containsKey("android.callType");

            boolean chronometer = false;
            boolean countDown = false;
            int progress = 0;
            int progressMax = 0;
            boolean progressIndeterminate = false;
            try {
                chronometer = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false);
                countDown = extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false);
                progress = extras.getInt(Notification.EXTRA_PROGRESS, 0);
                progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0);
                progressIndeterminate = extras.getBoolean(
                        Notification.EXTRA_PROGRESS_INDETERMINATE, false);
            } catch (Throwable ignored) {
            }

            Notification.Action[] actions =
                    n.actions == null ? new Notification.Action[0] : n.actions.clone();
            boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;

            return new NotificationInfo(
                    sbn.getKey(), sbn.getPackageName(), title, body,
                    category, template, focusParam, focusChannel, focusIslandExpand,
                    focusContent, n.contentView, n.bigContentView,
                    hasFocus, callLikely,
                    chronometer, countDown, ongoing, progress, progressMax,
                    progressIndeterminate, n.when, sbn.getPostTime(),
                    n.visibility, n.flags, actions, n.contentIntent);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String text(CharSequence cs) {
        if (cs == null) return null;
        String s = TextSanitizer.clean(cs.toString()).trim();
        return s.isEmpty() ? null : s;
    }

    private static RemoteViews remoteViews(Bundle extras, String key) {
        try {
            Object value = extras.get(key);
            return value instanceof RemoteViews ? (RemoteViews) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
