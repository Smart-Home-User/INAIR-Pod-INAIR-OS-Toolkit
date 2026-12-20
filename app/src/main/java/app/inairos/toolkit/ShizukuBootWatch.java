package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PatternMatcher;
import android.view.View;
import android.view.ViewTreeObserver;
import androidx.core.content.ContextCompat;

/**
 * Keeps a line about Shizuku's own Start on boot current while its page is open. With two windows side by side, flipping
 * that setting in Shizuku doesn't resume Toolkit. Android announces the change (Shizuku switches its boot receiver), but
 * sometimes late, so the setting is also read when the window gets focus and every two seconds while the page is on
 * screen and the line depends on it. Main thread only.
 */
final class ShizukuBootWatch implements View.OnAttachStateChangeListener {
    static final long CHECK_MS = 2000L;
    private final View page;
    private final Runnable refresh;
    private final Runnable check = this::check;
    private final ViewTreeObserver.OnWindowFocusChangeListener focus = focused -> { if (focused) check(); };
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { check(); }
    };
    private int seen = ShizukuSetupSteps.BOOT_UNKNOWN;
    private boolean matters, listening;

    /** {@code refresh} updates the line and then calls {@link #refreshed}. */
    ShizukuBootWatch(View page, Runnable refresh) {
        this.page = page;
        this.refresh = refresh;
        page.addOnAttachStateChangeListener(this);
        if (page.isAttachedToWindow()) onViewAttachedToWindow(page);
    }

    /** The line was just updated; {@code matters}: what it says depends on the setting. */
    void refreshed(boolean matters) {
        seen = ShizukuBootStart.read(page.getContext());
        this.matters = matters;
        schedule();
    }

    private void check() {
        int now = page.isShown() ? ShizukuBootStart.read(page.getContext()) : seen;
        if (now == seen) schedule();
        else {
            seen = now;
            refresh.run();
        }
    }

    private void schedule() {
        page.removeCallbacks(check);
        if (matters && page.getWindowVisibility() == View.VISIBLE) page.postDelayed(check, CHECK_MS);
    }

    @Override public void onViewAttachedToWindow(View view) {
        if (listening) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        filter.addDataSchemeSpecificPart(ShizukuBuildCatalog.PACKAGE, PatternMatcher.PATTERN_LITERAL);
        ContextCompat.registerReceiver(page.getContext(), changed, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
        page.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
        listening = true;
        schedule();
    }

    @Override public void onViewDetachedFromWindow(View view) {
        page.removeCallbacks(check);
        if (!listening) return;
        listening = false;
        try { page.getContext().unregisterReceiver(changed); } catch (IllegalArgumentException alreadyGone) { }
        page.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
    }
}
