package app.inairos.toolkit;

import android.app.Instrumentation;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.widget.RemoteViews;
import java.util.List;

/** Read-only Pod probe; uses public widget metadata and renders no live widget. */
public final class ChromePreviewProbeInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        StringBuilder report = new StringBuilder();
        PackageManager pm = getTargetContext().getPackageManager();
        List<ResolveInfo> receivers = pm.queryBroadcastReceivers(
                new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE), PackageManager.GET_META_DATA);
        for (ResolveInfo receiver : receivers) {
            if (receiver.activityInfo == null || !"com.android.chrome".equals(receiver.activityInfo.packageName)) continue;
            int metadata = receiver.activityInfo.metaData == null ? 0
                    : receiver.activityInfo.metaData.getInt(AppWidgetManager.META_DATA_APPWIDGET_PROVIDER, 0);
            String name = receiver.activityInfo.name;
            int layout = 0, image = 0;
            String parse = "ok";
            String attributes = "";
            try {
                Resources resources = pm.getResourcesForApplication("com.android.chrome");
                try (XmlResourceParser xml = resources.getXml(metadata)) {
                    while (xml.next() != org.xmlpull.v1.XmlPullParser.START_TAG) { }
                    for (int i = 0; i < xml.getAttributeCount(); i++) {
                        int attr = xml.getAttributeNameResource(i);
                        if (attr == android.R.attr.previewLayout) layout = xml.getAttributeResourceValue(i, 0);
                        if (attr == android.R.attr.previewImage) image = xml.getAttributeResourceValue(i, 0);
                    }
                    StringBuilder found = new StringBuilder(xml.getName()).append(':');
                    for (int i = 0; i < xml.getAttributeCount(); i++) {
                        String attr = xml.getAttributeName(i);
                        if ("previewImage".equals(attr) || "previewLayout".equals(attr)) {
                            found.append(attr).append('@').append(xml.getAttributeNamespace(i))
                                    .append('=').append(xml.getAttributeResourceValue(i, 0)).append(';');
                        }
                    }
                    attributes = found.toString();
                }
            } catch (Exception error) { parse = error.getClass().getSimpleName(); }
            String imageResult = "none";
            try {
                Drawable drawable = pm.getResourcesForApplication("com.android.chrome")
                        .getDrawable(image, getTargetContext().getTheme());
                imageResult = drawable == null ? "null" : drawable.getClass().getSimpleName();
            } catch (Exception error) { imageResult = error.getClass().getSimpleName(); }
            final int resource = metadata;
            final String[] rendered = {"none"};
            try {
                runOnMainSync(() -> {
                    try {
                        Drawable artwork = WidgetPreviewRenderer.declared(getTargetContext(),
                                "com.android.chrome", resource);
                        rendered[0] = artwork == null ? "null" : artwork.getClass().getSimpleName();
                    } catch (Exception error) { rendered[0] = error.getClass().getSimpleName(); }
                });
            } catch (Exception error) { rendered[0] = error.getClass().getSimpleName(); }
            report.append(name.substring(name.lastIndexOf('.') + 1))
                    .append(" meta=").append(metadata).append(" parse=").append(parse)
                    .append(" attrs=").append(attributes)
                    .append(" layout=").append(layout).append(" image=").append(image)
                    .append(" imageLoad=").append(imageResult).append(" renderer=").append(rendered[0]).append('\n');
        }
        Bundle result = new Bundle();
        result.putString("result", report.length() == 0 ? "No visible Chrome receivers" : report.toString());
        finish(-1, result);
    }
}
