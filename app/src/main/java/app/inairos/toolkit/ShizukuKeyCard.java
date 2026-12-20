package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * "Let Toolkit start Shizuku for you": the main page's card for Shizuku's auth key after a first setup, above the
 * sections. Closed it is one row with Set up and ×; open it shows where the installed build keeps its auth token, the
 * key box, and on a Shizuku-Next that allows it a way to go on without a key. It is never needed: everything else works
 * without it. Saving, the no-key link, Skip for now or × ends it for this install of Shizuku.
 */
@android.annotation.SuppressLint("ViewConstructor")  // made in code with its host, never from XML
final class ShizukuKeyCard extends LinearLayout {
    interface Host {
        ShizukuStartSupport startSupport();
        /** No Auth Key can be chosen (a Shizuku-Next that accepts Start and Stop without a token). */
        boolean noKeyOffered();
        /** Saves the pasted key; false when it couldn't be saved. */
        boolean saveKey(String key);
        /** Chooses No Auth Key; false when the installed build doesn't allow it. */
        boolean chooseNoKey();
        void openShizukuApp();
        /** The card is over (saved, no key needed, or skipped). */
        void keyCardFinished(boolean skipped);
    }

    static final String TAG = "main-shizuku-key-card";
    static final String TITLE = "Let Toolkit start Shizuku for you";
    static final String RECOMMENDED = "Recommended", OPTIONAL = "Optional";
    static final String WHAT = "Add Shizuku's auth key once, and Toolkit can start, stop and restart it.";
    static final String SET_UP = "Set up", SKIP = "Skip for now", SAVE = "Save key";
    static final String STORED = "Encrypted and saved locally on this Pod. Not uploaded.";
    static final String NO_KEY = "I turned it off, continue without a key";
    static final String SAVE_FAILED = "Toolkit couldn't save the key. Try again.";
    static final String NO_KEY_FAILED = "This Shizuku build needs its auth key.";
    /** Steps and key box side by side from this width of the card. */
    static final int WIDE_DP = 600;
    /** Narrower than this, "Set up" leaves only its chevron. */
    private static final int WORDS_DP = 380;
    /** Narrower than this, the words get the whole row: no icon or × (Skip for now is inside), and the buttons stack. */
    private static final int TINY_DP = 260;

    private static final String STORE = "shizuku_setup";
    /** Shizuku's first-install time the card is owed for, and the one it was finished for. */
    private static final String OWED_INSTALL = "auth_step_install", DONE_INSTALL = "auth_step_done_install";

    private final Host host;
    private final Copy copy;
    private final TextView setUp, dismiss, openApp, untested, error, why;
    private final LinearLayout toggle, steps, buttons;
    private final KeyColumns body;
    private final View rule, icon;
    private final EditText field;
    private final Button skip, save, noKey;
    private final PodUi.DisclosureChevron chevron;
    private boolean open, words = true, tiny;
    private Boolean saveReady;
    private String stepsShown = "";

