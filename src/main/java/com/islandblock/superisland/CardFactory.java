package com.islandblock.superisland;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.service.notification.StatusBarNotification;

import com.astraisland.sdk.BuiltinSymbol;
import com.astraisland.sdk.ButtonStyle;
import com.astraisland.sdk.Capsule;
import com.astraisland.sdk.CapsuleTrailing;
import com.astraisland.sdk.CardValue;
import com.astraisland.sdk.DismissPolicy;
import com.astraisland.sdk.EmphasisCard;
import com.astraisland.sdk.EmphasisValue;
import com.astraisland.sdk.GenericCard;
import com.astraisland.sdk.IconButton;
import com.astraisland.sdk.IslandActivity;
import com.astraisland.sdk.IslandButton;
import com.astraisland.sdk.IslandCard;
import com.astraisland.sdk.IslandImage;
import com.astraisland.sdk.LockScreenVisibility;
import com.astraisland.sdk.Priority;
import com.astraisland.sdk.ProgressCard;
import com.astraisland.sdk.StatusCard;
import com.astraisland.sdk.StatusValue;
import com.astraisland.sdk.TextButton;
import com.astraisland.sdk.TimerControl;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;


final class CardFactory {
    enum Kind { CALL, CLOCK, RECORDING, LIVE, TRAVEL, GENERIC }

    private static final long TRAVEL_CLOSE_AFTER_DEPARTURE_MS = 30L * 60L * 1000L;

    static final class Built {
        final IslandActivity activity;
        final Map<String, PendingIntent> actions;
        final String signature;
        final int rank;
        final String summary;
        final long travelDepartAtMillis;
        final long travelCloseAtMillis;

        Built(IslandActivity activity, Map<String, PendingIntent> actions,
              String signature, int rank) {
            this(activity, actions, signature, rank, null, 0L, 0L);
        }

        Built(IslandActivity activity, Map<String, PendingIntent> actions,
              String signature, int rank, String summary) {
            this(activity, actions, signature, rank, summary, 0L, 0L);
        }

        Built(IslandActivity activity, Map<String, PendingIntent> actions,
              String signature, int rank, String summary,
              long travelDepartAtMillis, long travelCloseAtMillis) {
            this.activity = activity;
            this.actions = actions;
            this.signature = signature;
            this.rank = rank;
            this.summary = summary;
            this.travelDepartAtMillis = travelDepartAtMillis;
            this.travelCloseAtMillis = travelCloseAtMillis;
        }
    }

    private static final class ActionEntry {
        final String label;
        final PendingIntent intent;

        ActionEntry(String label, PendingIntent intent) {
            this.label = label;
            this.intent = intent;
        }
    }

    private static final class FocusText {
        String title;
        String text;
    }

    private static final class TextButtons {
        final List<IslandButton> buttons = new ArrayList<>();
        final Map<String, PendingIntent> intents = new HashMap<>();
        int count = 0;

        void add(String label, PendingIntent intent, ButtonStyle style, int max) {
            if (count >= max) return;
            String id = "t" + count;
            buttons.add(new TextButton(id, label, style));
            intents.put(id, intent);
            count++;
        }
    }

    private CardFactory() {
    }

    static int rankFor(Kind kind) {
        switch (kind) {
            case CALL:
                return 100;
            case CLOCK:
                return 90;
            case RECORDING:
                return 80;
            case LIVE:
                return 70;
            case TRAVEL:
                return 94;
            default:
                return 20;
        }
    }

