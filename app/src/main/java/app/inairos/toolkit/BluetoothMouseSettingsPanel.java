package app.inairos.toolkit;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import java.util.Locale;

/**
 * Bluetooth Input settings. Presentation only: it reports values through {@link Listener} and never persists
 * or calls Bluetooth/privileged code. The parent supplies the scroll container. Values are reported on every
 * user change, including keyboard and accessibility slider actions, but not while binding initial values.
 *
 * <p>A Trackpad section and an Air mouse section. The Pod's settings show the current mode's section
 * only; the app shows both under headings.
 */
final class BluetoothMouseSettingsPanel extends LinearLayout {
    interface Listener {
        void onChanged(float speed, boolean precision, boolean hold, int smoothing);
        void onReset();
        /** Air mouse speed or Move only while touching changed. */
        default void onAirChanged(float speed, boolean touchOnly) { }
        /** Reset Air mouse defaults. */
        default void onAirReset() { }
        /** Reader's Page Up/Down changed (the key modes' only setting). */
        default void onReaderKeysChanged(boolean readerPageKeys) { }
        /** The mode list's order, shown modes or Start in changed (already saved). */
        default void onModesChanged() { }
        /**
         * Scrolling, extra acceleration or one of Air mouse's added settings changed (already saved, like the mode
         * list). The running controller picks them up.
         */
        default void onFeelChanged() { BluetoothMouseController.refreshVisibleSettings(); }
    }

    // ---- Scroll speed and direction, acceleration, Air mouse smoothing, invert and hold to drag ----

    static Listener draftListener(InputSettingsDraft draft, Runnable changed) {
        return new Listener() {
            public void onChanged(float speed, boolean precision, boolean hold, int smoothing) {
                BluetoothMouseSettings.save(draft, speed, precision, hold, smoothing);
                changed.run();
            }
            public void onReset() { BluetoothMouseSettings.reset(draft); changed.run(); }
            public void onAirChanged(float speed, boolean touchOnly) {
                BluetoothMouseSettings.saveAir(draft, speed, touchOnly);
                changed.run();
            }
            public void onAirReset() { BluetoothMouseSettings.resetAir(draft); changed.run(); }
            public void onReaderKeysChanged(boolean pageKeys) {
                BluetoothMouseSettings.setReaderPageKeys(draft, pageKeys);
                changed.run();
            }
            public void onFeelChanged() { changed.run(); }
            public void onModesChanged() { changed.run(); }
        };
    }

    void useFixedReset() {
        reset.setVisibility(GONE);
        airReset.setVisibility(GONE);
    }

    boolean canResetSection(int section) {
        return switch (section) {
            case TRACKPAD -> reset.isEnabled();
            case AIR -> airReset.isEnabled();
            case READER -> pageKeys != null && pageKeys.isChecked();
            default -> false;
        };
    }

    void resetSection(int section) {
        if (section == TRACKPAD) reset.performClick();
        else if (section == AIR) airReset.performClick();
        else if (section == READER && pageKeys != null) pageKeys.setChecked(false);
    }

    static final String EXTRA_LABEL = TrackpadSettingsPanel.EXTRA_LABEL, EXTRA_ALIAS = TrackpadSettingsPanel.EXTRA_ALIAS,
            PRECISION_LABEL = TrackpadSettingsPanel.PRECISION_LABEL, PRECISION_ALIAS = TrackpadSettingsPanel.PRECISION_ALIAS,
            SCROLL_LABEL = "Scroll speed",
            NATURAL_LABEL = "Natural scrolling", AIR_ACCEL_LABEL = "Acceleration", AIR_SMOOTHING_LABEL = "Smoothing",
            AIR_HOLD_LABEL = "Hold to drag", INVERT_X_LABEL = "Invert left and right", INVERT_Y_LABEL = "Invert up and down";
    static final String[] AIR_SMOOTHING_NAMES = {"Off", "Low", "Medium", "High"};
    private static final float ACCEL_STEP = .25f;
    private static final int ACCEL_MAX = Math.round(BluetoothMouseSettings.MAX_ACCEL / ACCEL_STEP);
    private static final int SCROLL_MAX = Math.round((BluetoothMouseSettings.MAX_SCROLL - BluetoothMouseSettings.MIN_SCROLL) / .25f);

    /** A labelled slider whose label shows its value. */
    private final class Slider {
        final TextView label; final SeekBar bar; final java.util.function.IntFunction<String> text;
        Slider(String tag, int max, int progress, java.util.function.IntFunction<String> text) {
            this.text = text;
            label = PodUi.readingText(getContext(), "", 14f, PodUi.TEXT);
            bar = new SeekBar(getContext());
            bar.setMax(max);
            bar.setProgress(Math.max(0, Math.min(max, progress)));
            bar.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
            bar.setThumbTintList(ColorStateList.valueOf(PodUi.BLUE));
            bar.setTag(tag);
            label.setTag(tag + "-label");
            PodUi.hoverSelf(bar);
            refresh();
        }
        void refresh() { String value = text.apply(bar.getProgress()); label.setText(value); bar.setContentDescription(value); }
        void add(int top) { addView(label, lp(-1, -2, top)); addView(bar, lp(-1, 48, 2)); }
        void set(int progress) { if (bar.getProgress() != progress) bar.setProgress(progress); refresh(); }
    }

