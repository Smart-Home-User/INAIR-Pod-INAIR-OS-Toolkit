package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputFilter;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Draw gestures. Lists the drawn gestures, records new ones on the Pod, tests them and sets how strictly shapes are
 * matched. Recording and testing are hands-free: Toolkit switches the Pod to Draw for the session and puts it back
 * afterwards. Recording: 3 drawings, then a check; a one-finger tap re-tries, a two-finger tap is done (after the check;
 * before that it stops without saving). Native Air Mouse comes back only then. The circles show drawings live, 1:1 with
 * the Pod's round screen. Actions come from Button Remapping's list, with a choice per window mode.
 * A grouped gesture menu (test, edit, order, on/off, delete), a Test card with each check's score against its
 * limit, "When to run" per gesture (on release, or hold still at the end), and the complete action list.
 * Two refused drawings in a row restart the set (the odd one out is dropped, never stuck); look-alikes of saved
 * gestures, turned on or off, are refused from the first drawing; turning a gesture on warns about a look-alike.
 * A fixed banner under the header while recording or testing says Native Air Mouse is paused and what the one- and
 * two-finger taps do (after the check: two fingers finish and choose the action).
 * During a session the intro and Your gestures are hidden, so the Record / Test cards sit under the banner.
 */
public final class DrawGesturesActivity extends ToolkitActivity {
    private static final String TAG = "INAIRDrawRecorder";
    private static final long IDLE_TIMEOUT_MS = 120_000L, SWITCH_TIMEOUT_MS = 5_000L, IDLE_WARNING_MS = 30_000L;
    private static final int IDLE = 0, SAMPLES = 1, CHECK = 2, READY = 3, TESTING = 4;
    /**
     * A tap that throws something away (re-try, or stopping before it's saved) asks for a second tap within
     * {@link #CONFIRM_MS}, like D-pad's "Tap center again for OK"; the banner and a glasses popup say so. Finishing after
     * the check stays one tap (nothing is lost). The test's clear and stop ask for a second tap too.
     */
    static final String RETRY_HINT = "Tap twice with one finger to re-try";
    static final String RETRY_ARMED = "Tap again to re-try";
    /** After the 3 drawings and the check (say what the two-finger tap does then). */
    static final String DONE_HINT = "Tap with two fingers to finish and choose its action";
    /** Says when something is saved, not just that stopping saves nothing. */
    static final String STOP_HINT = "Tap twice with two fingers to stop (nothing is saved until all 3 drawings and the check are done)";
    static final String STOP_ARMED_TITLE = "Tap again with two fingers to stop";
    static final String STOP_ARMED = STOP_ARMED_TITLE + " · Nothing is saved yet";
    static final long CONFIRM_MS = 3000L;
    static final int ARM_NONE = 0, ARM_RETRY = 1, ARM_STOP = 2;
    /**
     * A fixed banner under the page header while recording or testing. The Pod is in Draw then, so Native Air
     * Mouse doesn't move; People must see how to get out (two-finger tap) without scrolling.
     */
    static final String BANNER_RECORDING = "Recording · Native Air Mouse is paused";
    static final String BANNER_TESTING = "Testing · Native Air Mouse is paused";
    static final String BANNER_READY = "All done! " + DONE_HINT;
    // Say where Stop recording is (the last button of the "Record on the Pod" card).
    static final String BANNER_FOOT = "Native Air Mouse comes back when you finish or stop. To stop, press "
            + "Center + Volume, or tap Stop recording at the bottom of the Record on the Pod card.";
    /** Clearing and stopping a test
     *  ask for a second tap too (clearing only when there is a drawing to clear). */
    static final String TEST_CLEAR_HINT = "Tap twice with one finger to clear";
    static final String TEST_CLEAR_ARMED = "Tap again to clear";
    static final String TEST_STOP_HINT = "Tap twice with two fingers to stop testing";
    static final String TEST_STOP_ARMED = "Tap again with two fingers to stop testing";
    static final String TEST_DONE_LINE = "\nTap twice with two fingers when you are done.";
    static final String TEST_CLEARED = "Draw a gesture to test it." + TEST_DONE_LINE;
    static final String TEST_FOOT = "Native Air Mouse comes back when you stop. Nothing runs while testing.";
    private final Handler main = new Handler(Looper.getMainLooper());
    private TileGrid rows;
    private LinearLayout banner;
    /** Hidden while recording or testing, so the Record / Test cards sit right under the banner. */
    private View intro, listCard;
    private ToolkitScrollView pageScroll;
    private TextView bannerTitle, bannerRetry, bannerDone, bannerFoot;
    private DrawGestureStore.Gesture similarGesture;
    /** listCount is "1 of 30" at the right of the Your gestures strip. */
    private TextView listCount, recordStatus, testStatus;
    /** Drawn recorder steps, the "Match this" picture and the row holding it and the drawing circle. */
    private StepsView chips;
    private View matchColumn, drawRowView;
    private ShapeView matchShape;
    private TextView matchLabel;
    static final String MATCH_LABEL = "Match this";
    /** The Test card's picture: the gesture it matched, the one being tested, or the closest one. */
    static final String MATCHED_LABEL = "Matched", TESTING_LABEL = "Testing", CLOSEST_LABEL = "Closest";

    /** The label under the Test card's picture (pure). */
    static String testPictureLabel(boolean matchedShown, boolean expectedShown) {
        return expectedShown ? TESTING_LABEL : matchedShown ? MATCHED_LABEL : CLOSEST_LABEL;
    }
    private Button cancelRecording, savePending;
    /** The grid's last tile, dashed, with a plus in a gesture circle. */
    private LinearLayout newGesture;
    private TextView newGestureTitle;
    private PlusWell newGesturePlus;
    static final String NEW_GESTURE_SHORT = "Draw it 3 times on the Pod";
    private ShapeView preview, testPreview;
    /** Test gestures shows the closest (or matched) gesture's picture left of its circle, like Match this. */
    private View testMatchColumn, testRowView;
    /** The Record card (shown only when it has something to show) and the hint on New gesture (in the tile). */
    private View recordCard;
    private TextView newGestureHint;
    /** The strictness levels, Loose · Normal · Strict (DrawGestureMatcher levels; The Test checklist; 
     *  · Very strict). */
    static final int[] STRICTNESS_ORDER = {DrawGestureMatcher.LOOSE, DrawGestureMatcher.NORMAL, DrawGestureMatcher.STRICT,
            DrawGestureMatcher.VERY_STRICT};
    static final String NEW_GESTURE_HINT = "Records on the Pod: draw the shape 3 times, then once more as a check.";

    /** The Record card shows while recording or with a message (a recording waiting, or how it ended). */
    static boolean recordCardShown(boolean recording, boolean testing, boolean hasMessage) {
        return recording || (!testing && hasMessage);
    }

    /** The header's "Test gestures ›" while nothing is recording or testing and a gesture is turned on. */
    static boolean testLinkShown(boolean idle, boolean anyEnabled) {
        return idle && anyEnabled;
    }
    private ShapeView testMatchShape;
    private TextView testMatchLabel;
    // Strictness moved to Draw settings (the header's gear); "Test gestures ›" in the header starts a test
    // and the Test card shows only then. The card shows the drawing at each
    // strictness as a checklist, and its result in colours (one amber block before).
    private LinearLayout testCard, testLevels;
    private CardColumns testSplit;  // the drawing and verdict, the strictness checklist, the scores (columns when wide)
    private boolean testPortrait;  // portrait window: the verdict beside the circle, not under it
    private TextView testLink;
    private HeaderGear settingsGear;
    private final LevelRow[] levelRows = new LevelRow[STRICTNESS_ORDER.length];
    private TextView testLevelsHint, testDetails;
    private PrivilegeBridge bridge;

    // Session (recording or testing)
    private int phase = IDLE;
    private final List<float[]> samples = new ArrayList<>();
    /** Each drawing's normalized finger paths, kept in step with {@link #samples} (null entries for one finger). */
    private final List<float[][]> fingerSamples = new ArrayList<>();
    private int fingers;
    private long editingId = -1, testExpectedId = -1;
    private int checkMisses;
    /** A test drawing (and its result) is on the Test card, so a one-finger tap would clear something. */
    private boolean testDrawn;
    /** The last refused drawing, when the one before it was accepted (null otherwise). And its fingers. */
    private float[] lastRefused;
    private float[][] lastRefusedFingers;
    private boolean drawConfirmed, warningShown;
    private long idleKickAt;
    private final Runnable idleWarning = this::showIdleWarning;
    private AppPreferences.ControllerState previousState;
    private String previousMode;
    /** A finished recording whose action and name are not chosen yet. */
    private float[][] pendingSamples;
    private float[][][] pendingFingerSamples;
    private int pendingFingers;
    private final Runnable idleTimeout = () -> stopSession(true, "idle-timeout", phase == TESTING
            ? "Test stopped: nothing drawn for 2 minutes." : "Recording stopped: nothing drawn for 2 minutes. Nothing was saved.");
    private final Runnable switchTimeout = () -> {
        if (phase != IDLE && !drawConfirmed) stopSession(true, "switch-timeout",
                "Couldn't switch the Pod to Draw. Start Toolkit controls with an external display, then try again.");
    };
    /** The tap waiting for its second tap (ARM_*), and the timer that gives up on it. */
    private int armed = ARM_NONE;
    private final Runnable disarmTimeout = () -> disarm(true);
    private final DrawModeController.Recorder recorder = new DrawModeController.Recorder() {
        @Override public void sample(float[] points, float[][] fingerPaths, int count) {
            disarm(false);  // Drawing instead cancels a waiting "tap again"
            if (phase == TESTING) onTest(points, fingerPaths, count); else onSample(points, fingerPaths, count);
        }
        @Override public void retry() { onRetryTap(); }
        @Override public void done() { onDoneTap(); }
        // Not on progress: the live path also streams while the confirming tap itself is down.
        @Override public void progress(float[] points, float[][] fingerPaths, int count) { onProgress(points, fingerPaths, count); }
    };

    /**
     * Which tap asks for a second one now (only when it would throw something away). While testing,
     * stopping always asks, and clearing asks when there is a drawing to clear ({@code samples}: 1 when there is).
     */
    static int confirmNeeded(int phase, int samples, boolean twoFingers) {
        if (phase == IDLE) return ARM_NONE;
        if (phase == TESTING) return twoFingers ? ARM_STOP : samples > 0 ? ARM_RETRY : ARM_NONE;
        if (twoFingers) return phase == READY || samples == 0 ? ARM_NONE : ARM_STOP;
        return phase == READY || (phase == SAMPLES && samples > 0) ? ARM_RETRY : ARM_NONE;
    }

    /** The drawings a tap would throw away: the recorded ones, or the test drawing on the Test card. */
    private int drawnCount() {
        return phase == TESTING ? (testDrawn ? 1 : 0) : samples.size();
    }

    private void onRetryTap() {
        int needed = confirmNeeded(phase, drawnCount(), false);
        if (needed == ARM_NONE || armed == ARM_RETRY) { disarm(false); onRetry(); return; }
        arm(ARM_RETRY);
    }

    private void onDoneTap() {
        int needed = confirmNeeded(phase, drawnCount(), true);
        if (needed == ARM_NONE || armed == ARM_STOP) { disarm(false); onDone(); return; }
        arm(ARM_STOP);
    }

    private void arm(int kind) {
        armed = kind;
        kickIdle();
        main.removeCallbacks(disarmTimeout);
        main.postDelayed(disarmTimeout, CONFIRM_MS);
        updateBanner();
        boolean testing = phase == TESTING;  // The test's own popups
        bridge.showDrawFeedback(kind == ARM_RETRY
                ? testing ? GestureNoticePolicy.DRAW_CONFIRM_CLEAR : GestureNoticePolicy.DRAW_CONFIRM_RETRY
                : testing ? GestureNoticePolicy.DRAW_CONFIRM_END : GestureNoticePolicy.DRAW_CONFIRM_STOP, CONFIRM_MS);
        Log.i(TAG, "armed " + (kind == ARM_RETRY ? "retry" : "stop") + " phase=" + phase);
    }

