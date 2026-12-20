package app.inairos.toolkit;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** Observe the Pod's mode only while an external Toolkit window is visible. */
final class ToolkitWallpaperMode implements Application.ActivityLifecycleCallbacks {
    private static ToolkitWallpaperMode instance;
    private final Application app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExternalWindowModeObserver observer;
    private final Set<Activity> visible = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<ToolkitStarfield> wallpapers = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<Activity> wallpaperActivities = Collections.newSetFromMap(new WeakHashMap<>());
    private final java.util.Map<Activity, WindowBacking> backings = new WeakHashMap<>();
    private boolean single, reading;
    private int revision;

    // Android chooses whether its hardware renderer clears alpha when the window first attaches.
    static void prepareSurface(android.view.Window window) {
        window.setFormat(android.graphics.PixelFormat.TRANSLUCENT);
    }

    static final class WindowBacking {
        private final android.graphics.drawable.Drawable original;
        private final int format;

        WindowBacking(android.view.Window window) {
            original = window.getDecorView().getBackground();
            format = window.getAttributes().format;
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            window.setFormat(android.graphics.PixelFormat.TRANSLUCENT);
        }
        void restore(android.view.Window window) {
            window.setBackgroundDrawable(original);
            window.setFormat(format);
        }
    }

    private void applyBacking(Activity activity, boolean enable) {
        if (enable && wallpaperActivities.contains(activity)) {
            backings.computeIfAbsent(activity, a -> new WindowBacking(a.getWindow()));
        } else {
            WindowBacking previous = backings.remove(activity);
            if (previous != null) previous.restore(activity.getWindow());
        }
    }
    private ToolkitWallpaperMode(Application app) {
        this.app = app;
        observer = new ExternalWindowModeObserver(app.getContentResolver(), main, this::refresh);
    }

    static void initialize(Application app) {
        if (!WindowSceneControl.supported(app)) return;
        instance = new ToolkitWallpaperMode(app);
        app.registerActivityLifecycleCallbacks(instance);
    }

    private static boolean external(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return false;
        try {
            Display display = context.getDisplay();
            return display != null && display.getDisplayId() > 0;
        } catch (UnsupportedOperationException unavailable) { return false; }
    }

    static void track(Context context, ToolkitStarfield wallpaper) {
        if (instance == null || !external(context)) return;
        if (context instanceof ToolkitActivity activity) {
            instance.wallpaperActivities.add(activity);
            if (instance.single && instance.visible.contains(activity)) instance.applyBacking(activity, true);
        }
        instance.wallpapers.add(wallpaper);
        wallpaper.setSingleWindow(instance.single);
    }

    private void refresh() {
        revision++;
        if (reading || visible.isEmpty()) return;
        reading = true;
        int requested = revision;
        new Thread(() -> {
            boolean result = WindowSceneControl.currentMode(app) == ExternalShortcutPolicy.SINGLE;
            main.post(() -> {
                reading = false;
                if (visible.isEmpty()) return;
                if (revision != requested) { refresh(); return; }
                setMode(result);
            });
        }, "Window wallpaper mode").start();
    }

    private void setMode(boolean enabled) {
        if (single == enabled) return;
        single = enabled;
        for (Activity activity : visible) applyBacking(activity, enabled);
        for (ToolkitStarfield wallpaper : wallpapers) wallpaper.setSingleWindow(enabled);
    }

    @Override public void onActivityStarted(Activity activity) {
        if (!external(activity) || !visible.add(activity)) return;
        applyBacking(activity, single);
        if (visible.size() == 1) {
            observer.start();
            refresh();
        }
    }

    @Override public void onActivityStopped(Activity activity) {
        if (!visible.remove(activity)) return;
        applyBacking(activity, false);
        if (visible.isEmpty()) {
            observer.close();
            revision++;
            setMode(false);
        }
    }

    @Override public void onActivityPreCreated(Activity activity, Bundle state) {
        if (activity instanceof ToolkitActivity && external(activity)) prepareSurface(activity.getWindow());
    }
    @Override public void onActivityCreated(Activity a, Bundle state) {}
    @Override public void onActivityResumed(Activity a) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivityDestroyed(Activity a) { onActivityStopped(a); }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}
}
