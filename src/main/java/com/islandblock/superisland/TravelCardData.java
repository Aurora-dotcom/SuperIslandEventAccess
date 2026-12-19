package com.islandblock.superisland;

import android.app.PendingIntent;
import android.content.Context;
import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从小米智能助理的火车行程焦点通知里取出完整行程。
 *
 * 智能助理的 12306 通知不是普通文本通知：车次、站点、时间、日期、检票口和座位
 * 都写在 miui.focus.rv / miui.focus.rv.island.expand 的 RemoteViews 中。
 * 这里在系统界面主线程展开对应 RemoteViews，按资源名读出这些字段，供星流卡片使用。
 */
final class TravelCardData {
    private static final Pattern DATE = Pattern.compile(
            "\\d{4}[年./-]\\d{1,2}[月./-]\\d{1,2}日?|\\d{1,2}月\\d{1,2}日");
    private static final Pattern DATE_PARTS = Pattern.compile(
            "(\\d{4})[年./-](\\d{1,2})[月./-](\\d{1,2})日?");
    private static final Pattern MONTH_DAY = Pattern.compile(
            "(\\d{1,2})月(\\d{1,2})日");
    private static final Pattern TIME_PARTS = Pattern.compile("(\\d{1,2}):(\\d{2})");
    private static final Pattern SEAT = Pattern.compile(
            "\\d{1,2}车\\d{1,3}[A-Za-z]?号?");

    final String trainNo;
    final String status;
    final String from;
    final String to;
    final String depTime;
    final String arrTime;
    final String date;
    final String gateLabel;
    final String gateValue;
    final String seat;
    final String tip;
    final String actionLabel;
    final PendingIntent actionIntent;

    private TravelCardData(String trainNo, String status, String from, String to,
                           String depTime, String arrTime, String date,
                           String gateLabel, String gateValue, String seat, String tip,
                           String actionLabel, PendingIntent actionIntent) {
        this.trainNo = trainNo;
        this.status = status;
        this.from = from;
        this.to = to;
        this.depTime = depTime;
        this.arrTime = arrTime;
        this.date = date;
        this.gateLabel = gateLabel;
        this.gateValue = gateValue;
        this.seat = seat;
        this.tip = tip;
        this.actionLabel = actionLabel;
        this.actionIntent = actionIntent;
    }

