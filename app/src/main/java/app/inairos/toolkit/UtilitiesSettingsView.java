package app.inairos.toolkit;
import android.content.Context;
import android.view.*;
import android.widget.*;
/** Presentation only: no sensors, microphone, permission or preference operations. */
final class UtilitiesSettingsView extends LinearLayout {
    interface Actions { void select(int selected);void relativeZero();void soundToggle();void soundCalibration();void soundReset();void compassGuide();void magneticBaseline();void magneticReset();void openMain();
        /** Temporary Sound Meter input comparison switch. */
        default void soundWeighting() {}
        /** Slow / Fast time weighting. */
        default void soundResponse() {}
        /** The high-pitch correction Auto or Off. */
        default void soundTrebleBoost() {}
        /** Compass north reference and the offset true north uses. */
        default void northToggle() {} default void offsetFromLocation() {} default void offsetManual() {}
        /** Magnetometer alert threshold and response (same settings as the Pod's Magnetometer Settings). */
        default void magnetAlert() {} default void magnetResponse() {} }

    private static final String[] NAMES = {"Bubble Level", "Sound Meter", "Compass", "Magnetometer"};
    /** What a settings search for the high-pitch correction finds (its button's label starts with it). */
    static final String TREBLE_FIND = "High-pitch correction";

    /** The tool a settings search result opens on: the one it names, Sound Meter for the correction, else the first. */
    static int toolForSearch(String find) {
        if (find == null) return 0;
        if (find.startsWith(TREBLE_FIND)) return 1;
        for (int i = 0; i < NAMES.length; i++) if (find.startsWith(NAMES[i])) return i;
        return 0;
    }
    /** The Sound Meter's note: an estimate, when the microphone is used, which way to point the Pod, and what reads low. */
    static final String SOUND_NOTE = "Readings are estimates. Point the small hole in the middle of the Pod's top edge at "
            + "the sound. Very high-pitched sounds, like whistles, read low. The microphone is used only while this page "
            + "is open.";
    private static final int CONTENT_MAX_DP = 1224;