    private Slider extra, scrollSpeed, airAccel, airSmoothing, airScroll;
    private Switch natural, airHold, invertX, invertY, airNatural;
    private final java.util.ArrayList<Switch> feelSwitches = new java.util.ArrayList<>();

    static int accelProgress(float value) { return Math.round(BluetoothMouseSettings.normalizeAccel(value, 0f) / ACCEL_STEP); }
    static float accelValue(int progress) { return Math.max(0, Math.min(ACCEL_MAX, progress)) * ACCEL_STEP; }
    static int scrollProgress(float value) {
        return Math.round((BluetoothMouseSettings.normalizeScroll(value) - BluetoothMouseSettings.MIN_SCROLL) / SPEED_STEP);
    }
    static float scrollValue(int progress) { return BluetoothMouseSettings.MIN_SCROLL + Math.max(0, Math.min(SCROLL_MAX, progress)) * SPEED_STEP; }

    static String extraText(float value) {
        return EXTRA_LABEL + " · " + TrackpadPointerFeel.extraLabel(value)
                + (value < .001f ? " (Default)" : "");
    }
    static String scrollText(float value) {
        return String.format(Locale.getDefault(), "%s · %.2f×%s", SCROLL_LABEL, value,
                Math.abs(value - BluetoothMouseSettings.DEFAULT_SCROLL) < .001f ? " (Default)" : "");
    }
    static String airAccelText(float value) {
        String level = value < .001f ? "Off (1:1)" : "Up to " + TrackpadPointerFeel.multiplier(BluetoothAirMouse.maxMultiplier(value)) + "×";
        return AIR_ACCEL_LABEL + " · " + level
                + (Math.abs(value - BluetoothMouseSettings.DEFAULT_AIR_ACCEL) < .001f ? " (Default)" : "");
    }
    static String airSmoothingText(int level) {
        int safe = Math.max(0, Math.min(AIR_SMOOTHING_NAMES.length - 1, level));
        return AIR_SMOOTHING_LABEL + " · " + AIR_SMOOTHING_NAMES[safe] + (safe == 0 ? " (Default)" : "");
    }

    private Switch feelSwitch(String label, String tag, boolean checked) {
        Switch control = switchRow(label, checked);
        control.setTag(tag);
        feelSwitches.add(control);
        return control;
    }

    private TextView padExtraNote;

    /** Creates the trackpad's added controls; the constructor places them (fast swipes after precision, scrolling after hold). */
    private void createPadFeel() {
        Context c = getContext();
        extra = new Slider("bluetooth-mouse-extra", ACCEL_MAX, accelProgress(BluetoothMouseSettings.extraAcceleration(c)),
                p -> extraText(accelValue(p)));
        padExtraNote = note("Makes fast swipes go farther; slow movement stays the same. The connected device's own "
                + "pointer acceleration still applies.", "Fast swipes go farther.");
        scrollSpeed = new Slider("bluetooth-mouse-scroll", SCROLL_MAX, scrollProgress(BluetoothMouseSettings.scrollSpeed(c)),
                p -> scrollText(scrollValue(p)));
        natural = feelSwitch(NATURAL_LABEL, "bluetooth-mouse-natural", BluetoothMouseSettings.naturalScroll(c));
        padNaturalNote = note("Off (default): moving two fingers down scrolls down, like a mouse wheel. On: the "
                + "content follows your fingers, like a touch screen.", "On: content follows your fingers.");
    }

    private TextView padNaturalNote;

    private void addAirFeel(boolean show) {
        Context c = getContext();
        airAccel = new Slider("bluetooth-air-accel", ACCEL_MAX, accelProgress(BluetoothMouseSettings.airAcceleration(c)),
                p -> airAccelText(accelValue(p)));
        TextView accelNote = note("Quick turns move the cursor farther than slow ones. Off: the cursor moves exactly as "
                + "far as you turn.", "Quick turns go farther.");
        airSmoothing = new Slider("bluetooth-air-smoothing", BluetoothMouseSettings.AIR_SMOOTHING_MAX,
                BluetoothMouseSettings.airSmoothing(c), BluetoothMouseSettingsPanel::airSmoothingText);
        TextView smoothingText = note("Steadies a shaky hand. Higher smoothing adds a little delay.", "Higher adds delay.");
        airHold = feelSwitch(AIR_HOLD_LABEL, "bluetooth-air-hold", BluetoothMouseSettings.airHold(c));
        TextView holdText = note("Rest one finger and keep the Pod still until it vibrates, then turn the Pod to drag, or "
                + "lift to right-click. When off, resting a finger only points.",
                "Hold still until it vibrates, then turn to drag.");
        invertX = feelSwitch(INVERT_X_LABEL, "bluetooth-air-invert-x", BluetoothMouseSettings.airInvertX(c));
        invertY = feelSwitch(INVERT_Y_LABEL, "bluetooth-air-invert-y", BluetoothMouseSettings.airInvertY(c));
        airScroll = new Slider("bluetooth-air-scroll", SCROLL_MAX, scrollProgress(BluetoothMouseSettings.airScrollSpeed(c)),
                p -> scrollText(scrollValue(p)));
        airNatural = feelSwitch(NATURAL_LABEL, "bluetooth-air-natural", BluetoothMouseSettings.airNaturalScroll(c));
        TextView naturalNote = note("Off (default): moving two fingers down scrolls down, like a mouse wheel. On: the "
                + "content follows your fingers, like a touch screen.", "On: content follows your fingers.");
        if (!show) return;
        airAccel.add(12);
        addView(accelNote, lp(-1, -2, 4));
        airSmoothing.add(12);
        addView(smoothingText, lp(-1, -2, 4));
        addView(airHold, rowParams(12));
        addView(holdText, lp(-1, -2, 4));
        addView(invertX, rowParams(12));
        addView(invertY, rowParams(4));
        airScroll.add(12);
        addView(airNatural, rowParams(4));
        addView(naturalNote, lp(-1, -2, 4));
    }

