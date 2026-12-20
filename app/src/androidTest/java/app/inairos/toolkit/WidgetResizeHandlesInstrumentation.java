package app.inairos.toolkit;

import android.app.Instrumentation;
import android.appwidget.AppWidgetProviderInfo;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.TextView;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Isolated emulator: geometry, retained host views and delayed provider-content refresh after resize. */
public final class WidgetResizeHandlesInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class)
                    .invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
            check(!rikka.shizuku.Shizuku.pingBinder(),"No real Shizuku for synthetic checks");
            handles(); cappedSize(); resizeContent(); googleLiveResize();
            result.putString("result","PASS: live RemoteViews reflow and fresh content during held drag; held/settled Google Search layout comparison; handle geometry, size options, save-on-release, cancellation and late-progress protection");
            finish(-1,result);
        } catch(Throwable failure) { result.putString("result","FAIL: "+failure); finish(0,result); }
    }

    private void handles() {
        int both=AppWidgetProviderInfo.RESIZE_HORIZONTAL|AppWidgetProviderInfo.RESIZE_VERTICAL;
        // 300 x 200 at 0.5 scale: left=133, right=283, top=158, bottom=258.
        expect(133,208,both,-1,0);
        expect(283,208,both,1,0);
        expect(208,158,both,0,-1);
        expect(208,258,both,0,1);
        expect(133,158,both,-1,-1);
        expect(283,258,both,1,1);
        expect(133,208,AppWidgetProviderInfo.RESIZE_HORIZONTAL,-1,0);
        expect(208,158,AppWidgetProviderInfo.RESIZE_VERTICAL,0,-1);
        check(AndroidWidgetPodPreview.handleAt(300,200,.5f,AppWidgetProviderInfo.RESIZE_HORIZONTAL,208,158)==null,"Vertical handle shown for horizontal-only provider");
        check(AndroidWidgetPodPreview.handleAt(300,200,.5f,AppWidgetProviderInfo.RESIZE_VERTICAL,133,208)==null,"Horizontal handle shown for vertical-only provider");
        check(AndroidWidgetPodPreview.handleAt(300,200,.5f,AppWidgetProviderInfo.RESIZE_NONE,133,208)==null,"Fixed provider has a handle");
        check(AndroidWidgetPodPreview.handleAt(300,200,.5f,both,208,208)==null,"Center touch unexpectedly resizes");
    }

    private void expect(float x,float y,int mode,int axisX,int axisY) {
        int[] handle=AndroidWidgetPodPreview.handleAt(300,200,.5f,mode,x,y);
        check(handle!=null&&handle[0]==axisX&&handle[1]==axisY,"Wrong handle at "+x+","+y);
    }

    private void cappedSize() {
        AppWidgetProviderInfo large=new AppWidgetProviderInfo();
        large.minWidth=1400; large.minHeight=1200; large.resizeMode=AppWidgetProviderInfo.RESIZE_NONE;
        check(!AndroidWidgetStore.fits(large),"Oversized provider should retain a warning");
        check(AndroidWidgetStore.layoutMinimumWidth(large)==1024&&AndroidWidgetStore.maximumWidth(large)==1024,"Width cap inconsistent");
        check(AndroidWidgetStore.layoutMinimumHeight(large)==1024&&AndroidWidgetStore.maximumHeight(large)==1024,"Height cap inconsistent");
        AppWidgetProviderInfo small=new AppWidgetProviderInfo();
        small.minWidth=120; small.minHeight=80; small.resizeMode=AppWidgetProviderInfo.RESIZE_NONE;
        check(AndroidWidgetStore.layoutMinimumWidth(small)==120&&AndroidWidgetStore.layoutMinimumHeight(small)==80,"Normal provider size changed");
    }

    private void resizeContent() throws Exception {
        AndroidWidgetStore[] slot = new AndroidWidgetStore[1];
        AppWidgetHostView[] current = new AppWidgetHostView[1];
        int[] bound = {-1}, changes = {0};
        AtomicInteger notifications = new AtomicInteger();
        CountDownLatch received = new CountDownLatch(1);
        Runnable listener = () -> { notifications.incrementAndGet(); received.countDown(); };
        try {
            onMain(() -> {
                AndroidWidgetStore store = slot[0] = AndroidWidgetStore.get(getTargetContext());
                check(store.id() < 0, "Isolated widget slot must be empty");
                bound[0] = store.host.allocateAppWidgetId();
                check(store.manager.bindAppWidgetIdIfAllowed(bound[0], new ComponentName(
                        "com.google.android.deskclock", "com.android.alarmclock.AnalogAppWidgetProvider")),
                        "Emulator clock binding needs appwidget grantbind");
                check(store.replace(bound[0]), "Bind clock fixture");
                store.visible("resize-content-test", true);
                Bitmap first = store.render(); check(first != null, "Initial bitmap host"); first.recycle();
                current[0] = preview(store);
                int oldWidth = store.manager.getAppWidgetOptions(store.id()).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH);
                store.resize(store.width() == 240 ? 260 : 240, 200);
                check(preview(store) == current[0], "Resize must retain the live Pod host");
                check(store.manager.getAppWidgetOptions(store.id()).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) != oldWidth,
                        "Notify provider of the new size before rendering again");
                Bitmap resized = store.render(); check(resized != null, "Resized bitmap"); resized.recycle();
                check(preview(store) == current[0], "Rendering must not recreate the resized host");
                // The clock's own initial/tick deliveries must not race the synthetic delayed response.
                store.host.stopListening();
            });
            // Drain initial binding deliveries before measuring a late resize response.
            waitForIdleSync();
            onMain(() -> {
                slot[0].addContentListener(listener);
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    current[0].updateAppWidget(content("intermediate size"));
                    current[0].updateAppWidget(content("final size"));
                }, 80L);
            });
            check(received.await(1, TimeUnit.SECONDS), "Late content should redraw without waiting for the 3-second poll");
            onMain(() -> {
                check(notifications.get() == 1, "A burst of provider updates is coalesced");
                Bitmap bitmap = slot[0].render(); check(bitmap != null, "Updated content renders"); bitmap.recycle();
                TextView text = current[0].findViewById(android.R.id.text1);
                check(text != null && "final size".contentEquals(text.getText()), "Latest provider content is applied");
                current[0].updateAppWidget(content("after listener removed"));
                slot[0].removeContentListener(listener);
            });
            Thread.sleep(80L); waitForIdleSync();
            check(notifications.get() == 1, "Removed listeners receive no queued refresh");
            notifications.set(0);
            onMain(() -> {
                AndroidWidgetStore store = slot[0];
                store.addContentListener(listener);
                store.resize(240, 200);
                android.content.SharedPreferences prefs = getTargetContext().getSharedPreferences("android_widget_slot", 0);
                store.editMode = AndroidWidgetControls.MODE_HANDLES;
                store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
                check(store.resizeFromHandles(260, 200) && store.width() == 260, "Pod progress updates before release");
                check(prefs.getInt("width", 0) == 240, "Pod live size is not persisted during drag");
                store.handleAction(AndroidWidgetControls.RESIZE_CANCEL);
                check(store.width() == 240 && !store.resizeFromHandles(300, 200), "Pod cancel restores saved size and ignores late progress");
                store.handleAction(AndroidWidgetControls.RESIZE_BEGIN);
                check(store.resizeFromHandles(280, 200), "New Pod drag starts");
                store.handleAction(AndroidWidgetControls.RESIZE_END);
                check(prefs.getInt("width", 0) == 280, "Pod release persists the last live size");
                store.resize(240, 200);
                store.editMode = 0;
                AndroidWidgetPodPreview setup = new AndroidWidgetPodPreview(getTargetContext(), store, true, () -> changes[0]++);
                int spec = View.MeasureSpec.makeMeasureSpec(416, View.MeasureSpec.EXACTLY);
                setup.measure(spec, spec); setup.layout(0, 0, 416, 416);
                View child = setup.getChildAt(0);
                RemoteViews compact = content("compact"); compact.setInt(android.R.id.text1,"setBackgroundColor",android.graphics.Color.RED);
                RemoteViews wide = content("wide"); wide.setInt(android.R.id.text1,"setBackgroundColor",android.graphics.Color.GREEN);
                java.util.Map<android.util.SizeF,RemoteViews> sizes = new java.util.HashMap<>();
                sizes.put(new android.util.SizeF(180,100),compact); sizes.put(new android.util.SizeF(245,100),wide);
                ((AppWidgetHostView)child).updateAppWidget(new RemoteViews(sizes));
                setup.measure(spec,spec); setup.layout(0,0,416,416);
                touch(setup, MotionEvent.ACTION_DOWN, 328, 208);
                touch(setup, MotionEvent.ACTION_MOVE, 338, 208);
                setup.measure(spec, spec); setup.layout(0, 0, 416, 416);
                check(store.width() == 260 && child.getWidth() == 260 && changes[0] == 0,
                        "External widget actually lays out at the live size before finger lift");
                check(prefs.getInt("width", 0) == 240, "External preview is not saved before release");
                Bitmap live = viewBitmap(setup);
                check(live.getPixel(320,208) == android.graphics.Color.GREEN, "Responsive widget selects its wider layout while held");
                live.recycle();
                RemoteViews fresh = content("new content while held");
                fresh.setInt(android.R.id.text1,"setBackgroundColor",android.graphics.Color.MAGENTA);
                ((AppWidgetHostView)child).updateAppWidget(fresh);
                live = viewBitmap(setup);
                check(live.getPixel(320,208) == android.graphics.Color.MAGENTA, "New RemoteViews content remains live during drag");
                live.recycle();
                touch(setup, MotionEvent.ACTION_UP, 338, 208);
                check(changes[0] == 1 && store.width() == 260, "External handle drag commits the new size");
                check(setup.getChildAt(0) == child, "External resize keeps the interactive host");
                setup.measure(spec, spec); setup.layout(0, 0, 416, 416);
                check(child.getWidth() == 260, "Retained external host is laid out at the new width");
                touch(setup, MotionEvent.ACTION_DOWN, 338, 208);
                touch(setup, MotionEvent.ACTION_MOVE, 318, 208);
                check(store.width() == 220, "Second external drag previews immediately");
                touch(setup, MotionEvent.ACTION_CANCEL, 318, 208);
                check(store.width() == 260 && prefs.getInt("width", 0) == 260, "External cancellation restores committed size");
                touch(setup, MotionEvent.ACTION_DOWN, 338, 208);
                touch(setup, MotionEvent.ACTION_MOVE, 318, 208);
                touch(setup, MotionEvent.ACTION_POINTER_DOWN, 318, 208);
                touch(setup, MotionEvent.ACTION_UP, 318, 208);
                check(store.width() == 260 && changes[0] == 1, "A second finger never commits the external preview");
                touch(setup, MotionEvent.ACTION_DOWN, 338, 208);
                touch(setup, MotionEvent.ACTION_MOVE, 318, 208);
                setup.onWindowVisibilityChanged(View.INVISIBLE);
                check(store.width() == 260 && prefs.getInt("width", 0) == 260, "Hidden external editor restores the saved size");
                store.releaseSetupView();
            });
            Thread.sleep(80L); waitForIdleSync();
            check(notifications.get() > 0, "Size changes request a bitmap redraw even with provider listening stopped");
        } finally {
            onMain(() -> {
                if (slot[0] == null) return;
                slot[0].removeContentListener(listener);
                slot[0].releaseSetupView();
                slot[0].visible("resize-content-test", false);
                if (bound[0] >= 0 && slot[0].id() == bound[0]) slot[0].remove();
                else if (bound[0] >= 0) slot[0].host.deleteAppWidgetId(bound[0]);
            });
        }
    }
    private static RemoteViews content(String text) {
        RemoteViews views = new RemoteViews("android", android.R.layout.simple_list_item_1);
        views.setTextViewText(android.R.id.text1, text); return views;
    }
    private void googleLiveResize() throws Exception {
        AndroidWidgetStore[] slot = new AndroidWidgetStore[1];
        AndroidWidgetPodPreview[] setup = new AndroidWidgetPodPreview[1];
        int[] bound = {-1}, original = {0}, target = {0};
        float[] edge = {0}, moved = {0};
        Bitmap[] held = {null};
        try {
            onMain(() -> {
                AndroidWidgetStore store = slot[0] = AndroidWidgetStore.get(getTargetContext());
                check(store.id() < 0, "Google fixture needs an empty isolated slot");
                AppWidgetProviderInfo provider = null;
                for (AppWidgetProviderInfo info : store.manager.getInstalledProviders())
                    if ("com.google.android.googlequicksearchbox".equals(info.provider.getPackageName())
                            && info.provider.getClassName().endsWith("SearchWidgetProvider")) { provider = info; break; }
                check(provider != null, "Emulator Google Search provider");
                bound[0] = store.host.allocateAppWidgetId();
                check(store.manager.bindAppWidgetIdIfAllowed(bound[0], provider.provider), "Bind Google Search fixture");
                check(store.replace(bound[0]), "Save Google Search fixture");
                store.resize(260, 80); store.visible("google-live-test", true);
                original[0] = store.width();
                target[0] = Math.max(AndroidWidgetStore.layoutMinimumWidth(provider), original[0] - 60);
                check(target[0] != original[0], "Google Search fixture allows a narrower size");
                setup[0] = new AndroidWidgetPodPreview(getTargetContext(), store, true, () -> {});
            });
            for (int i=0; i<30 && !slot[0].hasContent(); i++) { Thread.sleep(100L); waitForIdleSync(); }
            onMain(() -> {
                check(slot[0].hasContent(), "Google Search supplied its real widget content");
                drawGoogle(setup[0], "google-before-690.png");
                float fit = AndroidWidgetStore.fitScale(slot[0].width(), slot[0].height(), slot[0].scalePercent());
                edge[0] = 208 + original[0] * fit / 2;
                moved[0] = 208 + target[0] * fit / 2;
                touch(setup[0], MotionEvent.ACTION_DOWN, edge[0], 208);
                touch(setup[0], MotionEvent.ACTION_MOVE, moved[0], 208);
                check(slot[0].width() == target[0], "Real Google size changes while handle remains held");
                check(getTargetContext().getSharedPreferences("android_widget_slot",0).getInt("width",0) == original[0],
                        "Held Google resize remains an unsaved preview");
            });
            Thread.sleep(1200L); waitForIdleSync();
            onMain(() -> {
                drawGoogle(setup[0], "google-live-held-690.png");
                held[0] = widgetBitmap(setup[0]);
                check(setup[0].getChildAt(0).getWidth() == target[0], "Real Google host laid out before release");
                touch(setup[0], MotionEvent.ACTION_UP, moved[0], 208);
                check(getTargetContext().getSharedPreferences("android_widget_slot",0).getInt("width",0) == target[0],
                        "Google release saves the live size");
            });
            Thread.sleep(500L); waitForIdleSync();
            onMain(() -> {
                drawGoogle(setup[0], "google-settled-690.png");
                Bitmap settled = widgetBitmap(setup[0]);
                try { check(held[0].sameAs(settled), "Held Google widget pixels must match settled pixels at the same size"); }
                finally { settled.recycle(); held[0].recycle(); held[0]=null; }
            });
        } finally {
            onMain(() -> {
                if (slot[0] == null) return;
                if (held[0] != null) held[0].recycle();
                slot[0].releaseSetupView(); slot[0].visible("google-live-test",false);
                if (bound[0] >= 0 && slot[0].id() == bound[0]) slot[0].remove();
                else if (bound[0] >= 0) slot[0].host.deleteAppWidgetId(bound[0]);
            });
        }
    }
    private void drawGoogle(AndroidWidgetPodPreview view, String name) throws Exception {
        int spec=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);
        view.measure(spec,spec); view.layout(0,0,416,416);
        Bitmap bitmap=viewBitmap(view);
        java.io.File dir=new java.io.File(getTargetContext().getExternalFilesDir(null),"widget-live-690");
        check(dir.isDirectory()||dir.mkdirs(),"Google fixture render directory");
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,name))){
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out),"Google fixture render");
        } finally { bitmap.recycle(); }
    }
    private static Bitmap viewBitmap(View view) {
        Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
        view.draw(new android.graphics.Canvas(bitmap)); return bitmap;
    }
    private static Bitmap widgetBitmap(AndroidWidgetPodPreview view) {
        return viewBitmap(view.getChildAt(0));
    }
    private static AppWidgetHostView preview(AndroidWidgetStore store) throws Exception {
        java.lang.reflect.Field field = AndroidWidgetStore.class.getDeclaredField("preview");
        field.setAccessible(true); return (AppWidgetHostView) field.get(store);
    }
    private static void touch(View view, int action, float x, float y) {
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
        try { view.dispatchTouchEvent(event); } finally { event.recycle(); }
    }
    private interface MainCheck { void run() throws Exception; }
    private void onMain(MainCheck action) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        runOnMainSync(() -> { try { action.run(); } catch (Throwable error) { failure.set(error); } });
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private static void check(boolean condition,String message) { if(!condition)throw new AssertionError(message); }
}