    ShizukuKeyCard(Activity activity, Host host, float titleSize, float bodySize) {
        super(activity);
        this.host = host;
        setOrientation(VERTICAL);
        setTag(TAG);
        setBackground(PodUi.pageCard(17, activity));

        LinearLayout header = new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        toggle = new LinearLayout(activity);
        toggle.setTag(TAG + "-toggle");
        toggle.setGravity(Gravity.CENTER_VERTICAL);
        toggle.setMinimumHeight(dp(60));
        toggle.setPadding(dp(12), dp(8), dp(12), dp(8));
        toggle.setBackground(PodUi.interactiveRect(android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT, 17, activity));
        toggle.setClickable(true);
        toggle.setFocusable(true);
        toggle.setDefaultFocusHighlightEnabled(false);
        toggle.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            setOpen(!open);
        });
        icon = new KeyGlyph(activity);
        toggle.addView(icon, new LayoutParams(dp(32), dp(32)));
        copy = new Copy(activity, titleSize, bodySize);
        LayoutParams copyParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        copyParams.setMarginStart(dp(10));
        toggle.addView(copy, copyParams);
        // "Set up" with a down chevron while closed, only the up chevron while open; the whole row is the button.
        setUp = PodUi.readingText(activity, SET_UP, 13, PodUi.CYAN);
        setUp.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setUp.setMaxLines(1);
        setUp.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        chevron = new PodUi.DisclosureChevron(activity);
        chevron.setRestingColor(PodUi.CYAN);
        setUp.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, chevron, null);
        setUp.setDuplicateParentStateEnabled(true);
        LayoutParams setUpParams = new LayoutParams(-2, -2);
        setUpParams.setMarginStart(dp(12));
        toggle.addView(setUp, setUpParams);
        header.addView(toggle, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        dismiss = PodUi.text(activity, "", 13, PodUi.SECONDARY);
        dismiss.setTag(TAG + "-dismiss");
        dismiss.setForeground(new CrossGlyph(activity));
        dismiss.setBackground(PodUi.interactiveRect(android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT, 14, activity));
        dismiss.setContentDescription("Dismiss. You can add the auth key later in Manage Shizuku.");
        dismiss.setAccessibilityDelegate(buttonRole());
        dismiss.setClickable(true);
        dismiss.setFocusable(true);
        dismiss.setDefaultFocusHighlightEnabled(false);
        dismiss.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            end(true);
        });
        LayoutParams dismissParams = new LayoutParams(dp(44), dp(44));
        dismissParams.setMarginEnd(dp(8));
        header.addView(dismiss, dismissParams);
        addView(header, new LayoutParams(-1, -2));

        rule = new View(activity);
        rule.setBackgroundColor(Callout.withAlpha(PodUi.TEXT, 22));
        rule.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(rule, new LayoutParams(-1, Math.max(1, dp(1))));
        body = new KeyColumns(activity);
        body.setTag(TAG + "-body");
        addView(body, new LayoutParams(-1, -2));

        steps = new LinearLayout(activity);
        steps.setOrientation(VERTICAL);
        steps.setTag(TAG + "-steps");
        body.left.addView(steps, new LayoutParams(-1, -2));
        openApp = PodUi.textLink(activity, ShizukuApp.open(), ShizukuApp.open());
        openApp.setTag(TAG + "-open-app");
        openApp.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            host.openShizukuApp();
        });
        LayoutParams openParams = new LayoutParams(-2, dp(40));
        openParams.topMargin = dp(6);
        openParams.setMarginStart(-openApp.getPaddingStart());  // its words start on the steps' left edge
        body.left.addView(openApp, openParams);
        untested = PodUi.readingText(activity, ShizukuStartSupport.UNTESTED, 12, PodUi.SECONDARY);
        untested.setTag(TAG + "-untested");
        body.left.addView(untested, below(2));

        field = new EditText(activity);
        field.setTag(TAG + "-field");
        field.setSingleLine(true);
        field.setHint("Paste Auth token");
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(15));
        field.setTextColor(PodUi.TEXT);
        field.setHintTextColor(PodUi.SECONDARY);
        field.setIncludeFontPadding(false);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        field.setPadding(dp(12), 0, dp(12), 0);
        field.setBackground(GlassSurface.field(activity, 12));
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        CredentialDisplay.privateEntry(field);
        SecretField secret = new SecretField(field);
        secret.protectWith(activity.getWindow());
        body.right.addView(secret, new LayoutParams(-1, dp(48)));
        body.right.addView(PodUi.readingText(activity, STORED, 12, PodUi.SECONDARY), below(6));
        error = PodUi.readingText(activity, "", 12.5f, PodUi.WARNING);
        error.setTag(TAG + "-error");
        error.setVisibility(GONE);
        error.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        body.right.addView(error, below(6));
        buttons = new LinearLayout(activity);
        skip = PodUi.button(activity, SKIP, false);
        skip.setTag(TAG + "-skip");
        skip.setTextColor(PodUi.CYAN);
        skip.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL, ShizukuControlsView.BUTTON_BORDER, 13, activity));
        skip.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            end(true);
        });
        save = PodUi.button(activity, SAVE, true);
        save.setTag(TAG + "-save");
        save.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            saveKey();
        });
        buttons.addView(skip);
        buttons.addView(save);
        layButtons();
        body.right.addView(buttons, below(10));
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE || !save.isEnabled()) return false;
            saveKey();
            return true;
        });
        field.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable value) { updateSave(); }
        });
        // Shizuku-Next's own switch: on unless the user turned it off there.
        why = PodUi.readingText(activity, "", 12, PodUi.SECONDARY);
        why.setTag(TAG + "-why");
        SpannableStringBuilder text = new SpannableStringBuilder(ShizukuControlsView.AUTH_REQUIRED);
        text.setSpan(new ForegroundColorSpan(PodUi.TEXT), 0, ShizukuControlsView.REQUIRE_TOKEN.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        why.setText(text);
        body.right.addView(why, below(14));
        noKey = PodUi.button(activity, NO_KEY, false);
        noKey.setTag(TAG + "-no-key");
        noKey.setTextColor(PodUi.CYAN);
        noKey.setBackground(null);
        noKey.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        noKey.setMinWidth(0);
        noKey.setMinimumWidth(0);
        noKey.setPadding(0, 0, 0, 0);  // its words start on the box's left edge
        noKey.setOnClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            if (host.chooseNoKey()) end(false);
            else fail(NO_KEY_FAILED);
        });
        PodUi.linkHover(noKey);
        LayoutParams noKeyParams = new LayoutParams(-2, -2);
        noKeyParams.topMargin = dp(4);
        noKeyParams.bottomMargin = -dp(8);  // the link's own touch room is part of the card's bottom edge
        noKey.setMinHeight(dp(40));
        noKey.setMinimumHeight(dp(40));
        body.right.addView(noKey, noKeyParams);
        updateSave();
        setOpen(false);
        render();
    }

    /** Follows the installed build: its name, where its token is, and whether it can do without one. */
    void render() {
        ShizukuStartSupport support = host.startSupport();
        boolean custom = support == null || support.build == null || support.custom();
        copy.set(custom ? OPTIONAL : RECOMMENDED, custom ? PodUi.SECONDARY : PodUi.SUCCESS,
                open ? "Copy the auth key from " + ShizukuApp.theApp() + " once." : WHAT, open);
        toggle.setContentDescription(TITLE + ", " + (custom ? OPTIONAL : RECOMMENDED) + ". "
                + (open ? "Hide the steps" : WHAT + " " + SET_UP));
        String label = ShizukuApp.open();
        if (!label.contentEquals(openApp.getText())) {
            openApp.setText(label);
            openApp.setContentDescription(label);
        }
        List<String> all = NumberedSteps.parse(ShizukuStartSupport.steps(support == null ? null : support.build));
        showSteps(all.get(0), all.get(1), "Paste it here and tap **" + SAVE + "**.");
        untested.setVisibility(custom ? VISIBLE : GONE);
        boolean offered = host.noKeyOffered();
        why.setVisibility(offered ? VISIBLE : GONE);
        noKey.setVisibility(offered ? VISIBLE : GONE);
    }

    private void showSteps(String... lines) {
        String key = String.join("\n", lines);
        if (key.equals(stepsShown)) return;
        stepsShown = key;
        steps.removeAllViews();
        for (int i = 0; i < lines.length; i++) {
            LinearLayout row = new LinearLayout(getContext());
            TextView number = PodUi.readingText(getContext(), (i + 1) + ".", 13, PodUi.SECONDARY);
            number.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            row.addView(number, new LayoutParams(dp(20), -2));
            TextView text = PodUi.readingText(getContext(), "", 13, PodUi.TEXT);
            text.setText(NumberedSteps.styled(lines[i]));
            text.setContentDescription("Step " + (i + 1) + ": " + NumberedSteps.plain(lines[i]));
            row.addView(text, new LayoutParams(0, -2, 1f));
            steps.addView(row, below(i == 0 ? 0 : 6));
        }
    }

    boolean isOpen() { return open; }

    void setOpen(boolean value) {
        open = value;
        rule.setVisibility(open ? VISIBLE : GONE);
        body.setVisibility(open ? VISIBLE : GONE);
        showDismiss();
        chevron.setExpanded(open);
        showSetUp();
        // Closed, × follows; open, the chevron sits where the other rows end.
        toggle.setPadding(dp(12), dp(8), open ? dp(20) : dp(12), dp(8));
        if (!open) hideKeyboard();
        render();
    }

    private void showDismiss() { dismiss.setVisibility(open || tiny ? GONE : VISIBLE); }

    private void layButtons() {
        buttons.setOrientation(tiny ? VERTICAL : HORIZONTAL);
        skip.setLayoutParams(tiny ? new LayoutParams(-1, dp(44)) : new LayoutParams(0, dp(44), 1f));
        LayoutParams second = tiny ? new LayoutParams(-1, dp(44)) : new LayoutParams(0, dp(44), 1f);
        if (tiny) second.topMargin = dp(8);
        else second.setMarginStart(dp(12));
        save.setLayoutParams(second);
    }

    private void showSetUp() {
        boolean label = words && !open;
        setUp.setText(label ? SET_UP : "");
        setUp.setCompoundDrawablePadding(label ? dp(6) : 0);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            int width = MeasureSpec.getSize(widthSpec);
            boolean label = width >= dp(WORDS_DP);
            boolean small = width < dp(TINY_DP);
            if (label != words) {
                words = label;
                showSetUp();
            }
            if (small != tiny) {
                tiny = small;
                icon.setVisibility(tiny ? GONE : VISIBLE);
                showDismiss();
                layButtons();
            }
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    /** A rebuilt main page keeps the card open with what was pasted; the key itself is never written to saved state. */
    void adopt(ShizukuKeyCard previous) {
        if (previous == null) return;
        field.setText(previous.field.getText());
        previous.field.setText("");
        setOpen(previous.open);
    }

    private void saveKey() {
        String key = field.getText().toString().trim();
        if (key.isEmpty()) return;
        if (host.saveKey(key)) end(false);
        else fail(SAVE_FAILED);
    }

    private void fail(String message) {
        error.setText(message);
        error.setVisibility(VISIBLE);
    }

    private void end(boolean skipped) {
        field.setText("");
        hideKeyboard();
        finish(getContext());
        host.keyCardFinished(skipped);
    }

    private void hideKeyboard() {
        android.view.inputmethod.InputMethodManager keyboard =
                getContext().getSystemService(android.view.inputmethod.InputMethodManager.class);
        if (keyboard != null && field.getWindowToken() != null)
            keyboard.hideSoftInputFromWindow(field.getWindowToken(), 0);
        field.clearFocus();
    }

    /** Save key is the filled main action once a key is pasted; before that a plain disabled button (readable text). */
    private void updateSave() {
        boolean ready = field.getText().toString().trim().length() > 0;
        if (saveReady == null || saveReady != ready) {
            saveReady = ready;
            save.setEnabled(ready);
            save.setTextColor(ready ? PodUi.BG : PodUi.DISABLED_TEXT);
            save.setBackground(ready ? ShizukuControlsView.filledButton(PodUi.VIOLET, 13, getContext())
                    : PodUi.interactiveRect(PodUi.CONTROL_FILL, PodUi.CONTROL_BORDER, 13, getContext()));
        }
        if (error.getVisibility() == VISIBLE) error.setVisibility(GONE);
    }

    private LayoutParams below(int topDp) {
        LayoutParams params = new LayoutParams(-1, -2);
        params.topMargin = dp(topDp);
        return params;
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }

    static AccessibilityDelegate buttonRole() {
        return new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.setClassName(Button.class.getName());
            }
        };
    }

    // ---- when the card shows ---------------------------------------------------------------------------------------
    /**
     * The card is owed for this install of Shizuku: noted while the setup guide shows a first setup (Shizuku not
     * running, never run here), so it can follow once Shizuku is connected. Device-only.
     */
    static void note(Context context, long installTime) {
        if (installTime <= 0) return;
        SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        if (store.getLong(OWED_INSTALL, 0L) != installTime && store.getLong(DONE_INSTALL, 0L) != installTime)
            store.edit().putLong(OWED_INSTALL, installTime).apply();
    }

    /** The card is owed for the installed Shizuku and wasn't finished (saved, no key needed, skipped or not needed). */
    static boolean owed(Context context) {
        SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        long owed = store.getLong(OWED_INSTALL, 0L);
        return ShizukuSetupSteps.keyCardOwed(owed, store.getLong(DONE_INSTALL, 0L),
                owed > 0 ? ShizukuSetupGuide.shizukuInstallTime(context) : 0L);
    }

    /** The card is finished for the installed Shizuku; it doesn't come back for this install. */
    static void finish(Context context) {
        SharedPreferences store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        long owed = store.getLong(OWED_INSTALL, 0L);
        if (owed > 0 && store.getLong(DONE_INSTALL, 0L) != owed) store.edit().putLong(DONE_INSTALL, owed).apply();
    }

    // ---- parts -----------------------------------------------------------------------------------------------------
    /** Title with its tag behind it while both fit on one line; in a narrower card the tag leads the second line. */
    private static final class Copy extends LinearLayout {
        private final TextView title, detail;
        private String tag = "", line = "";
        private int tagColor;
        private boolean tagBelow, open;

        Copy(Context context, float titleSize, float bodySize) {
            super(context);
            setOrientation(VERTICAL);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);  // the row reads it all
            title = PodUi.text(context, "", titleSize, PodUi.TEXT);
            title.setTag(TAG + "-title");
            title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            addView(title, new LayoutParams(-1, -2));
            detail = PodUi.text(context, "", bodySize, PodUi.SECONDARY);
            detail.setTag(TAG + "-detail");
            detail.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LayoutParams params = new LayoutParams(-1, -2);
            params.topMargin = PodUi.dp(context, 2);
            addView(detail, params);
        }

        void set(String tag, int color, String line, boolean open) {
            if (tag.equals(this.tag) && line.equals(this.line) && open == this.open && color == tagColor) return;
            this.tag = tag;
            this.line = line;
            this.open = open;
            tagColor = color;
            show(tagBelow);
        }

        private void show(boolean below) {
            tagBelow = below;
            SpannableStringBuilder first = new SpannableStringBuilder(TITLE);
            if (!below) {
                first.append("\u2002").append(tag.replace(' ', '\u00a0'));
                int from = first.length() - tag.length();
                first.setSpan(new AbsoluteSizeSpan(Math.round(detail.getTextSize())), from, first.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                first.setSpan(new ForegroundColorSpan(tagColor), from, first.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                first.setSpan(new android.text.style.TypefaceSpan(Typeface.DEFAULT), from, first.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            title.setText(first);
            SpannableStringBuilder second = new SpannableStringBuilder();
            if (below) {
                second.append(tag);
                second.setSpan(new ForegroundColorSpan(tagColor), 0, second.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                second.append(" · ");
            }
            detail.setText(second.append(line));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED && width > 0) {
                float gap = title.getPaint().measureText("\u2002");
                float both = title.getPaint().measureText(TITLE) + gap + detail.getPaint().measureText(tag);
                boolean below = both > width;
                if (below != tagBelow) show(below);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** Steps beside the key box when there is room, above it otherwise. */
    private static final class KeyColumns extends LinearLayout {
        final LinearLayout left, right;
        private Boolean wide;

        KeyColumns(Context context) {
            super(context);
            left = new LinearLayout(context);
            left.setOrientation(VERTICAL);
            right = new LinearLayout(context);
            right.setOrientation(VERTICAL);
            addView(left, new LayoutParams(-1, -2));
            addView(right, new LayoutParams(-1, -2));
            arrange(false);
        }

        private void arrange(boolean value) {
            if (wide != null && wide == value) return;
            wide = value;
            Context context = getContext();
            setOrientation(value ? HORIZONTAL : VERTICAL);
            // Side by side, the steps line up with the title; stacked, both use the card's own edge.
            setPadding(PodUi.dp(context, value ? 54 : 16), PodUi.dp(context, 14), PodUi.dp(context, 16),
                    PodUi.dp(context, 16));
            left.setLayoutParams(value ? new LayoutParams(0, -2, 1f) : new LayoutParams(-1, -2));
            LayoutParams second = value ? new LayoutParams(0, -2, 1f) : new LayoutParams(-1, -2);
            if (value) second.setMarginStart(PodUi.dp(context, 32));
            else second.topMargin = PodUi.dp(context, 8);
            right.setLayoutParams(second);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED)
                arrange(MeasureSpec.getSize(widthSpec) >= PodUi.dp(getContext(), WIDE_DP));
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    /** A key in the main page icons' line style: 32-unit coordinates centred in the view. */
    private static final class KeyGlyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shaft = new Path();

        KeyGlyph(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            paint.setColor(PodUi.BLUE);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            shaft.moveTo(-.8f, .8f);
            shaft.lineTo(8.5f, -8.5f);
            shaft.moveTo(4.8f, -4.8f);
            shaft.lineTo(8.3f, -1.3f);
            shaft.moveTo(1.8f, -1.8f);
            shaft.lineTo(4.2f, .6f);
        }

        @Override protected void onDraw(Canvas canvas) {
            int saved = canvas.save();
            canvas.translate(getWidth() / 2f, getHeight() / 2f);
            float scale = PodUi.scale(getContext());
            canvas.scale(scale, scale);
            canvas.drawCircle(-4.2f, 4.2f, 4.8f, paint);
            canvas.drawPath(shaft, paint);
            canvas.restoreToCount(saved);
        }
    }

    /** The grey × that closes the card for good; white while it is pointed at. */
    private static final class CrossGlyph extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;

        CrossGlyph(Context context) {
            unit = PodUi.scale(context);
            paint.setStrokeWidth(1.7f * unit);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(PodUi.SECONDARY);
        }

        @Override public boolean isStateful() { return true; }

        @Override protected boolean onStateChange(int[] state) {
            boolean active = false;
            for (int value : state) if (value == android.R.attr.state_pressed || value == android.R.attr.state_hovered
                    || value == android.R.attr.state_focused) active = true;
            int color = active ? PodUi.TEXT : PodUi.SECONDARY;
            if (color == paint.getColor()) return false;
            paint.setColor(color);
            invalidateSelf();
            return true;
        }

        @Override public void draw(Canvas canvas) {
            float x = getBounds().exactCenterX(), y = getBounds().exactCenterY(), half = 4.8f * unit;
            canvas.drawLine(x - half, y - half, x + half, y + half, paint);
            canvas.drawLine(x + half, y - half, x - half, y + half, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }
}
