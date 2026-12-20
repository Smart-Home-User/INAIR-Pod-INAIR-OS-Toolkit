package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Space;
import android.widget.TextView;

/**
 * A wait as a time chip: muted with the step's built-in time ("1.5 s") until a wait is set. Tapping it
 * opens an editor under its row, with Default and Done, a slider with 1-second steps up to 1 minute on its left half
 * and 15-second steps from 1 to 10 minutes on its right, and a line saying what the built-in timing is. Default and
 * Done close the editor. The owner adds {@link #chip} to the row and {@link #editor} under it.
 * Two boxes, minutes and seconds, labelled min and sec. Tapping one selects it (blue) and Android's
 * number pad opens; typing replaces that box's two digits, and two digits in minutes move on to seconds. Seconds over 59
 * become 59; over 10:00 shows "Up to 10:00" and isn't kept. The pad's Done is Done. The chip shows the set time with no
 * "+": since 939 a set wait replaces the built-in time (which stays the shortest wait) instead of adding to it.
 */
final class WaitControl {
    interface Listener {
        /** {@code closed}: Default or Done closed the editor (the owner may rebuild); otherwise a live change. */
        void onWait(int seconds, boolean closed);
    }

    interface OpenListener {
        void onOpenChanged(WaitControl control, boolean open);
    }

    static final String FIELD_LABEL = "Wait", MINUTES_LABEL = "min", SECONDS_LABEL = "sec", TOO_LONG = "Up to 10:00";
    private static final int CHIP_TEXT_OPEN = Color.rgb(11, 13, 18);

    final Button chip;
    final LinearLayout editor;
    /** The minutes and seconds boxes: digits only, so Android shows its number pad. */
    final EditText minutes, seconds;
    final SeekBar slider;
    final TextView error, builtIn;
    final Button none, done;
    private TextView minutesCaption, secondsCaption;
    private final Context context;
    private final String name, builtInChip;
    private final Listener listener;
    private final OpenListener openListener;
    private int value, offsetDp;
    /** The time when the editor opened; Done turns blue (like the top-bar Save) once it differs. */
    private int openedValue;
    private boolean open, syncing;

    /**
     * {@code builtInChip}: the step's own timing on the chip while no wait is set ("1.5 s"; null shows Default).
     * {@code builtInText}: what the wait counts from and its shortest time, shown in the editor.
     */
    WaitControl(Context context, String name, int initialSeconds, String builtInChip, String builtInText,
            Listener listener, OpenListener openListener) {
        this.context = context;
        this.name = name;
        this.builtInChip = builtInChip;
        this.listener = listener;
        this.openListener = openListener;
        this.value = AutomationWait.valid(initialSeconds) ? initialSeconds : AutomationWait.NONE;

        chip = PodUi.button(context, "", false);
        chip.setAllCaps(false);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(context));
        chip.setFontFeatureSettings("tnum");
        chip.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        chip.setMinHeight(dp(48));
        chip.setMinimumHeight(dp(48));
        chip.setMinWidth(dp(48));
        chip.setMinimumWidth(dp(48));
        chip.setGravity(Gravity.CENTER);
        chip.setOnClickListener(view -> setOpen(!open));

        editor = new LinearLayout(context);
        editor.setOrientation(LinearLayout.VERTICAL);
        editor.setBackground(GlassSurface.panel(context, 12));
        editor.setPadding(dp(12), dp(8), dp(12), dp(6));
        editor.setVisibility(View.GONE);