    /** Centers and caps the page content; the surrounding scroll view stays full width. */
    private static final class Column extends LinearLayout {
        Column(Context c) { super(c); setOrientation(VERTICAL); }
        @Override protected void onMeasure(int w, int h) {
            int cap = Math.min(MeasureSpec.getSize(w), PodUi.dp(getContext(), CONTENT_MAX_DP));
            super.onMeasure(MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY), h);
        }
    }

    /** Four-way tool selector spanning the preview column; one shared text size keeps every label whole. */
    private final class Segments extends LinearLayout {
        private final Button[] items = new Button[NAMES.length];
        private float fittedPx = -1;
        Segments(Context c) {
            super(c);
            PodUi.styleSegmentTrack(this, false, GlassSurface.PAGE_FILL);  // One see-through track
            setTag("utility-selector");
            for (int i = 0; i < NAMES.length; i++) {
                final int index = i;
                Button b = PodUi.button(c, NAMES[i], false);
                b.setTag("utility-segment-" + i);
                b.setBackground(PodUi.trackSegmentBackground(c, 12, 0));
                b.setTextColor(PodUi.segmentText());
                b.setStateListAnimator(null);
                b.setMaxLines(2);
                b.setPadding(d(SEGMENT_PAD), d(4), d(SEGMENT_PAD), d(4));
                b.setMinWidth(0); b.setMinimumWidth(0);
                b.setMinHeight(d(48)); b.setMinimumHeight(d(48));
                b.setOnClickListener(v -> { if (actions != null) actions.select(index); });
                LayoutParams p = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
                if (i > 0) p.setMarginStart(d(SEGMENT_GAP));
                addView(b, p);
                items[i] = b;
            }
        }
        void select(int index) { for (int i = 0; i < items.length; i++) items[i].setSelected(i == index); }
        @Override protected void onMeasure(int w, int h) {
            int width = MeasureSpec.getSize(w);
            int room = (width - getPaddingLeft() - getPaddingRight() - d(SEGMENT_GAP) * (items.length - 1))
                    / items.length - d(SEGMENT_PAD) * 2;
            float px = fit(room);
            if (px != fittedPx) {
                fittedPx = px;
                for (Button b : items) b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, px);
            }
            super.onMeasure(w, h);
        }
        /** Largest size up to 13 where each label fits on one line, or on two lines broken at its space. */
        private float fit(int room) {
            android.graphics.Paint paint = new android.graphics.Paint(items[0].getPaint());
            float scale = PodUi.scale(getContext());
            for (float sp = 13f; sp > 10.5f; sp -= .5f) {
                paint.setTextSize(sp * scale);
                boolean fits = true;
                for (String name : NAMES) {
                    if (paint.measureText(name) <= room) continue;
                    for (String word : name.split(" ")) if (paint.measureText(word) > room) fits = false;
                }
                if (fits) return sp * scale;
            }
            return 10.5f * scale;
        }
    }

    private static final int SEGMENT_GAP = 2, SEGMENT_PAD = 6;  // Segments share one track
    private final Actions actions;
    private final Segments segments;
    private final ToolkitScrollView scroll;
    private final LinearLayout group;
    private final TextView status, reading, quality, detail, note, mic;
    private final Button zero, soundToggle, soundCalibration, soundReset, soundWeighting, soundResponse, soundTrebleBoost, compassGuide,
            magneticBaseline, magneticReset, openMain, compassNorth, offsetLocation, offsetManual,
            magneticAlert, magneticResponse;
    private final TextView northOffset;
    private final PodSetupLayout setup;
    private int viewportHeight;
    private UtilitiesSettingsState last;

    UtilitiesSettingsView(Context c,View preview,Actions actions){
        super(c);
        this.actions = actions;
        setOrientation(VERTICAL);

        scroll = new ToolkitScrollView(c);
        scroll.setTag("utilities-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setFillViewport(false);
        addView(scroll, new LayoutParams(-1, -1));

        Column page = new Column(c);
        page.setPadding(d(16), d(8), 0, d(16)); // The right inset is the setup layout's (setEdgeInset)
        FrameLayout.LayoutParams pageParams = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL);
        scroll.addView(page, pageParams);

        group = new LinearLayout(c);
        group.setOrientation(VERTICAL);
        group.setPadding(d(16), d(16), d(16), d(16));
        group.setBackground(PodUi.pageCard(12, c));
        group.setVisibility(GONE);

        status = text(c, 14, PodUi.SECONDARY, false);
        status.setTag("utility-status");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        reading = text(c, 16, PodUi.TEXT, true);
        reading.setTag("utility-reading");
        quality = text(c, 14, PodUi.SECONDARY, false);
        quality.setTag("utility-quality");
        detail = text(c, 13, PodUi.SECONDARY, false);
        mic = text(c, 13, PodUi.TEXT, false);
        mic.setTag("utility-microphone");
        note = text(c, 13, PodUi.SECONDARY, false);

        zero = button(c, "Set relative zero", true, "utility-zero", v -> actions.relativeZero());
        soundToggle = button(c, "Start live reading", true, "utility-sound-toggle", v -> actions.soundToggle());
        soundCalibration = button(c, "Calibration", false, "utility-sound-calibration", v -> actions.soundCalibration());
        soundCalibration.setContentDescription("Sound meter calibration");
        soundReset = button(c, "Reset min/max", false, "utility-sound-reset", v -> actions.soundReset());
        soundReset.setContentDescription("Reset sound meter minimum and maximum");
        // The Sound Meter measures with one input (Raw first); this button switches A / C / Z weighting.
        soundWeighting = button(c, "Weighting: dB(A) (tap to change)", false, "utility-sound-weighting", v -> actions.soundWeighting());
        // Time weighting, Slow (1 s, default) or Fast (125 ms).
        soundResponse = button(c, "Response: Slow (tap to change)", false, "utility-sound-response", v -> actions.soundResponse());
        // The high-pitch correction for the Pod's microphone (Auto by default); Off to compare with a reference meter.
        soundTrebleBoost = button(c, "High-pitch correction: Auto (tap to change)", false, "utility-sound-treble", v -> actions.soundTrebleBoost());
        compassGuide = button(c, "Calibration guide", true, "utility-compass-guide", v -> actions.compassGuide());
        compassNorth = button(c, "North: Magnetic north (tap to change)", false, "utility-compass-north", v -> actions.northToggle());
        northOffset = text(c, 13, PodUi.SECONDARY, false);
        northOffset.setTag("utility-compass-offset");
        offsetLocation = button(c, "Get offset from my location", false, "utility-compass-offset-location", v -> actions.offsetFromLocation());
        offsetManual = button(c, "Enter offset manually", false, "utility-compass-offset-manual", v -> actions.offsetManual());
        magneticBaseline = button(c, "Set baseline", true, "utility-magnetic-baseline", v -> actions.magneticBaseline());
        magneticReset = button(c, "Reset readings", false, "utility-magnetic-reset", v -> actions.magneticReset());
        // Vibrate when the field changes by this much; Slow / Fast smoothing.
        magneticAlert = button(c, "Alert: ±20 µT (tap to change)", false, "utility-magnetic-alert", v -> actions.magnetAlert());
        magneticResponse = button(c, "Response: Slow (tap to change)", false, "utility-magnetic-response", v -> actions.magnetResponse());
        openMain = button(c, "Open main page", true, "utility-open-main", v -> actions.openMain());

        // Sound actions sit before the long copy; they are hidden for the other tools.
        // The selected segment and the Pod preview already name the tool, so the card has no heading.
        add(status, 0);
        add(soundToggle, 12); add(soundCalibration, 8); add(soundReset, 8); add(soundWeighting, 8); add(soundResponse, 8); add(soundTrebleBoost, 8);
        add(reading, 8); add(quality, 8); add(detail, 8);
        add(mic, 12); add(note, 8);
        add(zero, 16);
        add(compassGuide, 16);
        add(compassNorth, 8); add(northOffset, 8); add(offsetLocation, 8); add(offsetManual, 8);
        add(magneticBaseline, 16); add(magneticReset, 8); add(magneticAlert, 8); add(magneticResponse, 8); add(openMain, 16);

        Button accuracy = button(c, "Accuracy", false, "utility-accuracy", v ->
                ToolkitDialog.builder(c).setTitle("Utilities accuracy")
                        .setMessage(UtilityAccuracyArtwork.details()).setPositiveButton("Close", null).show());
        accuracy.setTextColor(PodUi.CYAN);
        accuracy.setVisibility(VISIBLE);
        add(accuracy, 12);

        segments = new Segments(c);
        segments.select(0);
        LinearLayout previewColumn = new LinearLayout(c);
        previewColumn.setOrientation(VERTICAL);
        previewColumn.addView(segments, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(-1, -2);
        boxParams.topMargin = d(12);
        previewColumn.addView(new PodSetupPreview(c, preview, "utility-preview-caption", new PodSetupPreview.Room() {
            public int viewport() { return viewportHeight; }
            public boolean stacked() { return UtilitiesSettingsView.this.setup.getOrientation() == VERTICAL; }
            public int reserved() { return d(52 + 12) + segments.getMeasuredHeight(); }
        }), boxParams);
        setup = new PodSetupLayout(c, previewColumn, group);
        // Landscape Pod windows (about 700 units) show the preview beside the controls.
        setup.setSideBySideFrom(600);
        // The four tool names need about 350 units to stay whole at the smallest tab text.
        setup.setPreviewMinimum(350);
        setup.setEdgeInset(d(16));
        page.addView(setup, new LinearLayout.LayoutParams(-1, -2));
    }

    private int d(float v) { return PodUi.dp(getContext(), v); }

    private TextView text(Context c, float sp, int color, boolean medium) {
        TextView t = PodUi.readingText(c, "", sp, color);
        t.setGravity(Gravity.START | Gravity.TOP);
        if (medium) t.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        t.setVisibility(GONE);
        return t;
    }

    private Button button(Context c, String label, boolean primary, String tag, View.OnClickListener click) {
        Button b = PodUi.pageButton(c, label, primary);
        b.setTag(tag);
        b.setMinHeight(d(48));
        b.setMinimumHeight(d(48));
        b.setContentDescription(label);
        b.setMaxLines(3);
        b.setVisibility(GONE);
        b.setOnClickListener(v -> { if (actions != null) click.onClick(v); });
        return b;
    }

    private void add(View v, int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = d(topDp);
        group.addView(v, p);
    }

    @Override protected void onMeasure(int w, int h) {
        viewportHeight = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(h);
        super.onMeasure(w, h);
    }

    void setState(UtilitiesSettingsState s){
        if (s == null || s.equals(last)) return;
        last = s;
        int sel = Math.max(0, Math.min(3, s.selected()));
        boolean sound = sel == 1;
        boolean stopped = !sound && !s.serviceAvailable();
        segments.select(sel);
        group.setVisibility(VISIBLE);

        String statusText = s.status();
        if (sound) {
            String micState = !s.microphonePermission() ? "Microphone not allowed"
                    : s.soundRequested() ? "Microphone on" : "Microphone off";
            statusText = s.soundRequested() && s.microphonePermission()
                    ? micState + " - " + (s.live() ? "Live" : "Checking microphone".equals(s.status()) ? "Checking input" : s.status()) : micState;
        }
        show(status, statusText, true);
        status.setTextColor(s.live() && !stopped ? PodUi.SUCCESS : PodUi.SECONDARY);
        // The sound reading is already in the preview; Bubble Level's reference is a plain body line.
        show(reading, s.reading(), !stopped && !sound);
        if (sel == 0) {
            reading.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,14f*PodUi.scale(getContext()));
            reading.setTypeface(android.graphics.Typeface.DEFAULT);
            reading.setTextColor(PodUi.SECONDARY);
        } else {
            reading.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,16f*PodUi.scale(getContext()));
            reading.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            reading.setTextColor(PodUi.TEXT);
        }
        show(quality, s.quality(), !stopped);
        show(detail, s.detail(), !stopped);

        show(mic, sound && !s.microphonePermission()
                ? "Nothing is listened to until you allow the microphone and start live reading." : null, sound);

        String noteText;
        if (stopped) noteText = "Live sensor preview is unavailable. Check the Toolkit service on the main page, or close another Utilities page.";
        else if (sel == 0) noteText = "Relative zero uses the Pod's current placement as the reference. It is not a certified surface calibration.";
        else if (sel == 1) noteText = SOUND_NOTE;
        else if (sel == 2) noteText = "Move the Pod slowly and keep it away from magnets and metal. Reported accuracy is sensor feedback.";
        else noteText = "A baseline is a relative field reference, not a factory calibration.";
        show(note, noteText, true);

        boolean on = !stopped;
        show(zero, sel == 0 && on);
        enable(zero, s.serviceAvailable() && !s.levelCalibrating());
        label(zero, s.levelCalibrating() ? "Measuring zero..." : s.levelRelative() ? "Clear relative zero" : "Set relative zero");

        show(soundToggle, sound);
        label(soundToggle, !s.microphonePermission() ? "Allow microphone"
                : s.soundRequested() ? "Stop live reading" : "Start live reading");
        show(soundCalibration, sound);
        enable(soundCalibration, s.canCalibrateSound());
        show(soundReset, sound);
        enable(soundReset, s.soundRequested());
        show(soundWeighting, sound);
        label(soundWeighting, "Weighting: " + (s.soundWeighting() == null || s.soundWeighting().isEmpty()
                ? SoundWeighting.unit(SoundWeighting.A) : s.soundWeighting()) + " (tap to change)");
        show(soundResponse, sound);
        label(soundResponse, "Response: " + (s.soundResponse() == null || s.soundResponse().isEmpty()
                ? SoundResponse.label(SoundResponse.SLOW) : s.soundResponse()) + " (tap to change)");
        show(soundTrebleBoost, sound);
        label(soundTrebleBoost, "High-pitch correction: " + (s.soundTrebleBoost() == null || s.soundTrebleBoost().isEmpty()
                ? "Auto" : s.soundTrebleBoost()) + " (tap to change)");

        show(compassGuide, sel == 2 && on);
        enable(compassGuide, s.serviceAvailable());
        label(compassGuide, s.compassGuide() ? "Back to compass" : "Calibration guide");
        // North reference (the Pod compass dropdown changes the same setting).
        boolean compass = sel == 2;
        show(compassNorth, compass);
        label(compassNorth, "North: " + (s.trueNorth() ? "True north" : "Magnetic north") + " (tap to change)");
        // A search can take up to 3 minutes; the same button stops it.
        show(northOffset, s.locating()
                ? "Searching for up to 3 minutes. Keep the Pod by a window or outdoors, and keep this screen open."
                : s.northOffset() == null || s.northOffset().isEmpty()
                ? "No offset yet. True north needs your area's magnetic offset: get it from your location or enter it."
                : "Offset: " + s.northOffset(), compass && s.trueNorth());
        show(offsetLocation, compass && s.trueNorth());
        enable(offsetLocation, true);
        label(offsetLocation, s.locating() ? "Searching... tap to stop" : "Get offset from my location");
        show(offsetManual, compass && s.trueNorth());

        show(magneticBaseline, sel == 3 && on);
        enable(magneticBaseline, s.serviceAvailable() && s.live());
        label(magneticBaseline, s.magneticBaseline() ? "Clear baseline" : "Set baseline");
        show(magneticReset, sel == 3 && on);
        enable(magneticReset, s.serviceAvailable());
        // Settings work without the live preview (saved for the Pod widget).
        show(magneticAlert, sel == 3);
        label(magneticAlert, "Alert: " + (s.magnetAlert() == null || s.magnetAlert().isEmpty()
                ? MagnetLayout.alertValue(MagnetLayout.ALERT_DEFAULT) : s.magnetAlert()) + " (tap to change)");
        show(magneticResponse, sel == 3);
        label(magneticResponse, "Response: " + (s.magnetResponse() == null || s.magnetResponse().isEmpty()
                ? SoundResponse.label(MagnetLayout.RESPONSE_DEFAULT) : s.magnetResponse()) + " (tap to change)");

        show(openMain, stopped);
    }

    private static void show(TextView t, String value, boolean visible) {
        String v = value == null ? "" : value;
        boolean vis = visible && !v.isEmpty();
        int want = vis ? VISIBLE : GONE;
        if (t.getVisibility() != want) t.setVisibility(want);
        if (vis && !v.contentEquals(t.getText())) t.setText(v);
    }

    private static void show(View v, boolean visible) {
        int want = visible ? VISIBLE : GONE;
        if (v.getVisibility() != want) v.setVisibility(want);
    }

    private static void enable(View v, boolean enabled) {
        if (v.isEnabled() != enabled) v.setEnabled(enabled);
    }

    private static void label(Button b, String text) {
        if (!text.contentEquals(b.getText())) {
            b.setText(text);
            b.setContentDescription(text);
        }
    }

    /** The segmented selector has no menu to close. */
    boolean closeMenus(){ return false; }
}
