package com.islandblock.superisland;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.UserHandle;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Adds a module shortcut to the HyperOS Settings home header list.
 *
 * The Settings header layout and the reference approach were checked against
 * HyperOS's MiuiSettings header list and cross-checked with HyperLyrics Enhanced
 * (juren233, Apache-2.0) for the same HyperOS 4 Settings structure.
 */
final class SettingsEntryHook {
    private static final String TAG = "SuperIslandSettings";
    private static final String MODULE_PACKAGE = "com.islandblock.superisland";
    private static final String MODULE_ACTIVITY = MODULE_PACKAGE + ".MiuixMainActivity";
    private static final String SETTINGS_PACKAGE = "com.android.settings";

    private static final String MIUI_SETTINGS_CLASS = "com.android.settings.MiuiSettings";
    private static final String HEADER_CLASS =
            "com.android.settingslib.miuisettings.preference.PreferenceActivity$Header";
    private static final String HEADER_ADAPTER_CLASS =
            "com.android.settings.MiuiSettings$HeaderAdapter";
    private static final String HEADER_VIEW_HOLDER_CLASS =
            "com.android.settings.MiuiSettings$HeaderViewHolder";

    private static final String FIELD_ID = "id";
    private static final String FIELD_GROUP_ID = "groupId";
    private static final String FIELD_TITLE = "title";
    private static final String FIELD_INTENT = "intent";
    private static final String FIELD_EXTRAS = "extras";
    private static final String FIELD_ICON = "icon";
    private static final String EXTRA_HEADER_USER = "header_user";
    private static final String DIMEN_HEADER_ICON_SIZE = "header_icon_size";