    static Built buildNotification(Context context, NotificationInfo info, Kind kind, String id) {
        List<ActionEntry> actions = parseActions(info);
        if (kind == Kind.TRAVEL) {
            try {
                Built travel = buildTravel(context, info, id, actions);
                if (travel != null) return travel;
            } catch (Throwable t) {
                BridgeLog.e("travel card build failed", t);
            }
            BridgeLog.i("travel card unavailable, fallback to live card pkg=" + info.pkg);
            kind = Kind.LIVE;
        }
        String appLabel = IconCache.label(context, info.pkg);
        String title;
        String text;
        FocusText focus = null;
        if (kind == Kind.LIVE) {
            focus = parseFocus(info.focusParam);
            title = first(focus.title, info.title, appLabel, "实时活动");
            text = first(focus.text, info.text);
        } else {
            title = first(info.title, appLabel, defaultTitle(kind));
            text = info.text;
        }
        title = truncate(title == null ? defaultTitle(kind) : title, 128);
        text = truncate(text, 256);

        IslandImage icon;
        if (kind == Kind.CLOCK) {
            icon = IconCache.symbol(isAlarm(info) ? BuiltinSymbol.ALARM : BuiltinSymbol.TIMER);
        } else {
            BuiltinSymbol fallback = kind == Kind.GENERIC ? BuiltinSymbol.INFO
                    : kind == Kind.CALL ? BuiltinSymbol.MESSAGE : BuiltinSymbol.INFO;
            icon = IconCache.icon(context, info.pkg, fallback);
        }

        LockScreenVisibility lock = lockVisibility(info);
        if (kind == Kind.CALL) {
            return buildCall(context, info, icon, id, title, text, actions, lock);
        }
        if (kind == Kind.CLOCK && !isAlarm(info)) {
            Built timer = buildTimer(context, info, icon, id, title, text, actions, lock, appLabel);
            if (timer != null) return timer;
        }
        if (kind == Kind.RECORDING) {
            Built recording = buildRecording(context, info, icon, id, title, text, actions, lock, appLabel);
            if (recording != null) return recording;
        }
        return buildGeneric(context, info, kind, icon, id, title, text, actions, lock, appLabel);
    }

    /**
     * 智能助理的火车行程卡：读取焦点通知 RemoteViews 里的完整车次、站点、
     * 时间、日期、检票口、座位和乘车码动作。
     *
     * 发车前在卡片右上角和胶囊显示发车倒计时；到发车时间后改为“已上车”，
     * 发车 30 分钟后由 BridgeEngine 自动关闭卡片并撤掉原火车通知。
     */
    private static Built buildTravel(Context context, NotificationInfo info, String id,
                                     List<ActionEntry> actions) {
        TravelCardData data = TravelCardData.extract(context, info);
        if (data == null) return null;
        String appLabel = IconCache.label(context, info.pkg);
        FocusText focus = parseFocus(info.focusParam);
        long now = System.currentTimeMillis();
        long departAt = data.departureAtMillis();
        long closeAt = departAt > 0L
                ? departAt + TRAVEL_CLOSE_AFTER_DEPARTURE_MS : 0L;
        boolean boarded = (departAt > 0L && now >= departAt)
                || isBoardedStatus(data.status);
        String title = travelTitle(data, focus, info, appLabel, boarded);
        if (title == null) return null;
        title = truncate(title, 128);
        String subtitle = truncate(travelSubtitle(data), 256);
        String body = truncate(travelBody(data), 4096);

        TextButtons buttons = new TextButtons();
        if (data.actionIntent != null) {
            String label = truncate(first(data.actionLabel, "乘车码"), 32);
            buttons.add(label == null ? "乘车码" : label, data.actionIntent,
                    ButtonStyle.NORMAL, 4);
        }
        for (ActionEntry action : actions) {
            buttons.add(action.label, action.intent, ButtonStyle.NORMAL, 4);
        }
        try {
            GenericCard.Builder card = new GenericCard.Builder(title);
            if (subtitle != null) card.setSubtitle(subtitle);
            if (body != null) card.setBody(body);
            if (!boarded && departAt > 0L) {
                card.setValue(CardValue.countdown(departAt));
            }
            IslandImage icon = IconCache.icon(context, info.pkg, BuiltinSymbol.INFO);
            card.setImage(icon);
            for (IslandButton button : buttons.buttons) card.addButton(button);
            IslandCard builtCard = card.build();

            String capsuleLabel = truncate(first(data.trainNo, "列车"), 32);
            CapsuleTrailing capsuleTrailing;
            if (boarded) {
                capsuleTrailing = CapsuleTrailing.Companion.text("已上车");
            } else if (departAt > now) {
                capsuleTrailing = CapsuleTrailing.Companion.countdown(departAt);
            } else {
                capsuleTrailing = CapsuleTrailing.Companion.text(
                        truncate(travelCapsuleTrailing(data, title), 512));
            }
            Capsule capsule = capsule(icon, capsuleLabel,
                    capsuleTrailing);
            IslandActivity.Builder ab = new IslandActivity.Builder(id, capsule, builtCard)
                    .setPriority(Priority.DEFAULT)
                    .setAlertOnStart(false)
                    .setLockScreenVisibility(lockVisibility(info))
                    .setDismissPolicy(DismissPolicy.untilEnded());
            if (info.contentIntent != null) ab.setOpenIntent(info.contentIntent);
            if (info.postTime > 0) ab.setPostedAt(info.postTime);

            String sig = signature(Kind.TRAVEL, title, subtitle, actions, info)
                    + "|" + data.trainNo + "|" + data.status + "|" + data.from + "|"
                    + data.to + "|" + data.depTime + "|" + data.arrTime + "|"
                    + data.date + "|" + data.gateLabel + "|" + data.gateValue + "|"
                    + data.seat + "|" + data.actionLabel + "|"
                    + (data.actionIntent != null) + "|" + boarded + "|" + departAt;
            int rank = travelRank(data);
            BridgeLog.i("travel card title=" + title
                    + " route=" + subtitle + " rank=" + rank
                    + " boarded=" + boarded + " departAt=" + departAt
                    + " closeAt=" + closeAt + " rideCode=" + (data.actionIntent != null));
            return new Built(ab.build(), buttons.intents, sig, rank, title,
                    departAt, closeAt);
        } catch (Throwable t) {
            BridgeLog.e("travel card build failed", t);
            return null;
        }
    }

