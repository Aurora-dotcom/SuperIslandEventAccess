package com.islandblock.superisland;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import com.astraisland.sdk.BuiltinSymbol;
import com.astraisland.sdk.IslandImage;

import java.util.HashMap;
import java.util.Map;

final class IconCache {
    private static final Map<String, IslandImage> ICONS = new HashMap<>();
    private static final Map<String, String> LABELS = new HashMap<>();
    private static final Map<String, Boolean> SYSTEM = new HashMap<>();
    private static final Map<BuiltinSymbol, IslandImage> SYMBOLS = new HashMap<>();

    private IconCache() {
    }

    static synchronized String label(Context context, String pkg) {
        String cached = LABELS.get(pkg);
        if (cached != null) return cached;
        String label = pkg;
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            CharSequence cs = pm.getApplicationLabel(info);
            if (cs != null) {
                String s = cs.toString().trim();
                if (!s.isEmpty()) label = s;
            }
        } catch (Throwable ignored) {
        }
        LABELS.put(pkg, label);
        return label;
    }

    public static synchronized boolean isSystemLike(Context context, String pkg) {
        Boolean cached = SYSTEM.get(pkg);
        if (cached != null) return cached;
        boolean result = false;
        if (pkg.startsWith("com.miui.") || pkg.startsWith("com.mi.")
                || pkg.startsWith("com.xiaomi.") || pkg.startsWith("com.android.")
                || pkg.startsWith("com.milink.")) {
            result = true;
        } else {
            try {
                ApplicationInfo info = context.getPackageManager().getApplicationInfo(pkg, 0);
                result = (info.flags & (ApplicationInfo.FLAG_SYSTEM
                        | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            } catch (Throwable ignored) {
            }
        }
        SYSTEM.put(pkg, result);
        return result;
    }

    static synchronized IslandImage icon(Context context, String pkg, BuiltinSymbol fallback) {
        IslandImage cached = ICONS.get(pkg);
        if (cached != null) return cached;
        IslandImage image = null;
        try {
            Drawable drawable = context.getPackageManager().getApplicationIcon(pkg);
            Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, 96, 96);
            drawable.draw(canvas);
            image = IslandImage.glyph(bitmap);
        } catch (Throwable ignored) {
        }
        if (image == null) image = symbol(fallback == null ? BuiltinSymbol.INFO : fallback);
        ICONS.put(pkg, image);
        return image;
    }

    static synchronized IslandImage symbol(BuiltinSymbol symbol) {
        BuiltinSymbol s = symbol == null ? BuiltinSymbol.INFO : symbol;
        IslandImage cached = SYMBOLS.get(s);
        if (cached != null) return cached;
        IslandImage image = IslandImage.symbol(s);
        SYMBOLS.put(s, image);
        return image;
    }
}
