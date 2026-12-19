package com.islandblock.superisland;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import android.text.Html;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 小米焦点通知里偶尔会直接塞 HTML 字符串（例如淘宝外卖的
 * “预计&lt;font color=...&gt;明天…”）。星流和部分系统卡片不会解析 HTML，
 * 会把标签原样显示。这里在通知进入系统界面通知链之前转换为纯文本，
 * 同时保留系统的 Spanned 标题格式。
 */
final class TextSanitizer {
    private static final Pattern HTML_TAG =
            Pattern.compile("<\\s*/?\\s*[a-zA-Z!][^>]*>");
    private static final Pattern HTML_ENTITY =
            Pattern.compile("&(?:#[0-9]+|#x[0-9a-fA-F]+|[a-zA-Z][a-zA-Z0-9]+);");

    private static final Set<String> FOCUS_DISPLAY_KEYS = new HashSet<>(Arrays.asList(
            "title", "subtitle", "content", "text", "ticker", "aodtitle",
            "fronttitle", "description", "desc", "message", "summary",
            "buttontext", "startlabel", "endlabel", "label"));

    private TextSanitizer() {
    }

    static String clean(String value) {
        if (value == null || value.isEmpty()) return value;
        if (!hasMarkup(value)) return value;
        try {
            return Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY).toString();
        } catch (Throwable ignored) {
            return HTML_TAG.matcher(value).replaceAll("");
        }
    }

    private static boolean hasMarkup(String value) {
        return HTML_TAG.matcher(value).find() || HTML_ENTITY.matcher(value).find();
    }

    /**
     * 在星流/系统处理通知之前，直接清洗通知对象里的可见文字。
     * 只改会展示的字段，不碰图标、颜色、动作等结构数据。
     */
    static void sanitizePostedNotification(StatusBarNotification sbn) {
        if (sbn == null) return;
        try {
            Notification notification = sbn.getNotification();
            if (notification == null) return;
            sanitizeNotification(notification);
        } catch (Throwable ignored) {
        }
    }

    private static void sanitizeNotification(Notification notification) {
        try {
            if (notification.tickerText != null) {
                CharSequence cleaned = cleanCharSequence(notification.tickerText);
                if (cleaned != notification.tickerText) {
                    notification.tickerText = cleaned;
                }
            }
        } catch (Throwable ignored) {
        }

        Bundle extras = notification.extras;
        if (extras == null) return;

        String[] textKeys = new String[]{
                Notification.EXTRA_TITLE,
                Notification.EXTRA_TITLE_BIG,
                Notification.EXTRA_TEXT,
                Notification.EXTRA_BIG_TEXT,
                Notification.EXTRA_SUB_TEXT,
                Notification.EXTRA_SUMMARY_TEXT,
                Notification.EXTRA_INFO_TEXT,
                "miui.focus.ticker"
        };
        for (String key : textKeys) {
            sanitizeCharSequenceExtra(extras, key);
        }

        try {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) {
                CharSequence[] cleaned = new CharSequence[lines.length];
                boolean changed = false;
                for (int i = 0; i < lines.length; i++) {
                    CharSequence next = cleanCharSequence(lines[i]);
                    cleaned[i] = next;
                    if (next != lines[i]) changed = true;
                }
                if (changed) extras.putCharSequenceArray(Notification.EXTRA_TEXT_LINES, cleaned);
            }
        } catch (Throwable ignored) {
        }

        sanitizeFocusJsonExtra(extras, "miui.focus.param");
        sanitizeFocusJsonExtra(extras, "miui.focus.param.custom");
    }

    private static void sanitizeCharSequenceExtra(Bundle extras, String key) {
        try {
            if (!extras.containsKey(key)) return;
            CharSequence current = extras.getCharSequence(key);
            CharSequence cleaned = cleanCharSequence(current);
            if (cleaned != current) extras.putCharSequence(key, cleaned);
        } catch (Throwable ignored) {
        }
    }

    private static CharSequence cleanCharSequence(CharSequence value) {
        if (value == null) return null;
        String text = value.toString();
        String cleaned = clean(text);
        return cleaned.equals(text) ? value : cleaned;
    }

    private static void sanitizeFocusJsonExtra(Bundle extras, String key) {
        try {
            if (!extras.containsKey(key)) return;
            String raw = extras.getString(key);
            if (raw == null || raw.isEmpty()) return;
            String cleaned = cleanFocusJson(raw);
            if (!cleaned.equals(raw)) extras.putString(key, cleaned);
        } catch (Throwable ignored) {
        }
    }

    private static String cleanFocusJson(String raw) {
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return raw;
        char first = trimmed.charAt(0);
        if (first != '{' && first != '[') return raw;
        try {
            Object root = new JSONTokener(trimmed).nextValue();
            if (!(root instanceof JSONObject) && !(root instanceof JSONArray)) return raw;
            if (!cleanJsonNode(root, null, 0)) return raw;
            return root.toString();
        } catch (Throwable ignored) {
            return raw;
        }
    }

    private static boolean cleanJsonNode(Object node, String key, int depth) {
        if (node == null || depth > 16) return false;
        if (node instanceof String) {
            String text = (String) node;
            if (!shouldCleanJsonString(key, text)) return false;
            String cleaned = clean(text);
            return !cleaned.equals(text);
        }
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            boolean changed = false;
            List<String> names = new ArrayList<>();
            Iterator<String> iterator = object.keys();
            while (iterator.hasNext()) names.add(iterator.next());
            for (String name : names) {
                Object value = object.opt(name);
                if (value instanceof String) {
                    String text = (String) value;
                    if (shouldCleanJsonString(name, text)) {
                        String cleaned = clean(text);
                        if (!cleaned.equals(text)) {
                            try {
                                object.put(name, cleaned);
                                changed = true;
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                } else if (cleanJsonNode(value, name, depth + 1)) {
                    changed = true;
                }
            }
            return changed;
        }
        if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            boolean changed = false;
            for (int i = 0; i < array.length(); i++) {
                Object value = array.opt(i);
                if (value instanceof String) {
                    String text = (String) value;
                    if (shouldCleanJsonString(null, text)) {
                        String cleaned = clean(text);
                        if (!cleaned.equals(text)) {
                            try {
                                array.put(i, cleaned);
                                changed = true;
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                } else if (cleanJsonNode(value, null, depth + 1)) {
                    changed = true;
                }
            }
            return changed;
        }
        return false;
    }

    private static boolean shouldCleanJsonString(String key, String value) {
        if (value == null) return false;
        if (HTML_TAG.matcher(value).find()) return true;
        if (key == null) return false;
        String lower = key.toLowerCase(Locale.ROOT);
        return FOCUS_DISPLAY_KEYS.contains(lower) && HTML_ENTITY.matcher(value).find();
    }
}
