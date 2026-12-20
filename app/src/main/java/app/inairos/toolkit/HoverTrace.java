package app.inairos.toolkit;

import android.app.Activity;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

/**
 * Debug-only record of pointer hover on Toolkit pages: where Android reports the pointer, the
 * control under it in window coordinates, the control the old display-coordinate lookup would
 * have picked, and the control Android itself marks hovered. Logs on enter/exit and when any of
 * those changes, capped per second. Never logs field contents.
 */
final class HoverTrace {
    static final String TAG = "INAIRHoverTrace";
    private static final int MAX_PER_SECOND = 20;
    private View lastLocal, lastRaw, lastFramework, lastForced;
    private boolean lastSuppressed;
    private long windowStart;
    private int windowCount;

    void record(Activity page, MotionEvent event, float x, float y, boolean suppressed, View forced) {
        int action = event.getActionMasked();
        boolean hover = action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_MOVE
                || action == MotionEvent.ACTION_HOVER_EXIT;
        if (!hover && action != MotionEvent.ACTION_BUTTON_PRESS) return;
        View decor = page.getWindow() == null ? null : page.getWindow().getDecorView();
        if (decor == null) return;
        View local = ToolkitActivity.findInteractiveTarget(decor, Math.round(x), Math.round(y));
        View raw = ToolkitActivity.findInteractiveTarget(decor,
                Math.round(event.getRawX()), Math.round(event.getRawY()));
        View framework = deepestHovered(decor);
        boolean changed = action != MotionEvent.ACTION_HOVER_MOVE || local != lastLocal || raw != lastRaw
                || framework != lastFramework || forced != lastForced || suppressed != lastSuppressed;
        lastLocal = local; lastRaw = raw; lastFramework = framework; lastForced = forced; lastSuppressed = suppressed;
        if (!changed) return;
        long now = SystemClock.uptimeMillis();
        if (now - windowStart >= 1000) { windowStart = now; windowCount = 0; }
        if (++windowCount > MAX_PER_SECOND) return;
        int[] origin = new int[2];
        decor.getLocationOnScreen(origin);
        Log.i(TAG, page.getClass().getSimpleName()
                + " act=" + MotionEvent.actionToString(action)
                + " src=0x" + Integer.toHexString(event.getSource())
                + " tool=" + event.getToolType(0)
                + " dev=" + event.getDeviceId()
                + " disp=" + (decor.getDisplay() == null ? -1 : decor.getDisplay().getDisplayId())
                + " win=" + Math.round(x) + "," + Math.round(y)
                + " raw=" + Math.round(event.getRawX()) + "," + Math.round(event.getRawY())
                + " origin=" + origin[0] + "," + origin[1]
                + " size=" + decor.getWidth() + "x" + decor.getHeight()
                + " suppressed=" + suppressed
                + " under=" + describe(local)
                + " oldPick=" + describe(raw)
                + " android=" + describe(framework)
                + " forced=" + describe(forced));
    }

    private static View deepestHovered(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) return null;
        if (view instanceof ViewGroup group) {
            for (int index = group.getChildCount() - 1; index >= 0; index--) {
                View child = deepestHovered(group.getChildAt(index));
                if (child != null) return child;
            }
        }
        return view.isHovered() ? view : null;
    }

    static String describe(View view) {
        if (view == null) return "-";
        String name;
        if (view.getTag() instanceof String tag) name = tag;
        else if (view.getContentDescription() != null) name = view.getContentDescription().toString();
        else if (!(view instanceof EditText) && view instanceof android.widget.TextView text)
            name = text.getText().toString();
        else name = "";
        name = name.replace('\n', ' ');
        if (name.length() > 24) name = name.substring(0, 24);
        Rect bounds = new Rect();
        view.getGlobalVisibleRect(bounds);
        return view.getClass().getSimpleName() + "[" + name + "]@" + bounds.left + "," + bounds.top
                + "-" + bounds.right + "," + bounds.bottom;
    }
}