    private static String travelTitle(TravelCardData data, FocusText focus,
                                      NotificationInfo info, String appLabel,
                                      boolean boarded) {
        String trainNo = data.trainNo;
        String status = data.status;
        if (boarded) {
            return trainNo == null ? "已上车" : trainNo + " 已上车";
        }
        if (trainNo == null) {
            return first(status,
                    focus == null ? null : focus.title,
                    focus == null ? null : focus.text,
                    info.title, appLabel, "列车行程");
        }
        if (status == null) {
            return trainNo + " 列车";
        }
        String upperStatus = status.toUpperCase(Locale.ROOT);
        if (upperStatus.contains(trainNo.toUpperCase(Locale.ROOT))) {
            return status;
        }
        return trainNo + " " + status;
    }

    private static boolean isBoardedStatus(String status) {
        if (status == null) return false;
        return status.contains("已上车") || status.contains("上车了")
                || status.contains("已检票") || status.contains("已乘车")
                || status.contains("已发车") || status.contains("已出发")
                || status.contains("已开车") || status.contains("行程中");
    }

    private static String travelSubtitle(TravelCardData data) {
        String from = joinStationTime(data.from, data.depTime);
        String to = joinStationTime(data.to, data.arrTime);
        String route = null;
        if (from != null && to != null) {
            route = from + " → " + to;
        } else if (from != null) {
            route = from;
        } else if (to != null) {
            route = to;
        } else if (data.depTime != null && data.arrTime != null) {
            route = data.depTime + " → " + data.arrTime;
        }
        if (route == null) route = first(data.depTime, data.arrTime);
        if (route != null && data.date != null) return route + " · " + data.date;
        return first(route, data.date);
    }

    private static String travelBody(TravelCardData data) {
        String gate = null;
        if (data.gateValue != null) {
            gate = first(data.gateLabel, "检票口") + " " + data.gateValue;
        }
        String seat = data.seat == null ? null : "座位 " + data.seat;
        if (gate != null && seat != null) return gate + " · " + seat;
        return first(gate, seat);
    }

    private static String joinStationTime(String station, String time) {
        if (station != null && time != null) return station + " " + time;
        return first(station, time);
    }

    private static String travelCapsuleTrailing(TravelCardData data, String title) {
        if (data.depTime != null && data.from != null) {
            return data.depTime + " " + data.from;
        }
        return first(data.status, data.date, data.from, title);
    }

    private static int travelRank(TravelCardData data) {
        String status = data.status == null ? "" : data.status;
        if (status.contains("发车") || status.contains("即将")
                || status.contains("检票") || status.contains("候车")) {
            return 96;
        }
        return 94;
    }

