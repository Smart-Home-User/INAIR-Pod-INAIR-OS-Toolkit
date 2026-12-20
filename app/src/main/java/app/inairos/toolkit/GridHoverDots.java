package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * The app drawer's grid tiles have no options button at rest; this draws a small ⋮ in a
 * tile's top-right corner while the cursor is over it (or it has keyboard focus, or its menu
 * is open), so people find the options menu by pointing. It is the tile's foreground, so it
 * follows the tile's own hover state; it is not a separate view, so moving onto it never
 * ends the tile's hover. The dots turn cyan while the cursor is on their corner. A
 * click that landed on the shown dots opens the menu instead of the app ({@link #attach}).
 * Touch without a cursor never shows them and taps open the app.
 */
final class GridHoverDots extends Drawable {
    /** How long after the dots hide a click on their corner still counts: a mouse press ends
     *  hover just before the press arrives. */
    static final long PRESS_GRACE_MS = 600;

    private final Drawable dots;
    private final int size, inset, area;
    private boolean shown, onDots;
    private long hiddenAt;

    GridHoverDots(Context context) {
        Drawable icon = context.getDrawable(R.drawable.ic_more_vert);
        dots = icon == null ? null : icon.mutate();
        if (dots != null) dots.setTint(PodUi.TEXT);
        size = PodUi.dp(context, 20);
        inset = PodUi.dp(context, 4);
        area = PodUi.dp(context, 34);
    }

    /** Puts the dots on {@code cell}: its click opens the menu when it landed on them, else
     *  runs {@code open}. Long press and right-click keep opening the menu as before. */
    static GridHoverDots attach(View cell, Runnable open, Runnable showMenu) {
        GridHoverDots dots = new GridHoverDots(cell.getContext());
        cell.setForeground(dots);
        // Follows the cursor without taking the event: the tile still gets its hover.
        cell.setOnHoverListener((view, event) -> {
            dots.pointer(event.getX(), event.getY(), event.getActionMasked() != MotionEvent.ACTION_HOVER_EXIT);
            return false;
        });
        float[] down = {-1, -1};
        cell.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                down[0] = event.getX();
                down[1] = event.getY();
            }
            return false;
        });
        cell.setOnClickListener(view -> {
            boolean onDots = dots.hit(down[0], down[1], SystemClock.uptimeMillis());
            down[0] = down[1] = -1;
            if (onDots) showMenu.run();
            else open.run();
        });
        return dots;
    }

    boolean shown() { return shown; }

    /** Whether the cursor is on the shown dots (they are cyan). */
    boolean pointed() { return shown && onDots; }

    /** The cursor moved to ({@code x}, {@code y}) in the tile, or left it. */
    void pointer(float x, float y, boolean inside) {
        setPointed(inside && x >= 0 && y >= 0 && inCorner(x, y));
    }

    private void setPointed(boolean on) {
        if (on == onDots) return;
        onDots = on;
        if (dots != null) dots.setTint(on ? PodUi.CYAN : PodUi.TEXT);
        invalidateSelf();
    }

    private boolean inCorner(float x, float y) {
        Rect bounds = getBounds();
        return x >= bounds.right - area && x <= bounds.right && y >= bounds.top && y <= bounds.top + area;
    }

    /** Whether ({@code x}, {@code y}), in the tile's coordinates, is on the dots' corner while
     *  they show (or just after a press hid them). */
    boolean hit(float x, float y, long now) {
        if (x < 0 || y < 0 || dots == null) return false;
        if (!shown && now - hiddenAt > PRESS_GRACE_MS) return false;
        return inCorner(x, y);
    }

    @Override public boolean isStateful() { return true; }

    @Override protected boolean onStateChange(int[] state) {
        boolean show = false;
        for (int value : state) {
            if (value == android.R.attr.state_hovered || value == android.R.attr.state_focused
                    || value == android.R.attr.state_selected) {
                show = true;
                break;
            }
        }
        if (show == shown) return false;
        if (!show) {
            hiddenAt = SystemClock.uptimeMillis();
            setPointed(false);
        }
        shown = show;
        invalidateSelf();
        return true;
    }

    @Override public void draw(Canvas canvas) {
        if (!shown || dots == null) return;
        Rect bounds = getBounds();
        int right = bounds.right - inset, top = bounds.top + inset;
        dots.setBounds(right - size, top, right, top + size);
        dots.draw(canvas);
    }

    @Override public void setAlpha(int alpha) { if (dots != null) dots.setAlpha(alpha); }

    @Override public void setColorFilter(ColorFilter filter) { if (dots != null) dots.setColorFilter(filter); }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
