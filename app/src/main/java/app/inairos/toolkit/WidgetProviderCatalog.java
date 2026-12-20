package app.inairos.toolkit;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.function.BooleanSupplier;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Receiver declarations are catalogue hints, not bindable AppWidgetProviderInfo records. */
final class WidgetProviderCatalog {
    static final class Declaration {
        final String app, label, packageName, componentName, unavailableReason;
        final int providerMetadata;
        final Drawable appIcon, widgetIcon;
        final boolean refreshable;

        Declaration(String app, String label, String packageName, String componentName,
                String unavailableReason, int providerMetadata, Drawable appIcon, Drawable widgetIcon,
                boolean refreshable) {
            this.app = app;
            this.label = label;
            this.packageName = packageName;
            this.componentName = componentName;
            this.unavailableReason = unavailableReason;
            this.providerMetadata = providerMetadata;
            this.appIcon = appIcon;
            this.widgetIcon = widgetIcon;
            this.refreshable = refreshable;
        }
    }

    private WidgetProviderCatalog() { }

    static List<Declaration> find(Context context, List<AppWidgetProviderInfo> registered) {
        return find(context, registered, new WidgetPickerMetadata.Headers(), () -> false);
    }

    static List<Declaration> find(Context context, List<AppWidgetProviderInfo> registered,
            WidgetPickerMetadata.Headers headers, BooleanSupplier cancelled) {
        PackageManager pm = context.getPackageManager();
        Set<ComponentName> liveComponents = new HashSet<>();
        Set<String> livePackages = new HashSet<>();
        if (registered != null) for (AppWidgetProviderInfo info : registered) {
            if (cancelled.getAsBoolean()) return Collections.emptyList();
            if (info == null || info.provider == null) continue;
            liveComponents.add(info.provider);
            livePackages.add(info.provider.getPackageName());
        }

        if (cancelled.getAsBoolean()) return Collections.emptyList();
        Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
        List<ResolveInfo> receivers = pm.queryBroadcastReceivers(intent, PackageManager.GET_META_DATA);
        List<Declaration> result = new ArrayList<>();
        if (receivers == null) return result;
        Set<ComponentName> seen = new HashSet<>();
        for (ResolveInfo receiver : receivers) {
            if (cancelled.getAsBoolean()) return Collections.emptyList();
            try {
                ComponentName component = declaredComponent(receiver);
                if (component == null || !seen.add(component) || liveComponents.contains(component)) continue;
                String pkg = component.getPackageName();
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                if (!info.enabled) continue;
                WidgetPickerMetadata.App header = headers.get(pm, pkg, info);
                String label = "";
                try {
                    CharSequence name = receiver.loadLabel(pm);
                    if (name != null) label = name.toString();
                } catch (RuntimeException ignored) { }
                if (label.trim().isEmpty()) label = header.name + " widget";
                Drawable widgetIcon = null;
                try { widgetIcon = receiver.loadIcon(pm); } catch (RuntimeException ignored) { }
                if (widgetIcon == null || widgetIcon == header.icon)
                    widgetIcon = header.cardIcon(context, pm, pkg);
                String reason = unavailableReason(pm, info, receiver, component, livePackages.contains(pkg));
                result.add(new Declaration(header.name, label, pkg, component.flattenToString(),
                        reason, receiver.activityInfo.metaData.getInt(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER),
                        header.icon, widgetIcon, reason.isEmpty()));
            } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
                // Disappearing or hidden packages must not become actionable catalogue entries.
            }
        }
        if (cancelled.getAsBoolean()) return Collections.emptyList();
        result.sort(Comparator.comparing((Declaration item) -> item.app, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(item -> item.label, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static ComponentName declaredComponent(ResolveInfo receiver) {
        if (receiver == null || receiver.activityInfo == null || receiver.activityInfo.metaData == null
                || !WidgetProviderRefresh.validPackage(receiver.activityInfo.packageName)
                || receiver.activityInfo.name == null || receiver.activityInfo.name.isEmpty()
                || receiver.activityInfo.metaData.getInt(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER, 0) <= 0)
            return null;
        return new ComponentName(receiver.activityInfo.packageName, receiver.activityInfo.name);
    }

    private static String unavailableReason(PackageManager pm, ApplicationInfo info, ResolveInfo receiver,
            ComponentName component, boolean partiallyRegistered) {
        if (partiallyRegistered) return "Android registered other widgets from this app; this one is not available.";
        if (!receiver.activityInfo.enabled
                || pm.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            return "This widget receiver is not enabled in Android.";
        if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || info.uid < 10000)
            return "Android has not made this system widget available.";
        if (pm.getApplicationEnabledSetting(component.getPackageName()) != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
            return "This app's state is not eligible for a safe refresh.";
        return "";
    }

    /** A sibling declaration alone must never trigger preparation after the selected one disappeared. */
    static boolean stillDeclared(Context context, Declaration selected) {
        if (!selected.refreshable || !WidgetProviderRefresh.validPackage(selected.packageName)) return false;
        PackageManager pm = context.getPackageManager();
        try {
            Intent scoped = new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(selected.packageName);
            List<ResolveInfo> receivers = pm.queryBroadcastReceivers(scoped, PackageManager.GET_META_DATA);
            if (receivers == null) return false;
            for (ResolveInfo receiver : receivers) {
                ComponentName component = declaredComponent(receiver);
                if (component == null || !selected.packageName.equals(component.getPackageName())
                        || !selected.componentName.equals(component.flattenToString())) continue;
                ApplicationInfo info = pm.getApplicationInfo(selected.packageName, 0);
                return info.enabled && selected.providerMetadata == receiver.activityInfo.metaData.getInt(
                        AppWidgetManager.META_DATA_APPWIDGET_PROVIDER, 0)
                        && unavailableReason(pm, info, receiver, component, false).isEmpty();
            }
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) { return false; }
        return false;
    }
}
