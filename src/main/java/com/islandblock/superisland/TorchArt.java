package com.islandblock.superisland;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.astraisland.sdk.BuiltinSymbol;
import com.astraisland.sdk.IslandImage;

/**
 * 手电筒卡片的美术资源来自模块 APK 自身。桥接运行在系统界面进程，
 * 这里通过 PackageManager 读取模块的资源，并缓存成星流的图片对象。
 */
final class TorchArt {
    static final class Images {
        final IslandImage cardPicture;
        final IslandImage capsuleGlyph;
        final IslandImage powerGlyph;

        Images(IslandImage cardPicture, IslandImage capsuleGlyph, IslandImage powerGlyph) {
            this.cardPicture = cardPicture;
            this.capsuleGlyph = capsuleGlyph;
            this.powerGlyph = powerGlyph;
        }
    }

    private static volatile Images cached;

    private TorchArt() {
    }

    static Images get(Context context) {
        Images current = cached;
        if (current != null) return current;
        synchronized (TorchArt.class) {
            if (cached != null) return cached;
            cached = load(context);
            return cached;
        }
    }

    private static Images load(Context context) {
        IslandImage card = null;
        IslandImage capsule = null;
        IslandImage power = null;
        Resources resources = null;
        try {
            PackageManager pm = context.getPackageManager();
            resources = pm.getResourcesForApplication(HookRuntime.OWN_PACKAGE);
        } catch (Throwable first) {
            try {
                Context own = context.createPackageContext(
                        HookRuntime.OWN_PACKAGE, Context.CONTEXT_IGNORE_SECURITY);
                resources = own.getResources();
            } catch (Throwable second) {
                BridgeLog.e("read torch art resources failed", second);
            }
        }
        if (resources != null) {
            card = decode(resources, "torch_flashlight", false);
            capsule = decode(resources, "torch_flashlight_glyph", true);
            power = decode(resources, "torch_power", true);
        }
        if (card == null) card = IconCache.symbol(BuiltinSymbol.BOLT);
        if (capsule == null) capsule = IconCache.symbol(BuiltinSymbol.BOLT);
        if (power == null) power = IconCache.symbol(BuiltinSymbol.CLOSE);
        BridgeLog.i("torch art ready, customCard=" + (card != null && card.isPicture()));
        return new Images(card, capsule, power);
    }

    private static IslandImage decode(Resources resources, String name, boolean glyph) {
        try {
            int id = resources.getIdentifier(name, "drawable", HookRuntime.OWN_PACKAGE);
            if (id == 0) return null;
            Bitmap bitmap = BitmapFactory.decodeResource(resources, id);
            if (bitmap == null) return null;
            if (bitmap.getWidth() > 2048 || bitmap.getHeight() > 2048) return null;
            if (bitmap.getAllocationByteCount() > 8 * 1024 * 1024) return null;
            return glyph ? IslandImage.glyph(bitmap) : IslandImage.picture(bitmap);
        } catch (Throwable t) {
            BridgeLog.e("decode torch art " + name + " failed", t);
            return null;
        }
    }
}
