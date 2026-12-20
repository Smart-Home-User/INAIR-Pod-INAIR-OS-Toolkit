package app.inairos.toolkit;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import java.util.HashSet;
import java.util.Set;

/** One real widget binding, rendered read-only in the initial Pod compatibility stage. */
final class AndroidWidgetStore {
    static final int PAGE = 6;
    static final int MAX_WIDTH = 260, MAX_HEIGHT = 220;
    static final int MAX_LAYOUT = 1024;
    int trim(int side) { return Math.max(0,Math.min(40,prefs.getInt("trim"+side,0))); }
    void setTrim(int[] values) {
        SharedPreferences.Editor edit=prefs.edit();
        for(int i=0;i<4;i++) edit.putInt("trim"+i,Math.max(0,Math.min(40,values[i])));
        edit.apply();
    }
    android.graphics.Rect contentBounds(int w,int h) {
        android.graphics.Rect bounds = new android.graphics.Rect();
        readContentBounds(w, h, bounds);
        return bounds;
    }

    /** Return the trim setting even when a small percentage rounds down to zero pixels. */
    boolean readContentBounds(int w, int h, android.graphics.Rect out) {
        int left = trim(0), top = trim(1), right = trim(2), bottom = trim(3);
        out.set(w*left/100, h*top/100, w-w*right/100, h-h*bottom/100);
        return left + top + right + bottom > 0;
    }
    boolean hasTrim() { return trim(0)+trim(1)+trim(2)+trim(3)>0; }
    static float fitScale(int width, int height, int percent) {
        return Math.min(1f, Math.min(MAX_WIDTH/(float)Math.max(1,width), MAX_HEIGHT/(float)Math.max(1,height)))
                * Math.max(25, Math.min(100,percent))/100f;
    }
    int scalePercent() { return Math.max(25, Math.min(100,prefs.getInt("scale",100))); }
    void setScalePercent(int value) { prefs.edit().putInt("scale",Math.max(25,Math.min(100,value))).apply(); }
    void fitEntire(AppWidgetProviderInfo provider) {
        if (provider == null) return;
        resize(provider, Math.max(width(),provider.minWidth), Math.max(height(),provider.minHeight));
        setScalePercent(100);
    }
    boolean resetLayout() {
        return resetLayout(info());
    }
    boolean resetLayout(AppWidgetProviderInfo provider) {
        if (provider == null) return false;
        boolean saved = prefs.edit()
                .putInt("width", defaultLayoutWidth(provider))
                .putInt("height", defaultLayoutHeight(provider))
                .putInt("scale", 100).putInt("trim0", 0).putInt("trim1", 0)
                .putInt("trim2", 0).putInt("trim3", 0).commit();
        if (saved) preview = null;
        return saved;
    }
    private int defaultLayoutWidth(AppWidgetProviderInfo provider) {
        return Math.min(maximumWidth(provider), Math.max(layoutMinimumWidth(provider), provider.minWidth));
    }
    private int defaultLayoutHeight(AppWidgetProviderInfo provider) {
        return Math.min(maximumHeight(provider), Math.max(layoutMinimumHeight(provider), provider.minHeight));
    }
    /** True when Reset widget layout would change nothing; compared through the same clamps as width()/height(). */
    boolean layoutIsDefault() { return layoutIsDefault(info()); }
    boolean layoutIsDefault(AppWidgetProviderInfo provider) {
        if (provider == null) return true;
        return width() == Math.max(60, Math.min(MAX_LAYOUT, defaultLayoutWidth(provider)))
                && height() == Math.max(60, Math.min(MAX_LAYOUT, defaultLayoutHeight(provider)))
                && scalePercent() == 100 && !hasTrim();
    }
    private static AndroidWidgetStore instance;
    final Context context;
    final AppWidgetHost host;
    final AppWidgetManager manager;
    private final SharedPreferences prefs;
    private final Set<String> owners = new HashSet<>();
    private final Set<Runnable> contentListeners = new HashSet<>();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable contentChanged = () -> {
        for (Runnable listener : contentListeners.toArray(new Runnable[0])) listener.run();
    };
    private AppWidgetHostView preview;
    private AppWidgetHostView setupView;
    static final long RESIZE_UPDATE_MS = 100L;
    private final Object podResizeOwner = new Object();
    private Object resizeOwner;
    private ComponentName resizeProvider;
    private int resizeAxes;
    private int resizeId = -1, liveWidth, liveHeight;
    private long lastResizeUpdate;
    private final Runnable flushResize = () -> {
        if (resizeOwner == null) return;
        // This callback can run up to 100 ms after the move. Its limits can already be stale.
        AppWidgetProviderInfo current = info();
        if (validDrag(resizeOwner, current)) {
            setLiveSize(current, liveWidth, liveHeight);
            updateHostSize();
        }
    };
    private boolean listening;
    private boolean receivedContent;
    boolean hasContent(){return receivedContent;}
    /**
     * A widget that hasn't sent its first view this long after Toolkit showed it is
     * treated as stuck on its loading layout. INAIR blocks widget broadcasts to apps that aren't
     * running, so the provider never got APPWIDGET_UPDATE; opening the app and re-adding fixes it.
     */
    static final long LOADING_GRACE_MS = 10_000L;
    private long waitingSince;
    /** Milliseconds until a still-empty widget counts as stuck; -1 when not waiting. */
    long loadingWaitRemaining() {
        return receivedContent || waitingSince <= 0 ? -1 : loadingWaitRemaining(info());
    }
    private long loadingWaitRemaining(AppWidgetProviderInfo provider) {
        if (receivedContent || waitingSince <= 0 || provider == null) return -1;
        return Math.max(0, waitingSince + LOADING_GRACE_MS - android.os.SystemClock.elapsedRealtime());
    }
    /** Shown but no content after the grace period, or INAIR's log shows a recent block. */
    boolean loadingStuck() {
        return !receivedContent && waitingSince > 0 && loadingStuck(info());
    }
    boolean loadingStuck(AppWidgetProviderInfo provider) {
        long remaining = loadingWaitRemaining(provider);
        return remaining == 0 || (remaining > 0 && "blocked".equals(verification));
    }
    String providerPackage() {
        AppWidgetProviderInfo info = info();
        return info == null ? null : info.provider.getPackageName();
    }
    /** The provider's app name (not the widget's), for "Open <app> to load". */
    String providerAppLabel() { return providerAppLabel(info()); }
    String providerAppLabel(AppWidgetProviderInfo provider) {
        if (provider == null) return label(null);
        try {
            String pkg = provider.provider.getPackageName();
            return context.getPackageManager().getApplicationLabel(
                    context.getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception unavailable) {
            return label(provider);
        }
    }
    private String verification = "unverified";
    String history(AppWidgetProviderInfo info) {
        return info != null && prefs.contains("blocked."+info.provider.flattenToString())
                ? AndroidWidgetStatus.HISTORY : "";
    }
    void recordCheck(String result) {
        verification = result;
        if (!"blocked".equals(result)) return;
        AppWidgetProviderInfo provider = info();
        if (provider!=null)
            prefs.edit().putLong("blocked."+provider.provider.flattenToString(), System.currentTimeMillis()).apply();
    }
    String compatibility() {
        if ("blocked".equals(verification)) return "INAIR blocked a recent background update. The saved widget may still display.";
        String content = receivedContent ? "Widget content received · Appearance is not verified." : "Waiting for widget content · Setup may be needed.";
        return content + ("no_rejection".equals(verification)
                ? " No recent rejection found; this does not confirm compatibility."
                : " Unable to verify INAIR restrictions without an available diagnostic connection.");
    }
    /** The Pod page's screen: see {@link AndroidWidgetControls} (0 the widget … 4 resize with handles). */
    int editMode;
    void handleAction(int action) {
        try {
            int next = AndroidWidgetControls.nextMode(editMode, action);
            boolean value = editMode == AndroidWidgetControls.MODE_VALUE;
            switch (action) {
                case AndroidWidgetControls.NARROWER -> { if (value) resize(width() - 10, height()); }
                case AndroidWidgetControls.WIDER -> { if (value) resize(width() + 10, height()); }
                case AndroidWidgetControls.SHORTER -> { if (value) resize(width(), height() - 10); }
                case AndroidWidgetControls.TALLER -> { if (value) resize(width(), height() + 10); }
                case AndroidWidgetControls.MENU_VALUE, AndroidWidgetControls.MENU_HANDLES,
                        AndroidWidgetControls.REMOVE_ASK -> { if (!AndroidWidgetResize.allows(podShape(), action)) next = editMode; }
                case AndroidWidgetControls.REMOVE -> { if (editMode == AndroidWidgetControls.MODE_REMOVE) remove(); }
                case AndroidWidgetControls.RESIZE_BEGIN -> { if (editMode == AndroidWidgetControls.MODE_HANDLES) beginHandleResize(podResizeOwner, info()); }
                case AndroidWidgetControls.RESIZE_END -> {
                    if (editMode == AndroidWidgetControls.MODE_HANDLES && resizeOwner == podResizeOwner)
                        finishHandleResize(podResizeOwner, info(), width(), height());
                }
                case AndroidWidgetControls.RESIZE_CANCEL -> cancelHandleResize(podResizeOwner);
            }
            editMode = next;
            if (next != AndroidWidgetControls.MODE_HANDLES) cancelHandleResize(podResizeOwner);
        } catch (RuntimeException failure) { error = "Widget change unavailable"; editMode = 0; }
    }
    /** A live size from the Pod's grab bars, accepted only inside the current drag. */
    boolean resizeFromHandles(int width, int height) {
        if (editMode != AndroidWidgetControls.MODE_HANDLES || resizeOwner != podResizeOwner) return false;
        try { return updateHandleResize(podResizeOwner, info(), width, height); }
        catch (RuntimeException failure) { error = "Widget change unavailable"; return false; }
    }
    /** What the Pod helper needs to draw and drag the grab bars (see {@link AndroidWidgetResize}). */
    int[] podShape() { return podShape(info(), null); }

    /** Fill the helper's shape from the same provider record as this picture, including a missing one. */
    int[] podShape(AppWidgetProviderInfo info, int[] out) {
        int[] s = out != null ? out : new int[AndroidWidgetResize.LENGTH];
        int width = width(), height = height();
        s[AndroidWidgetResize.MODE] = Math.max(0, Math.min(4, editMode));
        s[AndroidWidgetResize.WIDTH] = width;
        s[AndroidWidgetResize.HEIGHT] = height;
        int minW = width, maxW = width, minH = height, maxH = height;
        if (info != null) {
            minW = layoutMinimumWidth(info); maxW = maximumWidth(info);
            minH = layoutMinimumHeight(info); maxH = maximumHeight(info);
        }
        s[AndroidWidgetResize.FLAGS] = info == null ? 0 : info.resizeMode & 3;
        s[AndroidWidgetResize.MIN_WIDTH] = Math.max(60, Math.min(MAX_LAYOUT, minW));
        s[AndroidWidgetResize.MAX_WIDTH] = Math.max(s[AndroidWidgetResize.MIN_WIDTH], Math.min(MAX_LAYOUT, maxW));
        s[AndroidWidgetResize.MIN_HEIGHT] = Math.max(60, Math.min(MAX_LAYOUT, minH));
        s[AndroidWidgetResize.MAX_HEIGHT] = Math.max(s[AndroidWidgetResize.MIN_HEIGHT], Math.min(MAX_LAYOUT, maxH));
        s[AndroidWidgetResize.SCALE] = scalePercent();
        s[AndroidWidgetResize.TRIMMED] = hasTrim() ? 1 : 0;
        s[AndroidWidgetResize.HAS_WIDGET] = id() >= 0 ? 1 : 0;
        s[AndroidWidgetResize.HAS_INFO] = info != null ? 1 : 0;
        return s;
    }
    private String error = "";

    static AndroidWidgetStore get(Context context) {
        if (instance == null) instance = new AndroidWidgetStore(context.getApplicationContext());
        return instance;
    }

    private AndroidWidgetStore(Context application) {
        Configuration config = new Configuration(application.getResources().getConfiguration());
        config.densityDpi = 160;
        config.fontScale = 1f;
        context = application.createConfigurationContext(config);
        manager = AppWidgetManager.getInstance(context);
        host = new AppWidgetHost(application, 417) {
            @Override protected AppWidgetHostView onCreateView(Context c, int widgetId, AppWidgetProviderInfo provider) {
                // Views for the selected widget start the loading clock (once, until it changes).
                if (widgetId == id() && !receivedContent && waitingSince <= 0)
                    waitingSince = android.os.SystemClock.elapsedRealtime();
                return new AppWidgetHostView(c) {
                    @Override public void updateAppWidget(android.widget.RemoteViews views) {
                        if (widgetId == id()) receivedContent = views != null;
                        super.updateAppWidget(views);
                        // A provider's resized layout arrives asynchronously. Wake the bitmap consumer
                        // instead of leaving its old frame on the Pod until the three-second poll.
                        if (widgetId == id() && (this == preview || this == setupView)) scheduleContentChanged();
                    }
                };
            }
        };
        prefs = application.getSharedPreferences("android_widget_slot", Context.MODE_PRIVATE);
    }

    int id() { return prefs.getInt("id", -1); }
    int width() { return resizeOwner != null && resizeId == id() ? liveWidth : Math.max(60, Math.min(MAX_LAYOUT, prefs.getInt("width", MAX_WIDTH))); }
    int height() { return resizeOwner != null && resizeId == id() ? liveHeight : Math.max(60, Math.min(MAX_LAYOUT, prefs.getInt("height", MAX_HEIGHT))); }
    AppWidgetProviderInfo info() {
        int widgetId = id();
        if (widgetId < 0) return null;
        try {
            AppWidgetProviderInfo current = manager.getAppWidgetInfo(widgetId);
            return current == null || current.provider == null ? null : current;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }
    String label() { return label(info()); }
    String label(AppWidgetProviderInfo provider) {
        if (provider == null) return id() < 0 ? "No Android widget" : "Widget unavailable";
        try {
            String name = provider.loadLabel(context.getPackageManager());
            if (name != null && !name.trim().isEmpty()) return name;
        } catch (RuntimeException unavailable) {
            // The app's resources can disappear after Android returned its widget record.
        }
        return provider.provider.getPackageName();
    }
    static int minimumWidth(AppWidgetProviderInfo info) {
        return (info.resizeMode & AppWidgetProviderInfo.RESIZE_HORIZONTAL) != 0
                && info.minResizeWidth > 0 ? info.minResizeWidth : info.minWidth;
    }
    static int minimumHeight(AppWidgetProviderInfo info) {
        return (info.resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL) != 0
                && info.minResizeHeight > 0 ? info.minResizeHeight : info.minHeight;
    }
    /** Keep host views bounded even when a provider requests more than the safe layout size. */
    static int layoutMinimumWidth(AppWidgetProviderInfo info) {
        return Math.max(60,Math.min(MAX_LAYOUT,minimumWidth(info)));
    }
    static int layoutMinimumHeight(AppWidgetProviderInfo info) {
        return Math.max(60,Math.min(MAX_LAYOUT,minimumHeight(info)));
    }
    static boolean fits(AppWidgetProviderInfo info) {
        return Math.max(minimumWidth(info), (info.resizeMode & 1)==0 ? info.minWidth : 0) <= MAX_LAYOUT
                && Math.max(minimumHeight(info), (info.resizeMode & 2)==0 ? info.minHeight : 0) <= MAX_LAYOUT;
    }
    static int maximumWidth(AppWidgetProviderInfo info) {
        if ((info.resizeMode & AppWidgetProviderInfo.RESIZE_HORIZONTAL) == 0)
            return Math.max(60, Math.min(MAX_LAYOUT, info.minWidth));
        return android.os.Build.VERSION.SDK_INT >= 31 && info.maxResizeWidth > 0
                ? Math.min(MAX_LAYOUT,Math.max(minimumWidth(info), info.maxResizeWidth)) : MAX_LAYOUT;
    }
    static int maximumHeight(AppWidgetProviderInfo info) {
        if ((info.resizeMode & AppWidgetProviderInfo.RESIZE_VERTICAL) == 0)
            return Math.max(60, Math.min(MAX_LAYOUT, info.minHeight));
        return android.os.Build.VERSION.SDK_INT >= 31 && info.maxResizeHeight > 0
                ? Math.min(MAX_LAYOUT,Math.max(minimumHeight(info), info.maxResizeHeight)) : MAX_LAYOUT;
    }
    boolean replace(int newId) { return replace(newId, false); }
    /**
     * Swaps in a newly bound widget and deletes the old one. keepLayout (build 671's re-add of a
     * widget that was stuck loading) keeps size, scale and trim when the provider is the same.
     */
    boolean replace(int newId, boolean keepLayout) {
        cancelHandleResize(resizeOwner);
        AppWidgetProviderInfo info = manager.getAppWidgetInfo(newId);
        if (info == null) return false;
        int old = id();
        AppWidgetProviderInfo previous = old >= 0 && old != newId ? manager.getAppWidgetInfo(old) : null;
        boolean keep = keepLayout && previous != null && previous.provider.equals(info.provider);
        java.util.Map<String, ?> before = prefs.getAll();
        SharedPreferences.Editor edit = prefs.edit().putInt("id", newId);
        if (!keep) edit.putInt("width", Math.min(maximumWidth(info),Math.max(layoutMinimumWidth(info),info.minWidth)))
                .putInt("height", Math.min(maximumHeight(info),Math.max(layoutMinimumHeight(info),info.minHeight)))
                .putInt("scale",100);
        if (!edit.commit()) { restore(before, "id", "width", "height", "scale"); return false; }
        if (!keep) setTrim(new int[]{0,0,0,0});
        preview = null;
        receivedContent = false; waitingSince = 0; verification = "unverified";
        if (old >= 0 && old != newId) host.deleteAppWidgetId(old);
        return true;
    }
    void remove() {
        cancelHandleResize(resizeOwner);
        int old = id();
        java.util.Map<String, ?> before = prefs.getAll();
        if (!prefs.edit().remove("id").commit()) {
            restore(before, "id");
            throw new IllegalStateException("Could not save removal");
        }
        preview = null;
        receivedContent = false; waitingSince = 0;
        if (old >= 0) host.deleteAppWidgetId(old);
    }
    /**
     * A failed commit() has already changed the in-memory values; put these keys back so the
     * selection keeps pointing at the widget that still exists.
     */
    private void restore(java.util.Map<String, ?> before, String... keys) {
        SharedPreferences.Editor undo = prefs.edit();
        for (String key : keys) {
            Object value = before.get(key);
            if (value instanceof Integer number) undo.putInt(key, number); else undo.remove(key);
        }
        undo.apply(); // In-memory values change at once; the disk write may fail again, harmlessly.
    }
    /**
     * Re-reads the selected widget's views from Android's cache (works while this host isn't
     * listening, e.g. after a setup screen); true when the provider has sent content.
     */
    boolean refreshContent() {
        AppWidgetProviderInfo info = info();
        if (info == null) return false;
        try {
            host.createView(context, id(), info); // Its views come from the cache (see onCreateView).
            preview = null;
        } catch (RuntimeException unavailable) {
            return receivedContent;
        }
        return receivedContent;
    }
    void resize(int width, int height) {
        resize(info(), width, height);
    }
    void resize(AppWidgetProviderInfo info, int width, int height) {
        clearHandleResize();
        if (info == null) return;
        prefs.edit().putInt("width", Math.max(layoutMinimumWidth(info), Math.min(maximumWidth(info), width)))
                .putInt("height", Math.max(layoutMinimumHeight(info), Math.min(maximumHeight(info), height))).apply();
        // Keep the current RemoteViews and listener while the provider prepares its new layout.
        // Recreating the host here loses the live view and starts again from Android's cached size.
        updateHostSize();
    }
    private void updateHostSize() {
        main.removeCallbacks(flushResize);
        lastResizeUpdate = android.os.SystemClock.uptimeMillis();
        AppWidgetHostView current = setupView != null ? setupView : preview;
        if (current != null)
            current.updateAppWidgetSize(new Bundle(), width(), height(), width(), height());
        // The current RemoteViews may reflow on measure/layout without a new provider response.
        scheduleContentChanged();
    }
    private void scheduleContentChanged() {
        if (!contentListeners.isEmpty() && !main.hasCallbacks(contentChanged)) main.postDelayed(contentChanged, 32L);
    }
    /** Both handle editors preview in memory, save on release, and restore on cancellation. */
    boolean beginHandleResize(Object owner, AppWidgetProviderInfo current) {
        if (owner == null || !handlesEnabled(current)) return false;
        cancelHandleResize(resizeOwner);
        liveWidth = width(); liveHeight = height();
        resizeProvider = current.provider;
        resizeAxes = current.resizeMode & 3;
        resizeId = id(); resizeOwner = owner;
        lastResizeUpdate = android.os.SystemClock.uptimeMillis() - RESIZE_UPDATE_MS;
        return true;
    }
    private boolean handlesEnabled(AppWidgetProviderInfo current) {
        return current != null && (current.resizeMode & 3) != 0 && !hasTrim()
                && (layoutMinimumWidth(current) < maximumWidth(current)
                || layoutMinimumHeight(current) < maximumHeight(current));
    }
    private boolean validDrag(Object owner, AppWidgetProviderInfo current) {
        if (owner == null || resizeOwner != owner) return false;
        if (resizeId == id() && handlesEnabled(current) && resizeProvider.equals(current.provider)
                && resizeAxes == (current.resizeMode & 3)) return true;
        // Once a move is invalid, a late release must never commit the earlier live size.
        cancelHandleResize(owner);
        return false;
    }
    private void setLiveSize(AppWidgetProviderInfo current, int width, int height) {
        liveWidth = Math.max(layoutMinimumWidth(current), Math.min(maximumWidth(current), width));
        liveHeight = Math.max(layoutMinimumHeight(current), Math.min(maximumHeight(current), height));
    }
    boolean updateHandleResize(Object owner, AppWidgetProviderInfo current, int width, int height) {
        if (!validDrag(owner, current)) return false;
        setLiveSize(current, width, height);
        long wait = RESIZE_UPDATE_MS - (android.os.SystemClock.uptimeMillis() - lastResizeUpdate);
        if (wait <= 0) updateHostSize();
        else if (!main.hasCallbacks(flushResize)) main.postDelayed(flushResize, wait);
        return true;
    }
    boolean finishHandleResize(Object owner, AppWidgetProviderInfo current, int width, int height) {
        if (!validDrag(owner, current)) return false;
        resize(current, width, height);
        return true;
    }
    void cancelHandleResize(Object owner) {
        if (owner == null || resizeOwner != owner) return;
        clearHandleResize(); updateHostSize();
    }
    private void clearHandleResize() {
        main.removeCallbacks(flushResize);
        resizeOwner = null; resizeProvider = null; resizeAxes = 0; resizeId = -1;
    }
    void addContentListener(Runnable listener) { contentListeners.add(listener); }
    void removeContentListener(Runnable listener) {
        contentListeners.remove(listener);
        if (contentListeners.isEmpty()) main.removeCallbacks(contentChanged);
    }
    void visible(String owner, boolean visible) {
        if (!visible && "deck".equals(owner)) cancelHandleResize(podResizeOwner);
        if (visible) owners.add(owner); else owners.remove(owner);
        if (owners.isEmpty()) { editMode = 0; cancelHandleResize(resizeOwner); }
        if (!owners.isEmpty() && !listening) {
            try { host.startListening(); listening = true; error = ""; }
            catch (RuntimeException failure) { error = "Widget updates unavailable"; }
        } else if (owners.isEmpty() && listening) {
            host.stopListening();
            listening = false;
            preview = null;
        }
    }
    String status() { return error; }
    AppWidgetHostView createSetupView(Context activity, int widgetId, AppWidgetProviderInfo provider) {
        if (widgetId != id()) return null;
        releaseSetupView(provider);
        if (provider == null) return null;
        Configuration config = new Configuration(activity.getResources().getConfiguration());
        config.densityDpi = 160;
        config.fontScale = 1f;
        setupView = host.createView(activity.createConfigurationContext(config), widgetId, provider);
        setupView.setPadding(0, 0, 0, 0);
        setupView.updateAppWidgetSize(new Bundle(), width(), height(), width(), height());
        error = "";
        return setupView;
    }
    void releaseSetupView() {
        releaseSetupView(setupView != null && listening ? info() : null);
    }
    private void releaseSetupView(AppWidgetProviderInfo provider) {
        if (setupView != null) cancelHandleResize(resizeOwner);
        boolean hadSetup = setupView != null;
        setupView = null;
        // Re-register the bitmap host after leaving interactive setup.
        preview = null;
        if (hadSetup && listening && provider != null) {
            try {
                // Replace the host's listener too, so it cannot retain the setup Activity.
                preview = host.createView(context, id(), provider);
                preview.setPadding(0, 0, 0, 0);
                preview.updateAppWidgetSize(new Bundle(), width(), height(), width(), height());
            } catch (RuntimeException failure) { error = "Widget updates unavailable"; }
        }
    }
    Bitmap render() { return render(renderProvider(false)); }

    AppWidgetProviderInfo renderProvider(boolean showFooter) {
        boolean waiting = showFooter && !receivedContent && waitingSince > 0;
        return listening || waiting ? info() : null;
    }

    Bitmap render(AppWidgetProviderInfo provider) {
        if (!listening || provider == null) return null;
        try {
            if (setupView != null) {
                if (setupView.getWidth() <= 0 || setupView.getHeight() <= 0) return null;
                android.graphics.Rect bounds=contentBounds(width(),height());
                float factor = fitScale(bounds.width(),bounds.height(),scalePercent());
                Bitmap bitmap = Bitmap.createBitmap(Math.max(1,(int)(bounds.width()*factor)), Math.max(1,(int)(bounds.height()*factor)), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(bitmap);
                canvas.scale(bitmap.getWidth()/(float)bounds.width(),bitmap.getHeight()/(float)bounds.height());
                canvas.translate(-bounds.left,-bounds.top);
                setupView.draw(canvas);
                return bitmap;
            }
            if (preview == null) {
                preview = host.createView(context, id(), provider);
                preview.setPadding(0, 0, 0, 0);
                preview.updateAppWidgetSize(new Bundle(), width(), height(), width(), height());
            }
            preview.measure(View.MeasureSpec.makeMeasureSpec(width(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height(), View.MeasureSpec.EXACTLY));
            preview.layout(0, 0, width(), height());
            android.graphics.Rect bounds=contentBounds(width(),height());
            float factor = fitScale(bounds.width(),bounds.height(),scalePercent());
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1,(int)(bounds.width()*factor)), Math.max(1,(int)(bounds.height()*factor)), Bitmap.Config.ARGB_8888);
            Canvas fitted = new Canvas(bitmap); fitted.scale(bitmap.getWidth()/(float)bounds.width(),bitmap.getHeight()/(float)bounds.height());
            fitted.translate(-bounds.left,-bounds.top);
            preview.draw(fitted);
            return bitmap;
        } catch (RuntimeException failure) {
            error = "This widget could not be displayed";
            return null;
        }
    }
}
