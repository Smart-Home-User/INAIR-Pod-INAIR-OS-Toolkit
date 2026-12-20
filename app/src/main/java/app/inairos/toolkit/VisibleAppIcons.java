package app.inairos.toolkit;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.ImageView;

import java.util.ArrayList;

/** Main-thread owner for the app rows in a single scrolling grid. Supplied icons stay with their rows. */
final class VisibleAppIcons implements View.OnAttachStateChangeListener {
    private static final int CACHE_LIMIT = 48;
    private static final class Slot {
        final View row;
        final ImageView image;
        final String pkg;
        boolean bound;

        Slot(View row, ImageView image, String pkg) {
            this.row = row;
            this.image = image;
            this.pkg = pkg;
        }
    }

    private final View host;
    private final int size;
    private final ArrayList<Slot> slots = new ArrayList<>();
    private final Rect clip = new Rect();
    private final ViewTreeObserver.OnGlobalLayoutListener layout = this::refresh;
    private final ViewTreeObserver.OnScrollChangedListener scroll = this::refresh;
    private AppIconLoader loader;
    private AppRowGrid grid;

    VisibleAppIcons(View host, int size) {
        this.host = host;
        this.size = size;
        host.addOnAttachStateChangeListener(this);
        if (host.isAttachedToWindow()) onViewAttachedToWindow(host);
    }

    void reset(AppRowGrid next) {
        for (Slot slot : slots) if (slot.bound) loader.unbind(slot.image);
        slots.clear();
        grid = next;
    }

    void add(View row, ImageView image, String pkg) {
        slots.add(new Slot(row, image, pkg));
    }

    @Override public void onViewAttachedToWindow(View view) {
        ViewTreeObserver tree = view.getViewTreeObserver();
        tree.addOnGlobalLayoutListener(layout);
        tree.addOnScrollChangedListener(scroll);
    }

    @Override public void onViewDetachedFromWindow(View view) {
        ViewTreeObserver tree = view.getViewTreeObserver();
        if (tree.isAlive()) {
            tree.removeOnGlobalLayoutListener(layout);
            tree.removeOnScrollChangedListener(scroll);
        }
        release();
    }

    // A pinned header can move the same grid between parents. Reuse the slots on reattach.
    void release() {
        if (loader == null) return;
        for (Slot slot : slots) {
            if (slot.bound) loader.unbind(slot.image);
            slot.bound = false;
        }
        loader.close();
        loader = null;
    }

    private void refresh() {
        if (grid == null || slots.isEmpty() || !host.isAttachedToWindow()) return;
        boolean shown = grid.isShown() && grid.getLocalVisibleRect(clip);
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            boolean visible = shown && slot.row.getVisibility() == View.VISIBLE
                    && slot.row.getBottom() > clip.top && slot.row.getTop() < clip.bottom;
            if (visible == slot.bound) continue;
            if (visible) {
                if (loader == null) {
                    // PodUi sizes use display height. The loader takes Android density units.
                    int pixels = PodUi.dp(host.getContext(), size);
                    int dp = (int) Math.ceil(pixels / host.getResources().getDisplayMetrics().density);
                    loader = new AppIconLoader(host.getContext(), Math.min(dp, AppIconLoader.MAX_ICON_DP), CACHE_LIMIT);
                }
                loader.bind(slot.image, slot.pkg);
            } else loader.unbind(slot.image);
            slot.bound = visible;
        }
    }
}
