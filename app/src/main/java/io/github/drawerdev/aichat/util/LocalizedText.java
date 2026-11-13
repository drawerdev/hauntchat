package io.github.drawerdev.aichat.util;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;

import io.github.drawerdev.aichat.compat.Api17ConfigurationContextWrapper;

import java.util.Locale;

/**
 * Reads string resources ({@code values} / {@code values-ja}) in the language chosen in the app,
 * which may differ from the device language. Call {@link #close()} when done: below API 17 the
 * lookup temporarily shares the Activity's AssetManager and has to put its configuration back.
 */
public final class LocalizedText {
    private final Resources res;
    private final Resources baseToRestore;

    private LocalizedText(Resources res, Resources baseToRestore) {
        this.res = res;
        this.baseToRestore = baseToRestore;
    }

    @SuppressWarnings("deprecation")
    public static LocalizedText open(Context context) {
        Resources base = context.getResources();
        String mode = I18n.getLanguageMode();
        if (I18n.LANG_AUTO.equals(mode)) {
            return new LocalizedText(base, null);
        }
        Locale target = I18n.LANG_JA.equals(mode) ? Locale.JAPANESE : Locale.ENGLISH;
        Locale current = base.getConfiguration().locale;
        if (current != null && target.getLanguage().equals(current.getLanguage())) {
            return new LocalizedText(base, null);
        }
        if (Build.VERSION.SDK_INT >= 17) {
            return new LocalizedText(Api17ConfigurationContextWrapper.resourcesFor(context, target), null);
        }
        Configuration conf = new Configuration(base.getConfiguration());
        conf.locale = target;
        Resources other = new Resources(base.getAssets(), base.getDisplayMetrics(), conf);
        return new LocalizedText(other, base);
    }

    public String get(int id) {
        return res.getString(id);
    }

    public String get(int id, Object... args) {
        return res.getString(id, args);
    }

    @SuppressWarnings("deprecation")
    public void close() {
        if (baseToRestore != null) {
            baseToRestore.updateConfiguration(
                    new Configuration(baseToRestore.getConfiguration()),
                    baseToRestore.getDisplayMetrics());
        }
    }
}