    /** Outside the Settings resource id range (0x7f...). */
    private static final long ENTRY_HEADER_ID = 0x53554953L; // "SUIS"
    private static final String[] ANCHOR_IDS = {"my_device", "launcher_settings", "app_timer"};

    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);

    private SettingsEntryHook() {}

    static void install(XposedModule module, ClassLoader loader) {
        if (module == null || loader == null) return;
        if (!INSTALLED.compareAndSet(false, true)) return;

        final State state;
        try {
            state = new State(loader);
        } catch (Throwable t) {
            INSTALLED.set(false);
            module.log(Log.WARN, TAG, "Settings entry reflection unavailable", t);
            return;
        }

        if (!installHeaderHook(module, loader, state)) {
            INSTALLED.set(false);
            return;
        }
        installIconHook(module, loader, state);
    }

    private static boolean installHeaderHook(XposedModule module, ClassLoader loader, final State state) {
        try {
            Class<?> activityClass = Class.forName(MIUI_SETTINGS_CLASS, false, loader);
            Method updateHeaderList = null;
            for (Method method : activityClass.getDeclaredMethods()) {
                if ("updateHeaderList".equals(method.getName())
                        && method.getParameterCount() == 1
                        && method.getParameterTypes()[0] == List.class) {
                    updateHeaderList = method;
                    break;
                }
            }
            if (updateHeaderList == null) {
                module.log(Log.WARN, TAG, "Settings updateHeaderList target not found");
                return false;
            }
            try {
                module.deoptimize(updateHeaderList);
            } catch (Throwable ignored) {
            }
            module.hook(updateHeaderList)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:settings-header-list")
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            applyHeaderList(chain.getThisObject(), chain.getArgs(), state);
                        } catch (Throwable t) {
                            module.log(Log.WARN, TAG, "Settings header injection failed", t);
                        }
                        return result;
                    });
            module.log(Log.INFO, TAG, "Settings header hook installed");
            return true;
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "Settings header hook unavailable", t);
            return false;
        }
    }

    private static void installIconHook(XposedModule module, ClassLoader loader, final State state) {
        try {
            Class<?> adapterClass = Class.forName(HEADER_ADAPTER_CLASS, false, loader);
            Class<?> holderClass = Class.forName(HEADER_VIEW_HOLDER_CLASS, false, loader);
            Method setIcon = null;
            for (Method method : adapterClass.getDeclaredMethods()) {
                if ("setIcon".equals(method.getName())
                        && method.getParameterCount() == 2
                        && method.getParameterTypes()[0] == holderClass
                        && method.getParameterTypes()[1] == state.headerClass) {
                    setIcon = method;
                    break;
                }
            }
            if (setIcon == null) {
                module.log(Log.WARN, TAG, "Settings header icon hook target not found");
                return;
            }
            try {
                module.deoptimize(setIcon);
            } catch (Throwable ignored) {
            }
            module.hook(setIcon)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("superisland:settings-header-icon")
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            applyHeaderIcon(chain.getArgs(), state);
                        } catch (Throwable t) {
                            module.log(Log.WARN, TAG, "Settings header icon injection failed", t);
                        }
                        return result;
                    });
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "Settings header icon hook unavailable", t);
        }
    }

    private static void applyHeaderList(Object self, List<Object> args, State state) throws Exception {
        if (!(self instanceof Activity) || args == null || args.isEmpty()) return;
        if (!(args.get(0) instanceof List)) return;
        Activity activity = (Activity) self;
        @SuppressWarnings("unchecked")
        List<Object> headers = (List<Object>) args.get(0);

        removeExistingHeader(headers, state);

        Object header = createHeader(activity, state);
        if (header == null) return;

        int position = findTopInsertPosition(activity, headers, state);
        if (position > 0) {
            Object previous = headers.get(position - 1);
            state.groupIdField.setInt(header, state.groupIdField.getInt(previous));
        } else if (!headers.isEmpty()) {
            state.groupIdField.setInt(header, state.groupIdField.getInt(headers.get(0)));
        }
        headers.add(position, header);
    }

    private static int findTopInsertPosition(Activity activity, List<Object> headers, State state) throws Exception {
        Resources resources = activity.getResources();
        for (String name : ANCHOR_IDS) {
            int resourceId = resources.getIdentifier(name, "id", SETTINGS_PACKAGE);
            if (resourceId == 0) continue;
            long anchor = resourceId;
            for (int i = 0; i < headers.size(); i++) {
                if (state.idField.getLong(headers.get(i)) == anchor) return i + 1;
            }
        }
        return Math.min(25, headers.size());
    }

    private static void removeExistingHeader(List<Object> headers, State state) {
        for (int i = headers.size() - 1; i >= 0; i--) {
            try {
                if (state.idField.getLong(headers.get(i)) == ENTRY_HEADER_ID) {
                    headers.remove(i);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static Object createHeader(Activity activity, State state) {
        try {
            Constructor<?> constructor = state.headerClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object header = constructor.newInstance();
            state.idField.setLong(header, ENTRY_HEADER_ID);

            Context moduleContext = activity.createPackageContext(
                    MODULE_PACKAGE,
                    Context.CONTEXT_IGNORE_SECURITY
            );
            CharSequence title = moduleContext.getApplicationInfo()
                    .loadLabel(moduleContext.getPackageManager());
            state.titleField.set(header, title);
            state.intentField.set(header,
                    new Intent().setClassName(MODULE_PACKAGE, MODULE_ACTIVITY));

            Bundle extras = new Bundle();
            ArrayList<UserHandle> users = new ArrayList<>();
            users.add(UserHandle.getUserHandleForUid(0));
            extras.putParcelableArrayList(EXTRA_HEADER_USER, users);
            state.extrasField.set(header, extras);
            return header;
        } catch (Throwable t) {
            Log.w(TAG, "Unable to create Settings header", t);
            return null;
        }
    }

    private static void applyHeaderIcon(List<Object> args, State state) throws Exception {
        if (args == null || args.size() < 2) return;
        Object holder = args.get(0);
        Object header = args.get(1);
        if (holder == null || !state.headerClass.isInstance(header)) return;
        if (state.idField.getLong(header) != ENTRY_HEADER_ID) return;
        Object iconViewObject = state.iconViewField.get(holder);
        if (!(iconViewObject instanceof ImageView)) return;
        ImageView iconView = (ImageView) iconViewObject;

        Context moduleContext = iconView.getContext().createPackageContext(
                MODULE_PACKAGE,
                Context.CONTEXT_IGNORE_SECURITY
        );
        Drawable drawable = moduleContext.getPackageManager().getApplicationIcon(MODULE_PACKAGE);
        if (drawable == null) return;

        int size = resolveIconSize(iconView);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, size, size);
        drawable.draw(canvas);
        iconView.setImageBitmap(bitmap);
        iconView.setVisibility(View.VISIBLE);
    }

    private static int resolveIconSize(ImageView iconView) {
        Resources resources = iconView.getResources();
        int id = resources.getIdentifier(DIMEN_HEADER_ICON_SIZE, "dimen", SETTINGS_PACKAGE);
        if (id != 0) {
            try {
                return resources.getDimensionPixelSize(id);
            } catch (Throwable ignored) {
            }
        }
        return Math.max(1, (int) (56f * resources.getDisplayMetrics().density));
    }

    private static final class State {
        final Class<?> headerClass;
        final Field idField;
        final Field groupIdField;
        final Field titleField;
        final Field intentField;
        final Field extrasField;
        final Field iconViewField;

        State(ClassLoader loader) throws Exception {
            headerClass = Class.forName(HEADER_CLASS, false, loader);
            idField = accessibleField(headerClass, FIELD_ID);
            groupIdField = accessibleField(headerClass, FIELD_GROUP_ID);
            titleField = accessibleField(headerClass, FIELD_TITLE);
            intentField = accessibleField(headerClass, FIELD_INTENT);
            extrasField = accessibleField(headerClass, FIELD_EXTRAS);
            Class<?> holder = Class.forName(HEADER_VIEW_HOLDER_CLASS, false, loader);
            iconViewField = accessibleField(holder, FIELD_ICON);
        }

        private static Field accessibleField(Class<?> type, String name) throws Exception {
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        }
    }
}
