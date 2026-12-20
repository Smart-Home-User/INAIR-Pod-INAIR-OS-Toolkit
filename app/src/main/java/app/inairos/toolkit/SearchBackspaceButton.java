package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.widget.EditText;
import android.widget.ImageView;
import java.util.function.IntConsumer;

/**
 * Backspace beside a search box (743, app drawer and main page): a tap deletes the last
 * character, holding keeps deleting (as the keypad's Delete). Gray, cyan on hover, like the
 * keyboard button next to it; dimmed and inert while the search is empty.
 */
final class SearchBackspaceButton extends ImageView {
    static final String DESCRIPTION = "Delete last letter";
    private static final long REPEAT_START_MS = 450, REPEAT_MS = 70;
    private final EditText target;
    private final IntConsumer haptics;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** True once a held press has started repeating, so its release doesn't delete again. */
    private boolean repeated;
    private final Runnable repeat = new Runnable() {
        @Override public void run() {
            repeated = true;
            // No tick per repeat (that would buzz); one firmer pulse when the search is empty.
            if (deleteOne() && target.getText().length() == 0) haptics.accept(HapticEngine.VOLUME_LIMIT);
            if (target.getText().length() > 0) handler.postDelayed(this, REPEAT_MS);
        }
    };

    SearchBackspaceButton(Context context, EditText target, IntConsumer haptics) {
        super(context);
        this.target = target;
        this.haptics = haptics;
        setImageResource(R.drawable.ic_backspace);
        setImageTintList(AppDrawerActivity.iconHoverTint());
        setScaleType(ScaleType.FIT_CENTER);
        // Its outline is 12/24 of the box; 26 units draws it 13 tall, as tall as the keyboard icon.
        int pad = PodUi.dp(context, 5);
        setPadding(pad, pad, pad, pad);
        setClickable(true);
        setFocusable(true);
        setDefaultFocusHighlightEnabled(false);
        setContentDescription(DESCRIPTION);
        setTooltipText(DESCRIPTION);
        target.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable value) { refresh(); }
        });
        refresh();
    }

    /** Usable only while there is something to delete. */
    void refresh() {
        boolean any = target.getText().length() > 0;
        setEnabled(any);
        setAlpha(any ? 1f : .35f);
        if (!any) stopRepeat();
    }

    @Override public boolean performClick() {
        super.performClick();
        if (deleteOne()) haptics.accept(HapticEngine.KEY);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                setPressed(true);
                repeated = false;
                handler.postDelayed(repeat, REPEAT_START_MS);
            }
            case MotionEvent.ACTION_UP -> {
                setPressed(false);
                stopRepeat();
                if (!repeated) performClick();
            }
            case MotionEvent.ACTION_CANCEL -> { setPressed(false); stopRepeat(); }
            default -> { }
        }
        return true;
    }

    void stopRepeat() { handler.removeCallbacks(repeat); }

    @Override protected void onDetachedFromWindow() {
        stopRepeat();
        super.onDetachedFromWindow();
    }

    /** Deletes the last character; false when the search was already empty. */
    private boolean deleteOne() {
        Editable value = target.getText();
        if (value.length() == 0) return false;
        int end = value.length();
        // Never leave half a surrogate pair behind.
        int start = end >= 2 && Character.isSurrogatePair(value.charAt(end - 2), value.charAt(end - 1))
                ? end - 2 : end - 1;
        value.delete(start, end);
        target.setSelection(value.length());
        return true;
    }
}