    private static Built buildCall(Context context, NotificationInfo info, IslandImage icon,
                                   String id, String title, String text,
                                   List<ActionEntry> actions, LockScreenVisibility lock) {
        String label = IconCache.label(context, info.pkg);
        TextButtons tb = new TextButtons();
        Set<String> seen = new HashSet<>();
        List<String> kept = new ArrayList<>();
        for (ActionEntry a : actions) {
            String actionLabel = a.label == null ? "" : a.label.trim();
            if (actionLabel.isEmpty()) continue;
            String key = actionLabel.toLowerCase(Locale.ROOT);
            if (!seen.add(key)) {
                BridgeLog.i("skip duplicate call button " + actionLabel
                        + " pkg=" + info.pkg);
                continue;
            }
            ButtonStyle style = callButtonStyle(a.label);
            tb.add(a.label, a.intent, style, 4);
            kept.add(actionLabel);
        }
        BridgeLog.i("call buttons pkg=" + info.pkg + " kept=" + kept);
        GenericCard.Builder card = new GenericCard.Builder(title);
        if (text != null && !text.equals(title)) card.setSubtitle(text);
        card.setImage(icon);
        for (IslandButton b : tb.buttons) card.addButton(b);
        IslandCard built = card.build();

        String trail = title;
        Capsule capsule = capsule(icon, "来电", CapsuleTrailing.Companion.text(truncate(trail, 512)));
        IslandActivity.Builder ab = new IslandActivity.Builder(id, capsule, built)
                .setPriority(Priority.HIGH)
                .setAlertOnStart(true)
                .setLockScreenVisibility(lock)
                .setDismissPolicy(DismissPolicy.untilEnded());
        if (info.contentIntent != null) ab.setOpenIntent(info.contentIntent);
        if (info.postTime > 0) ab.setPostedAt(info.postTime);
        return new Built(ab.build(), tb.intents, signature(Kind.CALL, title, text, actions, info), 100);
    }

    private static Built buildTimer(Context context, NotificationInfo info, IslandImage icon,
                                    String id, String title, String text,
                                    List<ActionEntry> actions, LockScreenVisibility lock,
                                    String appLabel) {
        EmphasisValue value = null;
        boolean countdown = false;
        if (info.chronometer && info.when > 0) {
            if (info.chronometerCountDown) {
                value = EmphasisValue.Companion.countdown(info.when);
                countdown = true;
            } else {
                value = EmphasisValue.Companion.stopwatch(info.when);
            }
        }
        if (value == null) return null;

        List<TimerControl> controls = new ArrayList<>();
        Map<String, PendingIntent> intents = new HashMap<>();
        List<ActionEntry> remaining = new ArrayList<>();
        for (ActionEntry a : actions) {
            TimerControl control = timerControl(a.label);
            if (control != null && !controls.contains(control) && controls.size() < 3) {
                controls.add(control);
                intents.put(control.getActionId(), a.intent);
            } else {
                remaining.add(a);
            }
        }
        TextButtons tb = new TextButtons();
        int maxText = 4 - controls.size();
        for (ActionEntry a : remaining) {
            tb.add(a.label, a.intent, ButtonStyle.NORMAL, maxText);
        }

        try {
            EmphasisCard.Builder card = new EmphasisCard.Builder(title, value);
            if (text != null && !text.equals(title)) card.setSubtitle(text);
            card.setImage(icon);
            for (TimerControl control : controls) card.addControl(control);
            for (IslandButton b : tb.buttons) card.addButton(b);
            IslandCard built = card.build();

            CapsuleTrailing trailing = countdown
                    ? CapsuleTrailing.Companion.countdown(info.when)
                    : CapsuleTrailing.Companion.stopwatch(info.when);
            Capsule capsule = capsule(icon, "计时器", trailing);
            IslandActivity.Builder ab = new IslandActivity.Builder(id, capsule, built)
                    .setPriority(Priority.DEFAULT)
                    .setAlertOnStart(false)
                    .setLockScreenVisibility(lock)
                    .setDismissPolicy(DismissPolicy.untilEnded());
            if (info.contentIntent != null) ab.setOpenIntent(info.contentIntent);
            if (info.postTime > 0) ab.setPostedAt(info.postTime);
            intents.putAll(tb.intents);
            return new Built(ab.build(), intents,
                    signature(Kind.CLOCK, title, text, actions, info), 90);
        } catch (Throwable t) {
            BridgeLog.e("timer card build failed", t);
            return null;
        }
    }