    private void wireFeel() {
        Runnable pad = () -> {
            refreshReset();
            if (binding) return;
            Context c = getContext();
            BluetoothMouseSettings.saveExtraAcceleration(c, accelValue(extra.bar.getProgress()));
            BluetoothMouseSettings.saveScroll(c, scrollValue(scrollSpeed.bar.getProgress()), natural.isChecked());
            if (listener != null) listener.onFeelChanged();
        };
        Runnable air = () -> {
            refreshReset();
            if (binding) return;
            BluetoothMouseSettings.saveAirFeel(getContext(), accelValue(airAccel.bar.getProgress()),
                    airSmoothing.bar.getProgress(), invertX.isChecked(), invertY.isChecked(), airHold.isChecked(),
                    scrollValue(airScroll.bar.getProgress()), airNatural.isChecked());
            if (listener != null) listener.onFeelChanged();
        };
        for (Slider slider : new Slider[]{extra, scrollSpeed}) slider.bar.setOnSeekBarChangeListener(feelSlider(slider, pad));
        for (Slider slider : new Slider[]{airAccel, airSmoothing, airScroll}) slider.bar.setOnSeekBarChangeListener(feelSlider(slider, air));
        natural.setOnCheckedChangeListener((view, checked) -> pad.run());
        for (Switch control : new Switch[]{airHold, invertX, invertY, airNatural})
            control.setOnCheckedChangeListener((view, checked) -> air.run());
    }