    static TravelCardData extract(Context context, NotificationInfo info) {
        if (context == null || info == null) return null;
        List<RemoteViews> candidates = new ArrayList<>();
        addCandidate(candidates, info.focusIslandExpand);
        addCandidate(candidates, info.focusContent);
        addCandidate(candidates, info.bigContentView);
        addCandidate(candidates, info.contentView);
        BridgeLog.i("travel views island=" + (info.focusIslandExpand != null)
                + " focus=" + (info.focusContent != null)
                + " big=" + (info.bigContentView != null)
                + " content=" + (info.contentView != null));
        if (candidates.isEmpty()) return null;

        if (Looper.myLooper() == Looper.getMainLooper()) {
            return extractAll(context, info.pkg, candidates);
        }
        final TravelCardData[] result = new TravelCardData[1];
        final CountDownLatch latch = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                result[0] = extractAll(context, info.pkg, candidates);
            } catch (Throwable t) {
                BridgeLog.e("travel view parse failed", t);
            } finally {
                latch.countDown();
            }
        });
        try {
            if (!latch.await(2000L, TimeUnit.MILLISECONDS)) {
                BridgeLog.e("travel view parse timeout", null);
                return null;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return result[0];
    }

    private static void addCandidate(List<RemoteViews> list, RemoteViews views) {
        if (views == null) return;
        for (RemoteViews existing : list) {
            if (existing == views) return;
        }
        list.add(views);
    }

    private static TravelCardData extractAll(Context context, String pkg,
                                             List<RemoteViews> candidates) {
        Resources appResources = null;
        Context pkgContext = null;
        try {
            appResources = context.getPackageManager().getResourcesForApplication(pkg);
        } catch (Throwable ignored) {
        }
        try {
            pkgContext = context.createPackageContext(pkg, Context.CONTEXT_IGNORE_SECURITY);
            if (appResources == null) appResources = pkgContext.getResources();
        } catch (Throwable ignored) {
        }

        TravelCardData best = null;
        int bestScore = -1;
        for (int i = 0; i < candidates.size(); i++) {
            RemoteViews views = candidates.get(i);
            try {
                View root = apply(context, pkgContext, views);
                if (root == null) continue;
                Map<String, String> fields = new LinkedHashMap<>();
                List<String> all = new ArrayList<>();
                collect(root, appResources, fields, all);
                if (!fields.isEmpty()) {
                    BridgeLog.i("travel fields[" + i + "] " + fields);
                }
                PendingIntent actionIntent =
                        extractActionIntent(views, appResources);
                BridgeLog.i("travel action intent=" + (actionIntent != null));
                TravelCardData data = parseFields(fields, all, actionIntent);
                if (data == null) continue;
                int score = data.score();
                if (score > bestScore || (score == bestScore
                        && data.actionIntent != null
                        && (best == null || best.actionIntent == null))) {
                    best = data;
                    bestScore = score;
                }
                if (data.complete() && data.actionIntent != null) return data;
            } catch (Throwable t) {
                BridgeLog.e("travel view apply[" + i + "] failed", t);
            }
        }
        return best;
    }

    private static View apply(Context context, Context pkgContext, RemoteViews views) {
        try {
            return views.apply(context, new FrameLayout(context));
        } catch (Throwable first) {
            if (pkgContext == null) throw first;
            return views.apply(pkgContext, new FrameLayout(pkgContext));
        }
    }

    private static void collect(View view, Resources appResources,
                                Map<String, String> fields, List<String> all) {
        if (view == null) return;
        try {
            if (view.getVisibility() != View.VISIBLE) return;
        } catch (Throwable ignored) {
        }
        if (view instanceof TextView) {
            try {
                CharSequence raw = ((TextView) view).getText();
                String text = clean(raw == null ? null : raw.toString());
                if (text != null) {
                    all.add(text);
                    int id = view.getId();
                    if (id != 0 && appResources != null) {
                        try {
                            String name = appResources.getResourceEntryName(id);
                            if (name != null) fields.put(name, text);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collect(group.getChildAt(i), appResources, fields, all);
            }
        }
    }

    private static TravelCardData parseFields(Map<String, String> fields,
                                              List<String> all,
                                              PendingIntent actionIntent) {
        boolean trainSpecific = false;
        String[] trainKeys = {
                "tv_travel_no_train", "tv_status_train", "tv_travel_date_train",
                "tv_dept_station_train", "tv_arrival_station_train",
                "tv_dept_time_train", "tv_arrival_time_train", "tv_seat_num_train"
        };
        for (String key : trainKeys) {
            if (!blank(fields.get(key))) {
                trainSpecific = true;
                break;
            }
        }
        if (!trainSpecific && !hasTrainText(all)) return null;

        String status = null;
        String dateFromStatus = null;
        for (String key : new String[]{"tv_status_train", "tv_status", "tv_status_sec"}) {
            String value = clean(fields.get(key));
            if (value == null) continue;
            if (looksLikeDate(value)) {
                if (dateFromStatus == null) dateFromStatus = value;
            } else if (status == null) {
                status = value;
            }
        }

        String trainNo = first(fields, "tv_travel_no_train", "tv_travel_no");
        if (trainNo == null) trainNo = findTrainNo(all);
        String date = first(fields, "tv_travel_date_train");
        if (date == null) date = dateFromStatus;
        if (date == null) date = findDate(all);
        String from = first(fields, "tv_dept_station_train", "tv_dept_station");
        String to = first(fields, "tv_arrival_station_train", "tv_arrival_station");
        String depTime = first(fields, "tv_dept_time_train", "tv_dept_time");
        String arrTime = first(fields, "tv_arrival_time_train", "tv_arrival_time");

        String infoName = first(fields, "tv_cp_name_train", "tv_info_name");
        String infoValue = first(fields, "tv_cp_value_train", "tv_info_value");
        String infoNameSec = clean(fields.get("tv_info_name_sec"));
        String infoValueSec = clean(fields.get("tv_info_value_sec"));
        String gateLabel = null;
        String gateValue = null;
        if (looksLikeGate(infoName) || looksLikeGate(infoValue)) {
            gateLabel = infoName;
            gateValue = infoValue;
        } else if (looksLikeGate(infoNameSec) || looksLikeGate(infoValueSec)) {
            gateLabel = infoNameSec;
            gateValue = infoValueSec;
        } else if (infoValue != null) {
            gateLabel = infoName;
            gateValue = infoValue;
        }
        if (gateValue == null) {
            String found = findGate(all);
            if (found != null) {
                gateValue = found;
                if (gateLabel == null) gateLabel = "检票口";
            }
        }
        if (gateLabel == null || "检票口".equals(gateLabel)) {
            gateLabel = "检票口";
        }

        String seat = clean(fields.get("tv_seat_num_train"));
        if (seat == null && infoValueSec != null && looksLikeSeat(infoValueSec)) {
            seat = infoValueSec;
        }
        if (seat == null && infoValue != null && looksLikeSeat(infoValue)) {
            seat = infoValue;
        }
        if (seat == null) seat = findSeat(all);

        String tip = first(fields, "tv_travel_tip_train", "tv_auth");
        String actionLabel = first(fields, "tv_action_train", "tv_action");
        String gate = gateValue;
        return new TravelCardData(trainNo, status, from, to, depTime, arrTime,
                date, gateLabel, gate, seat, tip, actionLabel, actionIntent);
    }

    long departureAtMillis() {
        return parseDateTime(date, depTime);
    }

    private static long parseDateTime(String date, String time) {
        if (date == null || time == null) return 0L;
        int year;
        int month;
        int day;
        Matcher dateMatcher = DATE_PARTS.matcher(date);
        if (dateMatcher.find()) {
            year = Integer.parseInt(dateMatcher.group(1));
            month = Integer.parseInt(dateMatcher.group(2));
            day = Integer.parseInt(dateMatcher.group(3));
        } else {
            Matcher monthDayMatcher = MONTH_DAY.matcher(date);
            if (!monthDayMatcher.find()) return 0L;
            LocalDate now = LocalDate.now();
            year = now.getYear();
            month = Integer.parseInt(monthDayMatcher.group(1));
            day = Integer.parseInt(monthDayMatcher.group(2));
        }
        Matcher timeMatcher = TIME_PARTS.matcher(time);
        if (!timeMatcher.find()) return 0L;
        int hour = Integer.parseInt(timeMatcher.group(1));
        int minute = Integer.parseInt(timeMatcher.group(2));
        try {
            LocalDateTime local = LocalDateTime.of(
                    LocalDate.of(year, month, day),
                    LocalTime.of(hour, minute));
            return local.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static PendingIntent extractActionIntent(RemoteViews views, Resources resources) {
        if (views == null || resources == null) return null;
        try {
            Field actionsField = findField(RemoteViews.class, "mActions");
            if (actionsField == null) return null;
            Object value = actionsField.get(views);
            if (!(value instanceof List)) return null;
            for (Object action : (List<?>) value) {
                if (action == null) continue;
                Object idValue = getFieldValue(action, "mViewId");
                if (!(idValue instanceof Integer)) continue;
                int viewId = (Integer) idValue;
                String name = resourceName(resources, viewId);
                if (!"tv_action_train".equals(name) && !"tv_action".equals(name)) {
                    continue;
                }
                Object response = getFieldValue(action, "mResponse");
                if (response == null) continue;
                Object pendingIntent = getFieldValue(response, "mPendingIntent");
                if (pendingIntent instanceof PendingIntent) {
                    return (PendingIntent) pendingIntent;
                }
            }
        } catch (Throwable t) {
            BridgeLog.e("travel action intent read failed", t);
        }
        return null;
    }

    private static String resourceName(Resources resources, int id) {
        if (id == 0) return null;
        try {
            return resources.getResourceEntryName(id);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object getFieldValue(Object target, String name) throws Exception {
        Field field = findField(target.getClass(), name);
        if (field == null) return null;
        field.setAccessible(true);
        return field.get(target);
    }

    private static Field findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private boolean complete() {
        return !blank(trainNo) && !blank(from) && !blank(to)
                && !blank(depTime) && !blank(arrTime) && !blank(date)
                && !blank(gateValue) && !blank(seat);
    }

    private int score() {
        int score = 0;
        if (!blank(trainNo)) score++;
        if (!blank(status)) score++;
        if (!blank(from)) score++;
        if (!blank(to)) score++;
        if (!blank(depTime)) score++;
        if (!blank(arrTime)) score++;
        if (!blank(date)) score++;
        if (!blank(gateValue)) score++;
        if (!blank(seat)) score++;
        if (!blank(tip)) score++;
        return score;
    }

    private static String findTrainNo(List<String> all) {
        Pattern pattern = Pattern.compile("[GDCZTKS]\\d{1,4}");
        for (String text : all) {
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) return matcher.group();
        }
        return null;
    }

    private static boolean hasTrainText(List<String> all) {
        for (String text : all) {
            if (text.contains("检票口") || text.contains("铁路12306")
                    || text.contains("列车") || text.contains("车次")) {
                return true;
            }
        }
        return false;
    }

    private static String findDate(List<String> all) {
        for (String text : all) {
            Matcher matcher = DATE.matcher(text);
            if (matcher.find()) return matcher.group();
        }
        return null;
    }

    private static String findSeat(List<String> all) {
        for (String text : all) {
            Matcher matcher = SEAT.matcher(text);
            if (matcher.find()) return matcher.group();
        }
        return null;
    }

    private static String findGate(List<String> all) {
        for (String text : all) {
            if ((text.contains("进站检票口") || text.contains("检票口"))
                    && !"检票口".equals(text)) {
                return text;
            }
        }
        return null;
    }

    private static boolean looksLikeGate(String value) {
        return value != null && (value.contains("检票") || value.contains("进站"));
    }

    private static boolean looksLikeSeat(String value) {
        return value != null && SEAT.matcher(value).find();
    }

    private static boolean looksLikeDate(String value) {
        return value != null && DATE.matcher(value).find();
    }

    private static String first(Map<String, String> fields, String... keys) {
        for (String key : keys) {
            String value = clean(fields.get(key));
            if (value != null) return value;
        }
        return null;
    }

    private static String clean(String value) {
        if (value == null) return null;
        String cleaned = TextSanitizer.clean(value);
        if (cleaned == null) return null;
        cleaned = cleaned.trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
