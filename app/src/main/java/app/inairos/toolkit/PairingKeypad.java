package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Editable;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Toolkit's own number pad under the pairing code field, so the system keyboard stays closed (INAIR's puts a white strip
 * behind the app). It types straight into the field: digits, Close, and Delete (hold it to clear the code). Its keys look
 * and tick like the search keypads'. Nothing typed is logged or saved.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code around its field, never from XML
final class PairingKeypad extends LinearLayout {
    static final String TAG = "shizuku-pairing-keypad", CLOSE = "Close";
    static final int KEY_DP = 44, GAP_DP = 6;
    private static final String DELETE = "delete";
    private static final String[][] ROWS = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {CLOSE, "0", DELETE}};
    private final EditText target;

    PairingKeypad(Context context, EditText target, Runnable close) {
        super(context);
        this.target = target;
        setOrientation(VERTICAL);
        setTag(TAG);
        // Room for the last row's keys to sink when pressed.
        setPadding(0, 0, 0, dp(DrawerKeypad.PRESS_DP));
        setClipToPadding(false);
        setClipChildren(false);
        for (int index = 0; index < ROWS.length; index++) {
            LinearLayout row = new LinearLayout(context);
            row.setBaselineAligned(false);
            row.setClipChildren(false);
            for (int at = 0; at < ROWS[index].length; at++) {
                String name = ROWS[index][at];
                View key;
                if (name.equals(CLOSE)) key = key(text(CLOSE, 14, PodUi.CYAN), "Close number pad", true, () -> { close.run(); return true; });
                else if (name.equals(DELETE)) key = delete();
                else key = key(text(name, 18, PodUi.TEXT), name, false, () -> type(name));
                key.setTag(TAG + "-" + name);
                LayoutParams params = new LayoutParams(0, dp(KEY_DP), 1);
                if (at > 0) params.setMarginStart(dp(GAP_DP));
                row.addView(key, params);
            }
            LayoutParams params = new LayoutParams(-1, -2);
            if (index > 0) params.topMargin = dp(GAP_DP);
            addView(row, params);
        }
    }

    /** A key's action; returns whether it did something (only then does the key tick). */
    private interface Action { boolean run(); }

    private TextView text(String label, int sizeDp, int color) {
        TextView key = PodUi.text(getContext(), label, sizeDp, color);
        key.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        key.setGravity(Gravity.CENTER);
        key.setSingleLine(true);
        key.setIncludeFontPadding(false);
        return key;
    }

    private View delete() {
        ImageView key = new ImageView(getContext());
        key.setImageResource(R.drawable.ic_backspace);
        key.setColorFilter(PodUi.CYAN);
        key.setScaleType(ImageView.ScaleType.FIT_CENTER);
        key.setPadding(dp(10), dp(10), dp(10), dp(10));
        key(key, "Delete", true, this::deleteOne);
        key.setOnLongClickListener(view -> {
            if (target.length() == 0) return false;
            target.setText("");
            HapticEngine.perform(getContext(), HapticEngine.VOLUME_LIMIT);
            return true;
        });
        return key;
    }

    private View key(View key, String description, boolean function, Action action) {
        key.setContentDescription(description);
        key.setClickable(true);
        key.setFocusable(true);
        key.setDefaultFocusHighlightEnabled(false);
        key.setBackground(DrawerKeypad.keyBackground(getContext(), function));
        key.setStateListAnimator(DrawerKeypad.pressSink(key));
        key.setOnClickListener(view -> {
            if (action.run()) HapticEngine.perform(getContext(), HapticEngine.KEY);
        });
        return key;
    }

    /** Types at the cursor (over selected digits); the field keeps its own length limit. */
    private boolean type(String digit) {
        Editable value = target.getText();
        int from = from(), to = to();
        if (value.length() - (to - from) >= ShizukuPairingCodes.CODE_LENGTH) return false;
        value.replace(from, to, digit);
        return true;
    }

    /** Deletes the selected digits, or the one before the cursor; false when there is none. */
    private boolean deleteOne() {
        int from = from(), to = to();
        if (to == 0) return false;
        target.getText().delete(from == to ? from - 1 : from, to);
        return true;
    }

    private int from() {
        int start = target.getSelectionStart(), end = target.getSelectionEnd();
        return start < 0 || end < 0 ? target.length() : Math.min(start, end);
    }

    private int to() {
        int start = target.getSelectionStart(), end = target.getSelectionEnd();
        return start < 0 || end < 0 ? target.length() : Math.max(start, end);
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