    private SeekBar.OnSeekBarChangeListener feelSlider(Slider slider, Runnable save) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                slider.refresh();
                refreshReset();
                if (user && !tracking) save.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { tracking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) { tracking = false; save.run(); }
        };
    }

    /** The trackpad's added controls back to their defaults (no save: the owner's reset clears them). */
    private void resetPadFeel() {
        extra.set(accelProgress(BluetoothMouseSettings.DEFAULT_EXTRA));
        scrollSpeed.set(scrollProgress(BluetoothMouseSettings.DEFAULT_SCROLL));
        natural.setChecked(false);
    }

    private void resetAirFeel() {
        airAccel.set(accelProgress(BluetoothMouseSettings.DEFAULT_AIR_ACCEL));
        airSmoothing.set(BluetoothMouseSettings.AIR_SMOOTHING_OFF);
        airHold.setChecked(BluetoothMouseSettings.DEFAULT_AIR_HOLD);
        invertX.setChecked(false);
        invertY.setChecked(false);
        airScroll.set(scrollProgress(BluetoothMouseSettings.DEFAULT_SCROLL));
        airNatural.setChecked(false);
    }

    /** The added controls from the saved values (binding: no saves). */
    private void bindFeel() {
        Context c = getContext();
        extra.set(accelProgress(BluetoothMouseSettings.extraAcceleration(c)));
        scrollSpeed.set(scrollProgress(BluetoothMouseSettings.scrollSpeed(c)));
        if (natural.isChecked() != BluetoothMouseSettings.naturalScroll(c)) natural.setChecked(!natural.isChecked());
        airAccel.set(accelProgress(BluetoothMouseSettings.airAcceleration(c)));
        airSmoothing.set(BluetoothMouseSettings.airSmoothing(c));
        if (airHold.isChecked() != BluetoothMouseSettings.airHold(c)) airHold.setChecked(!airHold.isChecked());
        if (invertX.isChecked() != BluetoothMouseSettings.airInvertX(c)) invertX.setChecked(!invertX.isChecked());
        if (invertY.isChecked() != BluetoothMouseSettings.airInvertY(c)) invertY.setChecked(!invertY.isChecked());
        airScroll.set(scrollProgress(BluetoothMouseSettings.airScrollSpeed(c)));
        if (airNatural.isChecked() != BluetoothMouseSettings.airNaturalScroll(c)) airNatural.setChecked(!airNatural.isChecked());
    }

    private boolean padFeelChanged() {
        return extra.bar.getProgress() != accelProgress(BluetoothMouseSettings.DEFAULT_EXTRA)
                || scrollSpeed.bar.getProgress() != scrollProgress(BluetoothMouseSettings.DEFAULT_SCROLL) || natural.isChecked();
    }

    private boolean airFeelChanged() {
        return airAccel.bar.getProgress() != accelProgress(BluetoothMouseSettings.DEFAULT_AIR_ACCEL)
                || airSmoothing.bar.getProgress() != BluetoothMouseSettings.AIR_SMOOTHING_OFF
                || airHold.isChecked() != BluetoothMouseSettings.DEFAULT_AIR_HOLD || invertX.isChecked() || invertY.isChecked()
                || airScroll.bar.getProgress() != scrollProgress(BluetoothMouseSettings.DEFAULT_SCROLL) || airNatural.isChecked();
    }

    /**
     * Which sections to show. MODES (the mode list, app only); ALL for the app. READER is the key modes' only setting (D-pad, Media and Volume have none).
     */
    static final int TRACKPAD = 1, AIR = 2, BOTH = TRACKPAD | AIR, READER = 4, MODES = 8, ALL = BOTH | READER | MODES;
    static final String TRACKPAD_HEADING = "Trackpad", AIR_HEADING = "Air mouse", READER_HEADING = "Reader",
            MODES_HEADING = "Mode list";
    static final String START_IN = "Start in", LAST_USED = "Last used with each device";
    static final String TRACKPAD_RESET = "Reset trackpad defaults", AIR_RESET = "Reset Air mouse defaults";
    static final String AIR_TOUCH_LABEL = "Move only while touching";
    static final String PAGE_KEYS_LABEL = "Turn pages with Page Up/Down";  // Under the Reader heading or tab

    static final float MIN_SPEED = .5f, MAX_SPEED = 4f, DEFAULT_SPEED = 2f, SPEED_STEP = .25f;
    private static final int SPEED_MAX = Math.round((MAX_SPEED - MIN_SPEED) / SPEED_STEP);
    private static final int SPEED_DEFAULT = Math.round((DEFAULT_SPEED - MIN_SPEED) / SPEED_STEP);
    private static final int AIR_DEFAULT = progressFor(BluetoothMouseSettings.DEFAULT_AIR_SPEED,
            BluetoothMouseSettings.DEFAULT_AIR_SPEED);

    private final SeekBar speed, airSpeed;
    private final Switch precision, hold, airTouch;
    /** Reader's page keys; created only when the READER section is shown. */
    private Switch pageKeys;
    private final TrackpadSmoothingSlider smoothing;
    private final TextView speedLabel, airSpeedLabel;
    private final Button reset, airReset;
    private final Listener listener;
    private final java.util.ArrayList<Note> notes = new java.util.ArrayList<>();
    private final TextView intro, precisionNote, smoothingNote, holdNote, airTouchNote;
    private boolean binding = true, tracking;
    /** Presentation only: narrow Pod-sized widths use short notes and tighter rows. */
    private boolean compact;
    private boolean compactKnown;

    private static final class Note {
        final TextView view; final String full, shortText;
        Note(TextView view, String full, String shortText) { this.view = view; this.full = full; this.shortText = shortText; }
    }

    BluetoothMouseSettingsPanel(Context context, float initialSpeed, boolean initialPrecision,
            boolean initialHold, int initialSmoothing, Listener listener) {
        this(context, ALL, initialSpeed, initialPrecision, initialHold, initialSmoothing,  // Every section (the app)
                BluetoothMouseSettings.airSpeed(context), BluetoothMouseSettings.airTouchOnly(context), listener);
    }

    BluetoothMouseSettingsPanel(Context context, int sections, float initialSpeed, boolean initialPrecision,
            boolean initialHold, int initialSmoothing, float initialAirSpeed, boolean initialAirTouch,
            Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);
        setClipToPadding(false);
        applyCompact(false);
        boolean showKeys = (sections & READER) != 0;
        boolean both = Integer.bitCount(sections & ALL) > 1, showPad = (sections & TRACKPAD) != 0, showAir = (sections & AIR) != 0;
        if (!showPad && !showAir && !showKeys && (sections & MODES) == 0) showPad = true;

        intro = note("Moves the cursor on the connected device. INAIR's own pointer speed is unchanged.", null);
        speedLabel = PodUi.readingText(context, "", 14f, PodUi.TEXT);
        speed = new SeekBar(context);
        speed.setMax(SPEED_MAX);
        speed.setProgress(progressFor(initialSpeed, DEFAULT_SPEED));
        speed.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
        speed.setThumbTintList(ColorStateList.valueOf(PodUi.BLUE));
        speed.setTag("bluetooth-mouse-speed");
        PodUi.hoverSelf(speed);  // Hover
        precision = switchRow(PRECISION_LABEL, initialPrecision);
        precision.setTag("bluetooth-mouse-precision");
        precisionNote = note("Makes slow movement finer and reduces cursor movement when tapping.",
                "Finer slow movement; steadier taps.");
        smoothing = new TrackpadSmoothingSlider(context, TrackpadPointerPacing.normalize(initialSmoothing));
        smoothingNote = note("Spreads movement into smaller steps. Higher smoothing adds more delay.",
                "Higher smoothing adds delay.");
        hold = switchRow("Hold to drag", initialHold);
        hold.setTag("bluetooth-mouse-hold");
        // Same wording as Trackpad settings (gestures are in the Bluetooth Input guide).
        holdNote = note("Hold one finger until the Pod vibrates, then move to drag or lift to right-click. "
                + "When off, moving after the hold just moves the cursor.",
                "Hold until it vibrates, then move to drag or lift to right-click.");
        reset = PodUi.button(context, TRACKPAD_RESET, false);
        reset.setTag("bluetooth-mouse-reset");
        reset.setMinimumWidth(dp(168));
        reset.setContentDescription("Reset trackpad settings to defaults");
        // Wrap height with a 44dp floor so the longer label cannot clip at large font scales.
        reset.setMinHeight(dp(44));
        createPadFeel();
        if (showPad) {
            if (both) addHeading(TRACKPAD_HEADING, 0);
            addView(intro, lp(-1, -2, both ? 6 : 0));
            addView(speedLabel, lp(-1, -2, 12));
            addView(speed, lp(-1, 48, 2));
            addView(precision, rowParams(4));
            addView(precisionNote, lp(-1, -2, 4));
            extra.add(12);
            addView(padExtraNote, lp(-1, -2, 4));
            addView(smoothing, lp(-1, -2, 12));
            addView(smoothingNote, lp(-1, -2, 4));
            addView(hold, rowParams(12));
            addView(holdNote, lp(-1, -2, 4));
            scrollSpeed.add(12);
            addView(natural, rowParams(4));
            addView(padNaturalNote, lp(-1, -2, 4));
        }
        if (showPad) addView(reset, lp(-2, -2, 12));

        // Air mouse.
        airSpeedLabel = PodUi.readingText(context, "", 14f, PodUi.TEXT);
        airSpeed = new SeekBar(context);
        airSpeed.setMax(SPEED_MAX);
        airSpeed.setProgress(progressFor(initialAirSpeed, BluetoothMouseSettings.DEFAULT_AIR_SPEED));
        airSpeed.setProgressTintList(ColorStateList.valueOf(PodUi.BLUE));
        airSpeed.setThumbTintList(ColorStateList.valueOf(PodUi.BLUE));
        airSpeed.setTag("bluetooth-air-speed");
        PodUi.hoverSelf(airSpeed);
        airTouch = switchRow(AIR_TOUCH_LABEL, initialAirTouch);
        airTouch.setTag("bluetooth-air-touch");
        airTouchNote = note("Off (default): moving the Pod moves the cursor whenever this screen is open; a tap holds it "
                + "still for a moment so clicks land. On: it moves only while a finger rests on the screen, so you can "
                + "reposition your hand.", "On: point only while a finger rests on the screen.");
        airReset = PodUi.button(context, AIR_RESET, false);
        airReset.setTag("bluetooth-air-reset");
        airReset.setMinimumWidth(dp(168));
        airReset.setContentDescription("Reset Air mouse settings to defaults");
        airReset.setMinHeight(dp(44));
        if (showAir) {
            if (both) addHeading(AIR_HEADING, showPad ? 24 : 0);
            addView(airSpeedLabel, lp(-1, -2, both ? 6 : 0));
            addView(airSpeed, lp(-1, 48, 2));
            addView(airTouch, rowParams(4));
            addView(airTouchNote, lp(-1, -2, 4));
        }
        addAirFeel(showAir);
        if (showAir) addView(airReset, lp(-2, -2, 12));
        if (showKeys) addReader(both, showPad || showAir);
        if ((sections & MODES) != 0) addModes(both, showPad || showAir || showKeys);

        refreshLabel();
        refreshReset();
        speed.setOnSeekBarChangeListener(slider(this::report));
        airSpeed.setOnSeekBarChangeListener(slider(this::reportAir));
        precision.setOnCheckedChangeListener((view, checked) -> { refreshReset(); report(); });
        hold.setOnCheckedChangeListener((view, checked) -> { refreshReset(); report(); });
        smoothing.onSettingChanged(() -> { refreshReset(); report(); });
        airTouch.setOnCheckedChangeListener((view, checked) -> { refreshReset(); reportAir(); });
        wireFeel();
        reset.setOnClickListener(view -> {
            binding = true;
            speed.setProgress(SPEED_DEFAULT);
            precision.setChecked(true);
            hold.setChecked(true);
            smoothing.setSetting(TrackpadPointerPacing.OFF);
            resetPadFeel();
            binding = false;
            refreshLabel();
            refreshReset();
            // The owner applies its own defaults; no per-control onChanged during a reset.
            if (this.listener != null) this.listener.onReset();
        });
        airReset.setOnClickListener(view -> {
            binding = true;
            airSpeed.setProgress(AIR_DEFAULT);
            airTouch.setChecked(BluetoothMouseSettings.DEFAULT_AIR_TOUCH);
            resetAirFeel();
            binding = false;
            refreshLabel();
            refreshReset();
            if (this.listener != null) this.listener.onAirReset();
        });
        binding = false;
    }

    /**
     * Reader's page keys. The key modes' only setting (it decides which apps Reader works in: arrow keys
     * for e-reader apps, slides and photos; Page Up/Down for web pages and documents).
     */
    private void addReader(boolean heading, boolean after) {
        Context context = getContext();
        if (heading) addHeading(READER_HEADING, after ? 24 : 0);
        pageKeys = switchRow(PAGE_KEYS_LABEL, BluetoothMouseSettings.readerPageKeys(context));
        pageKeys.setTag("bluetooth-reader-pagekeys");
        addView(pageKeys, rowParams(heading ? 6 : 0));
        addView(note("Off (default): the Left and Right arrow keys, for e-reader apps, slides and photos. On: Page Up "
                + "and Page Down, for web pages and documents.", "Off: arrow keys. On: Page Up/Down."), lp(-1, -2, 4));
        pageKeys.setOnCheckedChangeListener((view, checked) -> {
            if (!binding && listener != null) listener.onReaderKeysChanged(checked);
        });
    }

    private OrderGrid modeRows;
    private PodUi.Selector startIn;
    private Button modesReset, modesShowAll;

    /**
     * The Pod's mode list (opened from the mode name at the top of the trackpad screen): which modes it shows and
     * their order, with the Custom gestures rows (eye, arrows), and the mode the screen opens in. Saved separately
     * from the Pod's own gesture modes. Saves directly (no Bluetooth or privileged call) and tells the owner.
     */
    private void addModes(boolean heading, boolean after) {
        Context context = getContext();
        if (heading) addHeading(MODES_HEADING, after ? 24 : 0);
        addView(note("The modes the Pod lists when you tap the mode name at the top. Eye shows or hides · Arrows change "
                + "the order. Separate from the Pod's own gesture modes.", "Eye shows or hides · Arrows change the order."),
                lp(-1, -2, heading ? 6 : 0));
        startIn = new PodUi.Selector(context, START_IN, index -> {
            if (binding) return;
            BluetoothMouseSettings.setStartMode(context, index - 1);
            if (listener != null) listener.onModesChanged();
        });
        String[] options = new String[BluetoothInputMode.COUNT + 1];
        options[0] = LAST_USED;
        for (int mode = 0; mode < BluetoothInputMode.COUNT; mode++) options[mode + 1] = BluetoothInputMode.label(mode);
        startIn.setOptions(options);
        startIn.setTag("bluetooth-start-in");
        // The dropdown shows only its choice, so its name sits above it.
        TextView startLabel = PodUi.readingText(context, START_IN, 14f, PodUi.TEXT);
        startLabel.setTag("bluetooth-start-in-label");
        int startId = android.view.View.generateViewId();
        startIn.setId(startId);
        startLabel.setLabelFor(startId);
        addView(startLabel, lp(-1, -2, 12));
        addView(startIn, lp(-1, -2, 4));
        modeRows = new OrderGrid(context);
        modeRows.setTag("bluetooth-mode-rows");
        addView(modeRows, lp(-1, -2, 12));
        modesReset = PodUi.button(context, "Reset order", false);
        modesReset.setTag("bluetooth-modes-reset-order");
        modesShowAll = PodUi.button(context, "Show all modes", false);
        modesShowAll.setTag("bluetooth-modes-show-all");
        LinearLayout buttons = new LinearLayout(context);
        buttons.setOrientation(HORIZONTAL);
        for (Button button : new Button[]{modesReset, modesShowAll}) {
            button.setMinHeight(dp(44));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (button == modesShowAll) params.setMarginStart(dp(8));
            buttons.addView(button, params);
        }
        addView(buttons, lp(-1, -2, 12));
        modesReset.setOnClickListener(view -> { BluetoothMouseSettings.resetOrder(context); modesChanged(); });
        modesShowAll.setOnClickListener(view -> { BluetoothMouseSettings.showAll(context); modesChanged(); });
        refreshModes();
    }

    private void modesChanged() {
        refreshModes();
        if (listener != null) listener.onModesChanged();
    }

    /** Rebuilds the mode rows from the saved order and hidden set. */
    void refreshModes() {
        if (modeRows == null) return;
        Context context = getContext();
        boolean was = binding;
        binding = true;
        try { startIn.setSelectedIndex(BluetoothMouseSettings.startMode(context) + 1); } finally { binding = was; }
        String focusTag = WidgetDeckSettingsActivity.orderFocusTag(modeRows);
        modeRows.removeAllViews();
        int[] order = BluetoothMouseSettings.order(context);
        boolean[] hidden = BluetoothMouseSettings.hidden(context);
        int shownCount = 0;
        for (boolean hide : hidden) if (!hide) shownCount++;
        for (int i = 0; i < order.length; i++) {
            int mode = order[i], position = i;
            boolean shown = !hidden[mode];
            WidgetPageRow row = new WidgetPageRow(context, BluetoothInputMode.label(mode), 0, shown, false,
                    i > 0, i < order.length - 1,
                    () -> {
                        if (!BluetoothMouseSettings.setShown(context, mode, hidden[mode])) {
                            android.widget.Toast.makeText(context, "Keep at least one mode shown.", android.widget.Toast.LENGTH_SHORT).show();
                            return;
                        }
                        modeRows.announceForAccessibility(BluetoothInputMode.label(mode) + (hidden[mode] ? " shown" : " hidden"));
                        modesChanged();
                    }, () -> {},
                    () -> moveMode(order, position, -1), () -> moveMode(order, position, 1));
            row.setRowMoves(offset -> moveMode(order, position, offset), i, order.length - i - 1);
            String status = (shown ? "Shown" : "Hidden") + " · " + BluetoothInputMode.note(mode);
            row.asGestureMode(new GestureModeIcon(context, BluetoothInputMode.icon(mode), shown ? PodUi.TEXT : PodUi.HIDDEN_TEXT),
                    status, false);
            row.setToggleAllowed(!shown || shownCount > 1, "Keep one mode shown.");
            row.setTag("bluetooth-mode-" + mode);
            row.eye.setTag("bluetooth-mode-eye-" + mode);
            row.up.setTag("bluetooth-mode-up-" + mode);
            row.down.setTag("bluetooth-mode-down-" + mode);
            modeRows.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        modesReset.setEnabled(!BluetoothMouseSettings.orderIsDefault(context));
        modesShowAll.setEnabled(!BluetoothMouseSettings.allShown(context));
        if (focusTag != null) {  // keep keyboard focus on the moved control (no filter here)
            android.view.View target = modeRows.findViewWithTag(focusTag);
            if (target != null && target.isEnabled()) target.requestFocus();
        }
    }

    private void moveMode(int[] expected, int position, int offset) {
        int target = position + offset;
        int[] current = BluetoothMouseSettings.order(getContext());
        if (target < 0 || target >= current.length || !java.util.Arrays.equals(current, expected)) { refreshModes(); return; }
        int[] next = current.clone();
        int moved = next[position];
        next[position] = next[target]; next[target] = moved;
        BluetoothMouseSettings.setOrder(getContext(), next);
        modesChanged();
        WidgetDeckSettingsActivity.announceOrder(modeRows, "bluetooth-mode-" + moved, BluetoothInputMode.label(moved));
    }

    /** Reader's page keys, the same way as {@link #bind}. */
    void bindReader(boolean readerPageKeys) {
        if (tracking || hasPressedControl(this)) return;
        boolean was = binding;
        binding = true;
        try {
            if (pageKeys != null && pageKeys.isChecked() != readerPageKeys) pageKeys.setChecked(readerPageKeys);
        } finally { binding = was; }
    }

    private SeekBar.OnSeekBarChangeListener slider(Runnable report) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                refreshLabel();
                refreshReset();
                // Keyboard and accessibility changes have no touch-stop event.
                if (user && !tracking) report.run();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { tracking = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) { tracking = false; report.run(); }
        };
    }

    private void report() {
        if (binding || listener == null) return;
        listener.onChanged(currentSpeed(), precision.isChecked(), hold.isChecked(), smoothing.setting());
    }

    private void reportAir() {
        if (binding || listener == null) return;
        listener.onAirChanged(currentAirSpeed(), airTouch.isChecked());
    }

    /** Reconcile saved preferences only on activation; never writes or interrupts a held control. */
    void bind(float value, boolean precise, boolean drag, int pacing) {
        if (tracking || hasPressedControl(this)) return;
        boolean was = binding;
        binding = true;
        try {
            int progress = progressFor(value, DEFAULT_SPEED);
            if (speed.getProgress() != progress) speed.setProgress(progress);
            if (precision.isChecked() != precise) precision.setChecked(precise);
            if (hold.isChecked() != drag) hold.setChecked(drag);
            int normalized = TrackpadPointerPacing.normalize(pacing);
            if (smoothing.setting() != normalized) smoothing.setSetting(normalized);
            bindFeel();
            refreshLabel(); refreshReset();
        } finally { binding = was; }
    }

    /** The Air mouse values, the same way. */
    void bindAir(float value, boolean touchOnly) {
        if (tracking || hasPressedControl(this)) return;
        boolean was = binding;
        binding = true;
        try {
            int progress = progressFor(value, BluetoothMouseSettings.DEFAULT_AIR_SPEED);
            if (airSpeed.getProgress() != progress) airSpeed.setProgress(progress);
            if (airTouch.isChecked() != touchOnly) airTouch.setChecked(touchOnly);
            bindFeel();
            refreshLabel(); refreshReset();
        } finally { binding = was; }
    }

    private static boolean hasPressedControl(android.view.View view) {
        if (view.isPressed()) return true;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasPressedControl(group.getChildAt(i))) return true;
            }
        }
        return false;
    }

    private float currentSpeed() { return MIN_SPEED + speed.getProgress() * SPEED_STEP; }
    private float currentAirSpeed() { return MIN_SPEED + airSpeed.getProgress() * SPEED_STEP; }

    private static int progressFor(float value, float fallback) {
        float safe = Float.isFinite(value) ? Math.max(MIN_SPEED, Math.min(MAX_SPEED, value)) : fallback;
        return Math.round((safe - MIN_SPEED) / SPEED_STEP);
    }

    private void refreshLabel() {
        float value = currentSpeed();
        String label = String.format(Locale.getDefault(), "Cursor speed · %.2f×%s", value,
                Math.abs(value - DEFAULT_SPEED) < .001f ? " (Default)" : "");
        speedLabel.setText(label);
        speed.setContentDescription(label);
        float air = currentAirSpeed();
        String airLabel = String.format(Locale.getDefault(), "Air mouse speed · %.2f×%s", air,
                Math.abs(air - BluetoothMouseSettings.DEFAULT_AIR_SPEED) < .001f ? " (Default)" : "");
        airSpeedLabel.setText(airLabel);
        airSpeed.setContentDescription(airLabel);
    }

    /** Enabled only while something differs from the defaults Reset restores. */
    private void refreshReset() {
        reset.setEnabled(speed.getProgress() != SPEED_DEFAULT || !precision.isChecked() || !hold.isChecked()
                || smoothing.setting() != TrackpadPointerPacing.OFF || extra != null && padFeelChanged());
        airReset.setEnabled(airSpeed.getProgress() != AIR_DEFAULT
                || airTouch.isChecked() != BluetoothMouseSettings.DEFAULT_AIR_TOUCH || airAccel != null && airFeelChanged());
    }

    private void addHeading(String text, int top) {
        TextView heading = PodUi.readingText(getContext(), text, 15f, PodUi.TEXT);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setTag("bluetooth-settings-heading-" + (text.equals(AIR_HEADING) ? "air"
                : text.equals(READER_HEADING) ? "reader" : "trackpad"));
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        addView(heading, lp(-1, -2, top));
    }

    private Switch switchRow(String label, boolean checked) {
        Switch control = new Switch(getContext());
        control.setText(label);
        PodUi.styleSwitch(control);
        control.setMinHeight(dp(48));
        control.setPadding(dp(10), 0, dp(10), 0);
        control.setBackground(rowBackground());
        control.setDefaultFocusHighlightEnabled(false);
        control.setContentDescription(label);
        control.setChecked(checked);
        return control;
    }

    /** Invisible at rest; blue focus and press, neutral hover (as on the Trackpad settings rows). */
    private StateListDrawable rowBackground() {
        Context context = getContext();
        return GlassSurface.optionRow(context, 12, false);  // See-through, the shared blue
    }

    private TextView body(String text) {
        TextView view = PodUi.text(getContext(), text, 13f, PodUi.SECONDARY);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setLineSpacing(0, 1.12f);
        return view;
    }

    /** An explanation that has a shorter compact form; a null short form hides it when compact. */
    private TextView note(String full, String shortText) {
        TextView view = body(full);
        notes.add(new Note(view, full, shortText));
        return view;
    }

    /** Switches wording and spacing only; never touches any control value. */
    private void applyCompact(boolean next) {
        if (compactKnown && next == compact) return;
        compactKnown = true;
        compact = next;
        int side = dp(compact ? 12 : 20);
        setPadding(side, dp(compact ? 2 : 4), side, dp(compact ? 6 : 8));
        for (Note note : notes) {
            boolean hidden = compact && note.shortText == null;
            note.view.setVisibility(hidden ? GONE : VISIBLE);
            note.view.setText(compact && note.shortText != null ? note.shortText : note.full);
            note.view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                    (compact ? 12f : 13f) * PodUi.scale(getContext()));
        }
        // Rows may already exist when the width changes. Compact (the Pod's
        // settings) uses 34 px reset buttons; the app keeps 48 and 44. 966 (the switches looked bigger than
        // the buttons): compact switch rows are 36 px, no taller than the tabs.
        // Compact switches are the Pod's 34x20 ones.
        java.util.ArrayList<Switch> switches = new java.util.ArrayList<>(java.util.Arrays.asList(precision, hold, airTouch, pageKeys));
        switches.addAll(feelSwitches);
        for (Switch control : switches) {
            if (control == null) continue;
            control.setMinHeight(dp(compact ? 36 : 48));
            PodUi.podSwitch(control, compact);
        }
        if (reset != null) reset.setMinHeight(dp(compact ? 34 : 44));
        if (airReset != null) airReset.setMinHeight(dp(compact ? 34 : 44));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        if (MeasureSpec.getMode(widthSpec) != MeasureSpec.UNSPECIFIED) {
            int width = MeasureSpec.getSize(widthSpec);
            if (width > 0) applyCompact(width < dp(320));
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private LayoutParams rowParams(int top) {
        LayoutParams params = lp(-1, -2, top);
        params.setMarginStart(-dp(10));
        params.setMarginEnd(-dp(10));
        return params;
    }

    private LayoutParams lp(int width, int height, int top) {
        LayoutParams params = new LayoutParams(
                width == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : width == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(width),
                height == -1 ? ViewGroup.LayoutParams.MATCH_PARENT
                        : height == -2 ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(height));
        params.topMargin = dp(top);
        return params;
    }

    private int dp(float value) { return PodUi.dp(getContext(), value); }
}
