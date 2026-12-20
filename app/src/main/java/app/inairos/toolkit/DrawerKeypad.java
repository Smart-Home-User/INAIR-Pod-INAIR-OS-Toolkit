package app.inairos.toolkit;

import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * The app drawer's and the main page's built-in search keypad, used instead of the system (INAIR) keyboard when it is
 * chosen in the Keyboard menu. It sits under the grid and types straight into the search box, in lower case (the
 * search ignores case). Holding Delete keeps deleting. No line above the keys: while it shows, the list fades out over
 * {@link #fadeDp()} above it (see {@link ToolkitScrollView#setBottomFade}), so the apps look like they slip under it.
 * Each key that changes the search gives a light tick at the Haptic strength chosen on the main screen (Off is off).
 *
 * <p>Two looks on one see-through glass panel (the All settings
 * look), so the keys blend into the background:
 * <ul>
 * <li><b>Full</b> ("Full built-in keyboard"): the three QWERTY rows with Delete, then Clear / Space /
 *     Hide, with a number pad (7 8 9 / 4 5 6 / 1 2 3 / 0 .) on the right when the keypad has at least
 *     {@link #NUMPAD_MIN_WIDTH_DP} (one row shorter); narrower, the digits are a row above the letters instead.
 *     See-through keys; the function keys are cyan. Hide is a letter-sized key with the
 *     keyboard-down icon, so Space is wider. Never wider than {@link #MAX_WIDTH_DP}
 *     ({@link #NUMPAD_MAX_WIDTH_DP} with the number pad).
 * <li><b>Compact</b> ("Compact built-in keyboard"): three rows of plain letters across the panel,
 *     no key boxes; the letter under the pointer turns cyan with a small cyan dot under it. Delete ends the middle row;
 *     the bottom row starts with 123 (digits and a few symbols, then abc back) and ends with Space and Hide, all cyan
 *     icons. Never wider than {@link #COMPACT_MAX_WIDTH_DP}; the list fades over {@link #COMPACT_FADE_DP}.
 * </ul>
 */
final class DrawerKeypad extends FrameLayout {
    static final String TAG = "app-drawer-keypad";
    /** Tag of each key: {@code KEY_TAG + "C"} (compact: {@code KEY_TAG + "c"}), {@code KEY_TAG + "delete"} and so on. */
    static final String KEY_TAG = "app-drawer-key:";
    /** A little more compact (keys 44 -> 38, gaps 6 -> 5; about 34 units shorter), so more of
     *  the list shows above it; the cursor still lands easily on the wide keys. */
    static final int KEY_DP = 38, GAP_DP = 5, MAX_WIDTH_DP = 760, MAX_LENGTH = 60;
    /** How far above the full keypad the app list fades out. */
    static final int FADE_DP = 56;
    /** The compact keypad's row height, widest width and the fade above it. */
    static final int COMPACT_KEY_DP = 36, COMPACT_MAX_WIDTH_DP = 620, COMPACT_FADE_DP = 40;
    /** The full keypad shows its number pad from this width, and is then at most this wide. */
    static final int NUMPAD_MIN_WIDTH_DP = 600, NUMPAD_MAX_WIDTH_DP = 900;
    /** Tags of the full keypad's number row and number pad (only one of them shows). */
    static final String NUMBER_ROW_TAG = "app-drawer-number-row", NUMPAD_TAG = "app-drawer-numpad";
    /** How far a pressed full-keypad key sinks. */
    static final int PRESS_DP = 2;
    private static final int RADIUS_DP = 10, PANEL_RADIUS_DP = 16;
    static final long REPEAT_START_MS = 450, REPEAT_MS = 70;
    private static final String[] NUMBER_ROW = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"};
    /** The number pad's rows (the last row: a double-width 0 and a dot). */
    static final String[][] NUMPAD = {{"7", "8", "9"}, {"4", "5", "6"}, {"1", "2", "3"}, {"0", "."}};
    private static final String[][] ROWS = {
            {"Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P"},
            {"A", "S", "D", "F", "G", "H", "J", "K", "L"},
            {"Z", "X", "C", "V", "B", "N", "M"}};
    /** The compact keypad's letters, and its digits and symbols (behind 123). */
    static final String[][] COMPACT_LETTERS = {
            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l"},
            {"z", "x", "c", "v", "b", "n", "m"}};
    static final String[][] COMPACT_DIGITS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"-", "'", ".", "&", "+", "!", "?", ":", "/"},
            {",", "(", ")", "#", "@", "%", "*"}};

    private final EditText target;
    private final Runnable onHide;
    private final Rect visibleBounds = new Rect();
    private final int[] screenLocation = new int[2];
    private final int touchSlop;
    private View searchRow, sideKeys;
    private boolean trackingOutside;
    private float downX, downY;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Plays a {@link HapticEngine} feedback type. */
    private IntConsumer haptics;
    /** The compact look (three letter rows) instead of the full keypad. */
    private boolean compact;
    /** The compact keypad's letter rows and its digit rows (123 / abc swap them). */
    private View compactLetters, compactDigits;
    /** The full keypad's number row (narrow) and number pad (wide); one of them shows. */
    private View numberRow, numpad;
    /** True once a held Delete has started repeating, so its release doesn't delete again. */
    private boolean repeated;
    private final Runnable repeat = new Runnable() {
        @Override public void run() {
            repeated = true;
            // No tick per repeat (that would buzz); one firmer pulse when the search is empty.
            if (deleteOne() && target.getText().length() == 0) haptics.accept(HapticEngine.VOLUME_LIMIT);
            handler.postDelayed(this, REPEAT_MS);
        }
    };

    DrawerKeypad(Context context, EditText target, Runnable onHide, IntConsumer haptics) {
        this(context, target, onHide, haptics, false);
    }

    /** {@code compact} for the compact keypad (see the class note). */
    DrawerKeypad(Context context, EditText target, Runnable onHide, IntConsumer haptics, boolean compact) {
        super(context);
        this.target = target;
        this.onHide = onHide;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.haptics = haptics;
        this.compact = compact;
        setTag(TAG);
        setClipToPadding(false);
        build();
    }

    /** Switches between the full and the compact keypad (the Keyboard menu's two built-in choices). */
    void setCompact(boolean value) {
        if (value == compact) return;
        compact = value;
        stopRepeat();
        removeAllViews();
        numberRow = numpad = compactLetters = compactDigits = null;
        build();
    }

    boolean compact() { return compact; }

    void setEditingControls(View searchRow, View sideKeys) {
        this.searchRow = searchRow;
        this.sideKeys = sideKeys;
    }

    void dismiss() { onHide.run(); }

    static DrawerMenu.Row outsideTapSetting(Context context, Runnable refreshMenu) {
        boolean enabled = DrawerPrefs.hideKeyboardOutside(context);
        return DrawerMenu.Row.setting("Hide when tapping outside the keyboard", null, enabled, () -> {
            DrawerPrefs.setHideKeyboardOutside(context, !enabled);
            refreshMenu.run();
        });
    }

    /** Observe the tap without taking it away from the app, setting or button underneath. */
    boolean outsideTap(MotionEvent event) {
        int action = event.getActionMasked();
        if (!isShown()) {
            trackingOutside = false;
            return false;
        }
        float x = event.getRawX(), y = event.getRawY();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = x;
            downY = y;
            trackingOutside = DrawerPrefs.hideKeyboardOutside(getContext())
                    && (event.getButtonState() & ~MotionEvent.BUTTON_PRIMARY) == 0
                    && outsideEditingArea(x, y);
        } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            trackingOutside = false;
        } else if (trackingOutside && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            // Include batched movement so an out-and-back drag cannot turn into a tap.
            for (int i = 0; trackingOutside && i < event.getHistorySize(); i++) {
                trackingOutside = withinSlop(x + event.getHistoricalX(i) - event.getX(),
                        y + event.getHistoricalY(i) - event.getY());
            }
            trackingOutside &= withinSlop(x, y);
            if (action == MotionEvent.ACTION_UP) {
                boolean tap = trackingOutside
                        && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()
                        && outsideEditingArea(x, y);
                trackingOutside = false;
                return tap;
            }
        }
        return false;
    }

    private boolean withinSlop(float x, float y) {
        float dx = x - downX, dy = y - downY;
        return dx * dx + dy * dy <= touchSlop * touchSlop;
    }

    private boolean outsideEditingArea(float x, float y) {
        // The outer keypad spans the window. Only its visible panel is an editing surface.
        // A scroll bar's arrows and track count as inside, so tapping them scrolls the page and keeps
        // the keyboard open (it is there to reach what the keyboard covers).
        return !containsPoint(getChildAt(0), x, y) && !containsPoint(searchRow, x, y)
                && !containsPoint(sideKeys, x, y) && !ScrollRailTarget.anyAt(getRootView(), x, y);
    }

    private boolean containsPoint(View view, float x, float y) {
        if (view == null || !view.isShown() || !view.getLocalVisibleRect(visibleBounds)) return false;
        view.getLocationOnScreen(screenLocation);
        visibleBounds.offset(screenLocation[0], screenLocation[1]);
        return x >= visibleBounds.left && x < visibleBounds.right && y >= visibleBounds.top && y < visibleBounds.bottom;
    }

    /** How far above the keypad the list fades out (shorter for the compact keypad). */
    int fadeDp() { return compact ? COMPACT_FADE_DP : FADE_DP; }

    private void build() {
        if (compact) setPadding(dp(12), dp(8), dp(12), dp(10));
        else setPadding(dp(12), dp(10), dp(12), dp(12));
        LinearLayout keys = new LinearLayout(getContext()) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int available = MeasureSpec.getSize(widthSpec);
                // The number pad only when there's room for 13 keys; otherwise the number row.
                boolean pad = !compact && available >= dp(NUMPAD_MIN_WIDTH_DP);
                if (!compact) showNumpad(pad);
                int max = dp(compact ? COMPACT_MAX_WIDTH_DP : pad ? NUMPAD_MAX_WIDTH_DP : MAX_WIDTH_DP);
                if (available > max) widthSpec = MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        keys.setOrientation(LinearLayout.VERTICAL);
        // Keep taps in the gaps between keys from reaching results underneath the panel.
        keys.setClickable(true);
        keys.setFocusable(false);
        keys.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        keys.setBackground(panel());
        if (compact) {
            keys.setPadding(dp(6), dp(6), dp(6), dp(4));
            compactLetters = compactRows(COMPACT_LETTERS, false);
            compactDigits = compactRows(COMPACT_DIGITS, true);
            compactDigits.setVisibility(GONE);
            keys.addView(compactLetters, new LinearLayout.LayoutParams(-1, -2));
            keys.addView(compactDigits, new LinearLayout.LayoutParams(-1, -2));
        } else {
            keys.setPadding(dp(10), dp(10), dp(10), dp(10));
            fullRows(keys);
        }
        addView(keys, new LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
    }

    // ---- full keypad ------------------------------------------------------------------------------------------------
    private void fullRows(LinearLayout keys) {
        Context context = getContext();
        // The number row (narrow keypads); its gap below goes with it when it hides.
        LinearLayout digits = new LinearLayout(context);
        digits.setTag(NUMBER_ROW_TAG);
        for (String digit : NUMBER_ROW)
            digits.addView(textKey(digit, digit, digit, 16, false, () -> type(digit)), keyParams(1, true));
        LinearLayout.LayoutParams digitsParams = rowParams(false);
        digitsParams.bottomMargin = dp(GAP_DP);
        keys.addView(digits, digitsParams);
        numberRow = digits;
        // The letters and, beside them on the right, the number pad (wide keypads).
        LinearLayout body = new LinearLayout(context);
        LinearLayout letters = new LinearLayout(context);
        letters.setOrientation(LinearLayout.VERTICAL);
        body.addView(letters, new LinearLayout.LayoutParams(0, -2, 10));
        keys.addView(body, rowParams(false));
        for (int index = 0; index < ROWS.length; index++) {
            LinearLayout row = new LinearLayout(context);
            // Staggered like a keyboard: the A row is indented half a key on each side, the Z row
            // a key and a half on the left, with a key-and-a-half Delete at its right.
            if (index == 1) row.addView(new View(context), keyParams(.5f, false));
            if (index == 2) row.addView(new View(context), keyParams(1.5f, false));
            for (String letter : ROWS[index])
                row.addView(textKey(letter, letter, letter, 16, false,
                        () -> type(letter.toLowerCase(Locale.ROOT))), keyParams(1, true));
            if (index == 1) row.addView(new View(context), keyParams(.5f, false));
            if (index == 2) row.addView(deleteKey(), keyParams(1.5f, true));
            letters.addView(row, rowParams(index > 0));
        }
        LinearLayout pad = new LinearLayout(context);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setTag(NUMPAD_TAG);
        for (int index = 0; index < NUMPAD.length; index++) {
            LinearLayout row = new LinearLayout(context);
            for (String key : NUMPAD[index])
                row.addView(textKey(key, "pad" + key, key, 16, false, () -> type(key)),
                        keyParams(key.equals("0") ? 2 : 1, true));
            pad.addView(row, rowParams(index > 0));
        }
        LinearLayout.LayoutParams padParams = new LinearLayout.LayoutParams(0, -2, 3);
        padParams.leftMargin = dp(GAP_DP * 3);
        body.addView(pad, padParams);
        numpad = pad;
        LinearLayout bottom = new LinearLayout(context);
        bottom.addView(textKey("Clear", "clear", "Clear search", 14, true,
                () -> {
                    if (target.getText().length() == 0) return false;
                    target.setText("");
                    return true;
                }), keyParams(2, true));
        bottom.addView(textKey("Space", "space", "Space", 14, true, () -> type(" ")), keyParams(7, true));
        // Hide is the keyboard-down icon on a letter-sized key, as on the compact keypad.
        bottom.addView(iconKey(R.drawable.ic_keyboard_hide, "hide", "Hide keyboard", () -> {
            onHide.run();
            return true;
        }), keyParams(1, true));
        letters.addView(bottom, rowParams(true));
    }

    /** The number pad beside the letters ({@code pad}) or the number row above them. */
    private void showNumpad(boolean pad) {
        if (numberRow == null || numpad == null) return;
        int row = pad ? GONE : VISIBLE, side = pad ? VISIBLE : GONE;
        if (numberRow.getVisibility() != row) numberRow.setVisibility(row);
        if (numpad.getVisibility() != side) numpad.setVisibility(side);
    }

    /** Whether the full keypad shows its number pad (tests). */
    boolean numpadShown() { return numpad != null && numpad.getVisibility() == VISIBLE; }

    // ---- compact keypad ---------------------------------------------------------------------------------------------
    /** Three rows of plain keys: {@code rows}, Delete at the end of the middle row, the swap key (123 / abc) first in
     *  the bottom row and Space and Hide last. {@code digits}: the digit rows (their swap key says abc). */
    private View compactRows(String[][] rows, boolean digits) {
        Context context = getContext();
        LinearLayout block = new LinearLayout(context);
        block.setOrientation(LinearLayout.VERTICAL);
        for (int index = 0; index < rows.length; index++) {
            LinearLayout row = new LinearLayout(context);
            if (index == 2) row.addView(textKey(digits ? "abc" : "123", digits ? "letters" : "digits",
                    digits ? "Letters" : "Digits and symbols", 13, true, () -> {
                        swap(!digits);
                        return false;
                    }), keyParams(1, true));
            for (String key : rows[index])
                row.addView(textKey(key, key, key, 17, false, () -> type(key)), keyParams(1, true));
            if (index == 1) row.addView(deleteKey(), keyParams(1, true));
            if (index == 2) {
                row.addView(iconKey(R.drawable.ic_space, "space", "Space", () -> type(" ")), keyParams(1, true));
                row.addView(iconKey(R.drawable.ic_keyboard_hide, "hide", "Hide keyboard", () -> {
                    onHide.run();
                    return true;
                }), keyParams(1, true));
            }
            block.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        return block;
    }

    /** Shows the digit rows ({@code digits}) or the letter rows of the compact keypad. */
    private void swap(boolean digits) {
        if (compactLetters == null || compactDigits == null) return;
        compactLetters.setVisibility(digits ? GONE : VISIBLE);
        compactDigits.setVisibility(digits ? VISIBLE : GONE);
    }

    /** Stops a held Delete; called when the keypad hides. */
    void stopRepeat() {
        handler.removeCallbacks(repeat);
    }

    /** Replaces the haptic output (tests record it); returns the previous one. */
    IntConsumer setHaptics(IntConsumer next) {
        IntConsumer previous = haptics;
        haptics = next;
        return previous;
    }

    @Override protected void onDetachedFromWindow() {
        stopRepeat();
        super.onDetachedFromWindow();
    }

    /** Types {@code text}; false when nothing changed (full, or a space that wouldn't help). */
    private boolean type(String text) {
        Editable value = target.getText();
        if (value.length() >= MAX_LENGTH) return false;
        // A leading or doubled space never helps a name search.
        if (text.equals(" ") && (value.length() == 0 || value.charAt(value.length() - 1) == ' ')) return false;
        value.append(text);
        target.setSelection(value.length());
        return true;
    }

    /** Deletes the last character; false when the search was already empty. */
    private boolean deleteOne() {
        Editable value = target.getText();
        if (value.length() == 0) return false;
        value.delete(value.length() - 1, value.length());
        return true;
    }

    /** A key's action; returns whether it did something (only then does the key tick). */
    private interface KeyAction {
        boolean run();
    }

    private TextView textKey(String label, String tag, String description, int sizeDp, boolean function,
            KeyAction action) {
        TextView key = PodUi.text(getContext(), label, sizeDp, function ? PodUi.CYAN : PodUi.TEXT);
        key.setTypeface(Typeface.DEFAULT, compact && !function ? Typeface.NORMAL : Typeface.BOLD);
        key.setGravity(Gravity.CENTER);
        key.setSingleLine(true);
        key.setIncludeFontPadding(false);
        // The compact keypad's letters turn cyan under the pointer (with the dot from its background).
        if (compact && !function) key.setTextColor(hoverCyan());
        key.setTag(KEY_TAG + tag);
        key.setContentDescription(description);
        styleKey(key, function);
        key.setOnClickListener(view -> {
            if (action.run()) haptics.accept(HapticEngine.KEY);
        });
        return key;
    }

    /** A key showing a cyan icon (Hide, the compact keypad's Space). */
    private ImageView iconKey(int icon, String tag, String description, KeyAction action) {
        ImageView key = new ImageView(getContext());
        key.setImageResource(icon);
        key.setColorFilter(PodUi.CYAN);
        key.setScaleType(ImageView.ScaleType.FIT_CENTER);
        key.setPadding(dp(8), dp(8), dp(8), dp(8));
        key.setTag(KEY_TAG + tag);
        key.setContentDescription(description);
        styleKey(key, true);
        key.setOnClickListener(view -> {
            if (action.run()) haptics.accept(HapticEngine.KEY);
        });
        return key;
    }

    /** Delete: a tap deletes one character on release; holding it repeats until release. */
    private View deleteKey() {
        ImageView key = new ImageView(getContext());
        key.setImageResource(R.drawable.ic_backspace);
        key.setColorFilter(PodUi.CYAN);  // Function keys are cyan
        key.setScaleType(ImageView.ScaleType.FIT_CENTER);
        key.setPadding(dp(8), dp(7), dp(8), dp(7));
        key.setTag(KEY_TAG + "delete");
        key.setContentDescription("Delete");
        styleKey(key, true);
        key.setOnClickListener(view -> {
            if (deleteOne()) haptics.accept(HapticEngine.KEY);
        });
        key.setOnTouchListener((view, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    view.setPressed(true);
                    repeated = false;
                    handler.postDelayed(repeat, REPEAT_START_MS);
                }
                case MotionEvent.ACTION_UP -> {
                    view.setPressed(false);
                    stopRepeat();
                    if (!repeated) view.performClick();
                }
                case MotionEvent.ACTION_CANCEL -> {
                    view.setPressed(false);
                    stopRepeat();
                }
                default -> { }
            }
            return true;
        });
        return key;
    }

    private void styleKey(View key, boolean function) {
        key.setClickable(true);
        key.setFocusable(true);
        key.setDefaultFocusHighlightEnabled(false);
        key.setMinimumHeight(dp(compact ? COMPACT_KEY_DP : KEY_DP));
        key.setBackground(compact ? compactBackground() : keyBackground(getContext(), function));
        if (!compact) key.setStateListAnimator(pressSink(key));
    }

    /** A pressed full-keypad key moves down {@link #PRESS_DP}, label and all, and springs back on release. */
    static StateListAnimator pressSink(View key) {
        StateListAnimator animator = new StateListAnimator();
        animator.addState(new int[]{android.R.attr.state_pressed},
                ObjectAnimator.ofFloat(key, View.TRANSLATION_Y, PodUi.dp(key.getContext(), PRESS_DP)).setDuration(40));
        animator.addState(new int[]{},
                ObjectAnimator.ofFloat(key, View.TRANSLATION_Y, 0f).setDuration(90));
        return animator;
    }

    /** See-through full-keypad keys: a faint fill and edge at rest (the function keys only an
     *  edge), a brighter fill and cyan edge on hover, a cyan outline for keyboard focus, a cyan wash when pressed. */
    static StateListDrawable keyBackground(Context context, boolean function) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                cap(context, Callout.withAlpha(PodUi.CYAN, 56), PodUi.CYAN, 1));
        states.addState(new int[]{android.R.attr.state_focused},
                cap(context, Callout.withAlpha(PodUi.CYAN, 26), PodUi.CYAN, 2));
        states.addState(new int[]{android.R.attr.state_hovered},
                cap(context, Color.argb(40, 255, 255, 255), Callout.withAlpha(PodUi.CYAN, 150), 1));
        states.addState(new int[]{}, function ? cap(context, Color.TRANSPARENT, Color.argb(30, 255, 255, 255), 1)
                : cap(context, Color.argb(22, 255, 255, 255), Color.argb(40, 255, 255, 255), 1));
        return states;
    }

    private static GradientDrawable cap(Context context, int fill, int edge, int strokeDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setStroke(PodUi.dp(context, strokeDp), edge);
        drawable.setCornerRadius(PodUi.dp(context, RADIUS_DP));
        return drawable;
    }

    /** The compact keypad's keys have no box: a small cyan dot under the key on hover and focus, and a faint
     *  round cyan wash when pressed. */
    private StateListDrawable compactBackground() {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, new HoverDot(Callout.withAlpha(PodUi.CYAN, 46)));
        states.addState(new int[]{android.R.attr.state_focused}, new HoverDot(Callout.withAlpha(PodUi.CYAN, 22)));
        states.addState(new int[]{android.R.attr.state_hovered}, new HoverDot(Color.TRANSPARENT));
        states.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        return states;
    }

    /** A letter's colour: white, cyan under the pointer, pressed or focused. */
    private static ColorStateList hoverCyan() {
        return new ColorStateList(new int[][]{{android.R.attr.state_pressed}, {android.R.attr.state_hovered},
                {android.R.attr.state_focused}, {}}, new int[]{PodUi.CYAN, PodUi.CYAN, PodUi.CYAN, PodUi.TEXT});
    }

    /** The panel both keypads sit on: the see-through glass of the All settings cards. No line across its top
     *  (the fade above already marks where the list ends). */
    private Drawable panel() {
        GradientDrawable glass = new GradientDrawable();
        glass.setCornerRadius(dp(PANEL_RADIUS_DP));
        glass.setColor(GlassSurface.FILL);
        glass.setStroke(dp(1), GlassSurface.EDGE);
        return glass;
    }

    /** A key (or spacer) {@code weight} key-widths wide; full-keypad keys get half a gap on each side. */
    private LinearLayout.LayoutParams keyParams(float weight, boolean key) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(compact ? COMPACT_KEY_DP : KEY_DP), weight);
        if (key && !compact) params.setMargins(dp(GAP_DP / 2f), 0, dp(GAP_DP / 2f), 0);
        return params;
    }

    private LinearLayout.LayoutParams rowParams(boolean gapAbove) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        if (gapAbove) params.topMargin = dp(GAP_DP);
        return params;
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }

    /** The compact keypad's key mark: a small cyan dot at the bottom centre, over an optional round wash. */
    private final class HoverDot extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int wash;

        HoverDot(int wash) { this.wash = wash; }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float cx = b.exactCenterX();
            if (Color.alpha(wash) > 0) {
                paint.setColor(wash);
                canvas.drawCircle(cx, b.exactCenterY(), Math.min(b.width(), b.height()) * 0.44f, paint);
            }
            paint.setColor(PodUi.CYAN);
            canvas.drawCircle(cx, b.bottom - dp(4), dp(2.5f), paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
