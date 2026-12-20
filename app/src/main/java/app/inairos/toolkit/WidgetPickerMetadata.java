package app.inairos.toolkit;

import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Presentation data for one registered provider. Prepared on the catalogue worker. */
final class WidgetPickerMetadata {
    final AppWidgetProviderInfo info;
    final String app, label;
    final Drawable appIcon, widgetIcon;

    private WidgetPickerMetadata(AppWidgetProviderInfo info, App header, String label, Drawable icon) {
        this.info = info;
        this.app = header.name;
        this.appIcon = header.icon;
        this.label = label;
        this.widgetIcon = icon;
    }

    static List<WidgetPickerMetadata> load(Context context, List<AppWidgetProviderInfo> providers,
            BooleanSupplier cancelled) {
        return load(context, providers, new Headers(), cancelled);
    }

    static List<WidgetPickerMetadata> load(Context context, List<AppWidgetProviderInfo> providers,
            Headers headers, BooleanSupplier cancelled) {
        PackageManager pm = context.getPackageManager();
        List<WidgetPickerMetadata> items = new ArrayList<>(providers.size());
        for (AppWidgetProviderInfo info : providers) {
            if (cancelled.getAsBoolean()) return Collections.emptyList();
            if (info == null || info.provider == null) continue;
            String pkg = info.provider.getPackageName();
            App header = headers.get(pm, pkg, null);
            String label = null;
            Drawable icon = null;
            try { label = info.loadLabel(pm); } catch (RuntimeException ignored) { }
            if (label == null || label.trim().isEmpty()) label = info.provider.getShortClassName();
            try { icon = info.loadIcon(context, 0); } catch (RuntimeException ignored) { }
            if (icon == null || icon == header.icon) icon = header.cardIcon(context, pm, pkg);
            items.add(new WidgetPickerMetadata(info, header, label, icon));
        }
        return items;
    }

    // Shared by both parts of one catalogue scan. No receiver state or eligibility is cached.
    static final class Headers {
        private final Map<String, App> entries = new HashMap<>();

        App get(PackageManager pm, String pkg, ApplicationInfo current) {
            App cached = entries.get(pkg);
            if (cached != null) return cached;
            if (current == null) {
                try { current = pm.getApplicationInfo(pkg, 0); }
                catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
            }
            App header = new App(pm, pkg, current);
            entries.put(pkg, header);
            return header;
        }
    }

    static final class App {
        final String name;
        final Drawable icon;

        App(PackageManager pm, String pkg, ApplicationInfo app) {
            String title = pkg;
            Drawable image = null;
            if (app != null) {
                try {
                    CharSequence label = pm.getApplicationLabel(app);
                    if (label != null && !label.toString().trim().isEmpty()) title = label.toString();
                } catch (RuntimeException ignored) { }
                try { image = pm.getApplicationIcon(app); } catch (RuntimeException ignored) { }
            }
            name = title;
            icon = image != null ? image : pm.getDefaultActivityIcon();
        }

        // Each ImageView needs its own drawable callback, including when a provider lacks artwork.
        Drawable cardIcon(Context context, PackageManager pm, String pkg) {
            try {
                Drawable.ConstantState state = icon.getConstantState();
                if (state != null) return state.newDrawable(context.getResources()).mutate();
            } catch (RuntimeException ignored) { }
            try {
                Drawable fresh = pm.getApplicationIcon(pkg);
                if (fresh != null && fresh != icon) return fresh;
            } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
            return pm.getDefaultActivityIcon();
        }
    }
}