    /** Ends a waiting "tap again"; {@code timedOut}: its popup is already ending by itself. */
    private void disarm(boolean timedOut) {
        if (armed == ARM_NONE) return;
        armed = ARM_NONE;
        main.removeCallbacks(disarmTimeout);
        updateBanner();
        if (!timedOut) bridge.showDrawFeedback(GestureNoticePolicy.DRAW_CONFIRM_OFF, 0L);
    }

    /** The finger sets of the recorded drawings, or null when they are one-finger (or older) drawings. */
    private float[][][] fingerSetArray() {
        if (fingerSamples.isEmpty() || fingerSamples.size() != samples.size()) return null;
        for (float[][] set : fingerSamples) if (set == null) return null;
        return fingerSamples.toArray(new float[0][][]);
    }

    private void clearSamples() {
        samples.clear();
        fingerSamples.clear();
    }
    private final PrivilegeBridge.GestureListener modeWatcher = new PrivilegeBridge.GestureListener() {
        @Override public void onModeChanged(String mode, String hint, int displayId) {
            if (phase == IDLE) return;
            boolean draw = "DRAW".equals(mode == null ? "" : mode.replace("-", ""));
            if (draw) { drawConfirmed = true; main.removeCallbacks(switchTimeout); }
            else if (drawConfirmed) stopSession(false, "mode-switched", phase == TESTING ? "Test stopped: you switched gesture modes."
                    : "Recording stopped: you switched gesture modes. Nothing was saved.");
        }
        @Override public void onNativeTrackpad(int displayId) {
            if (phase != IDLE && drawConfirmed) stopSession(false, "native", phase == TESTING
                    ? "Test stopped: you switched to Native Air Mouse."
                    : "Recording stopped: you switched to Native Air Mouse. Nothing was saved.");
        }
        @Override public void onControllerStopped() {
            if (phase != IDLE) stopSession(false, "controller-stopped", "Stopped: Toolkit controls stopped. Nothing was saved.");
        }
    };

