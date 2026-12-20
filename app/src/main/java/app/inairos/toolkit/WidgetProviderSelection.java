package app.inairos.toolkit;

import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import java.util.List;

/** Resolve a tapped declaration against Android's current, bindable provider records. */
final class WidgetProviderSelection {
    private WidgetProviderSelection() { }

    static AppWidgetProviderInfo find(List<AppWidgetProviderInfo> providers,
            String packageName, String flattenedComponent) {
        if (packageName == null || flattenedComponent == null) return null;
        ComponentName wanted=ComponentName.unflattenFromString(flattenedComponent);
        if (wanted == null || !packageName.equals(wanted.getPackageName()) || providers == null) return null;
        for (AppWidgetProviderInfo info : providers)
            if (info != null && wanted.equals(info.provider)) return info;
        return null;
    }

    static boolean hasPackage(List<AppWidgetProviderInfo> providers, String packageName) {
        return firstInPackage(providers,packageName) != null;
    }

    static AppWidgetProviderInfo firstInPackage(List<AppWidgetProviderInfo> providers, String packageName) {
        if (packageName == null || providers == null) return null;
        for (AppWidgetProviderInfo info : providers)
            if (info != null && info.provider != null
                    && packageName.equals(info.provider.getPackageName())) return info;
        return null;
    }
}
