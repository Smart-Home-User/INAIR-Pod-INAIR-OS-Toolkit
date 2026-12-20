package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Presentation only. The Activity owns preview updates, settings, permissions and every action. */
final class RemoteControlsSettingsView extends LinearLayout {
    interface Actions {
        void select(int selected);
        void keepAwake(boolean enabled);
        void allowNearby();
        void androidPermission();
        void enableBluetooth();
        void gestureGuide();
        void pairedTvs();
        void lowPowerStandby(boolean enabled);
    }

    private static final String[] NAMES = {"Bluetooth Input", "Media Controls", "Remotes"};
    private static final String[] PURPOSE = {
            "Use the Pod as a mouse for another device.",
            "Control playback on the Pod and supported network devices.",
            "Choose an LG TV on the Pod to control volume, channels, inputs and navigation."};
    private static final int CONTENT_MAX_DP = 1224;
    private static final int SEGMENT_GAP = 2, SEGMENT_PAD = 8, FORM_SIDE = 16;  // Segments share one track

    /** Centers and caps the page content; the surrounding scroll view stays full width. */
    private static final class Column extends LinearLayout {
        Column(Context c) { super(c); setOrientation(VERTICAL); }
        @Override protected void onMeasure(int w, int h) {
            int cap = Math.min(MeasureSpec.getSize(w), PodUi.dp(getContext(), CONTENT_MAX_DP));
            super.onMeasure(MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY), h);
        }
    }

    private final Actions actions;
    private final ToolkitScrollView scroll;
    private final LinearLayout segments;
    private final Button[] items = new Button[NAMES.length];
    private final LinearLayout group;
    private final TextView name, purpose, status, awakeNote, permissionText, standbyNote;
    private final LinearLayout bluetoothSection, mediaSection, tvSection, setupBlock;
    private final Button allowNearby, androidPermission, enableBluetooth, gestureGuide;
    private final Switch awake, standby;
    private final PodSetupLayout setup;
    private int viewportHeight;
    private int selected = -1;
    private boolean binding;
    private boolean permissionGranted, grantBusy, showEnable;
    private String permissionStatus = "";

    RemoteControlsSettingsView(Context context, View preview, BluetoothMouseSettingsPanel pointerSettings,
            MediaControlsSettingsPanel mediaSettings, Actions actions) {
        super(context);
        this.actions = actions;
        setOrientation(VERTICAL);
        Context c = context;

        scroll = new ToolkitScrollView(c);
        scroll.setTag("remote-settings-scroll");
        scroll.setAdaptiveRailGutter(true);
        scroll.setFillViewport(false);
        addView(scroll, new LayoutParams(-1, -1));

        Column page = new Column(c);
        page.setPadding(d(16), d(8), 0, d(16)); // The right inset is the setup layout's (setEdgeInset)
        scroll.addView(page, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));

        segments = new LinearLayout(c);
        PodUi.styleSegmentTrack(segments, false, GlassSurface.PAGE_FILL);  // One see-through track
        segments.setTag("remote-settings-selector");
        for (int i = 0; i < NAMES.length; i++) {
            final int index = i;
            Button b = PodUi.button(c, NAMES[i], false);
            b.setTag("remote-settings-segment-" + i);
            b.setBackground(PodUi.trackSegmentBackground(c, 12, 0));
            b.setTextColor(PodUi.segmentText());
            b.setStateListAnimator(null);
            b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 13f * PodUi.scale(c));
            b.setMaxLines(3);
            b.setSingleLine(false);
            b.setPadding(d(SEGMENT_PAD), d(4), d(SEGMENT_PAD), d(4));
            b.setMinWidth(0); b.setMinimumWidth(0);
            b.setMinHeight(d(48)); b.setMinimumHeight(d(48));
            b.setContentDescription(NAMES[i]);
            b.setOnClickListener(v -> { if (!binding && this.actions != null) this.actions.select(index); });
            LayoutParams p = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
            if (i > 0) p.setMarginStart(d(SEGMENT_GAP));
            segments.addView(b, p);
            items[i] = b;
        }

        // One form surface. Horizontal padding is supplied per child so the embedded pointer panel,
        // which pads itself, is not padded twice.
        group = new LinearLayout(c);
        group.setOrientation(VERTICAL);
        group.setPadding(0, d(16), 0, d(16));
        group.setBackground(PodUi.pageCard(12, c));
        group.setTag("remote-settings-card");

        name = PodUi.readingText(c, NAMES[0], 16, PodUi.TEXT);
        name.setTag("remote-settings-name");
        name.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        name.setGravity(Gravity.START | Gravity.TOP);
        purpose = PodUi.readingText(c, PURPOSE[0], 14, PodUi.SECONDARY);
        purpose.setTag("remote-settings-purpose");
        purpose.setGravity(Gravity.START | Gravity.TOP);
        status = PodUi.readingText(c, "", 14, PodUi.TEXT);
        status.setTag("remote-settings-status");
        status.setGravity(Gravity.START | Gravity.TOP);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(GONE);

        // Bluetooth section: the supplied pointer panel, then setup actions.
        bluetoothSection = new LinearLayout(c);
        bluetoothSection.setOrientation(VERTICAL);
        bluetoothSection.setTag("remote-settings-bluetooth-section");
        bluetoothSection.addView(pointerSettings, new LinearLayout.LayoutParams(-1, -2));

        setupBlock = new LinearLayout(c);
        setupBlock.setOrientation(VERTICAL);
        setupBlock.setTag("remote-settings-setup");
        setupBlock.setPadding(d(FORM_SIDE), 0, d(FORM_SIDE), 0);
        permissionText = PodUi.readingText(c, "", 13, PodUi.TEXT);
        permissionText.setTag("remote-settings-permission-status");
        permissionText.setGravity(Gravity.START | Gravity.TOP);
        permissionText.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        permissionText.setVisibility(GONE);
        setupBlock.addView(permissionText, lp(0));
        allowNearby = action(c, "Allow nearby devices", true, "remote-settings-allow-nearby",
                () -> this.actions.allowNearby());
        androidPermission = action(c, "Use Android permission prompt", false, "remote-settings-android-permission",
                () -> this.actions.androidPermission());
        enableBluetooth = action(c, "Turn on Bluetooth", false, "remote-settings-enable-bluetooth",
                () -> this.actions.enableBluetooth());
        gestureGuide = action(c, "Gesture guide", false, "remote-settings-gesture-guide",
                () -> this.actions.gestureGuide());
        setupBlock.addView(allowNearby, lp(8));
        setupBlock.addView(androidPermission, lp(8));
        setupBlock.addView(enableBluetooth, lp(8));
        setupBlock.addView(gestureGuide, lp(8));
        bluetoothSection.addView(setupBlock, new LinearLayout.LayoutParams(-1, -2));

        mediaSection = new LinearLayout(c);
        mediaSection.setOrientation(VERTICAL);
        mediaSection.setTag("remote-settings-media-section");
        mediaSection.setPadding(d(FORM_SIDE), 0, d(FORM_SIDE), 0);
        mediaSection.addView(mediaSettings, new LinearLayout.LayoutParams(-1, -2));

        tvSection=new LinearLayout(c);tvSection.setOrientation(VERTICAL);
        tvSection.setPadding(d(FORM_SIDE),0,d(FORM_SIDE),0);
        tvSection.addView(action(c,"Network media controls",false,"remote-tv-network",()->this.actions.select(1)));
        tvSection.addView(action(c,"Paired devices",false,"remote-tv-paired",()->this.actions.pairedTvs()));
        View divider = new View(c);
        divider.setBackgroundColor(PodUi.PAGE_CARD_BORDER);
        divider.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        awake = new Switch(c);
        awake.setText("Keep screen awake in Remote Controls");
        PodUi.styleSwitch(awake);
        awake.setTag("remote-settings-keep-awake");
        awake.setMinHeight(d(48));
        awake.setPadding(d(10), d(4), d(10), d(4));
        awake.setBackground(rowBackground(c));
        awake.setDefaultFocusHighlightEnabled(false);
        awake.setContentDescription("Keep screen awake in Remote Controls");
        awake.setOnCheckedChangeListener((v, on) -> {
            if (!binding && this.actions != null) this.actions.keepAwake(on);
        });
        awakeNote = PodUi.readingText(c, "Applies to both remote controls while their Pod pages are open.",
                13, PodUi.SECONDARY);
        awakeNote.setTag("remote-settings-keep-awake-note");
        awakeNote.setGravity(Gravity.START | Gravity.TOP);

        add(name, 0, FORM_SIDE);
        add(purpose, 4, FORM_SIDE);
        add(status, 8, FORM_SIDE);
        add(bluetoothSection, 8, 0);
        add(mediaSection, 8, 0);
        add(tvSection,8,0);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, Math.max(1, d(1)));
        line.topMargin = d(16);
        line.setMarginStart(d(FORM_SIDE));
        line.setMarginEnd(d(FORM_SIDE));
        group.addView(divider, line);
        // The switch carries its own 10 units of padding, so a 6-unit margin aligns its label at 16.
        add(awake, 12, FORM_SIDE - 10);
        add(awakeNote, 2, FORM_SIDE);

        // Android's Low Power Standby (network remotes only): a live value, changed through Shizuku or Root.
        standby = new Switch(c);
        standby.setText(LowPowerStandby.title(true));
        PodUi.styleSwitch(standby);
        standby.setTag("remote-settings-low-power-standby");
        standby.setMinHeight(d(48));
        standby.setPadding(d(10), d(4), d(10), d(4));
        standby.setBackground(rowBackground(c));
        standby.setDefaultFocusHighlightEnabled(false);
        standby.setContentDescription(LowPowerStandby.description());
        standby.setOnCheckedChangeListener((v, on) -> {
            if (!binding && this.actions != null) this.actions.lowPowerStandby(on);
        });
        standbyNote = PodUi.readingText(c, "", 13, PodUi.SECONDARY);
        standbyNote.setText(PodUi.withRequires(LowPowerStandby.NOTE, LowPowerStandby.NEEDS));
        standbyNote.setTag("remote-settings-low-power-standby-note");
        standbyNote.setGravity(Gravity.START | Gravity.TOP);
        standbyNote.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(standby, 8, FORM_SIDE - 10);
        add(standbyNote, 2, FORM_SIDE);

        LinearLayout previewColumn = new LinearLayout(c);
        previewColumn.setOrientation(VERTICAL);
        previewColumn.addView(segments, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(-1, -2);
        box.topMargin = d(12);
        previewColumn.addView(new PodSetupPreview(c, preview, "remote-settings-preview-caption",
                new PodSetupPreview.Room() {
                    public int viewport() { return viewportHeight; }
                    public boolean stacked() { return RemoteControlsSettingsView.this.setup.getOrientation() == VERTICAL; }
                    public int reserved() { return d(52 + 12) + segments.getMeasuredHeight(); }
                }), box);
        setup = new PodSetupLayout(c, previewColumn, group);
        setup.setSideBySideFrom(600);
        // Two wrapped labels stay readable from about 300 units.
        setup.setPreviewMinimum(300);
        setup.setEdgeInset(d(16));
        page.addView(setup, new LinearLayout.LayoutParams(-1, -2));

        applySelection(0);
        applySetup();
    }

    private int d(float v) { return PodUi.dp(getContext(), v); }

    private LinearLayout.LayoutParams lp(int topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = d(topDp);
        return p;
    }

    private void add(View v, int topDp, int sideDp) {
        LinearLayout.LayoutParams p = lp(topDp);
        p.setMarginStart(d(sideDp));
        p.setMarginEnd(d(sideDp));
        group.addView(v, p);
    }

    private Button action(Context c, String text, boolean primary, String tag, Runnable run) {
        Button b = PodUi.pageButton(c, text, primary);
        b.setTag(tag);
        b.setMinHeight(d(48)); b.setMinimumHeight(d(48));
        b.setMaxLines(3);
        b.setContentDescription(text);
        b.setOnClickListener(v -> { if (!binding && this.actions != null) run.run(); });
        return b;
    }

    /** Invisible at rest; blue focus and press, neutral hover, like the Bluetooth Mouse rows. */
    private static StateListDrawable rowBackground(Context c) {
        return GlassSurface.optionRow(c, 12, false);  // See-through, the shared blue
    }

    @Override protected void onMeasure(int w, int h) {
        viewportHeight = MeasureSpec.getMode(h) == MeasureSpec.UNSPECIFIED ? 0 : MeasureSpec.getSize(h);
        super.onMeasure(w, h);
    }

    /** Binds Activity state without callbacks; only changed values touch the views. */
    void setState(int selected, boolean keepAwake, String status) {
        boolean was = binding;
        binding = true;
        try {
            applySelection(selected>=0&&selected<NAMES.length?selected:0);
            if (awake.isChecked() != keepAwake) awake.setChecked(keepAwake);
            String s = status == null ? "" : status.trim();
            boolean visible = !s.isEmpty();
            int want = visible ? VISIBLE : GONE;
            if (this.status.getVisibility() != want) this.status.setVisibility(want);
            if (visible && !s.contentEquals(this.status.getText())) this.status.setText(s);
        } finally {
            binding = was;
        }
    }

    /**
     * Binds Low Power Standby without callbacks: 1 on, 0 off, -1 unknown; the switch is off limits while it can't
     * be changed or a change is going. {@code note} replaces the usual explanation when not empty.
     */
    void setStandby(int value, boolean changeable, boolean busy, String note) {
        boolean was = binding;
        binding = true;
        try {
            boolean on = value == 1;
            if (standby.isChecked() != on) standby.setChecked(on);
            boolean enabled = changeable && value >= 0 && !busy;
            if (standby.isEnabled() != enabled) {
                standby.setEnabled(enabled);
                standby.setText(LowPowerStandby.title(enabled));
            }
            CharSequence s = note == null || note.trim().isEmpty() ? PodUi.withRequires(LowPowerStandby.NOTE, LowPowerStandby.NEEDS) : note.trim();
            if (!s.toString().contentEquals(standbyNote.getText())) standbyNote.setText(s);
        } finally {
            binding = was;
        }
    }

    /** Binds Bluetooth setup affordances from the host; invokes no action and leaves pointer controls alone. */
    void setBluetoothSetupState(boolean permissionGranted, boolean grantBusy, boolean showEnableBluetooth,
            String permissionStatus) {
        String s = permissionStatus == null ? "" : permissionStatus.trim();
        if (this.permissionGranted == permissionGranted && this.grantBusy == grantBusy
                && this.showEnable == showEnableBluetooth && this.permissionStatus.equals(s)) return;
        this.permissionGranted = permissionGranted;
        this.grantBusy = grantBusy;
        this.showEnable = showEnableBluetooth;
        this.permissionStatus = s;
        applySetup();
    }

    private void applySetup() {
        setVisible(allowNearby, !permissionGranted);
        setVisible(androidPermission, !permissionGranted);
        allowNearby.setEnabled(!grantBusy);
        androidPermission.setEnabled(!grantBusy);
        setVisible(enableBluetooth, showEnable);
        // Quiet once granted; busy, missing-permission and Bluetooth-off messages stay readable.
        boolean show = !permissionStatus.isEmpty() && (!permissionGranted || grantBusy || showEnable);
        setVisible(permissionText, show);
        if (show && !permissionStatus.contentEquals(permissionText.getText())) permissionText.setText(permissionStatus);
    }

    private static void setVisible(View v, boolean on) {
        int want = on ? VISIBLE : GONE;
        if (v.getVisibility() != want) v.setVisibility(want);
    }

    private void applySelection(int index) {
        if (index == selected) return;
        selected = index;
        for (int i = 0; i < items.length; i++) {
            boolean on = i == index;
            items[i].setSelected(on);
            items[i].setContentDescription(on ? NAMES[i] + ", selected" : NAMES[i]);
        }
        name.setText(NAMES[index]);
        purpose.setText(PURPOSE[index]);
        setVisible(bluetoothSection, index == 0);
        setVisible(mediaSection, index == 1);
        setVisible(tvSection,index==2);
        // Low Power Standby pauses network remotes only, not Bluetooth Input.
        setVisible(standby, index != 0);
        setVisible(standbyNote, index != 0);
    }

    /** The segmented selector has no menu to close. */
    boolean closeMenus() { return false; }
}
