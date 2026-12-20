package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * Presentation-only Pod Settings form for Widget Deck's gear page. It performs no OS calls, storage,
 * launches, timers or permission work; every effect is reported through {@link Actions}.
 */
final class PodSettingsPanel extends LinearLayout {
    interface Actions {
        void brightness(int percent);
        /** group: 0 debugging, 1 utilities, 2 remote. */
        void keepAwake(int group, boolean enabled);
        void openDebugging();
        void openAccess();
        /** Turn Android's Low Power Standby the other way. */
        void lowPowerStandby();
    }

    private static final int MAX_CONTENT_DP = 560;
    private final Actions actions;
    private final TextView value, status;
    private final Button resetBrightness;
    private final SeekBar slider;
    private final CheckBox[] awake = new CheckBox[3];
    private final CheckBox standby;
    private boolean binding, tracking;
    private boolean brightnessGestureCancelled;
    private PodSettingsState lastObservedState=PodSettingsState.initial();

    PodSettingsPanel(Context context, PodSettingsState state, Actions actions) {
        super(context);
        this.actions = actions;
        setOrientation(VERTICAL);
        ToolkitScrollView scroll = new ToolkitScrollView(context);
        scroll.setFillViewport(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);

        Column column = new Column(context);
        column.setOrientation(VERTICAL);
        int pad = PodUi.dp(context, 16);
        column.setPadding(pad, pad, pad, pad);

        // Brightness: label and live value on one line, then the slider and polite status.
        LinearLayout heading = new LinearLayout(context);
        heading.setOrientation(HORIZONTAL);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = PodUi.readingText(context, PodSettingsLayout.LABEL_BRIGHTNESS, 14, PodUi.TEXT);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(label, true);
        heading.addView(label, new LayoutParams(-2, -2));
        value = PodUi.readingText(context, "--", 14, PodUi.TEXT);
        value.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams valueParams = new LayoutParams(-2, -2);
        valueParams.setMarginStart(PodUi.dp(context, 10));
        heading.addView(value, valueParams);
        heading.addView(new View(context), new LayoutParams(0, 1, 1));
        resetBrightness=PodUi.pageButton(context,"Reset "+PodBrightnessPolicy.RESET_PERCENT+"%",false);
        resetBrightness.setTextSize(TypedValue.COMPLEX_UNIT_PX,12f*PodUi.scale(context));
        resetBrightness.setMinWidth(0);resetBrightness.setMinimumWidth(0);
        resetBrightness.setMinHeight(PodUi.dp(context,36));resetBrightness.setMinimumHeight(PodUi.dp(context,36));
        resetBrightness.setPadding(PodUi.dp(context,10),PodUi.dp(context,4),PodUi.dp(context,10),PodUi.dp(context,4));
        resetBrightness.setContentDescription("Reset Pod brightness to "+PodBrightnessPolicy.RESET_PERCENT+" percent");
        resetBrightness.setOnClickListener(v->{
            if(!binding&&brightnessInteractionActive()&&lastObservedState.brightnessResetAvailable()
                    &&PodSettingsPanel.this.actions!=null)
                PodSettingsPanel.this.actions.brightness(PodBrightnessPolicy.RESET_PERCENT);
        });
        heading.addView(resetBrightness,new LayoutParams(-2,-2));
        column.addView(heading, new LayoutParams(-1, -2));

        slider = new SeekBar(context) {
            @Override public boolean onTouchEvent(MotionEvent event) {
                int action=event.getActionMasked();
                if(action==MotionEvent.ACTION_DOWN)brightnessGestureCancelled=false;
                if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN
                        ||action==MotionEvent.ACTION_POINTER_UP||event.getPointerCount()>1)
                    cancelBrightnessInput();
                return super.onTouchEvent(event);
            }
        };
        slider.setMax(100);
        slider.setContentDescription(PodSettingsLayout.LABEL_BRIGHTNESS);
        slider.setMinimumHeight(PodUi.dp(context, 48));
        slider.setProgressTintList(ColorStateList.valueOf(PodUi.ACTIVE));
        slider.setThumbTintList(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.TEXT}));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(PodUi.BORDER));
        PodUi.hoverSelf(slider);  // Hover
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (binding) return;
                if(tracking&&brightnessGestureCancelled){restoreBrightnessObservation();return;}
                // The controller coalesces live requests while local feedback follows the finger.
                showValue(progress);
                if (fromUser && brightnessInteractionActive() && PodSettingsPanel.this.actions != null)
                    PodSettingsPanel.this.actions.brightness(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { tracking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                boolean commit=tracking&&!brightnessGestureCancelled&&brightnessInteractionActive();
                tracking = false;
                if (commit && !binding && PodSettingsPanel.this.actions != null)
                    PodSettingsPanel.this.actions.brightness(bar.getProgress());
                else restoreBrightnessObservation();
            }
        });
        column.addView(slider, new LayoutParams(-1, -2));

        status = PodUi.readingText(context, "", 12, PodUi.SECONDARY);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(GONE);
        column.addView(status, new LayoutParams(-1, -2));

        // Keep-awake checklist, 13px labels like the Pod artwork.
        TextView caption = PodUi.readingText(context, PodSettingsLayout.LABEL_KEEP_AWAKE, 12, PodUi.SECONDARY);
        androidx.core.view.ViewCompat.setAccessibilityHeading(caption, true);
        LayoutParams captionParams = new LayoutParams(-1, -2);
        captionParams.topMargin = PodUi.dp(context, 18);
        column.addView(caption, captionParams);
        String[] names = {PodSettingsLayout.LABEL_DEBUGGING, PodSettingsLayout.LABEL_UTILITIES,
                PodSettingsLayout.LABEL_REMOTE};
        for (int i = 0; i < names.length; i++) {
            final int group = i;
            CheckBox box = new CheckBox(context);
            box.setText(names[i]);
            box.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * PodUi.scale(context));
            box.setTextColor(PodUi.TEXT);
            box.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            box.setIncludeFontPadding(false);
            box.setMinHeight(PodUi.dp(context, 48));
            PodUi.hoverSelf(box);  // Hover
            box.setButtonTintList(new ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                    new int[]{PodUi.DISABLED_TEXT, PodUi.ACTIVE, PodUi.SECONDARY}));
            box.setContentDescription("Keep screen awake on " + names[i]);
            box.setOnCheckedChangeListener((button, checked) -> {
                if (!binding && PodSettingsPanel.this.actions != null)
                    PodSettingsPanel.this.actions.keepAwake(group, checked);
            });
            awake[i] = box;
            column.addView(box, new LayoutParams(-1, -2));
        }

        // Two compact links into the existing pages.
        LinearLayout links = new LinearLayout(context);
        links.setOrientation(HORIZONTAL);  // Side by side, portrait too
        LayoutParams linksParams = new LayoutParams(-1, -2);
        linksParams.topMargin = PodUi.dp(context, 14);
        column.addView(links, linksParams);
        links.addView(link(context, PodSettingsLayout.LABEL_DEBUGGING, "Open Wireless debugging", false),
                new LayoutParams(0, PodUi.dp(context, 48), 1f));
        LayoutParams second = new LayoutParams(0, PodUi.dp(context, 48), 1f);
        second.setMarginStart(PodUi.dp(context, 8));
        links.addView(link(context, PodSettingsLayout.LABEL_ACCESS, "Open Shizuku and Root", true), second);

        // Android's Low Power Standby, below the links as on the Pod: grey while it can't be read or changed.
        standby = new CheckBox(context);
        standby.setText(LowPowerStandby.title(true));
        standby.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * PodUi.scale(context));
        standby.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.TEXT}));
        standby.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        standby.setIncludeFontPadding(false);
        standby.setMinHeight(PodUi.dp(context, 48));
        PodUi.hoverSelf(standby);
        standby.setButtonTintList(new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                new int[]{PodUi.DISABLED_TEXT, PodUi.ACTIVE, PodUi.SECONDARY}));
        standby.setContentDescription(LowPowerStandby.description());
        standby.setTag("pod-settings-low-power-standby");
        standby.setOnCheckedChangeListener((button, checked) -> {
            if (!binding && PodSettingsPanel.this.actions != null) PodSettingsPanel.this.actions.lowPowerStandby();
        });
        LayoutParams standbyParams = new LayoutParams(-1, -2);
        standbyParams.topMargin = PodUi.dp(context, 10);
        column.addView(standby, standbyParams);

        scroll.addView(column, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        addView(scroll, new LayoutParams(-1, -2));
        bind(state);
    }

    private Button link(Context context, String text, String description, boolean access) {
        Button button = PodUi.pageButton(context, text, false);
        button.setContentDescription(description);
        button.setMinimumHeight(PodUi.dp(context, 48));
        button.setOnClickListener(view -> {
            if (actions == null) return;
            if (access) actions.openAccess();
            else actions.openDebugging();
        });
        return button;
    }

    /** Shows observed state. Never fires listeners. A drag in progress keeps its local thumb. */
    void bind(PodSettingsState state) {
        if (state == null) state = PodSettingsState.initial();
        lastObservedState=state;
        binding = true;
        try {
            boolean available = state.brightnessAvailable();
            if(!available)cancelBrightnessInput();
            slider.setEnabled(available);
            resetBrightness.setEnabled(state.brightnessResetAvailable());
            if (!tracking||brightnessGestureCancelled)restoreBrightnessObservation();
            String message = state.brightnessMessage();
            if (message == null) message = "";
            if (!message.contentEquals(status.getText())) status.setText(message);
            status.setTextColor(state.brightnessStatus == PodBrightnessPolicy.UNCONFIRMED && !state.busy
                    ? PodUi.WARNING : PodUi.SECONDARY);
            status.setVisibility(message.isEmpty() ? GONE : VISIBLE);
            setChecked(awake[0], state.debuggingAwake);
            setChecked(awake[1], state.utilitiesAwake);
            setChecked(awake[2], state.remoteControlsAwake);
            setChecked(standby, state.lowPowerStandby == 1);
            if (standby.isEnabled() != state.standbyChangeable) {
                standby.setEnabled(state.standbyChangeable);
                standby.setText(LowPowerStandby.title(state.standbyChangeable));
            }
        } finally {
            binding = false;
        }
    }

    private void showValue(int percent) {
        value.setText(percent < 0 ? "--" : percent + "%");
    }

    /** Keep a cancelled drag inert through its final UP, including after a disable/re-enable. */
    void cancelBrightnessInput() {
        brightnessGestureCancelled=true;
        restoreBrightnessObservation();
    }

    private void restoreBrightnessObservation() {
        if(slider==null||value==null||lastObservedState==null)return;
        boolean previousBinding=binding;
        binding=true;
        try {
            slider.setProgress(Math.max(0,lastObservedState.brightnessPercent));
            showValue(lastObservedState.brightnessPercent);
            value.setTextColor(lastObservedState.brightnessAvailable()?PodUi.TEXT:PodUi.DISABLED_TEXT);
        } finally { binding=previousBinding; }
    }

    private boolean brightnessInteractionActive() {
        return isAttachedToWindow()&&getWindowVisibility()==VISIBLE&&slider.isEnabled();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if(visibility!=VISIBLE)cancelBrightnessInput();
    }

    @Override protected void onDetachedFromWindow() {
        cancelBrightnessInput();
        super.onDetachedFromWindow();
    }

    private static void setChecked(CheckBox box, boolean checked) {
        if (box.isChecked() != checked) box.setChecked(checked);
    }

    /** Caps reading width on desktop windows; the scroll view centres it. */
    private static final class Column extends LinearLayout {
        Column(Context context) { super(context); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int cap = PodUi.dp(getContext(), MAX_CONTENT_DP);
            if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(widthSpec) > cap)
                widthSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.getMode(widthSpec));
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
