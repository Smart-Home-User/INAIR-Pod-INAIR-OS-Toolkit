package app.inairos.toolkit;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Real package resources and synthetic missing-provider cases on the owned emulator. */
final class WidgetMetadataChecks {
    void run(Context context, Bundle result) throws Exception {
        check(Looper.myLooper() != Looper.getMainLooper(), "catalogue worker");
        PackageManager pm = context.getPackageManager();
        List<AppWidgetProviderInfo> installed = AppWidgetManager.getInstance(context).getInstalledProviders();
        check(!installed.isEmpty(), "fixture needs an installed widget");
        AppWidgetProviderInfo real = installed.get(0);
        String pkg = real.provider.getPackageName();
        String app = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        AppWidgetProviderInfo sibling = new AppWidgetProviderInfo();
        sibling.provider = new ComponentName(pkg, pkg + ".SyntheticSibling");
        AppWidgetProviderInfo gone = new AppWidgetProviderInfo();
        gone.provider = new ComponentName("missing.test.fixture", "missing.test.fixture.Absent");

        List<AppWidgetProviderInfo> providers = Arrays.asList(real, null, new AppWidgetProviderInfo(),
                sibling, gone, real);
        List<WidgetPickerMetadata> items = WidgetPickerMetadata.load(context, providers, () -> false);
        check(items.size() == 4, "valid entries retained");
        WidgetPickerMetadata first = items.get(0), second = items.get(1), missing = items.get(2);
        check(first.info == real && first.app.equals(app) && first.label.equals(real.loadLabel(pm)),
                "live provider identity and label");
        check(first.appIcon != null && first.widgetIcon != null && first.appIcon == second.appIcon
                && items.get(3).appIcon == first.appIcon, "one header");
        check(second.info == sibling && second.widgetIcon != null && second.widgetIcon != first.appIcon
                && second.widgetIcon != first.widgetIcon, "separate fallback artwork");
        check(missing.info == gone && missing.app.equals(gone.provider.getPackageName())
                && !missing.label.isEmpty() && missing.widgetIcon != null && missing.appIcon != null
                && missing.widgetIcon != missing.appIcon, "missing provider fallback");
        AtomicInteger polls = new AtomicInteger();
        check(WidgetPickerMetadata.load(context, Collections.nCopies(20, real),
                () -> polls.incrementAndGet() == 3).isEmpty() && polls.get() == 3, "abandon partial scan");
        List<WidgetPickerMetadata> reopened = WidgetPickerMetadata.load(context, providers, () -> false);
        check(reopened.size() == 4 && reopened.get(0) != first && reopened.get(0).info == real
                && reopened.get(1).widgetIcon != second.widgetIcon, "fresh scan");
        result.putInt("registeredProviders", installed.size());
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
