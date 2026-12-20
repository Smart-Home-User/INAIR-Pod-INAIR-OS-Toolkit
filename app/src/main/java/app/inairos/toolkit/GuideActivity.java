package app.inairos.toolkit;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class GuideActivity extends ToolkitActivity {
    private static final int STEP_COLOR = Color.rgb(120, 178, 255);
    /** Size of each section link's icon, in layout units. */
    private static final float NAV_ICON_DP = 24f;
    /** Gesture mode name (TRACKPAD, SCROLL, ...) or NATIVE; anything else opens Overview. */
    static final String EXTRA_MODE = "guide_mode";

    static android.content.Intent intentFor(android.content.Context context, String mode) {
        return new android.content.Intent(context, GuideActivity.class).putExtra(EXTRA_MODE, mode);
    }

    /** The guide mode for what the Pod is doing now; null opens the Overview. */
    static String currentMode(android.content.Context context) {
        AppPreferences.ControllerState state = AppPreferences.getControllerState(context);
        if (state == AppPreferences.ControllerState.ACTIVE) return AppPreferences.getGestureMode(context);
        if (state == AppPreferences.ControllerState.NATIVE) return "NATIVE";
        return null;
    }

    static final String[] SECTIONS = {
            "Overview", "Button shortcuts", "Native Air Mouse", "Trackpad", "Scroll",
            "Swipe", "D-pad", "Media", "Window distance", "Volume", "Reader", "Draw"
    };

    /** Section index for a mode: matches the order of SECTIONS. */
    static int sectionFor(String mode) {
        if (mode == null) return 0;
        switch (mode) {
            case "NATIVE": return 2;
            case "TRACKPAD": return 3;
            case "SCROLL": return 4;
            case "SWIPE": return 5;
            case "DPAD": return 6;
            case "MEDIA": return 7;
            case "WINDOW_DISTANCE": return 8;
            case "VOLUME": return 9;
            case "READER": return 10;
            case "DRAW": return 11;
            default: return 0;
        }
    }

    private GuideView guide;
    private ExternalDisplayMonitor guideDisplays;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        guide = new GuideView();
        if(state==null){int section=sectionFor(getIntent().getStringExtra(EXTRA_MODE));
            if(section>0){guide.page=section;guide.refresh(false);}}
        if(state!=null){
            int page = java.util.Arrays.asList(SECTIONS).indexOf(state.getString("guide_section"));
            if (page < 0) {
                page = state.getInt("guide_page", 0);
                if (page >= 8) page++; // Older guides placed Volume immediately after Media.
            }
            guide.page=Math.max(0,Math.min(guide.modes.length-1,page));
            if(state.containsKey("guide_preview_external"))guide.previewExternal=state.getBoolean("guide_preview_external");guide.refresh(false);}
        setContentView(guide);
        PodUi.immersive(guide);
        guide.requestFocus();
        guideDisplays = new ExternalDisplayMonitor(this, connected -> {
            if (guide != null) guide.refresh(false);
        });
    }

    @Override protected void onSaveInstanceState(Bundle state){if(guide!=null){state.putString("guide_section",SECTIONS[guide.page]);if(guide.previewExternal!=null)state.putBoolean("guide_preview_external",guide.previewExternal);}super.onSaveInstanceState(state);}

    @Override protected void onResume() {
        super.onResume();
        if (guideDisplays != null) guideDisplays.start();
        if (guide != null) guide.refresh(false);
    }

    @Override protected void onPause() {
        if (guideDisplays != null) guideDisplays.stop();
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            guide.moveSelection(-1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            guide.moveSelection(1);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private final class GuideView extends LinearLayout {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final String[] modes = SECTIONS;
        private int page;
        /** Null shows the active setup; otherwise the other setup is shown view-only. */
        private Boolean previewExternal;
        private boolean refocusPreview;
        private final Button[] navButtons = new Button[modes.length];
        private final View pageHeader;
        private final LinearLayout navRow;
        private final HorizontalScrollView navStrip;
        /** Narrow strip plus its edge fades and chevrons, which show only when more tabs exist. */
        private final FrameLayout stripFrame;
        private final StripEdge startEdge, endEdge;
        private final ToolkitScrollView navSidebar;
        private final LinearLayout body;
        private final ToolkitScrollView contentScroll;
        private final LinearLayout column;
        private final TextView heading;
        private final LinearLayout lineHolder;
        private final GlyphView glyph;
        private int layoutMode = -1;
        private boolean widescreenReading;

        GuideView() {
            super(GuideActivity.this);
            setOrientation(VERTICAL);
            setBackground(PodUi.pageBackground(getContext()));
            setFocusable(true);
            setFocusableInTouchMode(true);
            setDefaultFocusHighlightEnabled(false);
            setContentDescription("Gesture guide navigation");
            paint.clearShadowLayer();
            iconPaint.clearShadowLayer();

            LinearLayout header = new LinearLayout(GuideActivity.this);
            Button back = PodUi.backButton(GuideActivity.this);
            back.setOnClickListener(view -> onBackPressed());
            header.addView(back, PodUi.backLayout(GuideActivity.this));
            TextView title = PodUi.readingText(GuideActivity.this, "Gesture guides", 20,
                    PodUi.TEXT);
            header.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
            pageHeader = PodUi.pageHeader(GuideActivity.this, header, back, title,
                    "Choose a section to learn its controls.");
            addView(pageHeader, new LinearLayout.LayoutParams(-1, -2));

            // Section links share the header's surface, so header and navigation read as one
            // frame around the guide content.
            navRow = new LinearLayout(GuideActivity.this);
            for (int index = 0; index < modes.length; index++) {
                final int target = index;
                Button item = new Button(GuideActivity.this);
                item.setText(modes[index]);
                item.setAllCaps(false);
                item.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                        14f * PodUi.scale(GuideActivity.this));
                item.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                item.setIncludeFontPadding(false);
                item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                item.setSingleLine(true);
                item.setMinWidth(0);
                item.setMinimumWidth(0);
                item.setMinHeight(px(48));
                item.setMinimumHeight(px(48));
                item.setStateListAnimator(null);
                item.setElevation(0f);
                item.setDefaultFocusHighlightEnabled(false);
                NavIcon icon = new NavIcon(index);
                icon.setBounds(0, 0, px(NAV_ICON_DP), px(NAV_ICON_DP));
                item.setCompoundDrawablesRelative(icon, null, null, null);
                item.setCompoundDrawablePadding(px(12));
                item.setTextColor(new ColorStateList(new int[][]{
                        {-android.R.attr.state_enabled}, {android.R.attr.state_selected},
                        {android.R.attr.state_pressed}, {android.R.attr.state_hovered},
                        {android.R.attr.state_focused}, {}},
                        new int[]{PodUi.DISABLED_TEXT, PodUi.TEXT, PodUi.TEXT, PodUi.TEXT,
                                PodUi.TEXT, PodUi.SECONDARY}));
                item.setOnClickListener(view -> select(target));
                navButtons[index] = item;
                navRow.addView(item);
            }
            navStrip = new HorizontalScrollView(GuideActivity.this);
            // The section strip is see-through like the bar above it.
            navStrip.setHorizontalScrollBarEnabled(false);
            // Our own edge fades (below) replace the built-in fading edge.
            navStrip.setHorizontalFadingEdgeEnabled(false);
            navStrip.setContentDescription("Gesture sections. Swipe left or right for more modes.");
            stripFrame = new FrameLayout(GuideActivity.this);
            stripFrame.setTag("guide-strip-frame");
            stripFrame.addView(navStrip, new FrameLayout.LayoutParams(-1, -1));
            startEdge = new StripEdge(false);
            endEdge = new StripEdge(true);
            stripFrame.addView(startEdge, new FrameLayout.LayoutParams(px(StripEdge.WIDTH_DP), -1,
                    Gravity.START | Gravity.CENTER_VERTICAL));
            stripFrame.addView(endEdge, new FrameLayout.LayoutParams(px(StripEdge.WIDTH_DP), -1,
                    Gravity.END | Gravity.CENTER_VERTICAL));
            navStrip.setOnScrollChangeListener((view, x, y, oldX, oldY) -> updateStripEdges());
            // Visibility changes made during a layout pass can be dropped, so run after it.
            navStrip.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> post(this::updateStripEdges));
            navRow.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> post(this::updateStripEdges));
            navSidebar = new ToolkitScrollView(GuideActivity.this);
           navSidebar.setAdaptiveRailGutter(true);
            navSidebar.setPalette(PodUi.HEADER_FILL, PodUi.HEADER_BORDER, PodUi.BLUE);

            heading = PodUi.readingText(GuideActivity.this, modes[0], 22, PodUi.TEXT);
            heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            heading.setTag("guide-heading");
            glyph = new GlyphView();
            LinearLayout headingRow = new LinearLayout(GuideActivity.this);
            headingRow.setOrientation(HORIZONTAL);
            headingRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams glyphParams = new LinearLayout.LayoutParams(px(48), px(48));
            glyphParams.setMarginEnd(px(14));
            headingRow.addView(glyph, glyphParams);
            headingRow.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
            lineHolder = new LinearLayout(GuideActivity.this);
            lineHolder.setOrientation(VERTICAL);
            column = new ReadingColumn();
            column.setOrientation(VERTICAL);
            column.setPadding(px(20), px(8), px(8), px(24));
            LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
            headingParams.bottomMargin = px(14);
            column.addView(headingRow, headingParams);
            column.addView(lineHolder, new LinearLayout.LayoutParams(-1, -2));
            TextView hint = PodUi.readingText(GuideActivity.this,
                    "Choose a section, or use D-pad Up and Down.", 13, PodUi.SECONDARY);
            hint.setPadding(px(2), 0, 0, 0);
            LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(-1, -2);
            hintParams.topMargin = px(16);
            column.addView(hint, hintParams);
            contentScroll = new ToolkitScrollView(GuideActivity.this);
            contentScroll.setTag("guide-content-scroll");
            contentScroll.setFillViewport(false);
            contentScroll.setAdaptiveRailGutter(true);
            contentScroll.addView(column, new FrameLayout.LayoutParams(-1, -2,
                    Gravity.TOP | Gravity.START));

            body = new LinearLayout(GuideActivity.this);
            addView(body, new LinearLayout.LayoutParams(-1, 0, 1f));
            refresh(false);
        }

        void moveSelection(int direction) {
            page = (page + modes.length + direction) % modes.length;
            previewExternal = null;
            HapticEngine.perform(GuideActivity.this, HapticEngine.TICK);
            refresh(true);
        }

        private void select(int target) {
            if (target == page) return;
            page = target;
            previewExternal = null;
            HapticEngine.perform(GuideActivity.this, HapticEngine.TICK);
            refresh(true);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent event) {
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.getAction() == KeyEvent.ACTION_DOWN)
                    moveSelection(key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        /** Wide windows get a sidebar; narrow ones get a strip above the content. */
        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            int height = MeasureSpec.getSize(heightSpec);
            boolean nextWidescreen = width > 0 && height > 0 && width > height * 1.5f;
            if (widescreenReading != nextWidescreen) {
                widescreenReading = nextWidescreen;
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) column.getLayoutParams();
                params.gravity = Gravity.TOP | (widescreenReading
                        ? Gravity.CENTER_HORIZONTAL : Gravity.START);
                column.setLayoutParams(params);
            }
            if (width > 0) {
                int mode = width >= px(560) ? 1 : 0;
                if (mode != layoutMode) {
                    layoutMode = mode;
                    arrange(mode == 1, width);
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        private void arrange(boolean wide, int width) {
            body.removeAllViews();
            navStrip.removeAllViews();
            navSidebar.removeAllViews();
            navRow.setOrientation(wide ? VERTICAL : HORIZONTAL);
            for (Button item : navButtons) {
                LinearLayout.LayoutParams params = wide
                        ? new LinearLayout.LayoutParams(-1, -2)
                        : new LinearLayout.LayoutParams(-2, -1);
                if (wide) params.bottomMargin = px(2); else params.setMarginEnd(px(2));
                item.setLayoutParams(params);
                item.setPadding(px(wide ? 14 : 12), px(6), px(wide ? 12 : 14), px(6));
                item.setBackground(new NavBackground(wide));
            }
            int line = Math.max(1, px(1));
            if (wide) {
                navRow.setPadding(px(10), px(10), px(10), px(10));
                navSidebar.addView(navRow, new ViewGroup.LayoutParams(-1, -2));
                body.setOrientation(HORIZONTAL);
                int sidebar = Math.max(Math.min(px(220), Math.round(width * .32f)), px(190));
                body.addView(navSidebar, new LinearLayout.LayoutParams(sidebar, -1));
                View rule = new View(GuideActivity.this);
                rule.setBackgroundColor(PodUi.HEADER_EDGE);  // A faint divider beside the sidebar
                body.addView(rule, new LinearLayout.LayoutParams(line, -1));
                contentScroll.setTopEdgeDivider(false, 0, 0, PodUi.HEADER_EDGE);
                body.addView(contentScroll, new LinearLayout.LayoutParams(0, -1, 1f));
                // The header line continues only above the content, joining the sidebar's edge.
                PodUi.setHeaderEdgeStart(pageHeader, sidebar);
            } else {
                navRow.setPadding(px(8), 0, px(8), 0);
                navStrip.addView(navRow, new ViewGroup.LayoutParams(-2, -1));
                body.setOrientation(VERTICAL);
                body.addView(stripFrame, new LinearLayout.LayoutParams(-1, px(52)));
                // No fixed rule under the strip; the guide draws a faint line there once it scrolls.
                contentScroll.setTopEdgeDivider(true, 0, 0, PodUi.HEADER_EDGE);
                body.addView(contentScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
                // The strip is the header's tab row; its own bottom line ends the frame.
                PodUi.setHeaderEdgeStart(pageHeader, -1);
            }
            revealSelected();
        }

        /** Re-reads live assignments and rebuilds the selected page. Also safe for onResume. */
        void refresh(boolean resetScroll) {
            for (int index = 0; index < navButtons.length; index++) {
                navButtons[index].setSelected(index == page);
            }
            heading.setText(modes[page]);
            glyph.invalidate();
            lineHolder.removeAllViews();
            buildPage();
            if (resetScroll) contentScroll.scrollTo(0, 0);
            revealSelected();
        }

        // ---- Presentation helpers shared by every page ----

        private TextView body(String value, float size, int color, boolean medium) {
            TextView view = PodUi.readingText(GuideActivity.this, value, size, color);
            view.setGravity(Gravity.START | Gravity.TOP);
            view.setLineSpacing(px(2), 1f);
            if (medium) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            return view;
        }

        /**
         * Plain text with the first occurrence of each listed phrase set in bold. Phrases are
         * written per row, so nothing is matched inside other words; absent phrases are ignored.
         */
        private CharSequence emphasis(String value, String... phrases) {
            if (phrases == null || phrases.length == 0) return value;
            SpannableString styled = new SpannableString(value);
            for (String phrase : phrases) {
                int start = value.indexOf(phrase);
                if (start < 0) continue;
                styled.setSpan(new StyleSpan(Typeface.BOLD), start, start + phrase.length(),
                        Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            return styled;
        }

        private void purpose(String value) {
            lineHolder.addView(body(value, 14, PodUi.SECONDARY, false),
                    new LinearLayout.LayoutParams(-1, -2));
        }

        /** A labelled raised surface; rows and separators are added with row()/addRow(). */
        private LinearLayout group(String label) {
            if (label != null) {
                LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
                labelParams.topMargin = px(20);
                labelParams.bottomMargin = px(8);
                labelParams.leftMargin = px(2);
                lineHolder.addView(body(label, 13, PodUi.SECONDARY, true), labelParams);
            }
            LinearLayout box = new LinearLayout(GuideActivity.this);
            box.setOrientation(VERTICAL);
            box.setBackground(PodUi.pageCard(14, GuideActivity.this));
            box.setPadding(0, px(2), 0, px(2));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            if (label == null) params.topMargin = px(20);
            lineHolder.addView(box, params);
            return box;
        }

        private void addRow(LinearLayout box, View row) {
            if (box.getChildCount() > 0) {
                View rule = new View(GuideActivity.this);
                rule.setBackgroundColor(PodUi.BORDER);
                rule.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(
                        -1, Math.max(1, px(1)));
                ruleParams.leftMargin = px(16);
                ruleParams.rightMargin = px(16);
                box.addView(rule, ruleParams);
            }
            box.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }

        /** Informational row: plain label. Numbered "Step n" labels are soft blue. */
        private void row(LinearLayout box, String label, String result, String... bold) {
            addRow(box, new InfoRow(label, emphasis(result, bold), PodUi.TEXT));
        }

        /** Action or gesture row: soft-blue label. */
        private void gesture(LinearLayout box, String label, String result, String... bold) {
            addRow(box, new InfoRow(label, emphasis(result, bold), STEP_COLOR));
        }

        /** Prerequisite row: amber label, regular instructions. */
        private void requires(LinearLayout box, String result, String... bold) {
            addRow(box, new InfoRow("Requires", emphasis(result, bold), PodUi.WARNING));
        }

        /** Muted supporting text; used for notes that belong next to a group. */
        private void note(String value) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = px(12);
            params.leftMargin = px(2);
            lineHolder.addView(body(value, 14, PodUi.SECONDARY, false), params);
        }

        /** Important cancellation caution; amber, reserved for short single sentences. */
        private void caution(String value) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = px(8);
            params.leftMargin = px(2);
            lineHolder.addView(body(value, 14, PodUi.WARNING, false), params);
        }

        private Button actionButton(String label, boolean primary) {
            Button button = PodUi.pageButton(GuideActivity.this, label, primary);
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14f * PodUi.scale(GuideActivity.this));
            button.setMinHeight(px(48));
            button.setMinimumHeight(px(48));
            button.setMinWidth(px(48));
            button.setMinimumWidth(px(48));
            button.setPadding(px(16), px(6), px(16), px(6));
            button.setStateListAnimator(null);
            button.setElevation(0f);
            button.setDefaultFocusHighlightEnabled(false);
            return button;
        }

        private void buildPage() {
            switch (page) {
                case 0 -> buildOverview();
                case 1 -> buildShortcuts();
                case 2 -> buildNative();
                case 3 -> buildTrackpad();
                case 4 -> buildScroll();
                case 5 -> buildSwipe();
                case 6 -> buildDpad();
                case 7 -> buildMedia();
                case 8 -> buildWindowDistance();
                case 9 -> buildVolume();
                case 10 -> buildReader();
                default -> buildDraw();
            }
        }

        private void buildOverview() {
            purpose("The basics of controlling your display from the Pod.");
            LinearLayout basics = group("Start here");
            row(basics, "Center", "The center of the Pod touchscreen. Most shortcuts begin by holding it.", "holding it");
            row(basics, "Assign shortcuts", "Use Button & touch remapping to assign Home and center-touch shortcuts.");
            row(basics, "Two setups", "External display or Miracast use and Pod-only use have separate assignments.");
            LinearLayout modesGroup = group("Cycle gesture modes");
            requires(modesGroup, "Assign Cycle gesture modes to Center touch + Volume press.");
            row(modesGroup, "Step 1", "Hold center.", "Hold center");
            row(modesGroup, "Step 2", "Briefly press Volume Up for the previous mode or Volume Down for the next mode.", "Volume Up", "Volume Down");
            row(modesGroup, "Step 3", "Release both.", "Release both");
            row(modesGroup, "Open gesture list", "Assign it to a Home or edge shortcut. Finish that shortcut, then press Volume Up or Down to browse. Tap center to select. Swipe left to cancel.");
            LinearLayout longer = group("Longer holds");
            row(longer, "Volume hold", "A longer Volume hold uses the service shortcut instead, when enabled. See Button shortcuts for details.");
            LinearLayout feedback = group("Feedback");
            row(feedback, "Popups and haptics", "Set popup style and duration in Gesture settings (the gear on Custom gestures). Set haptic strength on the main screen.");
        }

        private void buildShortcuts() {
            boolean active = GuideAssignments.activeExternal(GuideActivity.this);
            if (previewExternal != null && previewExternal == active) previewExternal = null;
            boolean previewing = previewExternal != null;
            boolean shown = previewing ? previewExternal : active;
            GuideAssignments data = GuideAssignments.read(GuideActivity.this, shown);

            purpose("Your saved Home, center-touch, and edge-hold shortcuts.");
            LinearLayout.LayoutParams contextParams = new LinearLayout.LayoutParams(-1, -2);
            contextParams.topMargin = px(20);
            lineHolder.addView(body(previewing
                    ? "Previewing " + data.context + " (not active)"
                    : "Current setup: " + data.context, 14, PodUi.TEXT, true), contextParams);
            if (previewing) {
                LinearLayout.LayoutParams viewingParams = new LinearLayout.LayoutParams(-1, -2);
                viewingParams.topMargin = px(2);
                lineHolder.addView(body("Viewing only. Your assignments are unchanged.", 14,
                        PodUi.SECONDARY, false), viewingParams);
            }

            LinearLayout assigned = group("Your assigned shortcuts");
            gesture(assigned, "Long-press Home", data.home);
            gesture(assigned, "Hold center + tap Home", data.centerHome);
            gesture(assigned, "Hold center + tap Volume", data.centerVolume);
            TextView hint = body(data.volumeHint, 14, PodUi.SECONDARY, false);
            hint.setPadding(px(16), px(4), px(16), px(10));
            assigned.addView(hint, new LinearLayout.LayoutParams(-1, -2));
            if (shown) {
                LinearLayout holds = group("Pod edge holds");
                gesture(holds, "Bottom center · hold 2 seconds, then lift", data.bottomHold);
                gesture(holds, "Top center · hold 2 seconds, then lift", data.topHold);
                gesture(holds, "Left center · hold 2 seconds, then lift", data.leftHold);
                gesture(holds, "Right center · hold 2 seconds, then lift", data.rightHold);
                row(holds, "Feedback", "The countdown appears after 1 second. Native Air Mouse may also open a right-click menu.");
            }

            // Viewing never writes settings, changes the real context or sends input.
            Button preview = actionButton(previewing ? "Back to current setup"
                    : "Preview " + (active ? "Pod touchscreen only" : "external display / Miracast")
                            + " setup", false);
            preview.setTag("guide-preview-setup");
            preview.setOnClickListener(view -> {
                refocusPreview = view.hasFocus();
                previewExternal = previewExternal == null ? Boolean.valueOf(!active) : null;
                refresh(false);
            });
            LinearLayout.LayoutParams previewParams = new LinearLayout.LayoutParams(-2, -2);
            previewParams.topMargin = px(12);
            lineHolder.addView(preview, previewParams);
            if (refocusPreview) {
                refocusPreview = false;
                preview.requestFocus();
            }

            Button edit = actionButton("Edit in Button & touch remapping", true);
            edit.setTag("guide-edit-mappings");
            edit.setOnClickListener(view -> startActivity(
                    new Intent(GuideActivity.this, ButtonRemappingActivity.class)));
            LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(-2, -2);
            editParams.topMargin = px(10);
            lineHolder.addView(edit, editParams);

            LinearLayout service = group("Service shortcut");
            row(service, "Setting", data.serviceEnabled ? "Enabled" : "Off");
            requires(service, "The Service shortcut option in Button & touch remapping must be enabled, and a Shizuku or root helper must already be connected. This shortcut does not start or stop Shizuku itself.", "already be connected");
            row(service, "Step 1", "Hold the touchscreen center first.", "Hold the touchscreen center");
            row(service, "Step 2", "Hold either Volume button for 2 seconds. This starts the INAIR OS Toolkit service when it is stopped, or stops it when it is running.", "2 seconds");
            row(service, "Step 3", "Release both to confirm.", "Release both");

            LinearLayout shot = group("Pod screenshot");
            row(shot, "Setting", data.screenshotEnabled ? "Enabled" : "Off");
            requires(shot, "No external display may be connected. The Pod screenshots option must be enabled. Captures the open widget, or the Pod's own screen in Native Air Mouse mode.", "No external display", "open widget", "Pod's own screen");
            row(shot, "Step 1", "Hold both Volume buttons for 2 seconds without touching the screen.", "both Volume buttons", "2 seconds");
            row(shot, "Step 2", "Release both.", "Release both");
            note("Enabled or Off shows the setting only, not whether the shortcut can run right now.");
        }

        private void buildNative() {
            purpose("Move the Pod through the air to control the cursor.");
            LinearLayout controls = group("Pointer controls");
            gesture(controls, "Move the Pod", "Moves the cursor.");
            gesture(controls, "Click", "Tap the touchscreen once.", "once");
            gesture(controls, "Right-click", "Press and hold the touchscreen.", "Press and hold");
            gesture(controls, "Drag", "Touch and drag on the touchscreen to select text or move a window by its top title bar. Lift to release.", "Touch and drag", "top title bar", "Lift to release");
            LinearLayout navigation = group("Navigation");
            gesture(navigation, "Go back", "Swipe from left to right across the touchscreen.", "left to right");
            gesture(navigation, "Scroll", "Swipe up or down on the touchscreen.", "up or down");
            gesture(navigation, "INAIR Home", "In a custom gesture, tap Home to open INAIR Home with Native Air Mouse. Your gesture resumes when you leave INAIR Home.", "tap Home", "leave INAIR Home");
            LinearLayout cursor = group("Cursor shortcuts");
            gesture(cursor, "Recenter by shaking", "Shake the Pod to recenter the cursor.", "Shake the Pod", "recenter the cursor");
            gesture(cursor, "Recenter by touch", "Drag from the bottom of the touchscreen to the top and hold to recenter the cursor.", "bottom", "top", "hold");
            gesture(cursor, "Hide cursor", "Press Home three times quickly.", "three times quickly");
            gesture(cursor, "No air mouse", "After Trackpad or another custom gesture, the cursor may not move in Native Air Mouse until you touch the screen once.", "Native Air Mouse", "touch the screen");
            note("This mode uses INAIR’s native controls, not Toolkit’s custom touch gestures.");
            note("Text selection, dragging and scrolling depend on the app under the cursor.");
            note("Tip: To change modes, use your assigned shortcut. See Button shortcuts.");
        }

        private void buildTrackpad() {
            purpose("Use the touchscreen like a laptop trackpad.");
            LinearLayout pad = group("Gestures");
            gesture(pad, "Move cursor", "Slide one finger across the touchscreen.", "one finger");
            gesture(pad, "Click", "Tap the touchscreen once.", "once");
            gesture(pad, "Right-click", "Hold one finger until the Pod vibrates, then lift without moving. A two-finger tap also right-clicks.", "Hold one finger", "lift without moving");
            gesture(pad, "Swipe content", "Slide two fingers together, vertically or horizontally.", "two fingers");
            gesture(pad, "Zoom", "Pinch two fingers apart or together to zoom at the focused window's center, where supported. Lift both fingers to finish.", "two fingers", "window's center");
            gesture(pad, "Drag", "Place the cursor on the target, lift, then hold one finger until the Pod vibrates. Slide to drag, then lift to release. Requires Hold to drag. With it off, sliding just moves the cursor.", "cursor on the target", "hold one finger", "Slide to drag", "lift to release");
            note("Adjust cursor speed, Slow movement precision, Fast swipe acceleration, Cursor smoothing, experimental Reduce system acceleration, Hold to drag and slow-drag assist in Settings > Trackpad.");
        }

        private void buildScroll() {
            purpose("Drag to scroll in apps that support it.");
            LinearLayout scroll = group("Gestures");
            gesture(scroll, "Vertical scrolling", "Some windows have multiple vertical scroll areas. Start on the left, middle, or right of the Pod touchscreen, then drag up or down to scroll the matching area. The target stays fixed until you lift.", "left, middle, or right", "until you lift");
            gesture(scroll, "Horizontal scrolling", "Drag left or right to scroll at the center of the focused window.", "center of the focused window");
            gesture(scroll, "Keep scrolling", "Drag near the corresponding edge and hold for about 0.45 seconds.", "0.45 seconds");
            gesture(scroll, "Stop repeating", "Move back toward the center or lift your finger.", "lift your finger");
            note("Start moving vertically or horizontally; that direction stays selected until you lift. Haptic ticks confirm scrolling when enabled.");
        }

        private void buildSwipe() {
            purpose("Swipe with one finger in any direction.");
            LinearLayout swipe = group("Gestures");
            gesture(swipe, "Controlled", "Move slowly for a controlled swipe.");
            gesture(swipe, "Fast flick", "Flick quickly for a faster swipe.");
            gesture(swipe, "Zoom", "Pinch two fingers apart or together to zoom at the focused window's center, where supported. Lift both fingers to finish.", "two fingers", "window's center");
            gesture(swipe, "Finish", "The swipe follows your movement. Lift your finger to finish.", "Lift your finger");
            note("Continued motion after you lift depends on the app.");
        }

        private void buildDpad() {
            purpose("Navigate and select with directional gestures.");
            LinearLayout pad = group("Gestures");
            gesture(pad, "Navigate", "Slide up, down, left or right.");
            gesture(pad, "Repeat", "Keep your finger held in that direction. Lift to stop.", "Lift to stop");
            gesture(pad, "OK", "Tap center twice within 2.5 seconds.", "Tap center twice", "2.5 seconds");
            gesture(pad, "Long-press OK", "Briefly tap with two fingers. This sends a long-press OK action, where supported. Holding two fingers does not activate it.", "tap with two fingers", "does not activate it");
            LinearLayout back = group("Back");
            row(back, "Step 1", "Hold center for at least 0.6 seconds, then release.", "Hold center", "0.6 seconds");
            row(back, "Step 2", "Hold center again for at least 0.6 seconds, starting within 2.5 seconds of the first release.", "Hold center again", "0.6 seconds", "2.5 seconds");
            row(back, "Step 3", "Release when “Release to go back” appears.", "“Release to go back”");
            caution("Moving your finger or pressing a Volume button cancels a pending center confirmation.");
        }

        private void buildMedia() {
            purpose("Control playback from the touchscreen.");
            LinearLayout play = group("Playback");
            gesture(play, "Play or pause", "Tap center twice within 2.5 seconds.", "Tap center twice", "2.5 seconds");
            gesture(play, "Previous track", "Swipe up.", "Swipe up");
            gesture(play, "Next track", "Swipe down.", "Swipe down");
            gesture(play, "Rewind", "Drag left. Keep holding to repeat. Lift to stop repeating.", "Lift to stop");
            gesture(play, "Fast-forward", "Drag right. Keep holding to repeat. Lift to stop repeating.", "Lift to stop");
            note("Support depends on the app or media session.");
            LinearLayout stop = group("Stop playback");
            row(stop, "Step 1", "Hold center for at least 0.6 seconds, then release.", "Hold center", "0.6 seconds");
            row(stop, "Step 2", "Hold center again for at least 0.6 seconds, starting within 2.5 seconds of the first release.", "Hold center again", "0.6 seconds", "2.5 seconds");
            row(stop, "Step 3", "Release when prompted.", "Release");
            note("Stop requires the app or media session to support it.");
            caution("Moving your finger or pressing a Volume button cancels a pending center confirmation.");
        }

        private void buildWindowDistance() {
            purpose("Multi-window only");
            note(GestureNoticePolicy.WINDOW_DISTANCE_HINT);
            LinearLayout distance = group("Two-finger gestures");
            requires(distance, "Use Multi-window mode on your external display.");
            gesture(distance, "Bring windows closer", "Spread two fingers apart on the Pod.", "Spread two fingers apart");
            gesture(distance, "Move windows farther away", "Pinch two fingers together on the Pod.", "Pinch two fingers together");
            note("Hold both fingers in place after pinching or spreading to keep adjusting. You can reverse direction without lifting. Lift either finger to stop.");
            note("This adjusts all open windows together. Your saved preferred distance stays the same.");
            note("By default, Window distance appears in the gesture cycle only in Multi-window. You can hide it in Custom gestures.");
        }

        private void buildVolume() {
            purpose("Change or mute the volume from the touchscreen.");
            LinearLayout volume = group("Gestures");
            gesture(volume, "Raise volume", "Drag upward. Keep holding to continue increasing it.");
            gesture(volume, "Lower volume", "Drag downward. Keep holding to continue decreasing it.");
            gesture(volume, "Mute or unmute", "Tap center twice within 2.5 seconds.", "Tap center twice", "2.5 seconds");
            note("A single tap or hold does not mute.");
            caution("Moving your finger or pressing a Volume button cancels a pending mute confirmation.");
        }

        private void buildReader() {
            purpose("Turn pages, scroll and zoom in reading apps.");
            LinearLayout pages = group("Pages");
            gesture(pages, "Next page", "Swipe left.", "Swipe left");
            gesture(pages, "Previous page", "Swipe right.", "Swipe right");
            gesture(pages, "Keep turning", "Swipe and keep holding to turn a page about every half second. Lift to stop.", "keep holding", "Lift to stop");
            note("Pages turn with the Left/Right keys. If an app needs Page Up/Down or a scroll, choose it with the gear beside Reader in Custom gestures.");
            note("Zoom is continuous by default. In Kindle books, where zoom changes the text size, choose Steps in the same settings.");
            LinearLayout scroll = group("Scroll");
            gesture(scroll, "Scroll the page", "Swipe up or down. The page follows your finger. Lift to stop.", "Swipe up or down");
            LinearLayout zoom = group("Zoom");
            gesture(zoom, "Zoom in or out", "Hold the center until the Pod vibrates, then slide up to zoom in or down to zoom out. With Continuous zoom, keep holding to keep zooming: slide farther to zoom faster, back toward the start to stop. With Steps, each slide zooms one step and holding adds a step every 0.6 s. Lift to finish.", "Hold the center", "slide up", "down", "keep holding", "each slide zooms one step");
            gesture(zoom, "Pinch", "Pinch two fingers apart or together to zoom at the focused window's center, where supported. Lift both fingers to finish.", "two fingers", "window's center");
            LinearLayout center = group("Center");
            gesture(center, "Tap the page", "Tap center twice within 2.5 seconds. This opens a reader's menu or closes its zoom view.", "Tap center twice", "2.5 seconds");
            row(center, "Step 1", "Hold center for at least 0.6 seconds, then release without sliding.", "Hold center", "0.6 seconds");
            row(center, "Step 2", "Hold center again within 2.5 seconds to go back.", "Hold center again", "2.5 seconds");
            row(center, "Step 3", "Release when prompted.", "Release");
            note("Start swipes away from the edge shortcuts you set in Button & touch remapping. A touch that starts in one belongs to that shortcut.");
            caution("Moving your finger or pressing a Volume button cancels a pending center confirmation.");
        }

        private void buildDraw() {
            purpose("Draw a shape you recorded to run its action.");
            note("Draw is off until you turn it on in Custom gestures. Record your shapes in Custom gestures > Draw gestures.");
            LinearLayout run = group("Gestures");
            gesture(run, "Run a gesture", "Draw one of your shapes with the same number of fingers you recorded it with (one to three), then lift. A card on the external display shows what ran.", "then lift");
            gesture(run, "Hold at the end", "A gesture set to run after a hold runs only when you hold still before lifting.", "hold still before lifting");
            LinearLayout sheet = group("Your gestures");
            gesture(sheet, "Show them", "Hold two fingers still for 2 seconds before drawing. The list stays open after you lift, with 8 gestures per page.", "Hold two fingers still for 2 seconds");
            gesture(sheet, "Turn pages", "Swipe left or right.", "Swipe left or right");
            gesture(sheet, "Close", "Swipe up or down. They also close by themselves after 20 seconds without a touch.", "Swipe up or down");
            note("Strictness, the result card and the live drawing preview are in Draw settings, the gear on the Draw gestures page.");
        }
        /** Static read-only row: label beside its result only when there is room. */
        private final class InfoRow extends LinearLayout {
            private final TextView label, result;
            private final boolean numbered;
            private final LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
            private final LinearLayout.LayoutParams resultParams = new LinearLayout.LayoutParams(-1, -2);
            private int mode = -1;

            InfoRow(String labelText, CharSequence resultText, int labelColor) {
                super(GuideActivity.this);
                setPadding(px(16), px(10), px(16), px(10));
                numbered = labelText.startsWith("Step ");
                label = body(numbered ? labelText.substring(5) + "." : labelText,
                        14, numbered ? STEP_COLOR : labelColor, true);
                result = body("", 14, PodUi.TEXT, false);
                result.setText(resultText);
                addView(label, labelParams);
                addView(result, resultParams);
            }

            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int inner = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
                int target = numbered ? 3 : inner >= px(356) ? (inner >= px(480) ? 2 : 1) : 0;
                if (target != mode) {
                    mode = target;
                    setOrientation(target == 0 ? VERTICAL : HORIZONTAL);
                    if (target == 0) {
                        labelParams.width = -1;
                        labelParams.bottomMargin = px(2);
                        labelParams.setMarginEnd(0);
                        label.setLayoutParams(labelParams);
                        resultParams.width = -1;
                        resultParams.weight = 0f;
                        result.setLayoutParams(resultParams);
                    } else {
                        labelParams.width = px(numbered ? 24 : target == 2 ? 168 : 150);
                        labelParams.bottomMargin = 0;
                        labelParams.setMarginEnd(px(numbered ? 12 : 16));
                        label.setLayoutParams(labelParams);
                        resultParams.width = 0;
                        resultParams.weight = 1f;
                        result.setLayoutParams(resultParams);
                    }
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        }

        /** Shows each edge's fade and chevron only while more tabs lie in that direction. */
        void updateStripEdges() {
            boolean inStrip = navRow.getParent() == navStrip;
            startEdge.setVisibility(inStrip && navStrip.canScrollHorizontally(-1) ? VISIBLE : GONE);
            endEdge.setVisibility(inStrip && navStrip.canScrollHorizontally(1) ? VISIBLE : GONE);
        }

        /**
         * Scroll target for one chevron tap: about one screen of tabs. Forward, the first tab cut
         * off at the right edge becomes the first fully visible tab after the left chevron; back,
         * the last tab cut off at the left edge becomes the last fully visible tab before the
         * right chevron. A tab wider than the gap falls back to a plain page step.
         */
        int stripPageTarget(boolean forward) {
            int width = navStrip.getWidth(), edge = px(StripEdge.WIDTH_DP), x = navStrip.getScrollX();
            int max = Math.max(0, navRow.getWidth() - width);
            int target = -1;
            if (forward) {
                for (Button item : navButtons) {
                    if (item.getRight() > x + width - edge) { target = item.getLeft() - edge; break; }
                }
                if (target <= x) target = x + Math.max(px(48), width - edge * 2);
            } else {
                for (int index = navButtons.length - 1; index >= 0; index--) {
                    Button item = navButtons[index];
                    if (item.getLeft() < x + edge) { target = item.getRight() - (width - edge); break; }
                }
                if (target < 0 || target >= x) target = x - Math.max(px(48), width - edge * 2);
            }
            return Math.max(0, Math.min(max, target));
        }

        /** Edge fade into the header colour with a chevron; tap pages the strip that way. */
        private final class StripEdge extends View {
            static final int WIDTH_DP = 56;
            private final boolean end;
            private final Paint fade = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path chevron = new Path();

            StripEdge(boolean end) {
                super(GuideActivity.this);
                this.end = end;
                setTag(end ? "guide-strip-next" : "guide-strip-previous");
                setContentDescription(end ? "Show more sections" : "Show previous sections");
                setClickable(true);
                setFocusable(true);
                setDefaultFocusHighlightEnabled(false);
                setVisibility(GONE);
                stroke.setStyle(Paint.Style.STROKE);
                stroke.setStrokeCap(Paint.Cap.ROUND);
                stroke.setStrokeJoin(Paint.Join.ROUND);
                stroke.setStrokeWidth(px(2.2f));
                setOnClickListener(view -> navStrip.smoothScrollTo(stripPageTarget(this.end), 0));
            }

            @Override protected void drawableStateChanged() {
                super.drawableStateChanged();
                invalidate();
            }

            @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
                super.onSizeChanged(w, h, oldW, oldH);
                int solid = Color.argb(235, 5, 5, 6), clear = solid & 0x00FFFFFF;  // The page's near-black, not the old bar
                // Opaque at the outer edge for the chevron, fading to clear toward the tabs.
                float outer = end ? w : 0, inner = end ? 0 : w;
                fade.setShader(new android.graphics.LinearGradient(outer, 0, inner, 0,
                        new int[]{solid, solid, clear}, new float[]{0f, .5f, 1f},
                        android.graphics.Shader.TileMode.CLAMP));
            }

            @Override protected void onDraw(Canvas canvas) {
                int w = getWidth(), h = getHeight();
                // Stop above the strip's bottom so the selected tab's underline is not covered.
                canvas.drawRect(0, 0, w, h - px(3), fade);
                boolean active = isPressed() || isHovered() || isFocused();
                stroke.setColor(isFocused() ? PodUi.BLUE : active ? PodUi.TEXT : PodUi.SECONDARY);
                float cx = end ? w - px(16) : px(16), cy = h / 2f, arm = px(6);
                if (isPressed() || isHovered()) {
                    // The same soft blue circle as the other icons, inside this edge and 8 dp clear of the chevron.
                    halo.setColor(isPressed() ? PodUi.SOFT_PRESS_FILL : PodUi.HOVER_FILL);
                    canvas.drawCircle(cx, cy, Math.min(px(14), Math.min(cy - px(1), h - px(3) - cy - px(1))), halo);
                }
                float dir = end ? 1 : -1;
                chevron.reset();
                chevron.moveTo(cx - dir * arm / 2f, cy - arm);
                chevron.lineTo(cx + dir * arm / 2f, cy);
                chevron.lineTo(cx - dir * arm / 2f, cy + arm);
                canvas.drawPath(chevron, stroke);
            }
        }

        private void revealSelected() {
            post(() -> {
                Button item = navButtons[page];
                if (item.getParent() != navRow) return;
                if (navRow.getParent() == navStrip) {
                    navStrip.smoothScrollTo(
                            Math.max(0, item.getLeft() - (navStrip.getWidth() - item.getWidth()) / 2),
                            0);
                } else if (navRow.getParent() == navSidebar) {
                    navSidebar.smoothScrollTo(0,
                            Math.max(0, item.getTop() - (navSidebar.getHeight() - item.getHeight()) / 2));
                }
            });
        }

        private int px(float value) {
            return PodUi.dp(GuideActivity.this, value);
        }

        /** Cap readability without exceeding the viewport after its rail is reserved. */
        private final class ReadingColumn extends LinearLayout {
            ReadingColumn() { super(GuideActivity.this); }
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int mode = MeasureSpec.getMode(widthSpec);
                int cap = px(widescreenReading ? 800 : 680);
                if (mode != MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(widthSpec) > cap)
                    widthSpec = MeasureSpec.makeMeasureSpec(cap, mode);
                super.onMeasure(widthSpec, heightSpec);
            }
        }

        /** Small heading glyph reusing the existing guide artwork. */
        private final class GlyphView extends View {
            GlyphView() {
                super(GuideActivity.this);
                setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                float fit = Math.min(getWidth(), getHeight()) / 2f - dp(2);
                float factor = fit / dp(53);
                canvas.save();
                canvas.translate(getWidth() / 2f, getHeight() / 2f);
                canvas.scale(factor, factor);
                drawGuideGlyph(canvas, 0, 0, page, PodUi.VIOLET, PodUi.BLUE, dp(4.5f));
                canvas.restore();
            }
        }

        /** Draws section {@code index}'s guide artwork; {@code stroke} sets the line weight. */
        private void drawGuideGlyph(Canvas canvas, float cx, float cy, int index, int lineColor,
                int iconColor, float stroke) {
            // Heading glyphs stand alone: no circle fill or border behind the artwork.
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(lineColor);
            if (index > 1) {
                GestureIconRenderer.draw(canvas, iconPaint, path, iconForPage(index),
                        cx, cy, iconColor, dp(3f));
                return;
            }
            // Overview and Button shortcuts are drawn on a 24-unit grid centred on (12, 12).
            float u = dp(3.4f), x = cx - 12 * u, y = cy - 12 * u;
            path.reset();
            if (index == 0) {
                // Overview: a note page with a folded corner and three text lines.
                path.moveTo(x + 6 * u, y + 3 * u);
                path.lineTo(x + 14.5f * u, y + 3 * u);
                path.lineTo(x + 19 * u, y + 7.5f * u);
                path.lineTo(x + 19 * u, y + 21 * u);
                path.lineTo(x + 6 * u, y + 21 * u);
                path.close();
                path.moveTo(x + 14.5f * u, y + 3 * u);
                path.lineTo(x + 14.5f * u, y + 7.5f * u);
                path.lineTo(x + 19 * u, y + 7.5f * u);
                canvas.drawPath(path, paint);
                canvas.drawLine(x + 9 * u, y + 11.5f * u, x + 15.5f * u, y + 11.5f * u, paint);
                canvas.drawLine(x + 9 * u, y + 14.5f * u, x + 15.5f * u, y + 14.5f * u, paint);
                canvas.drawLine(x + 9 * u, y + 17.5f * u, x + 13 * u, y + 17.5f * u, paint);
            } else {
                // Button shortcuts: a lightning bolt inside a rounded button.
                canvas.drawRoundRect(x + 3 * u, y + 3 * u, x + 21 * u, y + 21 * u,
                        5 * u, 5 * u, paint);
                path.moveTo(x + 13 * u, y + 6.5f * u);
                path.lineTo(x + 8.5f * u, y + 13 * u);
                path.lineTo(x + 12.1f * u, y + 13 * u);
                path.lineTo(x + 11 * u, y + 17.5f * u);
                path.lineTo(x + 15.5f * u, y + 11 * u);
                path.lineTo(x + 11.9f * u, y + 11 * u);
                path.close();
                canvas.drawPath(path, paint);
            }
        }

        /** Half-size of each section's artwork, used to fit it to a small icon box. */
        private float glyphExtent(int index) {
            if (index < 2) return dp(32);
            // The tilted Pod outline is taller than it is wide; it may use some of the row's
            // spare height (see NavIcon) so it looks as large as the other icons.
            return iconForPage(index) == GestureIconRenderer.Type.AIR_MOUSE ? dp(44) : dp(37);
        }

        /**
         * A section link's icon: the guide heading artwork, drawn in one color that follows the
         * link's state (gray at rest, white under the pointer, blue when selected).
         */
        private final class NavIcon extends android.graphics.drawable.Drawable {
            private final int index;
            private final Paint layer = new Paint();
            private int color = PodUi.SECONDARY;

            NavIcon(int index) { this.index = index; }

            @Override public void draw(Canvas canvas) {
                android.graphics.Rect box = getBounds();
                float half = Math.min(box.width(), box.height()) / 2f;
                // Fit each artwork by its own size; the tilted Pod outline is the tallest.
                float factor = half / glyphExtent(index);
                layer.setColorFilter(new android.graphics.PorterDuffColorFilter(color,
                        android.graphics.PorterDuff.Mode.SRC_IN));
                // Leave room on every side for artwork slightly larger than the box (rows are 48 units).
                float spare = dp(6);
                int saved = canvas.saveLayer(box.left - spare, box.top - spare, box.right + spare,
                        box.bottom + spare, layer);
                canvas.translate(box.exactCenterX(), box.exactCenterY());
                canvas.scale(factor, factor);
                drawGuideGlyph(canvas, 0, 0, index, color, color, dp(1.7f) / factor);
                canvas.restoreToCount(saved);
            }

            @Override public boolean isStateful() { return true; }

            @Override protected boolean onStateChange(int[] state) {
                boolean selected = false, active = false, enabled = false;
                for (int value : state) {
                    if (value == android.R.attr.state_selected) selected = true;
                    else if (value == android.R.attr.state_enabled) enabled = true;
                    else if (value == android.R.attr.state_hovered
                            || value == android.R.attr.state_pressed
                            || value == android.R.attr.state_focused) active = true;
                }
                int next = !enabled ? PodUi.DISABLED_TEXT : selected ? PodUi.BLUE
                        : active ? PodUi.TEXT : PodUi.SECONDARY;
                if (next == color) return false;
                color = next;
                invalidateSelf();
                return true;
            }

            @Override public void setAlpha(int alpha) { layer.setAlpha(alpha); }
            @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        }

        /**
         * A section link's background: transparent at rest, a soft fill under the pointer, and
         * when selected a blue-tinted fill with a bar on the left (sidebar) or an underline
         * (tab strip). Keyboard focus adds a bright ring.
         */
        private final class NavBackground extends android.graphics.drawable.Drawable {
            private final boolean sidebar;
            private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            private boolean selected, hovered, pressed, focused;

            NavBackground(boolean sidebar) { this.sidebar = sidebar; }

            @Override public void draw(Canvas canvas) {
                RectF box = new RectF(getBounds());
                RectF shape = sidebar ? box : inset(box, 0, dp(6));
                float radius = dp(10);
                int tint = pressed ? Color.argb(40, 255, 255, 255)
                        : selected && sidebar ? Color.argb(46, 47, 125, 244)
                        : hovered ? PodUi.HOVER_FILL : 0;  // The shared hover tint
                fill.setStyle(Paint.Style.FILL);
                if (tint != 0) {
                    fill.setColor(tint);
                    canvas.drawRoundRect(shape, radius, radius, fill);
                }
                if (selected) {
                    fill.setColor(PodUi.BLUE);
                    float bar = dp(3);
                    RectF accent = sidebar
                            ? new RectF(box.left, box.top + dp(12), box.left + bar, box.bottom - dp(12))
                            : new RectF(box.left + dp(10), box.bottom - bar, box.right - dp(10), box.bottom);
                    canvas.drawRoundRect(accent, bar / 2, bar / 2, fill);
                }
                if (focused) {
                    fill.setStyle(Paint.Style.STROKE);
                    fill.setStrokeWidth(dp(1.5f));
                    fill.setColor(PodUi.SELECTED_FOCUS);
                    canvas.drawRoundRect(inset(shape, dp(0.75f), dp(0.75f)), radius, radius, fill);
                }
            }

            private RectF inset(RectF box, float dx, float dy) {
                return new RectF(box.left + dx, box.top + dy, box.right - dx, box.bottom - dy);
            }

            @Override public boolean isStateful() { return true; }

            @Override protected boolean onStateChange(int[] state) {
                boolean s = false, h = false, p = false, f = false;
                for (int value : state) {
                    if (value == android.R.attr.state_selected) s = true;
                    else if (value == android.R.attr.state_hovered) h = true;
                    else if (value == android.R.attr.state_pressed) p = true;
                    else if (value == android.R.attr.state_focused) f = true;
                }
                if (s == selected && h == hovered && p == pressed && f == focused) return false;
                selected = s; hovered = h; pressed = p; focused = f;
                invalidateSelf();
                return true;
            }

            @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); }
            @Override public void setColorFilter(android.graphics.ColorFilter filter) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        }

        private GestureIconRenderer.Type iconForPage(int index) {
            return switch (index) {
                case 2 -> GestureIconRenderer.Type.AIR_MOUSE;
                case 3 -> GestureIconRenderer.Type.POINTER;
                case 4 -> GestureIconRenderer.Type.SCROLL;
                case 5 -> GestureIconRenderer.Type.SWIPE;
                case 6 -> GestureIconRenderer.Type.DPAD;
                case 7 -> GestureIconRenderer.Type.MEDIA;
                case 8 -> GestureIconRenderer.Type.WINDOW_DISTANCE;
                case 9 -> GestureIconRenderer.Type.VOLUME;
                case 10 -> GestureIconRenderer.Type.READER;
                case 11 -> GestureIconRenderer.Type.DRAW;
                default -> null;
            };
        }



        private float dp(float value) {
            return PodUi.dp(GuideActivity.this, value);
        }
    }
}