    private static Built buildRecording(Context context, NotificationInfo info, IslandImage icon,
                                        String id, String title, String text,
                                        List<ActionEntry> actions, LockScreenVisibility lock,
                                        String appLabel) {
        ActionEntry stop = null;
        List<ActionEntry> rest = new ArrayList<>();
        for (ActionEntry a : actions) {
            if (stop == null && isStopLabel(a.label)) {
                stop = a;
            } else {
                rest.add(a);
            }
        }
        Map<String, PendingIntent> intents = new HashMap<>();
        TextButtons tb = new TextButtons();
        int maxText = stop == null ? 4 : 3;
        for (ActionEntry a : rest) tb.add(a.label, a.intent, ButtonStyle.NORMAL, maxText);
        if (stop != null) intents.put("stop", stop.intent);
        intents.putAll(tb.intents);
        try {
            StatusCard.Builder card = new StatusCard.Builder(title);
            if (text != null && !text.equals(title)) card.setSubtitle(text);
            card.setImage(icon);
            if (info.chronometer && info.when > 0) {
                card.setValue(StatusValue.Companion.stopwatch(info.when));
            }
            if (stop != null) card.setStopButton(true);
            for (IslandButton b : tb.buttons) card.addButton(b);
            IslandCard built = card.build();

            String shortLabel = title.toLowerCase(Locale.ROOT).contains("录音")
                    || info.pkg.contains("soundrecorder") ? "录音" : "录屏";
            CapsuleTrailing trailing = info.chronometer && info.when > 0
                    ? CapsuleTrailing.Companion.stopwatch(info.when)
                    : CapsuleTrailing.Companion.text("录制中");
            Capsule capsule = capsule(icon, shortLabel, trailing);
            IslandActivity.Builder ab = new IslandActivity.Builder(id, capsule, built)
                    .setPriority(Priority.DEFAULT)
                    .setAlertOnStart(false)
                    .setLockScreenVisibility(lock)
                    .setDismissPolicy(DismissPolicy.untilEnded());
            if (info.contentIntent != null) ab.setOpenIntent(info.contentIntent);
            if (info.postTime > 0) ab.setPostedAt(info.postTime);
            return new Built(ab.build(), intents,
                    signature(Kind.RECORDING, title, text, actions, info), 80);
        } catch (Throwable t) {
            BridgeLog.e("recording card build failed", t);
            return null;
        }
    }

    private static Built buildGeneric(Context context, NotificationInfo info, Kind kind,
                                     IslandImage icon, String id, String title, String text,
                                     List<ActionEntry> actions, LockScreenVisibility lock,
                                     String appLabel) {
        TextButtons tb = new TextButtons();
        for (ActionEntry a : actions) {
            tb.add(a.label, a.intent, ButtonStyle.NORMAL, 4);
        }
        try {
            IslandCard built;
            if (hasProgress(info)) {
                ProgressCard.Builder card = new ProgressCard.Builder(title);
                if (text != null && !text.equals(title)) card.setSubtitle(text);
                card.setImage(icon);
                if (info.progressIndeterminate) {
                    card.setIndeterminate();
                } else {
                    float fraction = info.progressMax > 0
                            ? Math.max(0f, Math.min(1f,
                            info.progress / (float) info.progressMax))
                            : 0f;
                    card.setProgress(fraction);
                }
                for (IslandButton b : tb.buttons) card.addButton(b);
                built = card.build();
            } else {
                GenericCard.Builder card = new GenericCard.Builder(title);
                if (text != null && !text.equals(title)) card.setSubtitle(text);
                card.setImage(icon);
                for (IslandButton b : tb.buttons) card.addButton(b);
                built = card.build();
            }

            String capsuleLabel = kind == Kind.LIVE ? appLabel : appLabel;
            CapsuleTrailing trailing = CapsuleTrailing.Companion.text(
                    truncate(text != null ? text : title, 512));
            Capsule capsule = capsule(icon, capsuleLabel, trailing);
            Priority priority = kind == Kind.GENERIC ? Priority.LOW : Priority.DEFAULT;
            long autoDismissMillis = kind == Kind.LIVE ? 30_000L
                    : (kind == Kind.GENERIC ? 20_000L : 0L);
            IslandActivity.Builder ab = new IslandActivity.Builder(id, capsule, built)
                    .setPriority(priority)
                    .setAlertOnStart(false)
                    .setLockScreenVisibility(lock)
                    .setDismissPolicy(autoDismissMillis > 0
                            ? DismissPolicy.afterMillis(autoDismissMillis)
                            : DismissPolicy.untilEnded());
            if (info.contentIntent != null) ab.setOpenIntent(info.contentIntent);
            if (info.postTime > 0) ab.setPostedAt(info.postTime);
            return new Built(ab.build(), tb.intents,
                    signature(kind, title, text, actions, info), rankFor(kind));
        } catch (Throwable t) {
            BridgeLog.e("generic card build failed", t);
            return null;
        }
    }

