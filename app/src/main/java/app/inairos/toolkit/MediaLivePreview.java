package app.inairos.toolkit;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import java.util.Arrays;
import android.graphics.*;
import android.view.View;
/** Read-only render of the actual Pod Media Controls page; never captures a display or sends media actions. */
final class MediaLivePreview extends View {
    // Owned by this view on the UI thread. Never handed to a snapshot consumer.
    private Bitmap bitmap;
    private Canvas target;
    Runnable onVisibilityChange;

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (!visible) stopStatus();
        if (onVisibilityChange != null) onVisibilityChange.run();
    }
    private PodWidgetDeckActivity.MediaPreviewRenderer renderer;
    private final IntentFilter batteryFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    private PodWifiStatus.Monitor wifiMonitor;
    private Intent currentBattery;
    private boolean batteryWatching;
    private final android.content.BroadcastReceiver batteryChanges = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (batteryWatching && Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction()))
                currentBattery = intent;
        }
    };

    // Status is a decoration. Media and transport updates still run on every active tick.
    void stopStatus() {
        if (wifiMonitor != null) wifiMonitor.stop();
        wifiMonitor = null;
        if (batteryWatching) {
            batteryWatching = false;
            try { getContext().unregisterReceiver(batteryChanges); }
            catch (IllegalArgumentException alreadyDetached) { }
        }
        currentBattery = null;
    }

    private final Paint paint=new Paint(3);
    private final PreviewCircle circle = new PreviewCircle();
    MediaLivePreview(Context context){super(context);setContentDescription("Live Pod Media Controls preview. Settings are beside the preview.");setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
    // A settings preview can sit unchanged through many polls. Keep just the last displayed frame.
    private String[] lastMedia;
    private int[] lastPages;
    private AppPreferences.WidgetPageInputs pageInputs;

    // Compare all settings on every tick. Keep just the order used to draw this view.
    private int[] previewPages(Context context) {
        AppPreferences.WidgetPageInputs next = AppPreferences.widgetPageInputs(context);
        if (lastPages != null && next.equals(pageInputs)) return lastPages;
        // The framework owns the hidden set. Retain an independent snapshot for equality.
        pageInputs = new AppPreferences.WidgetPageInputs(next.order(),
                new java.util.HashSet<>(next.hidden()), next.timeTools(),
                next.androidPage(), next.camera(), next.wallpaper());
        return next.enabledIds(next.pages());
    }
    private PodWifiStatus.Snapshot lastWifi;
    private Battery lastBattery;
    private record Battery(int level, int scale, int status, int health, int plugged) {
        static Battery from(Intent value) {
            return value == null ? null : new Battery(
                    value.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                    value.getIntExtra(BatteryManager.EXTRA_SCALE, 100),
                    value.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN),
                    value.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN),
                    value.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0));
        }
    }

    private static boolean dynamicPanel() {
        return RemoteCastNotificationService.pickerOpen || RemoteCastNotificationService.refreshing();
    }

    void show(String[] media) {
        Context context = getContext();
        boolean watch = isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE;
        if (watch && wifiMonitor == null) {
            wifiMonitor = new PodWifiStatus.Monitor(context, () -> {});
            wifiMonitor.start();
        } else if (!watch && wifiMonitor != null) stopStatus();
        PodWifiStatus.Snapshot wifi = wifiMonitor == null ? PodWifiStatus.read(context) : wifiMonitor.snapshot();
        Intent sticky = currentBattery;
        try {
            if (watch && !batteryWatching) {
                currentBattery = sticky = android.os.Build.VERSION.SDK_INT >= 33
                        ? context.registerReceiver(batteryChanges, batteryFilter, Context.RECEIVER_NOT_EXPORTED)
                        : context.registerReceiver(batteryChanges, batteryFilter);
                batteryWatching = true;
            } else if (!watch || sticky == null) sticky = context.registerReceiver(null, batteryFilter);
        } catch (RuntimeException unavailable) {
            // The renderer handles an unavailable battery reading. Do not reuse that frame.
        }
        Battery battery = Battery.from(sticky);
        int[] pages = previewPages(context);
        boolean reusable = battery != null && !dynamicPanel();
        if (reusable && bitmap != null && battery.equals(lastBattery) && wifi.equals(lastWifi)
                && Arrays.equals(pages, lastPages) && Arrays.equals(media, lastMedia)) return;

        if (bitmap == null) {
            bitmap = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
            target = new Canvas(bitmap);
        }
        lastBattery = null;
        if (renderer == null) renderer = new PodWidgetDeckActivity.MediaPreviewRenderer(context);
        renderer.draw(target, media, sticky, wifi, pages);
        lastBattery = reusable && !dynamicPanel() ? battery : null;
        lastWifi = wifi;
        lastPages = pages;
        // The player can reuse its array. Keep a private copy without allocating one on every position tick.
        if (media == null) lastMedia = null;
        else if (lastMedia == null || media.length != lastMedia.length) lastMedia = media.clone();
        else System.arraycopy(media, 0, lastMedia, 0, media.length);
        invalidate();
    }

    void release() {
        stopStatus();
        if (target != null) target.setBitmap(null);
        target = null;
        renderer = null;
        if (bitmap != null) bitmap.recycle();
        bitmap = null;
        lastMedia = null;
        lastBattery = null;
        lastWifi = null;
        lastPages = null;
        pageInputs = null;
        invalidate();
    }
    @Override protected void onMeasure(int w,int h){int size=Math.min(MeasureSpec.getSize(w),PodUi.dp(getContext(),440));if(MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED)size=Math.min(size,MeasureSpec.getSize(h));setMeasuredDimension(size,size);}
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        circle.resize(w, h, w / 2f - 2);
    }
    @Override protected void onDraw(Canvas canvas) {
        circle.draw(canvas, bitmap, paint, PodUi.dp(getContext(), 1));
    }
    @Override protected void onDetachedFromWindow(){release();super.onDetachedFromWindow();}
}