    private int lastDrawSlot = DrawActions.SINGLE;

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("drawSlot", lastDrawSlot);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) lastDrawSlot = state.getInt("drawSlot", DrawActions.SINGLE);
        bridge = PrivilegeBridge.get(this);
        int inset = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT ? 16 : 24;
        LinearLayout root = column();
        root.setBackground(PodUi.pageBackground(this));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(PodUi.SURFACE_RAISED);
        header.setPadding(dp(inset), dp(12), dp(inset), dp(10));
        Button back = PodUi.backButton(this);
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, PodUi.backLayout(this));
        TextView title = PodUi.readingText(this, "Draw gestures", 21, PodUi.TEXT);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(46), 1));
        // "Test gestures ›" and a gear for Draw settings at the header's right, where other pages put their
        // cyan links. The Test card shows only while testing; Strictness moved into Draw settings.
        // A clipboard icon left of the words, like the Guides link (no chevron).
        testLink = PodUi.testGesturesLink(this);
        testLink.setTag("draw-test-link");
        testLink.setOnClickListener(v -> startTest(-1));
        LinearLayout.LayoutParams testLinkParams = new LinearLayout.LayoutParams(-2, dp(44));
        testLinkParams.setMarginStart(dp(8));
        header.addView(testLink, testLinkParams);
        settingsGear = new HeaderGear(this, "Draw settings");
        settingsGear.setTag("draw-settings-gear");
        settingsGear.setOnClickListener(v -> startActivity(new android.content.Intent(this, DrawSettingsActivity.class)));
        LinearLayout.LayoutParams gearParams = new LinearLayout.LayoutParams(dp(44), dp(44));
        gearParams.setMarginStart(dp(2));
        header.addView(settingsGear, gearParams);
        root.addView(PodUi.pageHeader(this, header, back, title, "Draw a shape on the Pod to run an action"),
                new LinearLayout.LayoutParams(-1, -2));
        // The Clear top bar draws its own line once the page scrolls.
        PodUi.addFixedSectionGap(root);
        banner = buildBanner();
        LinearLayout.LayoutParams bannerParams = new LinearLayout.LayoutParams(-1, -2);
        bannerParams.setMargins(dp(inset), 0, dp(inset), dp(10));
        root.addView(banner, bannerParams);
        ToolkitScrollView scroll = new ToolkitScrollView(this);
        pageScroll = scroll;
        scroll.setPalette(PodUi.BG, PodUi.BORDER, PodUi.BLUE);
        scroll.setAdaptiveRailGutter(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollbarFadingEnabled(false);
        LinearLayout content = new CenteredColumn(this, dp(1080) + 2 * dp(inset));
        content.setPadding(dp(inset), 0, dp(inset), dp(24));
        // The recording/testing banner lines up with the cards under it (their column is centred and capped
        // in width, and the scroll bar's gutter can shift it), not with the window's edges.
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> alignBanner(content));
        intro = PodUi.readingText(this, "Turn on Draw in Custom gestures to use your saved gestures on the Pod.",
                14, PodUi.TEXT);
        intro.setTag("draw-mode-off-hint");
        intro.setPadding(dp(12), dp(8), dp(12), dp(8));
        intro.setBackground(PodUi.roundRect(android.graphics.Color.argb(20, 101, 230, 255),
                android.graphics.Color.argb(78, 101, 230, 255), 12, this));
        content.addView(intro, gap(10));

        // Your gestures: full width; the gestures inside form 1, 2 or 3 columns by width. The All settings
        // look (see-through card, title strip with the count); New gesture is the grid's last tile.
        listCount = PodUi.text(this, "", 12, PodUi.SECONDARY);
        listCount.setSingleLine(true);
        listCount.setTag("draw-list-count");
        LinearLayout list = card("Your gestures", listCount);
        list.setTag("draw-list-card");
        rows = new TileGrid(this);
        list.addView(rows, new LinearLayout.LayoutParams(-1, -2));
        newGesture = newGestureTile();
        content.addView(list, gap(14));
        listCard = list;
        LinearLayout cards = column();
        // Recorder
        LinearLayout record = card("Record on the Pod", null);
        recordCard = record;
        // The first accepted drawing as a small "Match this" picture left of the drawing circle; the
        // circle stays centred (equal flexible space on both sides).
        LinearLayout drawRow = new LinearLayout(this);
        drawRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout match = column();
        match.setGravity(Gravity.CENTER_HORIZONTAL);
        matchShape = new ShapeView(this);
        matchShape.setTag("draw-record-reference-shape");
        // The drawing uses the smaller dimension, so the well also fits a narrow side column.
        match.addView(matchShape, new LinearLayout.LayoutParams(-1, dp(64)));
        matchLabel = PodUi.readingText(this, MATCH_LABEL, 12, PodUi.SECONDARY);
        matchLabel.setTag("draw-record-reference-label");
        matchLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        match.addView(matchLabel, gap(4));
        match.setVisibility(View.INVISIBLE);
        matchColumn = match;
        LinearLayout.LayoutParams sideParams = new LinearLayout.LayoutParams(0, -2, 1f);
        drawRow.addView(match, sideParams);
        preview = new ShapeView(this);
        preview.setTag("draw-record-preview");
        LinearLayout.LayoutParams circleParams = new LinearLayout.LayoutParams(dp(176), dp(176));
        circleParams.leftMargin = dp(8);
        circleParams.rightMargin = dp(8);
        drawRow.addView(preview, circleParams);
        drawRow.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = dp(10);
        record.addView(drawRow, rowParams);
        drawRowView = drawRow;
        // The steps as drawn circles (done green with a check, current blue ring, not yet grey ring).
        chips = new StepsView(this);
        chips.setTag("draw-record-steps");
        LinearLayout.LayoutParams stepsParams = new LinearLayout.LayoutParams(-1, dp(54));
        stepsParams.topMargin = dp(10);
        record.addView(chips, stepsParams);
        recordStatus = PodUi.readingText(this, "", 15, PodUi.TEXT);
        recordStatus.setTag("draw-record-status");
        recordStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        record.addView(recordStatus, gap(8));
        savePending = PodUi.button(this, "Choose action and save", true);
        savePending.setBackground(PodUi.interactiveRect(PodUi.PRIMARY_FILL, PodUi.BLUE, 18, this));
        savePending.setOnClickListener(v -> savePendingRecording());
        record.addView(savePending, centredButton(10));
        cancelRecording = PodUi.pageButton(this, "Stop recording", false);
        cancelRecording.setOnClickListener(v -> stopSession(true, "stop-button", "Recording stopped. Nothing was saved."));
        record.addView(cancelRecording, centredButton(10));
        cards.addView(record);
        // Test
        LinearLayout test = card("Test gestures", null);
        test.setTag("draw-test-card");
        // The gesture it matched, or the closest one, as the same small picture as the recorder's Match this.
        // The drawing circle on top, centred; the small picture
        // beside the verdict under it (the same height as before, and no clipping at any width).
        LinearLayout testRow = new LinearLayout(this);
        testRow.setGravity(Gravity.CENTER_HORIZONTAL);
        testPreview = new ShapeView(this);
        // A little smaller in portrait, so the drawing, verdict, checklist and scores fit without scrolling.
        testPortrait = PodUi.windowClass(this) == PodUi.WindowClass.PORTRAIT;
        int testCircleDp = testPortrait ? 148 : 176;
        testRow.addView(testPreview, new LinearLayout.LayoutParams(dp(testCircleDp), dp(testCircleDp)));
        // While testing the card takes the whole width and the result sits beside the drawing (the air mouse
        // is paused then, so the page can't be scrolled to results below the fold): three columns when wide, the
        // drawing on top of the checklist and the scores in portrait (CardColumns).
        testSplit = new CardColumns(this, 3);
        testSplit.setTag("draw-test-split");
        // The scores get a little more of the row than the drawing and the checklist.
        testSplit.setWeights(0.9f, 1f, 1.15f);
        LinearLayout.LayoutParams splitParams = new LinearLayout.LayoutParams(-1, -2);
        splitParams.topMargin = dp(10);
        test.addView(testSplit, splitParams);
        testSplit.part(0).addView(testRow, new LinearLayout.LayoutParams(-1, -2));
        testRowView = testRow;
        LinearLayout verdictRow = new LinearLayout(this);
        verdictRow.setGravity(Gravity.CENTER);
        LinearLayout testMatch = column();
        testMatch.setGravity(Gravity.CENTER_HORIZONTAL);
        testMatchShape = new ShapeView(this);
        testMatch.addView(testMatchShape, new LinearLayout.LayoutParams(dp(52), dp(52)));
        testMatchLabel = PodUi.readingText(this, CLOSEST_LABEL, 11.5f, PodUi.SECONDARY);
        testMatchLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        testMatch.addView(testMatchLabel, gap(2));
        testMatch.setVisibility(View.GONE);
        testMatchColumn = testMatch;
        LinearLayout.LayoutParams matchParams = new LinearLayout.LayoutParams(-2, -2);
        matchParams.setMarginEnd(dp(14));
        verdictRow.addView(testMatch, matchParams);
        testStatus = PodUi.readingText(this, "Draw any of your gestures on the Pod to see whether it matches, which "
                + "gesture is closest and how each check scored against its limit. Nothing runs while testing.", 14, PodUi.SECONDARY);
        testStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        testStatus.setGravity(Gravity.CENTER_HORIZONTAL);
        verdictRow.addView(testStatus, new LinearLayout.LayoutParams(-2, -2));
        if (testPortrait) {
            // Portrait: the picture and verdict right of the circle (the card stays within the window's height).
            LinearLayout top = testSplit.part(0);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            testRow.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            verdictRow.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams side = new LinearLayout.LayoutParams(0, -2, 1f);
            side.setMarginStart(dp(20));
            top.addView(verdictRow, side);
        } else {
            testSplit.part(0).addView(verdictRow, gap(12));
        }
        // The drawing at each level as a checklist, the same circles as the setup guide's: green check =
        // matches the gesture this card is about, grey ring = no match (or another gesture, said in amber).
        testLevels = column();
        testLevels.setTag("draw-test-levels");
        TextView levelsHeading = PodUi.readingText(this, "At each strictness", 13, PodUi.TEXT);
        levelsHeading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        testLevels.addView(levelsHeading, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < STRICTNESS_ORDER.length; i++) {
            levelRows[i] = new LevelRow(STRICTNESS_ORDER[i]);
            testLevels.addView(levelRows[i], gap(2));
        }
        testLevelsHint = PodUi.readingText(this, "", 12, PodUi.TEXT);
        testLevelsHint.setVisibility(View.GONE);
        testLevels.addView(testLevelsHint, gap(4));
        testLevels.setVisibility(View.GONE);
        testSplit.part(1).addView(testLevels, new LinearLayout.LayoutParams(-1, -2));
        testDetails = PodUi.readingText(this, "", 13.5f, PodUi.SECONDARY);  // The result fits a 1080-high window
        testDetails.setTag("draw-test-details");
        testDetails.setVisibility(View.GONE);
        testSplit.part(2).addView(testDetails, new LinearLayout.LayoutParams(-1, -2));
        cards.addView(test);
        testCard = test;

        SettingsCardsLayout grid = new SettingsCardsLayout(this, cards);
        grid.setSpanLoneCard(true);  // The Record or Test card shown alone takes the whole width
        content.addView(grid, gap(12)); // side by side when wide
        scroll.addView(content, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        PodUi.immersive(root);
        render();
    }

    /** The fixed recording/testing banner (hidden while idle). */
    private LinearLayout buildBanner() {
        LinearLayout box = column();
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        box.setBackground(PodUi.roundRect(BANNER_FILL, PodUi.ACTIVE, 16, this));
        bannerTitle = PodUi.readingText(this, "", 15, PodUi.WARNING);
        bannerTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        box.addView(bannerTitle);
        bannerRetry = PodUi.readingText(this, "", 18, PodUi.TEXT);
        bannerRetry.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        box.addView(bannerRetry, gap(6));
        bannerDone = PodUi.readingText(this, "", 18, PodUi.ACTIVE);
        bannerDone.setTag("draw-session-stop-hint");
        bannerDone.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        bannerDone.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(bannerDone, gap(4));
        bannerFoot = PodUi.readingText(this, "", 13, PodUi.SECONDARY);
        box.addView(bannerFoot, gap(6));
        box.setVisibility(View.GONE);
        return box;
    }

    static final int BANNER_FILL = android.graphics.Color.rgb(10, 36, 44);

    /** The recording prompt when the first drawing resembles a saved gesture. */
    static String lookAlikeAlert(String name, boolean turnedOff) {
        return "Very similar to your saved gesture “" + name + "”" + (turnedOff ? " (turned off)" : "")
                + ". Try a different shape.";
    }

    /** The recording prompt when only the newest drawing was refused. */
    static String lookAlikeKeptAlert(String name, boolean turnedOff) {
        return "Very similar to your saved gesture “" + name + "”" + (turnedOff ? " (turned off)" : "")
                + ". That drawing didn’t count. Try again.";
    }

    private void showRecordingWarning(String text, DrawGestureStore.Gesture like) {
        recordStatus.setTextColor(PodUi.WARNING);
        recordStatus.setText(text);
        similarGesture = like;
        // Native Air Mouse is paused. Reveal the new prompt if it wraps past a short window.
        recordStatus.post(() -> {
            if (phase != IDLE && recordStatus.getCurrentTextColor() == PodUi.WARNING) {
                recordStatus.requestRectangleOnScreen(new android.graphics.Rect(
                        0, 0, recordStatus.getWidth(), recordStatus.getHeight()), true);
            }
        });
    }

    private void clearRecordingWarning() {
        if (similarGesture != null) {
            similarGesture = null;
            updateReferencePreview();
        }
        recordStatus.setTextColor(PodUi.TEXT);
    }

    /** What the banner says now; title, one-finger line, two-finger line, foot (null while idle). */
    static String[] bannerLines(int phase) { return bannerLines(phase, ARM_NONE); }

    /** A tap waiting for its second tap shows "Tap again ..." in its line. */
    static String[] bannerLines(int phase, int armed) {
        String[] lines;
        if (phase == TESTING) lines = new String[] {BANNER_TESTING, TEST_CLEAR_HINT, TEST_STOP_HINT, TEST_FOOT};
        else if (phase == SAMPLES || phase == CHECK) lines = new String[] {BANNER_RECORDING, RETRY_HINT, STOP_HINT, BANNER_FOOT};
        else if (phase == READY) lines = new String[] {BANNER_RECORDING, RETRY_HINT + " (check it again)", BANNER_READY, BANNER_FOOT};
        else return null;
        if (armed == ARM_RETRY) lines[1] = phase == TESTING ? TEST_CLEAR_ARMED : RETRY_ARMED;
        if (armed == ARM_STOP) lines[2] = phase == TESTING ? TEST_STOP_ARMED : STOP_ARMED;
        return lines;
    }

    private void updateBanner() {
        if (banner == null) return;
        String[] lines = bannerLines(phase, armed);
        if (lines == null) { banner.setVisibility(View.GONE); return; }
        bannerTitle.setText(lines[0]);
        bannerRetry.setText(lines[1]);
        bannerRetry.setTextColor(armed == ARM_RETRY ? PodUi.WARNING : PodUi.TEXT);
        bannerDone.setText(lines[2]);
        bannerDone.setTextColor(armed == ARM_STOP ? PodUi.WARNING : phase == READY ? PodUi.SUCCESS : PodUi.ACTIVE);
        bannerFoot.setText(lines[3]);
        bannerFoot.setTextColor(PodUi.SECONDARY);
        banner.setVisibility(View.VISIBLE);
    }

    /**
     * A session hides the intro and Your gestures (New gesture can't be used then), so the Record / Test cards
     * move up under the banner; the page starts at the top (839 scrolled part-way and cut a heading under the banner).
     */
    private void showSessionLayout(boolean session) {
        int shown = session ? View.GONE : View.VISIBLE;
        if (intro != null) intro.setVisibility(!session && !GestureModeSettings.isShown(this,
                GestureModeOrder.ordinalOf("DRAW")) ? View.VISIBLE : View.GONE);
        if (listCard != null) listCard.setVisibility(shown);
        if (session && pageScroll != null) pageScroll.post(() -> pageScroll.scrollTo(0, 0));
    }


    @Override protected void onResume() {
        super.onResume();
        showSessionLayout(phase != IDLE);
    }

    @Override protected void onPause() {
        if (phase != IDLE) stopSession(true, "left-page", phase == TESTING ? "Test stopped (you left the page)."
                : "Recording stopped (you left the page). Nothing was saved.");
        super.onPause();
    }

    // ---- list ------------------------------------------------------------------------------------------------
    private void render() {
        List<DrawGestureStore.Gesture> gestures = DrawGestureStore.all(this);
        listCount.setText(gestures.size() + " of " + DrawGestureStore.MAX_GESTURES);
        rows.removeAllViews();
        for (DrawGestureStore.Gesture gesture : gestures) rows.addView(row(gesture));
        boolean full = gestures.size() >= DrawGestureStore.MAX_GESTURES;
        boolean recording = phase == SAMPLES || phase == CHECK || phase == READY;
        // New gesture is the grid's last tile: the full steps while there are no gestures, the short hint
        // after; at the limit it says to delete one (and can't be tapped); hidden during a session.
        newGesture.setEnabled(!full && phase == IDLE);
        newGesturePlus.setEnabled(!full && phase == IDLE);
        newGesturePlus.invalidate();
        newGestureTitle.setText(full ? DrawGestureStore.MAX_GESTURES + " of " + DrawGestureStore.MAX_GESTURES : "New gesture");
        newGestureTitle.setTextColor(full ? PodUi.SECONDARY : PodUi.CYAN);
        newGestureHint.setText(full ? "Delete one to add more" : gestures.isEmpty() ? NEW_GESTURE_HINT : NEW_GESTURE_SHORT);
        newGesture.setContentDescription(newGestureTitle.getText() + ". " + newGestureHint.getText());
        if (phase == IDLE) rows.addView(newGesture);
        rows.setVisibility(rows.getChildCount() > 0 ? View.VISIBLE : View.GONE);
        // The header starts a test. The card holds the active session's preview and results.
        boolean anyEnabled = false;
        for (DrawGestureStore.Gesture gesture : gestures) anyEnabled |= gesture.enabled();
        testLink.setVisibility(testLinkShown(phase == IDLE, anyEnabled) ? View.VISIBLE : View.GONE);
        settingsGear.setVisibility(phase == IDLE ? View.VISIBLE : View.GONE);
        testCard.setVisibility(phase == TESTING ? View.VISIBLE : View.GONE);
        cancelRecording.setVisibility(recording ? View.VISIBLE : View.GONE);
        savePending.setVisibility(phase == IDLE && pendingSamples != null ? View.VISIBLE : View.GONE);
        // The drawing previews show only while in use (no empty circle to scroll past).
        preview.setVisibility(recording ? View.VISIBLE : View.GONE);
        drawRowView.setVisibility(recording ? View.VISIBLE : View.GONE); // The circle's row (with Match this)
        chips.setVisibility(recording ? View.VISIBLE : View.GONE);
        testPreview.setVisibility(phase == TESTING ? View.VISIBLE : View.GONE);
        testRowView.setVisibility(phase == TESTING ? View.VISIBLE : View.GONE);  // The circle's row (with its picture)
        if (phase != TESTING) {
            clearTestPicture();
            hideTestResult();
        }
        if (!recording) {
            preview.clear();
            matchColumn.setVisibility(View.INVISIBLE);
        }
        // The recorder card only while recording, while a recording waits for its action, or to say how
        // the last one ended (its steps are on the card and the glasses' banner once New gesture starts it).
        recordCard.setVisibility(recordCardShown(recording, phase == TESTING, recordStatus.getText().length() > 0)
                ? View.VISIBLE : View.GONE);
        if (phase != TESTING) testPreview.clear();
        updateBanner();
        showSessionLayout(phase != IDLE);
    }

    private View row(DrawGestureStore.Gesture gesture) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(10), dp(8), dp(12), dp(8));
        row.setBackground(GlassSurface.row(this, 14));  // See-through gesture tiles
        ShapeView thumb = new ShapeView(this);
        thumb.setShape(gesture.samples()[0], firstFingerSet(gesture), gesture.fingers());
        thumb.dimmed = !gesture.enabled();
        row.addView(thumb, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout texts = column();
        TextView name = PodUi.readingText(this, gesture.name(), 15, gesture.enabled() ? PodUi.TEXT : PodUi.SECONDARY);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if (hasSavedRemote(gesture)) {
            LinearLayout heading = new LinearLayout(this);
            heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
            heading.addView(name, new LinearLayout.LayoutParams(-2, -2, 1f));
            HeaderGear gear = new HeaderGear(this, "Paired devices");
            gear.setOnClickListener(v -> RemoteShortcutPicker.settings(this));
            heading.addView(gear, new LinearLayout.LayoutParams(dp(48), dp(48)));
            texts.addView(heading, new LinearLayout.LayoutParams(-2, -2));
        } else {
            texts.addView(name);
        }
        TextView line = PodUi.readingText(this, actionLine(gesture) + " · " + DrawThumbnail.fingersLabel(gesture.fingers())
                + (gesture.run() == DrawGestureStore.RUN_HOLD ? " · hold at end" : "")
                + (gesture.enabled() ? "" : " · off"), 13, PodUi.SECONDARY);
        line.setSingleLine(false);
        line.setEllipsize(null);
        texts.addView(line);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1);
        textParams.leftMargin = dp(12);
        row.addView(texts, textParams);
        TextView chevron = PodUi.readingText(this, "›", 20, PodUi.SECONDARY);
        GlassSurface.followRow(chevron, GlassSurface.ROW_ARROW);
        row.addView(chevron);
        row.setContentDescription(gesture.name() + ", " + actionLine(gesture));
        row.setOnClickListener(v -> menu(gesture));
        row.setOnLongClickListener(v -> { menu(gesture); return true; });
        return row;
    }

    private String actionText(int action, String target) {
        if (action == DrawActions.LAUNCH_APP) {
            LaunchTarget parsed = LaunchTarget.parse(target);
            String app = parsed == null ? null : appLabel(parsed.packageName);
            return app == null ? "Launch app" : "Open " + app;
        }
        if (action == DrawActions.VOICE_ASSISTANT) return "Voice Assistant" + (target == null || target.isEmpty()
                ? "" : ": " + assistantLabel(target));
        if (action == DrawActions.RUN_AUTOMATION) return target == null || target.isEmpty() ? "Run automation"
                : "Run automation: " + AutomationRunner.title(this, target);
        if (action == DrawActions.SEND_IR) return !RemoteShortcut.valid(target) ? RemoteShortcut.LABEL
                : "Send " + RemoteShortcut.title(this, target);
        return DrawActions.label(action);
    }

    private String assistantLabel(String choice) {
        String live = AssistantChoices.liveLabel(choice);
        if (live != null) return live;
        String app = appLabel(choice);
        return app == null ? choice : app;
    }

    private static boolean hasSavedRemote(DrawGestureStore.Gesture gesture) {
        for (int slot = 0; slot < 4; slot++) {
            if (gesture.action(slot) == DrawActions.SEND_IR && RemoteShortcut.valid(gesture.target(slot))) return true;
        }
        return false;
    }

    private String actionLine(DrawGestureStore.Gesture gesture) {
        if (gesture.sameInBothModes()) return ShortcutSlots.ALL_LABEL + ": "
                + actionText(gesture.action(DrawActions.MULTI), gesture.target(DrawActions.MULTI));
        var parts = new java.util.StringJoiner("\n");
        for (int slot : new int[]{1,0,3,2}) {
            if (gesture.inherits(slot)) continue;
            String label = ShortcutSlots.applies(slot, slot < 2 && gesture.inherits(slot + 2));
            parts.add(label + ": " + actionText(gesture.action(slot), gesture.target(slot)));
        }
        return parts.toString();
    }

    // ---- grouped gesture menu --------------------------------------------------------------------------------
    /** Header (shape, name, actions) and groups with dividers: test · edit · order · on/off · delete. */
    private void menu(DrawGestureStore.Gesture gesture) {
        if (phase != IDLE) return;
        List<DrawGestureStore.Gesture> all = DrawGestureStore.all(this);
        int index = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id() == gesture.id()) index = i;
        LinearLayout body = column();
        body.setPadding(dp(18), dp(16), dp(18), dp(8));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ShapeView thumb = new ShapeView(this);
        thumb.setShape(gesture.samples()[0], firstFingerSet(gesture), gesture.fingers());
        thumb.dimmed = !gesture.enabled();
        head.addView(thumb, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout headText = column();
        TextView name = PodUi.readingText(this, gesture.name(), 17, PodUi.TEXT);
        name.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        headText.addView(name);
        headText.addView(PodUi.readingText(this, actionLine(gesture) + " · " + DrawThumbnail.fingersLabel(gesture.fingers())
                + (gesture.enabled() ? "" : " · off"), 13, PodUi.SECONDARY));
        LinearLayout.LayoutParams headTextParams = new LinearLayout.LayoutParams(0, -2, 1);
        headTextParams.leftMargin = dp(12);
        head.addView(headText, headTextParams);
        body.addView(head);
        AlertDialog dialog = ToolkitDialog.builder(this).setView(body).setNegativeButton("Close", null).create();
        divider(body);
        menuRow(body, dialog, "Test this gesture", "Draw it on the Pod and see each check's score", PodUi.TEXT, true,
                () -> startTest(gesture.id()));
        divider(body);
        menuRow(body, dialog, "Change action", "Choose actions by window and display mode", PodUi.TEXT, true,
                () -> chooseActions(gesture, (actions, targets) -> save(copy(gesture, gesture.name(), gesture.enabled(),
                        actions, targets, gesture.fingers(), gesture.samples(), gesture.run()))));
        menuRow(body, dialog, "When to run", gesture.run() == DrawGestureStore.RUN_HOLD
                        ? "Hold still at the end, then lift" : "When you lift", PodUi.TEXT, true, () -> chooseRun(gesture));
        menuRow(body, dialog, "Rename", gesture.name(), PodUi.TEXT, true,
                () -> askName(gesture.name(), value -> save(copy(gesture, value, gesture.enabled(), gesture.actions(),
                        gesture.targets(), gesture.fingers(), gesture.samples(), gesture.run()))));
        menuRow(body, dialog, "Record again", "Draw the shape 3 times again; the action stays", PodUi.TEXT, true,
                () -> startRecording(gesture.id()));
        divider(body);
        int position = index;
        menuRow(body, dialog, "Move up", "The external display shows the first 8", PodUi.TEXT, index > 0,
                () -> { DrawGestureStore.move(this, gesture.id(), -1); changed(); });
        menuRow(body, dialog, "Move down", null, PodUi.TEXT, index >= 0 && index < all.size() - 1,
                () -> { DrawGestureStore.move(this, gesture.id(), 1); changed(); });
        divider(body);
        menuRow(body, dialog, gesture.enabled() ? "Turn off" : "Turn on",
                gesture.enabled() ? "Keep it, but don't run it" : "Run it again when drawn", PodUi.TEXT, true,
                () -> { if (gesture.enabled()) setEnabled(gesture, false); else turnOn(gesture); });
        divider(body);
        menuRow(body, dialog, "Delete", null, PodUi.ERROR, true,
                () -> ToolkitDialog.builder(this).setTitle("Delete " + gesture.name() + "?")
                        .setMessage("This drawn gesture will be removed.").setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete", (d, w) -> { DrawGestureStore.delete(this, gesture.id()); changed(); })
                        .show());
        Log.d(TAG, "menu position=" + position);
        dialog.show();
    }

    private void menuRow(LinearLayout body, AlertDialog dialog, String title, String detail, int color, boolean enabled,
            Runnable action) {
        LinearLayout row = column();
        row.setMinimumHeight(dp(48));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        row.setBackground(PodUi.interactivePageCard(12, this));
        TextView label = PodUi.readingText(this, title, 15, enabled ? color : PodUi.SECONDARY);
        label.setTypeface(Typeface.DEFAULT, color == PodUi.ERROR ? Typeface.BOLD : Typeface.NORMAL);
        row.addView(label);
        if (detail != null && !detail.isEmpty()) {
            TextView sub = PodUi.readingText(this, detail, 12, PodUi.SECONDARY);
            sub.setMaxLines(2);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(sub);
        }
        row.setEnabled(enabled);
        row.setAlpha(enabled ? 1f : 0.5f);
        row.setOnClickListener(v -> { if (!enabled) return; dialog.dismiss(); action.run(); });
        body.addView(row, gap(2));
    }

    private void divider(LinearLayout body) {
        View line = new View(this);
        line.setBackgroundColor(PodUi.BORDER);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        params.topMargin = dp(8);
        params.bottomMargin = dp(6);
        body.addView(line, params);
    }

    private void chooseRun(DrawGestureStore.Gesture gesture) {
        String[] items = {"When you lift", "Hold still at the end, then lift (avoids accidental runs)"};
        ToolkitDialog.builder(this).setTitle("When to run")
                .setSingleChoiceItems(items, gesture.run(), (dialog, which) -> {
                    dialog.dismiss();
                    save(copy(gesture, gesture.name(), gesture.enabled(), gesture.actions(), gesture.targets(),
                            gesture.fingers(), gesture.samples(), which == 1 ? DrawGestureStore.RUN_HOLD : DrawGestureStore.RUN_RELEASE));
                }).show();
    }

    private void setEnabled(DrawGestureStore.Gesture gesture, boolean enabled) {
        save(copy(gesture, gesture.name(), enabled, gesture.actions(), gesture.targets(), gesture.fingers(),
                gesture.samples(), gesture.run()));
    }

    /** A gesture with nothing to run (a retired slide action) chooses an action first; a look-alike of a turned-on
     *  gesture warns that neither would run. */
    private void turnOn(DrawGestureStore.Gesture gesture) {
        if (!gesture.any()) {
            // With an action chosen, the look-alike check below runs before it is turned on.
            chooseActions(gesture, (actions, targets) -> turnOn(copy(gesture, gesture.name(), false, actions, targets,
                    gesture.fingers(), gesture.samples(), gesture.run())));
            return;
        }
        DrawGestureStore.Gesture clash = DrawGestureStore.clashOf(DrawGestureStore.all(this), gesture);
        if (clash == null) { setEnabled(gesture, true); return; }
        ToolkitDialog.builder(this).setTitle("Looks like “" + clash.name() + "”")
                .setMessage("“" + gesture.name() + "” and “" + clash.name() + "” are drawn almost the same way. With both "
                        + "turned on, neither runs. Turn off “" + clash.name() + "” or record one of them again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Turn on anyway", (d, w) -> setEnabled(gesture, true)).show();
    }

    /** A changed copy; The gesture's finger paths go with its samples (new drawings use the overload below). */
    private static DrawGestureStore.Gesture copy(DrawGestureStore.Gesture base, String name, boolean enabled, int[] actions,
            String[] targets, int fingers, float[][] samples, int run) {
        float[][][] fingerSets = samples == base.samples() ? base.fingerSamples() : null;
        return copy(base, name, enabled, actions, targets, fingers, samples, run, fingerSets);
    }

    private static DrawGestureStore.Gesture copy(DrawGestureStore.Gesture base, String name, boolean enabled, int[] actions,
            String[] targets, int fingers, float[][] samples, int run, float[][][] fingerSets) {
        return new DrawGestureStore.Gesture(base.id(), name, enabled, fingers, actions.clone(), targets.clone(), samples, run,
                fingerSets);
    }

    /** A gesture's first drawing's finger paths (thumbnails), or null. */
    private static float[][] firstFingerSet(DrawGestureStore.Gesture gesture) {
        return gesture.fingerSamples() == null || gesture.fingerSamples().length == 0 ? null : gesture.fingerSamples()[0];
    }

    private void save(DrawGestureStore.Gesture gesture) {
        if (!DrawGestureStore.save(this, gesture))
            recordStatus.setText("Couldn't save the gesture (limit reached, nothing chosen, or a missing app).");
        changed();
    }

    private void changed() {
        DrawModeController.pushSheet(this, bridge);
        render();
    }

    // ---- sessions (recording and testing) --------------------------------------------------------------------
    /** Switches the Pod to Draw for a session (Draw may be hidden); false with a dialog when controls are off. */
    private boolean beginSession(int firstPhase) {
        AppPreferences.ControllerState state = AppPreferences.getControllerState(this);
        if (!bridge.isConnected() || (state != AppPreferences.ControllerState.ACTIVE
                && state != AppPreferences.ControllerState.NATIVE)) {
            ToolkitDialog.builder(this).setTitle("Start Toolkit controls first")
                    .setMessage("Recording and testing use the Pod's touchscreen through Toolkit's controls. Start them "
                            + "on the main page (with an external display connected), then come back.")
                    .setPositiveButton("OK", null).show();
            return false;
        }
        previousState = state;
        previousMode = AppPreferences.getGestureMode(this);
        drawConfirmed = false;
        phase = firstPhase;
        DrawModeController.setRecorder(recorder);
        bridge.addGestureListener(modeWatcher);
        int draw = GestureModeOrder.ordinalOf("DRAW");
        int[] shown = GestureModeSettings.cycle(this).shown();
        boolean present = false;
        for (int mode : shown) if (mode == draw) present = true;
        if (!present) {
            int[] withDraw = java.util.Arrays.copyOf(shown, shown.length + 1);
            withDraw[shown.length] = draw;
            bridge.configureGestureModes(withDraw);
        }
        bridge.setGestureMode("DRAW");
        if (state != AppPreferences.ControllerState.ACTIVE) bridge.setRawGestureState(RawPodInputController.STATE_ACTIVE);
        bridge.setDrawLivePreview(true);
        // Already drawing: no mode change may be reported, so don't wait for one.
        drawConfirmed = state == AppPreferences.ControllerState.ACTIVE && "DRAW".equals(previousMode);
        if (!drawConfirmed) main.postDelayed(switchTimeout, SWITCH_TIMEOUT_MS);
        idleKickAt = SystemClock.uptimeMillis();
        warningShown = false;
        main.postDelayed(idleTimeout, IDLE_TIMEOUT_MS);
        main.postDelayed(idleWarning, IDLE_TIMEOUT_MS - IDLE_WARNING_MS);
        return true;
    }

    private void startRecording(long editId) {
        if (phase != IDLE) return;
        if (editId < 0 && DrawGestureStore.full(this)) return;
        editingId = editId;
        clearRecordingWarning();
        pendingSamples = null;
        pendingFingerSamples = null;
        clearSamples();
        fingers = 0;
        checkMisses = 0;
        lastRefused = null;
        lastRefusedFingers = null;
        if (!beginSession(SAMPLES)) return;
        Log.i(TAG, "start edit=" + (editId > 0) + " previous=" + previousState + "/" + previousMode);
        setStatus("Draw the shape on the Pod (1 of 3).");
        updateChips();
        render();
    }

    private void startTest(long expectedId) {
        if (phase != IDLE) return;
        testExpectedId = expectedId;
        if (!beginSession(TESTING)) return;
        if (pendingSamples == null) recordStatus.setText("");  // An old recording's outcome doesn't come back after
        DrawGestureStore.Gesture expected = expectedId > 0 ? DrawGestureStore.find(this, expectedId) : null;
        Log.i(TAG, "test start expected=" + (expected != null));
        hideTestResult();
        testDrawn = false;
        testStatus.setTextColor(PodUi.TEXT);
        testStatus.setText((expected == null ? "Draw any of your gestures on the Pod."
                : "Draw “" + expected.name() + "” on the Pod."
                + (expected.enabled() ? "" : "\nThis gesture is off. You can still compare shapes.")) + TEST_DONE_LINE);
        render();
    }

    /** Any touch keeps the session alive (drawings, taps and the live path). */
    private void kickIdle() {
        long now = SystemClock.uptimeMillis();
        if (now - idleKickAt < 500L) return;
        idleKickAt = now;
        main.removeCallbacks(idleTimeout);
        main.postDelayed(idleTimeout, IDLE_TIMEOUT_MS);
        main.removeCallbacks(idleWarning);
        main.postDelayed(idleWarning, IDLE_TIMEOUT_MS - IDLE_WARNING_MS);
        if (warningShown) { warningShown = false; updateBanner(); }
    }

    /** The last 30 s before the 2-minute idle stop count down in the banner (it looked like leaving the page). */
    private void showIdleWarning() {
        if (phase == IDLE || bannerFoot == null) return;
        long left = IDLE_TIMEOUT_MS - (SystemClock.uptimeMillis() - idleKickAt);
        if (left <= 0L) return;
        warningShown = true;
        bannerFoot.setText(idleWarningText((int) Math.ceil(left / 1000.0), phase == TESTING));
        bannerFoot.setTextColor(PodUi.WARNING);
        main.postDelayed(idleWarning, 1_000L);
    }

    static String idleWarningText(int secondsLeft, boolean testing) {
        return "Nothing drawn for a while: " + (testing ? "testing" : "recording") + " stops in " + Math.max(1, secondsLeft)
                + " s and Native Air Mouse comes back. Draw or tap on the Pod to keep going.";
    }

    /** The card shows what happened; the fixed banner shows the one- and two-finger taps. */
    private void setStatus(String main) {
        clearRecordingWarning();
        recordStatus.setText(main);
        updateBanner();
    }

    private void onProgress(float[] points, float[][] fingerPaths, int count) {
        if (phase == IDLE) return;
        kickIdle();
        (phase == TESTING ? testPreview : preview).setLive(points, fingerPaths, count, false);
    }

    /** "" when the drawings so far agree (finger by finger for two- and three-finger drawings). */
    private String inconsistencySoFar() {
        if (samples.size() < 2) return "";
        float[][][] sets = fingerSetArray();
        return sets != null ? DrawGestureMatcher.fingerInconsistency(sets)
                : DrawGestureMatcher.inconsistency(samples.toArray(new float[0][]));
    }

    private void onSample(float[] points, float[][] fingerPaths, int count) {
        if (phase == IDLE) return;
        kickIdle();
        preview.setLive(points, fingerPaths, count, true);
        float[] normalized = DrawGestureMatcher.normalize(points);
        // Each finger's own path; a pinch or twist has a midpoint too small to read, which is fine with fingers.
        float[][] fingerSet = DrawGestureMatcher.fingersFor(fingerPaths, count);
        if (normalized == null && fingerSet == null) { setStatus("Too small to read. Draw it bigger."); return; }
        if (normalized == null) normalized = new float[DrawGestureMatcher.POINTS * 2];
        if (phase == SAMPLES) {
            if (!samples.isEmpty() && count != fingers) {
                Log.i(TAG, "sample rejected reason=finger-count");
                setStatus("Use " + DrawThumbnail.fingersLabel(fingers) + ", like the first drawing.");
                return;
            }
            fingers = count;
            samples.add(normalized);
            fingerSamples.add(fingerSet);
            String why = inconsistencySoFar();
            if (!why.isEmpty()) {
                samples.remove(samples.size() - 1);
                fingerSamples.remove(fingerSamples.size() - 1);
                Log.i(TAG, "sample rejected reason=inconsistent check=" + why + " n=" + (samples.size() + 1));
                if (lastRefused == null) {
                    lastRefused = normalized;
                    lastRefusedFingers = fingerSet;
                    showRecordingWarning("That one looked different (" + differenceWords(why) + "). Draw it again the same way.", null);
                    updateChips();
                    return;
                }
                // Two refusals in a row: the set so far is the odd one out, not every new drawing.
                // With fingers, the two refused drawings are compared finger by finger.
                boolean twoAgree = fingerSet != null && lastRefusedFingers != null
                        ? DrawGestureMatcher.fingerInconsistency(new float[][][]{lastRefusedFingers, fingerSet}).isEmpty()
                        : DrawGestureMatcher.afterRefusals(lastRefused, normalized).length == 2;
                clearSamples();
                if (twoAgree) { samples.add(lastRefused); fingerSamples.add(lastRefusedFingers); }
                samples.add(normalized);
                fingerSamples.add(fingerSet);
                lastRefused = null;
                lastRefusedFingers = null;
                Log.i(TAG, "samples restarted kept=" + samples.size());
                if (refuseLookAlike(false)) return;
                setStatus(samples.size() == 2
                        ? "Your earlier drawing looked different, so Toolkit kept your last two instead (2 of 3). Draw it once more."
                        : "Two drawings in a row looked different, so Toolkit started again from your last one (1 of 3). "
                                + "Draw it again the same way.");
                updateChips();
                return;
            }
            lastRefused = null;
            lastRefusedFingers = null;
            Log.i(TAG, "sample accepted n=" + samples.size() + " fingers=" + fingers + " fingerPaths=" + (fingerSet != null));
            if (refuseLookAlike(true)) return;
            if (samples.size() < DrawGestureStore.SAMPLES) {
                setStatus("Got " + samples.size() + " of 3. Draw it again.");
                updateChips();
                return;
            }
            phase = CHECK;
            setStatus("Got 3 of 3. Now draw it once more so Toolkit can check it recognises it.");
            updateChips();
            return;
        }
        // CHECK or READY: a check drawing.
        List<DrawGestureMatcher.Template> templates = new ArrayList<>();
        for (DrawGestureStore.Gesture gesture : DrawGestureStore.all(this))
            if (gesture.id() != editingId && gesture.enabled()) templates.add(gesture.template());
        templates.add(new DrawGestureMatcher.Template(0L, fingers, samples.toArray(new float[0][]), fingerSetArray()));
        int level = DrawGestureStore.strictness(this);
        DrawGestureMatcher.Result result = DrawGestureMatcher.match(points, fingerPaths, count, templates, level);
        Log.i(TAG, "check " + result.reason() + " level=" + DrawGestureMatcher.strictnessName(level));
        if (result.matched() && result.id() == 0L) {
            phase = READY;
            setStatus("Check passed: all 3 drawings and the check are done.\n" + DONE_HINT
                    + ". Native Air Mouse comes back so you can choose it.");
            updateChips();
            return;
        }
        phase = CHECK;
        checkMisses++;
        if (checkMisses >= 3) {
            clearSamples();
            phase = SAMPLES;
            checkMisses = 0;
            setStatus("The check didn't match three times. Start again: draw the shape (1 of 3).");
        } else {
            setStatus("Didn't match (" + missReason(result.reason(), result.id() > 0) + "). Draw it like before.");
        }
        updateChips();
    }

    /**
     * Refuses drawings that look like a saved gesture (turned on or off) as soon as they are drawn.
     * Only the newest drawing is dropped; the ones already checked off stay, so recording goes on until a
     * drawing doesn't look like another gesture ({@code dropNewestOnly}; after the two-refusals restart the set goes).
     */
    private boolean refuseLookAlike(boolean dropNewestOnly) {
        DrawGestureMatcher.Result closest = DrawGestureMatcher.closest(samples.toArray(new float[0][]), fingerSetArray(),
                fingers, DrawGestureStore.allTemplates(this), editingId);
        if (!DrawGestureMatcher.tooSimilar(closest)) return false;
        DrawGestureStore.Gesture other = DrawGestureStore.find(this, closest.id());
        if (dropNewestOnly && !samples.isEmpty()) {
            samples.remove(samples.size() - 1);
            fingerSamples.remove(fingerSamples.size() - 1);
        } else {
            clearSamples();
        }
        lastRefused = null;
        lastRefusedFingers = null;
        Log.i(TAG, "sample refused reason=too-similar kept=" + samples.size() + " otherOn=" + (other != null && other.enabled()));
        showRecordingWarning(other == null ? "Too much like another gesture. Draw a different shape."
                : samples.isEmpty() ? lookAlikeAlert(other.name(), !other.enabled())
                : lookAlikeKeptAlert(other.name(), !other.enabled()), other);
        updateChips();
        return true;
    }

    /** The recorder's short words for an inconsistency ("corners 1/0 1-2" -> "different corners"). */
    static String differenceWords(String why) {
        String check = why == null ? "" : why.split(" ", 2)[0];
        return switch (check) {
            case "corners" -> "different corners";
            case "bend" -> "it bends differently";
            case "thinness" -> "straighter or rounder";
            case "unreadable" -> "too small";
            case "fingers" -> "a finger moved differently";
            default -> "the shape is off";
        };
    }

    /** Test gestures: the closest gesture and each check's score against its limit; nothing runs. */
    private void onTest(float[] points, float[][] fingerPaths, int count) {
        kickIdle();
        testDrawn = true;  // A one-finger tap now clears it (after a second tap)
        testPreview.setLive(points, fingerPaths, count, true);
        List<DrawGestureStore.Gesture> gestures = DrawGestureStore.all(this);
        List<DrawGestureMatcher.Template> templates = new ArrayList<>();
        for (DrawGestureStore.Gesture gesture : gestures) if (gesture.enabled()) templates.add(gesture.template());
        int level = DrawGestureStore.strictness(this);
        DrawGestureMatcher.Result result = DrawGestureMatcher.match(points, fingerPaths, count, templates, level);
        // The chosen reference can be off. Only enabled shapes can match or take part in a tie.
        DrawGestureStore.Gesture chosen = null, matched = null;
        for (DrawGestureStore.Gesture gesture : gestures) {
            if (gesture.id() == testExpectedId) chosen = gesture;
            if (gesture.id() == result.id()) matched = gesture;
        }
        DrawGestureStore.Gesture shown = chosen != null ? chosen : matched;
        DrawGestureMatcher.Evaluation comparison = null;
        boolean tied = "too-close-to-call".equals(result.reason());
        DrawGestureStore.Gesture first = null, second = null;
        if (shown == null || tied) {
            // Reuse the existing comparison pass. The matcher already decided whether there was a tie.
            float best = Float.MAX_VALUE, next = Float.MAX_VALUE;
            for (DrawGestureStore.Gesture g : gestures) {
                DrawGestureMatcher.Evaluation fit = DrawGestureMatcher.evaluate(points, fingerPaths, count, g.template(), level);
                if (fit == null) continue;
                if (chosen == null && (comparison == null || fit.distance() < comparison.distance())) {
                    shown = g;
                    comparison = fit;
                } else if (g == chosen) {
                    comparison = fit;
                }
                if (!tied || !g.enabled()) continue;
                if (fit.distance() < best) {
                    next = best;
                    second = first;
                    best = fit.distance();
                    first = g;
                } else if (fit.distance() < next) {
                    next = fit.distance();
                    second = g;
                }
            }
        } else {
            comparison = DrawGestureMatcher.evaluate(points, fingerPaths, count, shown.template(), level);
        }
        boolean off = shown != null && !shown.enabled();
        String matchedName = matched == null ? null : matched.name();
        // The shown gesture's picture beside the circle, so the closest match can be seen, not only named.
        if (shown != null && shown.samples().length > 0) {
            testMatchShape.dimmed = !shown.enabled();
            testMatchShape.setShape(shown.samples()[0], firstFingerSet(shown), shown.fingers());
            var label = new android.text.SpannableStringBuilder(testPictureLabel(shown == matched, shown == chosen));
            if (off) span(label, "\nOff", PodUi.WARNING, true);
            testMatchLabel.setText(label);
            testMatchColumn.setVisibility(View.VISIBLE);
            testStatus.setGravity(Gravity.START);  // Beside its picture
        } else {
            clearTestPicture();
        }
        // The result in parts and colours (it was one block, all amber when nothing matched): a bold green
        // or amber headline, its reason and the setting in grey; the levels as a checklist; the closest gesture's checks
        // with a green ✓ or red ✗, the check's name in white and its numbers in grey; the next step in white.
        android.text.SpannableStringBuilder head = new android.text.SpannableStringBuilder();
        span(head, matchedName != null ? "Matched “" + matchedName + "”" : "No match", matchedName != null ? PodUi.SUCCESS
                : PodUi.WARNING, true);
        // In portrait (the parts stacked) the reason and the setting share one line, so everything fits the window.
        String setting = DrawGestureMatcher.strictnessName(level) + " · " + DrawThumbnail.fingersLabel(count);
        boolean compact = !testSplit.wide();
        if (matchedName == null) {
            String reason;
            if (first != null && second != null) {
                if (first.name().equalsIgnoreCase(second.name())) {
                    reason = "Too close to call between “" + first.name() + "” at positions "
                            + (gestures.indexOf(first) + 1) + " and " + (gestures.indexOf(second) + 1);
                } else {
                    reason = "Too close to call between “" + first.name() + "” and “" + second.name() + "”";
                }
            } else if (off && comparison != null) {
                reason = chosen == null ? "The closest gesture is off" : "This gesture is off";
            } else {
                reason = capitalized(missReason(result.reason(), false));
            }
            span(head, "\n" + reason + (compact ? " · " + keepTogether(setting) : ""), PodUi.SECONDARY, false);
        }
        if (matchedName != null || !compact) span(head, "\n" + setting, PodUi.SECONDARY, false);
        // The same drawing at every strictness, yours marked (Matching changes it; the test never does).
        long[] atLevel = new long[DrawGestureMatcher.VERY_STRICT + 1];  // Indexed by saved level, Very strict is 3
        for (int lv : DrawGestureMatcher.TIGHT_TO_LOOSE) {
            DrawGestureMatcher.Result r = lv == level ? result : DrawGestureMatcher.match(points, fingerPaths, count, templates, lv);
            atLevel[lv] = r.matched() ? r.id() : -1;
        }
        long target = shown == null ? -1 : shown.id();
        java.util.function.LongFunction<String> names = id -> {
            for (DrawGestureStore.Gesture g : gestures) if (g.id() == id) return g.name();
            return "another gesture";
        };
        for (int i = 0; i < STRICTNESS_ORDER.length; i++) {
            int lv = STRICTNESS_ORDER[i];
            levelRows[i].set(DrawGestureMatcher.levelState(atLevel, lv, target),
                    DrawGestureMatcher.levelDetail(atLevel, lv, target, names), lv == level);
        }
        String hint = DrawGestureMatcher.acceptsHint(atLevel, level, target);
        if (tied) {
            if (count > 1) {
                hint = "Move the same fingers as before. If needed, record one gesture again with a different ending.";
            } else if (DrawGestureMatcher.shape(DrawGestureMatcher.normalize(points)).corners() > 0) {
                hint = "Try a sharper corner. If needed, record one gesture again with a different ending.";
            } else {
                hint = "Follow the arrow. If the shapes still look alike, record one again with a hook at the end.";
            }
        } else if (off) {
            hint = "To include it in matching, choose Turn on in the gesture menu after testing.";
        }
        testLevelsHint.setText(hint == null ? "" : hint);
        testLevelsHint.setVisibility(hint == null ? View.GONE : View.VISIBLE);
        testLevels.setVisibility(View.VISIBLE);
        android.text.SpannableStringBuilder details = new android.text.SpannableStringBuilder();
        DrawGestureMatcher.Evaluation e = comparison;
        if (shown != null && e != null) {
            span(details, (chosen != null ? "Compared with “" : "Closest: “") + shown.name() + "”", PodUi.TEXT, true);
            if (off) span(details, " · Off", PodUi.WARNING, true);
            // A wrapped check line continues under its name, not under
            // the ✓ / ✗ (the indent is the bold mark and its space).
            android.text.TextPaint markPaint = new android.text.TextPaint(testDetails.getPaint());
            markPaint.setTypeface(Typeface.create(markPaint.getTypeface(), Typeface.BOLD));
            int indent = Math.round(markPaint.measureText(mark(true) + " "));
            check(details, e.distance() <= e.meanLimit(), "Shape distance",
                    String.format(Locale.US, "%.3f (limit %.3f)", e.distance(), e.meanLimit()), indent);
            check(details, e.distance() <= e.ownLimit(), "Like your own drawings",
                    String.format(Locale.US, "%.3f (limit %.3f)", e.distance(), e.ownLimit()), indent);
            check(details, e.worst() <= e.worstLimit(), "Worst point",
                    String.format(Locale.US, "%.3f (limit %.3f)", e.worst(), e.worstLimit()), indent);
            // A finger that moved in one drawing and held still in the other.
            if (e.cornerDiff() >= DrawGestureMatcher.FINGER_MISMATCH) {
                check(details, false, "A finger moved in one and held still in the other", "", indent);
            } else {
                check(details, e.cornerDiff() <= e.cornerLimit(), "Corners differ by",
                        String.format(Locale.US, "%d (limit %d)", e.cornerDiff(), e.cornerLimit()), indent);
            }
            check(details, e.bendDiff() <= e.bendLimit(), "Bend differs by",
                    String.format(Locale.US, "%.0f° (limit %.0f°)", e.bendDiff(), e.bendLimit()), indent);
            check(details, e.thinOk(), "Straight/round", String.format(Locale.US, "%.2f vs %.2f", e.thin(), e.otherThin()),
                    indent);
            paragraphGap(details);
        } else if (shown != null) {
            String problem = shown.fingers() != count ? " needs " + DrawThumbnail.fingersLabel(shown.fingers()) + "."
                    : " needs a clearer drawing. Try a larger shape.";
            span(details, "“" + shown.name() + "”" + (off ? " (off)" : "") + problem, PodUi.WARNING, false);
            paragraphGap(details);
        }
        span(details, "Draw again, or tap twice with two fingers to stop.", PodUi.TEXT, false);
        testDetails.setText(details);
        testDetails.setVisibility(View.VISIBLE);
        testSplit.sync();  // The checklist and scores show once there is a result
        Log.i(TAG, "test " + result.reason());
        testStatus.setTextColor(PodUi.TEXT);
        testStatus.setText(head);
    }

    /** Appends {@code text} in {@code color}, bold when asked. */
    private static void span(android.text.SpannableStringBuilder text, String part, int color, boolean bold) {
        int start = text.length();
        text.append(part);
        text.setSpan(new android.text.style.ForegroundColorSpan(color), start, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), start, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** A half-height empty line between the scores and the next step (less height than a full blank line). */
    private static void paragraphGap(android.text.SpannableStringBuilder text) {
        text.append("\n");
        int start = text.length();
        text.append("\n");
        text.setSpan(new android.text.style.RelativeSizeSpan(0.5f), start, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /**
     * One check line: a green ✓ or red ✗, the check's name in white, its numbers in grey. The numbers
     * stay in one piece ("0.189 (limit 0.145)" never splits; no-break spaces inside them), and a wrapped line continues
     * {@code indent} px in, under the name.
     */
    static void check(android.text.SpannableStringBuilder text, boolean ok, String name, String numbers, int indent) {
        text.append("\n");
        int line = text.length();
        span(text, mark(ok) + " ", ok ? PodUi.SUCCESS : PodUi.ERROR, true);
        span(text, name, PodUi.TEXT, false);
        if (!numbers.isEmpty()) span(text, " " + keepTogether(numbers), PodUi.SECONDARY, false);
        text.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, indent), line, text.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** The spaces inside a check's numbers as no-break spaces, so they wrap as one piece. */
    static String keepTogether(String numbers) { return numbers.replace(' ', '\u00a0'); }

    private static String capitalized(String text) {
        return text == null || text.isEmpty() ? "" : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String mark(boolean ok) { return ok ? "✓" : "✗"; }

    /** Hides the last drawing's result (a new test, Draw again, or the test stopped). */
    private void hideTestResult() {
        if (testLevels != null) testLevels.setVisibility(View.GONE);
        if (testDetails != null) testDetails.setVisibility(View.GONE);
        if (testSplit != null) testSplit.sync();  // no result: the drawing and its prompt take the whole card
    }

    /**
     * One level of the Test card's checklist, on one line (the two-line rows sat too far apart): a step circle
     * (green check = matches the gesture the card is about), the level's name in bold, "your setting" in blue on yours,
     * and what it matches (white, amber for another gesture, grey for no match). Long words wrap under the name.
     */
    private final class LevelRow extends LinearLayout {
        private final StepCircles.View1 circle;
        private final TextView line;
        private final String levelName;

        LevelRow(int level) {
            super(DrawGesturesActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(30));
            levelName = DrawGestureMatcher.strictnessName(level);
            setTag("draw-test-level-" + levelName.toLowerCase(Locale.ROOT));
            circle = new StepCircles.View1(getContext());
            addView(circle, new LayoutParams(dp(26), dp(26)));
            line = PodUi.readingText(getContext(), levelName, 13.5f, PodUi.TEXT);
            LayoutParams lineParams = new LayoutParams(0, -2, 1);
            lineParams.setMarginStart(dp(10));
            addView(line, lineParams);
        }

        void set(int state, String words, boolean yours) {
            circle.setState(state == DrawGestureMatcher.LEVEL_MATCH ? RecorderSteps.DONE : RecorderSteps.TODO);
            android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder();
            span(text, levelName, PodUi.TEXT, true);
            if (yours) span(text, "  your setting", PodUi.ACTIVE, false);
            span(text, "  ·  ", PodUi.SECONDARY, false);
            span(text, words, state == DrawGestureMatcher.LEVEL_MATCH ? PodUi.TEXT
                    : state == DrawGestureMatcher.LEVEL_OTHER ? PodUi.WARNING : PodUi.SECONDARY, false);
            line.setText(text);
            setContentDescription(levelName + (yours ? ", your setting: " : ": ") + words);
        }
    }

    /** The Test card's picture goes with the drawing it was shown for. */
    private void clearTestPicture() {
        testMatchShape.clear();
        testMatchColumn.setVisibility(View.GONE);
        // The prompt centred under the drawing (beside it in portrait: left-aligned)
        testStatus.setGravity(testPortrait ? Gravity.START : Gravity.CENTER_HORIZONTAL);
    }

    private static String missReason(String reason, boolean other) {
        return switch (reason) {
            case "corners" -> "different corners";
            case "bend" -> "it bends differently";
            case "thinness" -> "it is straighter or rounder than before";
            case "worst-point", "distance", "own-spread" -> "the shape is off";
            case "too-close-to-call" -> "too close to another gesture";
            case "fingers" -> "a finger moved differently";
            case "unreadable" -> "too small";
            case "no-gestures" -> "no gesture with this many fingers";
            default -> other ? "it looks like another gesture" : "the shape is off";
        };
    }

    private void onRetry() {
        if (phase == IDLE) return;
        kickIdle();
        clearRecordingWarning();
        if (phase == TESTING) {
            testPreview.clear();
            clearTestPicture();
            hideTestResult();
            testDrawn = false;
            testStatus.setTextColor(PodUi.TEXT);
            testStatus.setText(TEST_CLEARED);
            return;
        }
        preview.clear();
        if (phase == READY) {
            phase = CHECK;
            setStatus("Draw it once more to check again.");
        } else if (phase == CHECK) {
            setStatus("Draw it once more so Toolkit can check it.");
        } else if (!samples.isEmpty()) {
            lastRefused = null;
            lastRefusedFingers = null;
            samples.remove(samples.size() - 1);
            if (!fingerSamples.isEmpty()) fingerSamples.remove(fingerSamples.size() - 1);
            if (samples.isEmpty()) fingers = 0;
            setStatus("Removed the last drawing. Draw it again (" + (samples.size() + 1) + " of 3).");
        } else {
            setStatus("Draw the shape on the Pod (1 of 3).");
        }
        Log.i(TAG, "retry phase=" + phase + " samples=" + samples.size());
        updateChips();
    }

    private void onDone() {
        if (phase == IDLE) return;
        if (phase == TESTING) { stopSession(true, "test-done", "Test stopped."); return; }
        if (phase != READY) {
            stopSession(true, "two-finger-stop", "Stopped. Nothing was saved.");
            return;
        }
        float[][] recorded = samples.toArray(new float[0][]);
        float[][][] recordedFingerSets = fingerSetArray();
        int recordedFingers = fingers;
        stopSession(true, "done", "Done. Choose what this gesture does.");
        finishRecording(recorded, recordedFingerSets, recordedFingers);
    }

    /** The drawn steps and the "Match this" picture (the first accepted drawing) follow the recorder. */
    private void updateChips() {
        chips.setStates(RecorderSteps.states(samples.size(), phase == CHECK, phase == READY));
        updateReferencePreview();
    }

    private void updateReferencePreview() {
        boolean recording = phase == SAMPLES || phase == CHECK || phase == READY;
        if (recording && similarGesture != null && similarGesture.samples().length > 0) {
            matchLabel.setText(R.string.draw_similar_gesture);
            matchShape.dimmed = !similarGesture.enabled();
            matchShape.setShape(similarGesture.samples()[0], firstFingerSet(similarGesture), similarGesture.fingers());
            matchColumn.setVisibility(View.VISIBLE);
        } else if (recording && !samples.isEmpty()) {
            matchLabel.setText(MATCH_LABEL);
            matchShape.dimmed = false;
            matchShape.setShape(samples.get(0), fingerSamples.isEmpty() ? null : fingerSamples.get(0), fingers);
            matchColumn.setVisibility(View.VISIBLE);
        } else {
            matchShape.clear();
            matchColumn.setVisibility(View.INVISIBLE);
        }
    }

    /** Four step circles with labels under them (done: green fill + white check; current: blue ring; to do: grey). */
    private static final class StepsView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path tick = new android.graphics.Path();
        private int[] states = RecorderSteps.states(0, false, false);
        StepsView(Context context) { super(context); }
        void setStates(int[] value) {
            states = value;
            setContentDescription(RecorderSteps.description(value));
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            float radius = 12f * density, gap = Math.min(64f * density, getWidth() / 4f);
            float startX = getWidth() / 2f - gap * 1.5f, cy = radius + 2f * density;
            for (int i = 0; i < 4; i++) {
                float cx = startX + gap * i;
                int state = i < states.length ? states[i] : RecorderSteps.TODO;
                // The same circles as the Shizuku setup guide (StepCircles).
                StepCircles.draw(canvas, paint, tick, cx, cy, radius, state, density);
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(12f * density * getResources().getConfiguration().fontScale);
                paint.setFakeBoldText(state == RecorderSteps.CURRENT);
                paint.setColor(state == RecorderSteps.TODO ? PodUi.SECONDARY : PodUi.TEXT);
                canvas.drawText(RecorderSteps.LABELS[i], cx, cy + radius + 16f * density, paint);
                paint.setFakeBoldText(false);
            }
        }
    }

    /** Ends the session. {@code restore}: put the Pod back in the mode it was in (not when the user switched). */
    private void stopSession(boolean restore, String reason, String message) {
        if (phase == IDLE) return;
        boolean testing = phase == TESTING;
        disarm(false);  // A waiting "tap again" ends with the session (its popup goes too)
        phase = IDLE;
        main.removeCallbacks(idleTimeout);
        main.removeCallbacks(idleWarning);
        warningShown = false;
        clearRecordingWarning();
        main.removeCallbacks(switchTimeout);
        DrawModeController.setRecorder(null);
        bridge.removeGestureListener(modeWatcher);
        bridge.setDrawLivePreview(false);
        GestureModeSettings.refresh(this); // the saved cycle again (Draw hidden if it was)
        if (restore && bridge.isConnected()) {
            // The previous custom mode first (Draw may be hidden again), then Native if that is where it was.
            if (previousMode != null && !previousMode.isEmpty() && !"DRAW".equals(previousMode))
                bridge.setGestureMode(previousMode);
            if (previousState == AppPreferences.ControllerState.NATIVE)
                bridge.setRawGestureState(RawPodInputController.STATE_NATIVE);
        }
        Log.i(TAG, "stop reason=" + reason + " restore=" + restore + " test=" + testing);
        if (testing) {
            testExpectedId = -1;
            if (!"test-done".equals(reason) && !"left-page".equals(reason)) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
        } else recordStatus.setText(message);
        render();
    }

    private void finishRecording(float[][] recorded, float[][][] recordedFingerSets, int recordedFingers) {
        DrawGestureStore.Gesture existing = editingId > 0 ? DrawGestureStore.find(this, editingId) : null;
        if (existing != null) {
            // The new drawings' finger paths replace the old ones (none for one finger).
            save(copy(existing, existing.name(), existing.enabled(), existing.actions(), existing.targets(),
                    recordedFingers, recorded, existing.run(), recordedFingerSets));
            recordStatus.setText("Recorded again: " + existing.name() + ".");
            return;
        }
        pendingSamples = recorded;
        pendingFingerSamples = recordedFingerSets;
        pendingFingers = recordedFingers;
        render();
        savePendingRecording();
    }

    private void savePendingRecording() {
        if (pendingSamples == null) return;
        float[][] recorded = pendingSamples;
        float[][][] recordedFingerSets = pendingFingerSamples;
        int recordedFingers = pendingFingers;
        chooseActions(null, (actions, targets) -> {
            int shown = DrawActions.SINGLE;
            for (int slot : new int[]{1,0,3,2}) if (actions[slot] >= 0 && actions[slot] != DrawActions.NOTHING) {
                shown = slot;
                break;
            }
            String suggested = actionText(actions[shown], targets[shown]);
            askName(suggested, name -> {
                DrawGestureStore.Gesture gesture = new DrawGestureStore.Gesture(DrawGestureStore.newId(this), name, true,
                        recordedFingers, actions, targets, recorded, DrawGestureStore.RUN_RELEASE, recordedFingerSets);
                if (DrawGestureStore.save(this, gesture)) {
                    pendingSamples = null;
                    pendingFingerSamples = null;
                    recordStatus.setText("Saved “" + name + "”. Switch to Draw and draw it to try it, or test it from its menu.");
                    Log.i(TAG, "saved fingers=" + recordedFingers + " fingerPaths=" + (recordedFingerSets != null));
                } else {
                    recordStatus.setText("Couldn't save the gesture (limit reached, nothing chosen, or a missing app).");
                }
                changed();
            });
        });
        recordStatus.setText("Not saved yet: choose what this gesture does.");
        render();
    }

    // ---- pickers ---------------------------------------------------------------------------------------------
    private interface ActionChoice { void chosen(int[] actions, String[] targets); }
    private interface NameChoice { void chosen(String name); }

    /** Commit all four assignments together. A new drawing starts unassigned in the other window mode. */
    private void chooseActions(DrawGestureStore.Gesture existing, ActionChoice done) {
        ShortcutDraft draft = new ShortcutDraft(ShortcutActionChoices.DRAW, lastDrawSlot, d -> {
            lastDrawSlot = d.current;
            if (d.pending().isEmpty()) return;
            int[] actions = new int[4];
            String[] targets = d.targets.clone();
            boolean any = false;
            for (int mode : ShortcutSlots.ALL) {
                if (mode >= 2 && d.linked[mode]) {
                    actions[mode] = ShortcutSlots.shareable(actions[mode-2]) ? ShortcutSlots.INHERIT : DrawActions.NOTHING;
                    targets[mode] = "";
                    continue;
                }
                actions[mode] = existing != null && !d.touched[mode] ? existing.action(mode) : d.code(mode);
                if (actions[mode] != DrawActions.NOTHING) any = true;
                if (actions[mode] == DrawActions.LAUNCH_APP) {
                            if (LaunchTarget.parse(targets[mode]) == null) return; // a launch needs its app
                        } else if (actions[mode] == DrawActions.RUN_AUTOMATION) {
                            if (!DrawActions.validAutomationKey(targets[mode])) return; // Needs its automation
                        } else if (actions[mode] == DrawActions.SEND_IR) {
                            if (!RemoteShortcut.valid(targets[mode])) return; // Needs a saved command
                        } else if (actions[mode] != DrawActions.VOICE_ASSISTANT) targets[mode] = "";
                        else if (!targets[mode].isEmpty() && !LaunchTarget.validPackage(targets[mode])) targets[mode] = "";
                    }
                    if (any) done.chosen(actions, targets);
        });
        var choices = draft.choices;
        var lists = draft.rows;
        String[] pendingTargets = draft.targets;
        for (int mode : ShortcutSlots.ALL) {
            draft.linked[mode] = mode >= 2 && (existing == null || existing.inherits(mode));
            pendingTargets[mode] = existing == null ? "" : existing.target(mode);
            List<AppPreferences.ShortcutAction> list = choices.get(mode);
            String[] labels = new String[list.size()];
            int[] sections = new int[list.size()];
            String[] details = new String[list.size()];
            int checked = -1;
            for (int i = 0; i < list.size(); i++) {
                AppPreferences.ShortcutAction action = list.get(i);
                boolean current = existing != null && existing.action(mode) == action.code;
                labels[i] = current && (action.code == DrawActions.LAUNCH_APP || action.code == DrawActions.VOICE_ASSISTANT
                        || action.code == DrawActions.RUN_AUTOMATION || action.code == DrawActions.SEND_IR)
                        ? actionText(action.code, existing.target(mode))
                        : ShortcutActionChoices.label(action, ShortcutActionChoices.DRAW);
                sections[i] = ShortcutActionChoices.slotSection(action, mode);
                details[i] = ShortcutActionChoices.detail(action, ShortcutActionChoices.DRAW);
                if (current) checked = i;
            }
            lists[mode] = new ShortcutActionMenu.ModeList(labels, checked, sections, details, mode).withDestinations(choices.get(mode));
        }
        ShortcutActionMenu.showSlots(this, "What this gesture does", draft,
                (mode, which, stage) -> {
                    if (!ShortcutSlots.valid(mode) || which < 0 || which >= choices.get(mode).size()) return;
                    AppPreferences.ShortcutAction picked = choices.get(mode).get(which);
                    if (picked == AppPreferences.ShortcutAction.SYSTEM_ASSISTANT) {
                        AssistantPicker.showShortcutChoice(this, false, pendingTargets[mode], packageName -> {
                            pendingTargets[mode] = packageName == null ? "" : packageName;
                            lists[mode].labels[which] = actionText(DrawActions.VOICE_ASSISTANT, pendingTargets[mode]);
                            stage.run();
                        });
                        return;
                    }
                    if (picked == AppPreferences.ShortcutAction.RUN_AUTOMATION) {
                        AutomationRunner.pick(this, "Choose an automation for "
                                + ShortcutSlots.title(mode),
                                pendingTargets[mode], ShortcutSlots.window(mode), key -> {
                                    pendingTargets[mode] = key;
                                    lists[mode].labels[which] = actionText(DrawActions.RUN_AUTOMATION, key);
                                    stage.run();
                                });
                        return;
                    }
                    if (picked == AppPreferences.ShortcutAction.SEND_IR) {
                        RemoteShortcutPicker.pick(this, "Choose a remote for "
                                + ShortcutSlots.title(mode),
                                pendingTargets[mode], target -> {
                                    pendingTargets[mode] = target;
                                    lists[mode].labels[which] = actionText(DrawActions.SEND_IR, target);
                                    stage.run();
                                });
                        return;
                    }
                    if (picked != AppPreferences.ShortcutAction.LAUNCH_APP) { stage.run(); return; }
                    LaunchTargetPicker.show(this, "Choose what opens in "
                            + ShortcutSlots.title(mode),
                            pendingTargets[mode], target -> {
                                if (LaunchTarget.parse(target) == null) return;
                                pendingTargets[mode] = target;
                                lists[mode].labels[which] = actionText(DrawActions.LAUNCH_APP, target);
                                stage.run();
                            });
                });
    }

    private void askName(String suggested, NameChoice done) {
        EditText name = new EditText(this);
        name.setTextColor(PodUi.TEXT);
        name.setHintTextColor(PodUi.SECONDARY);
        name.setSingleLine(true);
        name.setHint("Gesture name");
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(DrawGestureStore.MAX_NAME)});
        name.setText(suggested == null ? "" : suggested);
        LinearLayout box = column();
        box.setPadding(dp(20), dp(4), dp(20), 0);
        box.addView(name);
        ToolkitDialog.builder(this).setTitle("Name").setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (dialog, which) -> {
                    String value = name.getText().toString().trim();
                    done.chosen(value.isEmpty() ? (suggested == null || suggested.isEmpty() ? "Drawn gesture" : suggested) : value);
                }).show();
    }

    private String appLabel(String packageName) {
        try {
            return String.valueOf(getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(AssistantChoices.appPackage(packageName), 0)));
        } catch (Exception missing) {
            return null;
        }
    }

    // ---- small views and helpers -----------------------------------------------------------------------------
    /** A drawn shape in a dark circle: a saved sample (fitted), or the live path 1:1 with the Pod's round screen. */
    private static final class ShapeView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float[] shape;
        /** Each finger's own path (normalized for a saved gesture, Pod points while live), null for one finger. */
        private float[][] fingerShapes;
        private int count = 1;
        private boolean pod, finished;
        private DrawThumbnail.LiveStroke stroke;
        boolean dimmed;
        ShapeView(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setLayerType(LAYER_TYPE_HARDWARE, null); // The live line redraws on every touch frame
        }
        void setShape(float[] value, int fingers) { setShape(value, null, fingers); }
        void setShape(float[] value, float[][] fingerValue, int fingers) {
            shape = value; fingerShapes = fingerValue; count = Math.max(1, fingers); pod = false; invalidate();
        }
        void setLive(float[] value, float[][] fingerValue, int fingers, boolean done) {
            if (stroke == null) stroke = new DrawThumbnail.LiveStroke();
            shape = value; fingerShapes = fingerValue; count = Math.max(1, fingers); pod = true; finished = done;
            postInvalidateOnAnimation(); // Drawn on the next display frame, not queued behind other work
        }
        void clear() { shape = null; fingerShapes = null; invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 1f;
            // One ring width at every size.
            DrawThumbnail.drawWell(canvas, paint, cx, cy, r,
                    Math.max(1f, DrawThumbnail.RING_DP * getResources().getDisplayMetrics().density));
            if (shape == null) return;
            int color = dimmed ? PodUi.SECONDARY : PodUi.CYAN;
            if (pod) {
                stroke.draw(canvas, paint, shape, fingerShapes, count, cx, cy, r, color, finished);
            } else if (fingerShapes != null) {
                DrawThumbnail.drawFingers(canvas, paint, fingerShapes, cx, cy, r * 0.72f, color, true);
            } else DrawThumbnail.draw(canvas, paint, shape, count, cx, cy, r * 0.72f, color);
        }
    }

    /**
     * Gesture rows in equal-width columns: 3 when there is room for three ~300 dp tiles (widescreen), 2 for two
     * (landscape), otherwise 1 (portrait). Tiles in a row share the tallest height; reading order is left to right.
     */
    private final class TileGrid extends android.view.ViewGroup {
        private int[] rowHeights = new int[0];
        private int columns = 1, tileWidth;
        TileGrid(Context context) { super(context); }

        int columnsFor(int width) {
            int tile = dp(300), gap = dp(10);
            return width >= 3 * tile + 2 * gap ? 3 : width >= 2 * tile + gap ? 2 : 1;
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), gap = dp(10), count = getChildCount();
            columns = columnsFor(width);
            tileWidth = Math.max(1, (width - (columns - 1) * gap) / columns);
            rowHeights = ColumnGrid.resetRowHeights(rowHeights, count, columns);
            for (int i = 0; i < count; i++) {
                View child = getChildAt(i);
                child.measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                rowHeights[i / columns] = Math.max(rowHeights[i / columns], child.getMeasuredHeight());
            }
            int height = 0;
            for (int i = 0; i < count; i++) {
                getChildAt(i).measure(MeasureSpec.makeMeasureSpec(tileWidth, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(rowHeights[i / columns], MeasureSpec.EXACTLY));
            }
            for (int i = 0; i < rowHeights.length; i++) height += rowHeights[i] + (i > 0 ? gap : 0);
            setMeasuredDimension(width, height);
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int gap = dp(10), y = 0;
            // New gesture sits right after the last gesture on its row; alone on a row (no gestures yet, or
            // the row above is full) it sits in the middle. Gestures always fill from the left.
            int count = getChildCount();
            boolean centreLast = count > 0 && getChildAt(count - 1) == newGesture && columns > 1
                    && (count - 1) % columns == 0;
            for (int i = 0; i < count; i++) {
                int row = i / columns, column = i % columns;
                if (column == 0 && row > 0) y += rowHeights[row - 1] + gap;
                int x = centreLast && i == count - 1 ? (right - left - tileWidth) / 2 : column * (tileWidth + gap);
                getChildAt(i).layout(x, y, x + tileWidth, y + rowHeights[row]);
            }
        }
    }

    private static final class CenteredColumn extends LinearLayout {
        private final int maxWidth;
        CenteredColumn(Context context, int maxWidth) { super(context); setOrientation(VERTICAL); this.maxWidth = maxWidth; }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int mode = MeasureSpec.getMode(widthSpec), size = MeasureSpec.getSize(widthSpec);
            if (mode != MeasureSpec.UNSPECIFIED && size > maxWidth) widthSpec = MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY);
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private int dp(int value) { return PodUi.dp(this, value); }
    private LinearLayout column() { LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL); return v; }
    private LinearLayout.LayoutParams gap(int n) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2); p.topMargin = dp(n); return p; }
    private LinearLayout.LayoutParams buttonGap(int n) { LinearLayout.LayoutParams p = gap(n); p.height = dp(48); return p; }
    /** The banner's side margins follow the card column's inner edges (no change, no new layout pass). */
    private void alignBanner(View content) {
        if (banner == null || !(banner.getParent() instanceof View parent)) return;
        int[] at = new int[2], base = new int[2];
        content.getLocationInWindow(at);
        parent.getLocationInWindow(base);
        int left = at[0] - base[0] + content.getPaddingLeft();
        int right = parent.getWidth() - (at[0] - base[0] + content.getWidth() - content.getPaddingRight());
        if (left < 0 || right < 0) return;
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) banner.getLayoutParams();
        if (params.leftMargin == left && params.rightMargin == right) return;
        params.leftMargin = left;
        params.rightMargin = right;
        params.setMarginStart(left);
        params.setMarginEnd(right);
        banner.post(() -> banner.setLayoutParams(params));
    }

    /** A card's button centred at its own width, like New gesture: full-width cards stay tidy. */
    private LinearLayout.LayoutParams centredButton(int n) {
        LinearLayout.LayoutParams p = buttonGap(n);
        p.width = LinearLayout.LayoutParams.WRAP_CONTENT;
        p.gravity = Gravity.CENTER_HORIZONTAL;
        return p;
    }
    private TextView heading(String text) {
        TextView heading = PodUi.readingText(this, text, 15, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return heading;
    }
    /**
     * A see-through card with its title in a faint cyan strip across the top (and
     * {@code note}, such as "1 of 30", at the strip's right); its content below keeps the old side padding.
     */
    private LinearLayout card(String title, TextView note) {
        LinearLayout v = column();
        v.setPadding(dp(16), 0, dp(16), dp(14));
        v.setBackground(GlassSurface.panel(this, 18));
        v.setClipToOutline(true);  // the strip follows the rounded corners
        v.setClipToPadding(false);  // the strip reaches past the side padding to the card's edges
        LinearLayout strip = new LinearLayout(this);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setMinimumHeight(dp(40));
        strip.setPadding(dp(16), dp(8), dp(16), dp(8));
        strip.setBackgroundColor(AllSettingsActivity.STRIP_FILL);
        TextView heading = heading(title);
        heading.setSingleLine(true);
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        androidx.core.view.ViewCompat.setAccessibilityHeading(heading, true);
        strip.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        if (note != null) {
            LinearLayout.LayoutParams noteParams = new LinearLayout.LayoutParams(-2, -2);
            noteParams.setMarginStart(dp(10));
            strip.addView(note, noteParams);
        }
        LinearLayout.LayoutParams stripParams = new LinearLayout.LayoutParams(-1, -2);
        stripParams.setMarginStart(-dp(16));  // across the whole card, past its side padding
        stripParams.setMarginEnd(-dp(16));
        stripParams.bottomMargin = dp(12);
        v.addView(strip, stripParams);
        return v;
    }

    /** New gesture as the grid's last tile: dashed cyan edge, a plus in a gesture circle, title and hint. */
    private LinearLayout newGestureTile() {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setMinimumHeight(dp(64));
        tile.setTag("draw-new-gesture");
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setDefaultFocusHighlightEnabled(false);
        tile.setBackground(newGestureLook());
        tile.setPadding(dp(10), dp(8), dp(12), dp(8));  // after the background (a drawable could replace it)
        newGesturePlus = new PlusWell(this);
        tile.addView(newGesturePlus, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout texts = column();
        newGestureTitle = PodUi.readingText(this, "New gesture", 15, PodUi.CYAN);
        newGestureTitle.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        newGestureTitle.setSingleLine(true);
        texts.addView(newGestureTitle);
        newGestureHint = PodUi.readingText(this, NEW_GESTURE_SHORT, 13, PodUi.SECONDARY);
        newGestureHint.setMaxLines(2);
        newGestureHint.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(newGestureHint);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, -2, 1);
        textParams.leftMargin = dp(12);
        tile.addView(texts, textParams);
        tile.setOnClickListener(v -> startRecording(-1));
        return tile;
    }

    /** The tile's edge: dashed cyan at rest, solid cyan with a faint cyan wash on hover, focus and press; grey when full. */
    private android.graphics.drawable.StateListDrawable newGestureLook() {
        android.graphics.drawable.StateListDrawable look = new android.graphics.drawable.StateListDrawable();
        look.addState(new int[]{-android.R.attr.state_enabled}, tileEdge(android.graphics.Color.TRANSPARENT, PodUi.BORDER, true));
        look.addState(new int[]{android.R.attr.state_pressed}, tileEdge(Callout.withAlpha(PodUi.CYAN, 46), PodUi.CYAN, false));
        look.addState(new int[]{android.R.attr.state_focused}, tileEdge(Callout.withAlpha(PodUi.CYAN, 30), PodUi.CYAN, false));
        look.addState(new int[]{android.R.attr.state_hovered}, tileEdge(Callout.withAlpha(PodUi.CYAN, 30), PodUi.CYAN, false));
        look.addState(new int[]{}, tileEdge(android.graphics.Color.TRANSPARENT, Callout.withAlpha(PodUi.CYAN, 170), true));
        return look;
    }

    private android.graphics.drawable.GradientDrawable tileEdge(int fill, int edge, boolean dashed) {
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setCornerRadius(dp(14));
        shape.setColor(fill);
        int width = Math.max(1, Math.round(1.5f * getResources().getDisplayMetrics().density));
        if (dashed) shape.setStroke(width, edge, dp(6), dp(4));
        else shape.setStroke(width, edge);
        return shape;
    }

    /** The New gesture tile's picture: the gesture pictures' dark circle and ring with a plus (cyan; grey when full). */
    private static final class PlusWell extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        PlusWell(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 1f;
            DrawThumbnail.drawWell(canvas, paint, cx, cy, r, Math.max(1f, DrawThumbnail.RING_DP * density));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(2.5f * density);
            paint.setColor(isEnabled() ? PodUi.CYAN : PodUi.SECONDARY);
            float arm = r * 0.42f;
            canvas.drawLine(cx - arm, cy, cx + arm, cy, paint);
            canvas.drawLine(cx, cy - arm, cx, cy + arm, paint);
        }
    }
}