    static Built buildState(String id, String title, String subtitle, BuiltinSymbol symbol,
                            int rank, long dismissAfterMillis, boolean publicLock) {
        String t = truncate(title, 128);
        if (t == null) t = "系统事件";
        String s = truncate(subtitle, 256);
        IslandImage icon = IconCache.symbol(symbol == null ? BuiltinSymbol.INFO : symbol);
        Capsule capsule = capsule(icon, "系统", CapsuleTrailing.Companion.text(truncate(t, 512)));
        GenericCard.Builder card = new GenericCard.Builder(t);
        if (s != null) card.setSubtitle(s);
        card.setImage(icon);
        IslandCard builtCard = card.build();
        IslandActivity.Builder ab = new IslandActivity.Builder(id, capsule, builtCard)
                .setPriority(Priority.LOW)
                .setAlertOnStart(false)
                .setLockScreenVisibility(publicLock
                        ? LockScreenVisibility.PUBLIC : LockScreenVisibility.TITLE_ONLY);
        if (dismissAfterMillis > 0) {
            ab.setDismissPolicy(DismissPolicy.afterMillis(dismissAfterMillis));
        } else {
            ab.setDismissPolicy(DismissPolicy.untilEnded());
        }
        String sig = "state|" + t + "|" + (s == null ? "" : s) + "|"
                + (symbol == null ? "INFO" : symbol.name()) + "|" + dismissAfterMillis;
        return new Built(ab.build(), Collections.<String, PendingIntent>emptyMap(), sig, rank);
    }

    /**
     * 原生录屏悬浮窗的待开始状态：开始、录屏文件、设置和关闭全部放在岛上。
     */
    static Built buildScreenRecordingReady(Context context, PendingIntent startIntent,
                                           PendingIntent folderIntent,
                                           PendingIntent settingsIntent,
                                           PendingIntent closeIntent) {
        String title = "屏幕录制";
        String subtitle = "点按开始录屏";
        IslandImage icon = IconCache.icon(
                context, ScreenRecorderIsland.PACKAGE, BuiltinSymbol.MESSAGE);
        try {
            StatusCard.Builder card = new StatusCard.Builder(title);
            card.setSubtitle(subtitle);
            card.setImage(icon);
            TextButtons tb = new TextButtons();
            addScreenRecorderControls(tb, startIntent, folderIntent,
                    settingsIntent, closeIntent, true, 4);
            for (IslandButton button : tb.buttons) card.addButton(button);
            IslandCard built = card.build();

            Capsule capsule = capsule(icon, "录屏",
                    CapsuleTrailing.Companion.text("待开始"));
            IslandActivity.Builder ab =
                    new IslandActivity.Builder(ScreenRecorderIsland.CARD_ID, capsule, built)
                            .setPriority(Priority.DEFAULT)
                            .setAlertOnStart(false)
                            .setLockScreenVisibility(LockScreenVisibility.PUBLIC)
                            .setDismissPolicy(DismissPolicy.untilEnded());
            String signature = "screenrecordready|" + (startIntent != null)
                    + "|" + (folderIntent != null)
                    + "|" + (settingsIntent != null)
                    + "|" + (closeIntent != null);
            return new Built(ab.build(), tb.intents, signature, rankFor(Kind.RECORDING));
        } catch (Throwable t) {
            BridgeLog.e("screen recording ready card build failed", t);
            return null;
        }
    }

    /**
     * 直接由小米屏幕录制服务上报的录制中状态：计时由星流刷新，
     * 停止、录屏文件、设置和关闭都可通过岛上的按钮操作。
     */
    static Built buildScreenRecording(Context context, long startedAt,
                                      PendingIntent stopIntent,
                                      PendingIntent folderIntent,
                                      PendingIntent settingsIntent,
                                      PendingIntent closeIntent) {
        String title = "正在录屏";
        String subtitle = "屏幕录制";
        IslandImage icon = IconCache.icon(
                context, ScreenRecorderIsland.PACKAGE, BuiltinSymbol.MESSAGE);
        try {
            StatusCard.Builder card = new StatusCard.Builder(title);
            card.setSubtitle(subtitle);
            card.setImage(icon);
            if (startedAt > 0L) {
                card.setValue(StatusValue.Companion.stopwatch(startedAt));
            }
            Map<String, PendingIntent> intents = new HashMap<>();
            if (stopIntent != null) {
                card.setStopButton(true);
                intents.put("stop", stopIntent);
            }
            TextButtons tb = new TextButtons();
            addScreenRecorderControls(tb, null, folderIntent,
                    settingsIntent, closeIntent, false, 3);
            for (IslandButton button : tb.buttons) card.addButton(button);
            intents.putAll(tb.intents);
            IslandCard built = card.build();

            CapsuleTrailing trailing = startedAt > 0L
                    ? CapsuleTrailing.Companion.stopwatch(startedAt)
                    : CapsuleTrailing.Companion.text("录制中");
            Capsule capsule = capsule(icon, "录屏", trailing);
            IslandActivity.Builder ab =
                    new IslandActivity.Builder(ScreenRecorderIsland.CARD_ID, capsule, built)
                            .setPriority(Priority.DEFAULT)
                            .setAlertOnStart(false)
                            .setLockScreenVisibility(LockScreenVisibility.PUBLIC)
                            .setDismissPolicy(DismissPolicy.untilEnded());
            String signature = "screenrecording|" + startedAt + "|" + (stopIntent != null)
                    + "|" + (folderIntent != null)
                    + "|" + (settingsIntent != null)
                    + "|" + (closeIntent != null);
            return new Built(ab.build(), intents, signature, rankFor(Kind.RECORDING));
        } catch (Throwable t) {
            BridgeLog.e("screen recording card build failed", t);
            return null;
        }
    }

