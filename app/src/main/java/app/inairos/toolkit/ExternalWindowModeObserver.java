package app.inairos.toolkit;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.provider.Settings;

/** Registered only by the ordinary app process, on its main thread. */
final class ExternalWindowModeObserver extends ContentObserver {
    static final String SETTING = "dp_single_window_mode";
    private final ContentResolver resolver;
    private final Uri uri;
    private final Runnable changed;
    private final Handler main;
    private boolean registered;
    private boolean pending;
    private long lastDelivery;
    private final Runnable deliver = this::deliverChange;

    ExternalWindowModeObserver(ContentResolver resolver, Handler main, Runnable changed) {
        super(main);
        this.resolver = resolver;
        this.main = main;
        this.uri = Settings.Global.getUriFor(SETTING);
        this.changed = changed;
    }

    boolean start() {
        try {
            resolver.registerContentObserver(uri, false, this);
            registered = true;
        } catch (RuntimeException unavailable) {
            registered = false;
        }
        return registered;
    }

    @Override public void onChange(boolean selfChange) {
        if (!registered || pending) return;
        long due = lastDelivery + 120L;
        if (android.os.SystemClock.uptimeMillis() >= due) deliverChange();
        else {
            pending = true;
            main.postAtTime(deliver, due);
        }
    }

    private void deliverChange() {
        pending = false;
        if (!registered) return;
        lastDelivery = android.os.SystemClock.uptimeMillis();
        changed.run();
    }

    @Override public void onChange(boolean selfChange, Uri source) {
        if (source == null || uri.equals(source)) onChange(selfChange);
    }

    void close() {
        if (!registered) return;
        registered = false;
        main.removeCallbacks(deliver);
        pending = false;
        try {
            resolver.unregisterContentObserver(this);
        } catch (RuntimeException unavailable) {
            // Queued callbacks are already inert.
        }
    }
}
