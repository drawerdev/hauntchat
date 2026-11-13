package io.github.drawerdev.aichat.compat;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;

import java.util.Locale;

/** Resources for another locale without touching the Activity's own (API 17+). */
@TargetApi(17)
public final class Api17ConfigurationContextWrapper {
    private Api17ConfigurationContextWrapper() {}

    public static Resources resourcesFor(Context context, Locale locale) {
        Configuration conf = new Configuration(context.getResources().getConfiguration());
        conf.setLocale(locale);
        return context.createConfigurationContext(conf).getResources();
    }
}