    private static void addScreenRecorderControls(TextButtons tb,
                                                  PendingIntent startIntent,
                                                  PendingIntent folderIntent,
                                                  PendingIntent settingsIntent,
                                                  PendingIntent closeIntent,
                                                  boolean includeStart,
                                                  int maxText) {
        if (includeStart && startIntent != null) {
            tb.add("开始录屏", startIntent, ButtonStyle.PRIMARY, maxText);
        }
        if (folderIntent != null) {
            tb.add("录屏文件", folderIntent, ButtonStyle.NORMAL, maxText);
        }
        if (settingsIntent != null) {
            tb.add("设置", settingsIntent, ButtonStyle.NORMAL, maxText);
        }
        if (closeIntent != null) {
            tb.add("关闭", closeIntent, ButtonStyle.NORMAL, maxText);
        }
    }

    /**
     * 手电筒展开卡：左侧手电筒插画，标题“已开启”、说明“手电筒”，
     * 第一行右侧是圆形电源图标按钮，点击后通过板端 PendingIntent 切换手电筒。
     */
    static Built buildTorch(Context context, PendingIntent toggleIntent) {
        TorchArt.Images art = TorchArt.get(context);
        GenericCard.Builder card = new GenericCard.Builder("已开启");
        card.setSubtitle("手电筒");
        card.setImage(art.cardPicture);
        Map<String, PendingIntent> intents = new HashMap<>();
        if (toggleIntent != null) {
            IconButton power = new IconButton("torch_power", art.powerGlyph,
                    "关闭手电筒");
            card.addButton(power);
            intents.put("torch_power", toggleIntent);
        }
        IslandCard builtCard = card.build();
        Capsule capsule = capsule(art.capsuleGlyph, "手电筒",
                CapsuleTrailing.Companion.text("已开启"));
        IslandActivity.Builder ab = new IslandActivity.Builder("state:torch", capsule, builtCard)
                .setPriority(Priority.DEFAULT)
                .setAlertOnStart(false)
                .setLockScreenVisibility(LockScreenVisibility.PUBLIC)
                .setDismissPolicy(DismissPolicy.untilEnded());
        return new Built(ab.build(), intents, "torch|open|" + (toggleIntent != null), 85);
    }

    private static Capsule capsule(IslandImage icon, String label, CapsuleTrailing trailing) {
        Capsule.Builder b = new Capsule.Builder(icon);
        if (label != null) b.setLabel(truncate(label, 32));
        if (trailing != null) b.setTrailing(trailing);
        return b.build();
    }

    private static List<ActionEntry> parseActions(NotificationInfo info) {
        List<ActionEntry> out = new ArrayList<>();
        if (info.actions == null) return out;
        for (Notification.Action action : info.actions) {
            if (action == null) continue;
            try {
                if (action.getRemoteInputs() != null && action.getRemoteInputs().length > 0) {
                    continue;
                }
            } catch (Throwable ignored) {
            }
            String label = action.title == null ? null : truncate(action.title.toString(), 32);
            if (label == null || label.isEmpty()) continue;
            if (action.actionIntent == null) continue;
            out.add(new ActionEntry(label, action.actionIntent));
            if (out.size() >= 8) break;
        }
        return out;
    }

    private static ButtonStyle callButtonStyle(String label) {
        String lower = label.toLowerCase(Locale.ROOT);
        if (label.contains("接听") || label.contains("接起") || label.contains("回答")
                || lower.contains("answer") || lower.contains("accept")) {
            return ButtonStyle.PRIMARY;
        }
        if (label.contains("拒接") || label.contains("挂断") || label.contains("结束")
                || lower.contains("decline") || lower.contains("hang")) {
            return ButtonStyle.DESTRUCTIVE;
        }
        return ButtonStyle.NORMAL;
    }