        // Top: "Wait", the minutes and seconds boxes, then Default and Done.
        LinearLayout top = new LinearLayout(context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = PodUi.readingText(context, FIELD_LABEL, 13, PodUi.SECONDARY);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(label, new LinearLayout.LayoutParams(-2, -2));
        minutes = box(MINUTES_LABEL);
        seconds = box(SECONDS_LABEL);
        LinearLayout.LayoutParams timeParams = new LinearLayout.LayoutParams(-2, -2);
        timeParams.setMarginStart(dp(12));
        top.addView(column(minutes, MINUTES_LABEL), timeParams);
        TextView colon = PodUi.text(context, ":", 22, PodUi.TEXT);
        colon.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        colon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        colon.setPadding(dp(6), 0, dp(6), dp(18));  // level with the digits, above the min/sec labels
        top.addView(colon, new LinearLayout.LayoutParams(-2, -2));
        top.addView(column(seconds, SECONDS_LABEL), new LinearLayout.LayoutParams(-2, -2));
        top.addView(new Space(context), new LinearLayout.LayoutParams(0, 1, 1f));
        none = PodUi.button(context, AutomationWait.DEFAULT_LABEL, false);
        none.setAllCaps(false);
        none.setBackground(PodUi.interactiveRect(Color.TRANSPARENT, Color.TRANSPARENT, 8, context));
        none.setTextColor(PodUi.iconFeedbackTint(PodUi.SECONDARY));
        none.setMinHeight(dp(48));
        none.setMinWidth(dp(48));
        none.setPadding(dp(12), 0, dp(12), 0);
        none.setContentDescription(name + ": " + AutomationWait.DEFAULT_LABEL);
        none.setOnClickListener(view -> {
            apply(AutomationWait.NONE, false);
            close(true);
        });
        top.addView(none, new LinearLayout.LayoutParams(-2, -2));
        done = PodUi.button(context, "Done", false);
        done.setAllCaps(false);
        done.setBackground(new InsetDrawable(GlassSurface.control(context, 9), 0, dp(6), 0, dp(6)));
        done.setMinHeight(dp(48));
        done.setMinWidth(dp(64));
        done.setPadding(dp(16), 0, dp(16), 0);
        done.setOnClickListener(view -> finish());
        LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(-2, -2);
        doneParams.setMarginStart(dp(4));
        top.addView(done, doneParams);
        editor.addView(top, new LinearLayout.LayoutParams(-1, -2));

        minutes.setImeOptions(EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_FULLSCREEN
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        seconds.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_FULLSCREEN
                | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        minutes.setOnEditorActionListener((view, action, event) -> {
            seconds.requestFocus();
            return true;
        });
        seconds.setOnEditorActionListener((view, action, event) -> {
            finish();
            return true;
        });
        watch(minutes, true);
        watch(seconds, false);

        error = PodUi.readingText(context, "", 12, PodUi.WARNING);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        editor.addView(error, new LinearLayout.LayoutParams(-1, -2));

        slider = new SeekBar(context);
        slider.setMax(AutomationWait.SLIDER_STEPS);
        slider.setKeyProgressIncrement(1);
        slider.setMinimumHeight(dp(48));
        slider.setPadding(dp(14), 0, dp(14), 0);
        slider.setProgressTintList(ColorStateList.valueOf(PodUi.ACTIVE));
        slider.setThumbTintList(ColorStateList.valueOf(PodUi.ACTIVE));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(70, 255, 255, 255)));
        slider.setContentDescription(name);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser || syncing) return;
                apply(AutomationWait.sliderSeconds(progress), true);
                syncBoxes();
                listener.onWait(value, false);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        editor.addView(slider, new LinearLayout.LayoutParams(-1, dp(48)));
        PodUi.hoverSelf(slider);  // Hover
        Scale scale = new Scale(context);
        scale.setPadding(dp(14), 0, dp(14), 0);
        editor.addView(scale, new LinearLayout.LayoutParams(-1, dp(20)));
        builtIn = PodUi.readingText(context, builtInText == null ? "" : builtInText, 12, PodUi.SECONDARY);
        builtIn.setPadding(0, dp(6), 0, dp(2));
        builtIn.setVisibility(builtInText == null || builtInText.isEmpty() ? View.GONE : View.VISIBLE);
        editor.addView(builtIn, new LinearLayout.LayoutParams(-1, -2));
        syncBoxes();
        refresh();
    }

    int seconds() {
        return value;
    }

    boolean isOpen() {
        return open;
    }

    /**
     * Moves the chip's text the way a raised condition row moves its label (PodUi.Selector.useInlineValue's offset),
     * keeping the 48 dp target.
     */
    void setVerticalOffset(int offset) {
        offsetDp = offset;
        refresh();
    }

    /**
     * Test tags: the chip's {@code tag}, and tag + "-editor", "-min", "-sec", "-slider", "-none", "-done", "-error"
     * and "-builtin".
     */
    void setTags(String tag) {
        chip.setTag(tag);
        editor.setTag(tag + "-editor");
        minutes.setTag(tag + "-min");
        seconds.setTag(tag + "-sec");
        slider.setTag(tag + "-slider");
        none.setTag(tag + "-none");
        done.setTag(tag + "-done");
        error.setTag(tag + "-error");
        builtIn.setTag(tag + "-builtin");
    }

    void setOpen(boolean value) {
        if (open == value) return;
        if (!value && tooLong()) return;  // An over-10:00 time keeps the editor open with its message.
        open = value;
        editor.setVisibility(value ? View.VISIBLE : View.GONE);
        if (value) openedValue = this.value;
        else hideKeyboard();
        syncBoxes();
        refresh();
        if (openListener != null) openListener.onOpenChanged(this, value);
    }

    /** Closes without a message (another wait opened, or the editor is being rebuilt); an over-10:00 time is dropped. */
    void dismiss() {
        if (!open) return;
        open = false;
        editor.setVisibility(View.GONE);
        hideKeyboard();
        syncBoxes();
        refresh();
        if (openListener != null) openListener.onOpenChanged(this, false);
    }

    /** Done (the button or the number pad's Done): an over-10:00 time keeps the editor open with its message. */
    private void finish() {
        if (!tooLong()) close(true);
    }

    private void close(boolean notify) {
        open = false;
        editor.setVisibility(View.GONE);
        hideKeyboard();
        syncBoxes();
        refresh();
        if (openListener != null) openListener.onOpenChanged(this, false);
        if (notify) listener.onWait(value, true);
    }

    /** The boxes' time in seconds (empty boxes count as 0); over 10:00 when they read more. */
    static int secondsOf(String minutesText, String secondsText) {
        return number(minutesText) * 60 + Math.min(59, number(secondsText));
    }

    /** Two digits per box ("05"). */
    static String twoDigits(int number) {
        return number < 10 ? "0" + Math.max(0, number) : String.valueOf(number);
    }

    private static int number(String text) {
        if (text == null || text.isEmpty()) return 0;
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException notDigits) {
            return 0;
        }
    }

    private boolean tooLong() {
        if (minutes == null || seconds == null) return false;  // still building the boxes
        return secondsOf(minutes.getText().toString(), seconds.getText().toString()) > AutomationWait.MAX_SECONDS;
    }

    private EditText box(String unit) {
        EditText box = new EditText(context);
        box.setSingleLine(true);
        box.setInputType(InputType.TYPE_CLASS_NUMBER);
        box.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        box.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        box.setSelectAllOnFocus(true);
        box.setGravity(Gravity.CENTER);
        box.setTextSize(TypedValue.COMPLEX_UNIT_PX, dp(22));
        box.setFontFeatureSettings("tnum");
        box.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        box.setIncludeFontPadding(false);
        box.setPadding(dp(8), dp(6), dp(8), dp(6));
        box.setMinWidth(dp(56));
        box.setMinimumWidth(dp(56));
        box.setMinHeight(dp(48));
        box.setMinimumHeight(dp(48));
        box.setContentDescription(name + ", " + (unit.equals(MINUTES_LABEL) ? "minutes" : "seconds"));
        box.setOnFocusChangeListener((view, focused) -> {
            if (!focused) {
                // Back to two digits once you leave a box ("5" reads "05").
                syncing = true;
                box.setText(twoDigits(number(box.getText().toString())));
                syncing = false;
            }
            styleBox(box);
        });
        styleBox(box);
        return box;
    }

    private LinearLayout column(EditText box, String unit) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.addView(box, new LinearLayout.LayoutParams(-2, -2));
        TextView caption = PodUi.text(context, unit, 12, PodUi.SECONDARY);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        caption.setPadding(0, dp(3), 0, 0);
        column.addView(caption, new LinearLayout.LayoutParams(-2, -2));
        if (unit.equals(MINUTES_LABEL)) minutesCaption = caption;
        else secondsCaption = caption;
        styleBox(box);
        return column;
    }

    /** The selected box is blue; the others are quiet. Over 10:00 shows in amber. */
    private void styleBox(EditText box) {
        boolean selected = box.hasFocus() && open;
        boolean over = tooLong();
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(8));
        // An unselected box is the see-through field fill (it was a dark box, darker than its panel).
        shape.setColor(selected ? Color.argb(38, 101, 230, 255) : PodUi.GLASS_CONTROL_FILL);
        shape.setStroke(Math.max(1, dp(selected ? 2 : 1)),
                selected ? PodUi.ACTIVE : Color.argb(60, 255, 255, 255));
        // An unselected box shows the hover edge under the pointer.
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        if (!selected) states.addState(new int[]{android.R.attr.state_hovered},
                PodUi.roundRect(PodUi.HOVER_FILL, PodUi.HOVER_EDGE, 8, context, 1));
        states.addState(new int[]{}, shape);
        box.setBackground(states);
        box.setTextColor(over ? PodUi.WARNING : selected ? PodUi.ACTIVE : PodUi.TEXT);
        TextView caption = box == minutes ? minutesCaption : box == seconds ? secondsCaption : null;
        if (caption != null) caption.setTextColor(selected ? PodUi.ACTIVE : PodUi.SECONDARY);
    }

    private void watch(EditText box, boolean isMinutes) {
        box.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (syncing) return;
                if (!isMinutes && number(text.toString()) > 59) {
                    syncing = true;
                    box.setText(twoDigits(59));
                    box.setSelection(2);
                    syncing = false;
                }
                typed();
                // Two digits of minutes: on to seconds, as on a timer.
                if (isMinutes && box.hasFocus() && text.length() == 2) seconds.requestFocus();
            }
        });
    }

    private void typed() {
        int total = secondsOf(minutes.getText().toString(), seconds.getText().toString());
        boolean over = total > AutomationWait.MAX_SECONDS;
        error.setText(TOO_LONG);
        error.setVisibility(over ? View.VISIBLE : View.GONE);
        styleBox(minutes);
        styleBox(seconds);
        if (over) return;  // Shown in amber with "Up to 10:00"; the wait keeps its last good value.
        boolean changed = total != value;
        apply(total, false);
        if (changed) listener.onWait(value, false);
    }

    private void apply(int seconds, boolean fromSlider) {
        value = Math.max(0, Math.min(AutomationWait.MAX_SECONDS, seconds));
        refresh();
        if (!fromSlider) {
            syncing = true;
            slider.setProgress(AutomationWait.sliderPosition(value));
            syncing = false;
        }
    }

    /** The boxes show the kept time (after opening, the slider, Default or closing). */
    private void syncBoxes() {
        syncing = true;
        minutes.setText(twoDigits(value / 60));
        seconds.setText(twoDigits(value % 60));
        syncing = false;
        error.setVisibility(View.GONE);
        styleBox(minutes);
        styleBox(seconds);
    }

    private void hideKeyboard() {
        InputMethodManager input = context.getSystemService(InputMethodManager.class);
        if (input != null) input.hideSoftInputFromWindow(editor.getWindowToken(), 0);
        minutes.clearFocus();
        seconds.clearFocus();
    }

    private void refresh() {
        boolean set = value > 0;
        chip.setText(set ? AutomationWait.clock(value) : builtInChip != null ? builtInChip : AutomationWait.chip(0));
        int fill = open ? PodUi.CYAN : set ? Color.argb(26, 101, 230, 255) : Color.argb(13, 255, 255, 255);
        int edge = open ? PodUi.CYAN : set ? Color.argb(90, 101, 230, 255) : Color.argb(41, 255, 255, 255);
        int inset = Math.max(8, Math.abs(offsetDp));
        int top = dp(inset + offsetDp), bottom = dp(inset - offsetDp);
        chip.setBackground(new InsetDrawable(PodUi.interactiveRect(fill, edge, 10, context), 0, top, 0, bottom));
        chip.setPadding(dp(12), top, dp(12), bottom);
        chip.setTextColor(open ? CHIP_TEXT_OPEN : set ? PodUi.CYAN : PodUi.SECONDARY);
        String spoken = AutomationWait.spoken(value);
        String now = set ? spoken : builtInChip != null ? builtInChip + " built in" : spoken;
        chip.setContentDescription(name + ", " + now + (open ? ", editing" : ". Change"));
        if (!syncing && slider.getProgress() != AutomationWait.sliderPosition(value)) {
            syncing = true;
            slider.setProgress(AutomationWait.sliderPosition(value));
            syncing = false;
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) slider.setStateDescription(spoken);
        styleDone();
    }

    /** Whether Done shows as the blue primary button: the time differs from when the editor opened. */
    boolean doneHighlighted() {
        return open && value != openedValue;
    }

    /** Done looks like the top-bar Save (blue, white text) once the time changed; quiet glass otherwise. */
    private void styleDone() {
        boolean changed = doneHighlighted();
        done.setBackground(new InsetDrawable(changed
                ? PodUi.interactiveRect(PodUi.PRIMARY_FILL, PodUi.BLUE, 18, context)
                : GlassSurface.control(context, 9), 0, dp(6), 0, dp(6)));
        done.setTextColor(changed ? Color.WHITE : PodUi.TEXT);
    }

    private int dp(float value) {
        return PodUi.dp(context, value);
    }

    /** The slider's marks under its track: Default, 30 s, 1 min, 5 min, 10 min (the first minute fills the left half). */
    @android.annotation.SuppressLint("ViewConstructor")
    private static final class Scale extends View {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);

        Scale(Context context) {
            super(context);
            ink.setColor(PodUi.SECONDARY);
            ink.setTextSize(12f * PodUi.scale(context));
            ink.setFontFeatureSettings("tnum");
            tick.setColor(Color.argb(80, 255, 255, 255));
            tick.setStrokeWidth(Math.max(1f, PodUi.scale(context)));
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float left = getPaddingLeft(), width = getWidth() - getPaddingLeft() - getPaddingRight();
            float baseline = getHeight() - ink.descent() - 1;
            for (int i = 0; i < AutomationWait.SCALE_SECONDS.length; i++) {
                float x = left + width * AutomationWait.sliderFraction(AutomationWait.SCALE_SECONDS[i]);
                canvas.drawLine(x, 0, x, PodUi.scale(getContext()) * 3, tick);
                String label = AutomationWait.SCALE_LABELS[i];
                ink.setTextAlign(i == 0 ? Paint.Align.LEFT
                        : i == AutomationWait.SCALE_SECONDS.length - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                float textX = i == 0 ? Math.max(0, x - PodUi.scale(getContext()) * 4)
                        : i == AutomationWait.SCALE_SECONDS.length - 1 ? Math.min(getWidth(), x + PodUi.scale(getContext()) * 4) : x;
                canvas.drawText(label, textX, baseline, ink);
            }
        }
    }
}
