package app.inairos.toolkit;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads app icons on one background thread so app lists can show names immediately. Icons are
 * cached for the owner's lifetime and applied to whichever views still show that app; a neutral
 * placeholder fills the slot until then. Call {@link #close()} when the owning page or dialog ends.
 * All methods except the worker body run on the main thread.
 */
final class AppIconLoader {
    /** Icons handed to the main thread together, so long lists don't post one message per app. */
    static final int BATCH = 12;
    /** The largest icon Toolkit draws: the App Drawer's Large grid ({@link DrawerPrefs#ICON_DP}). */
    static final int MAX_ICON_DP = 72;
    private final PackageManager manager;
    private final android.content.res.Resources resources;
    private final int densityDpi, maxPx;
    private final Drawable placeholder;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "ToolkitAppIcons");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, Drawable> cache;
    private final boolean bounded;
    private final Map<ImageView, String> bound = new WeakHashMap<>();
    /** Text rows showing an app's icon as their start drawable, and its size (menus). */
    private final Map<TextView, String> boundText = new WeakHashMap<>();
    private final Map<TextView, Integer> textSizes = new WeakHashMap<>();
    private record InlineIcon(String pkg, String label, int offset, int size, int gap) {}
    private final Map<TextView, InlineIcon> inlineIcons = new WeakHashMap<>();
    private final ArrayDeque<String> pending = new ArrayDeque<>();
    private boolean running;
    private volatile boolean closed;

    AppIconLoader(Context context) {
        this(context, MAX_ICON_DP, 0);
    }

    /** For scrolling image grids that explicitly unbind views as they leave the viewport. */
    AppIconLoader(Context context, int iconDp, int cacheLimit) {
        bounded = cacheLimit > 0;
        cache = bounded ? new LinkedHashMap<>(cacheLimit, 0.75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Drawable> entry) {
                return size() > cacheLimit;
            }
        } : new HashMap<>();
        manager = context.getPackageManager();
        placeholder = PodUi.roundRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 10, context);
        resources = context.getResources();
        densityDpi = resources.getDisplayMetrics().densityDpi;
        maxPx = Math.round(iconDp * resources.getDisplayMetrics().density);
    }

    /** Shows the cached icon, or the placeholder while the icon loads. */
    void bind(ImageView view, String packageName) {
        bound.put(view, packageName);
        Drawable icon = cache.get(packageName);
        show(view, icon != null ? icon : placeholder);
        if (icon == null) request(packageName);
    }

    // The same app can be shown at different sizes in a row and an open dialog.
    private void show(ImageView view, Drawable icon) {
        Drawable.ConstantState state = bounded ? icon.getConstantState() : null;
        view.setImageDrawable(state != null ? state.newDrawable(resources) : icon);
    }

    void unbind(ImageView view) {
        String pkg = bound.remove(view);
        if (pkg == null) return;
        view.setImageDrawable(null);
        if (bounded && !bound.containsValue(pkg)) pending.remove(pkg);
    }

    /** Shows the app's icon at {@code view}'s start, {@code size} pixels square, keeping its
     *  other drawables; the placeholder until the icon loads. */
    void bindStart(TextView view, String packageName, int size) {
        boundText.put(view, packageName);
        textSizes.put(view, size);
        Drawable icon = cache.get(packageName);
        setStart(view, icon != null ? icon : placeholder, size);
        if (icon == null) request(packageName);
    }

    /** Bind the icon before a second visible app name, or clear it when only the first name fits. */
    void bindInline(TextView view, String pkg, String label, int offset, int size, int gap) {
        if (offset < 0) {
            if (inlineIcons.remove(view) != null) view.setText(label);
            return;
        }
        InlineIcon binding = new InlineIcon(pkg, label, offset, size, gap);
        inlineIcons.put(view, binding);
        Drawable icon = cache.get(pkg);
        setInline(view, binding, icon == null ? placeholder : icon);
        if (icon == null) request(pkg);
    }

    private void request(String packageName) {
        if (closed || pending.contains(packageName)) return;
        pending.add(packageName);
        if (!running) next();
    }

    private static void setInline(TextView view, InlineIcon binding, Drawable icon) {
        Drawable.ConstantState state = icon.getConstantState();
        Drawable copy = state != null ? state.newDrawable(view.getResources()).mutate() : icon;
        boolean rtl = view.getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL;
        Drawable padded = new android.graphics.drawable.InsetDrawable(copy,
                rtl ? binding.gap() : 0, 0, rtl ? 0 : binding.gap(), 0);
        padded.setBounds(0, 0, binding.size() + binding.gap(), binding.size());
        var label = new android.text.SpannableStringBuilder(binding.label());
        label.insert(binding.offset(), "\ufffc");
        // ImageSpan normally places the whole icon above the baseline, pushing both app names down.
        var span = new android.text.style.ImageSpan(padded, android.text.style.ImageSpan.ALIGN_CENTER) {
            @Override public int getSize(android.graphics.Paint paint, CharSequence text, int start, int end,
                    android.graphics.Paint.FontMetricsInt metrics) {
                if (metrics != null) {
                    paint.getFontMetricsInt(metrics);
                    int extra = Math.max(0, binding.size() - (metrics.descent - metrics.ascent));
                    metrics.ascent -= extra / 2;
                    metrics.descent += extra - extra / 2;
                    metrics.top = Math.min(metrics.top, metrics.ascent);
                    metrics.bottom = Math.max(metrics.bottom, metrics.descent);
                }
                return binding.size() + binding.gap();
            }
        };
        label.setSpan(span, binding.offset(), binding.offset() + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(label);
    }

    /** A text row's start drawable: its own copy, so one cached icon can sit in many rows. */
    private static void setStart(TextView view, Drawable icon, int size) {
        Drawable.ConstantState state = icon.getConstantState();
        Drawable shown = state != null ? state.newDrawable(view.getResources()).mutate() : icon;
        shown.setBounds(0, 0, size, size);
        Drawable[] drawables = view.getCompoundDrawablesRelative();
        view.setCompoundDrawablesRelative(shown, drawables[1], drawables[2], drawables[3]);
    }

    private void next() {
        if (closed || pending.isEmpty()) { running = false; return; }
        running = true;
        List<String> batch = new ArrayList<>();
        while (batch.size() < BATCH && !pending.isEmpty()) batch.add(pending.poll());
        worker.execute(() -> {
            List<Drawable> icons = new ArrayList<>();
            for (String packageName : batch) {
                if (closed) return;
                Drawable icon;
                try { icon = manager.getApplicationIcon(packageName); }
                catch (PackageManager.NameNotFoundException | RuntimeException missing) {
                    icon = manager.getDefaultActivityIcon();
                }
                icons.add(shrink(icon));
            }
            main.post(() -> {
                if (closed) return;
                for (int i = 0; i < batch.size(); i++) cache.put(batch.get(i), icons.get(i));
                for (Map.Entry<ImageView, String> entry : bound.entrySet()) {
                    if (bounded) {
                        int at = batch.indexOf(entry.getValue());
                        if (at >= 0) show(entry.getKey(), icons.get(at));
                        continue;
                    }
                    Drawable icon = cache.get(entry.getValue());
                    if (icon != null && entry.getKey().getDrawable() != icon)
                        entry.getKey().setImageDrawable(icon);
                }
                for (int i = 0; i < batch.size(); i++)
                    for (Map.Entry<TextView, String> entry : boundText.entrySet())
                        if (entry.getValue().equals(batch.get(i))) {
                            Integer size = textSizes.get(entry.getKey());
                            if (size != null) setStart(entry.getKey(), icons.get(i), size);
                        }
                for (Map.Entry<TextView, InlineIcon> entry : inlineIcons.entrySet()) {
                    int at = batch.indexOf(entry.getValue().pkg());
                    if (at >= 0) setInline(entry.getKey(), entry.getValue(), icons.get(at));
                }
                next();
            });
        });
    }

    /**
     * One small bitmap per app instead of the app's own icon, which can hold large images
     * (adaptive icon layers at 108 dp, or a big launcher picture). Drawn once at the largest size
     * the page uses (by default the App Drawer's Large grid, {@link #MAX_ICON_DP}). Runs on the worker thread; the app's drawable is a fresh instance per lookup.
     */
    Drawable shrink(Drawable icon) {
        if (icon == null || maxPx <= 0) return icon;
        if (icon instanceof BitmapDrawable bitmapIcon) {
            Bitmap bitmap = bitmapIcon.getBitmap();
            if (bitmap != null && bitmap.getWidth() <= maxPx && bitmap.getHeight() <= maxPx) return icon;
        }
        int width = icon.getIntrinsicWidth(), height = icon.getIntrinsicHeight();
        int w = maxPx, h = maxPx;
        if (width > 0 && height > 0 && width != height) {
            if (width > height) h = Math.max(1, Math.round(maxPx * (float) height / width));
            else w = Math.max(1, Math.round(maxPx * (float) width / height));
        }
        try {
            Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            bitmap.setDensity(densityDpi);
            Rect old = icon.copyBounds();
            icon.setBounds(0, 0, w, h);
            icon.draw(new Canvas(bitmap));
            icon.setBounds(old);
            return new BitmapDrawable(resources, bitmap);
        } catch (RuntimeException | OutOfMemoryError failed) {
            return icon;
        }
    }

    boolean loaded(String packageName) { return cache.containsKey(packageName); }

    void close() {
        if (closed) return;
        closed = true;
        pending.clear();
        cache.clear();
        bound.clear();
        boundText.clear();
        inlineIcons.clear();
        textSizes.clear();
        main.removeCallbacksAndMessages(null);
        worker.shutdownNow();
    }
}