    private static TimerControl timerControl(String label) {
        if (label.contains("暂停") || label.toLowerCase(Locale.ROOT).contains("pause")) {
            return TimerControl.PAUSE;
        }
        if (label.contains("继续") || label.contains("恢复")
                || label.toLowerCase(Locale.ROOT).contains("resume")) {
            return TimerControl.RESUME;
        }
        if (isStopLabel(label)) return TimerControl.STOP;
        return null;
    }

    private static boolean isStopLabel(String label) {
        String lower = label.toLowerCase(Locale.ROOT);
        return label.contains("停止") || label.contains("结束") || label.contains("取消")
                || lower.contains("stop") || lower.contains("end") || lower.contains("cancel");
    }

    private static boolean isAlarm(NotificationInfo info) {
        if (Notification.CATEGORY_ALARM.equals(info.category)) return true;
        String t = ((info.title == null ? "" : info.title) + " "
                + (info.text == null ? "" : info.text)).toLowerCase(Locale.ROOT);
        return t.contains("闹钟") || t.contains("alarm");
    }

    private static LockScreenVisibility lockVisibility(NotificationInfo info) {
        if (info.visibility == Notification.VISIBILITY_PUBLIC) {
            return LockScreenVisibility.PUBLIC;
        }
        if (info.visibility == Notification.VISIBILITY_SECRET) {
            return LockScreenVisibility.HIDDEN;
        }
        return LockScreenVisibility.TITLE_ONLY;
    }

    private static String signature(Kind kind, String title, String text,
                                    List<ActionEntry> actions, NotificationInfo info) {
        StringBuilder sb = new StringBuilder();
        sb.append(kind.name()).append('|').append(title).append('|').append(text).append('|');
        for (ActionEntry a : actions) sb.append(a.label).append(',');
        sb.append('|').append(info.chronometer).append(info.chronometerCountDown)
                .append(info.when).append('|').append(info.visibility)
                .append('|').append(info.contentIntent != null)
                .append('|').append(info.progress).append('/').append(info.progressMax)
                .append(info.progressIndeterminate);
        return sb.toString();
    }

    private static boolean hasProgress(NotificationInfo info) {
        return info != null && (info.progressIndeterminate || info.progressMax > 0);
    }

    private static String first(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return null;
    }

    private static String defaultTitle(Kind kind) {
        switch (kind) {
            case CALL:
                return "来电";
            case CLOCK:
                return "计时器";
            case RECORDING:
                return "录制中";
            case LIVE:
                return "实时活动";
            case TRAVEL:
                return "列车行程";
            default:
                return "系统通知";
        }
    }

    private static String truncate(String value, int max) {
        if (value == null) return null;
        String s = TextSanitizer.clean(value).replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return null;
        if (s.length() <= max) return s;
        return s.substring(0, max);
    }

    private static FocusText parseFocus(String raw) {
        FocusText out = new FocusText();
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONObject root = new JSONObject(raw);
            JSONObject param = root.optJSONObject("param_v2");
            if (param == null) param = root;
            JSONObject base = param.optJSONObject("baseInfo");
            if (base != null) {
                out.title = truncate(base.optString("title", null), 128);
                out.text = truncate(base.optString("content", null), 256);
            }
            if (out.title == null) out.title = findFirstString(root, "title", 0);
            if (out.title == null) out.title = findFirstString(root, "frontTitle", 0);
            if (out.title == null) out.title = truncate(param.optString("ticker", null), 128);
            if (out.text == null) out.text = findFirstString(root, "content", 0);
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static String findFirstString(Object node, String key, int depth) {
        if (node == null || depth > 6) return null;
        try {
            if (node instanceof JSONObject) {
                JSONObject obj = (JSONObject) node;
                String direct = obj.optString(key, null);
                if (direct != null && !direct.trim().isEmpty()) return direct.trim();
                JSONArray names = obj.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String name = names.optString(i);
                        if (name == null) continue;
                        String found = findFirstString(obj.opt(name), key, depth + 1);
                        if (found != null) return found;
                    }
                }
            } else if (node instanceof JSONArray) {
                JSONArray arr = (JSONArray) node;
                for (int i = 0; i < arr.length(); i++) {
                    String found = findFirstString(arr.opt(i), key, depth + 1);
                    if (found != null) return found;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
