package app.inairos.toolkit;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * App side of Draw mode, owned by ControlOverlayService. Each stroke from the helper is matched against the saved
 * gestures (same finger count); a match runs its action for the current window mode and shows the result card on the
 * glasses, no match shows "No match" and runs nothing. While the Draw gestures page records or tests, strokes, taps
 * and the live path go to it instead.
 *
 * <p>The live path arrives as new points only and is assembled here (the preview delay is logged once per stroke);
 * a gesture set to run after a hold at the end runs only when the drawing was held still before lifting. Slide
 * actions retired.
 */
final class DrawModeController {
    private static final String TAG = "INAIRDraw";
    static final long RESULT_MS = 1600L;

    /** The open recorder or tester (DrawGesturesActivity), main thread only. */
    interface Recorder {
        /** {@code fingerPaths} is each finger's own path (Pod coordinates), null for one finger. */
        void sample(float[] points, float[][] fingerPaths, int fingers);
        /** One-finger tap: re-try the last drawing. */
        void retry();
        default void tap(float[] points) { retry(); }
        /** Two-finger tap: done (or stop before the check passed). */
        void done();
        /** The path so far while drawing (Pod coordinates). And each finger's path so far (null for one). */
        void progress(float[] points, float[][] fingerPaths, int fingers);
        default void discard() { }
    }

    private static Recorder recorder;

    static void setRecorder(Recorder value) { recorder = value; }
    static Recorder recorder() { return recorder; }

    private final Context context;
    private final PrivilegeBridge bridge;
    private final Consumer<String> launchTarget, launchAssistant;
    /** Run automation's automation key. */
    private final Consumer<String> runAutomation, sendIr;
    // Live path assembly and its delay log.
    private float[] live = new float[0];
    private int liveStroke = Integer.MIN_VALUE, liveCount;
    private long latencySum, latencyMax;
    private int latencyCount;

    DrawModeController(Context context, PrivilegeBridge bridge, Consumer<String> launchTarget,
            Consumer<String> launchAssistant) {
        this(context, bridge, launchTarget, launchAssistant, key -> { }, target -> { });
    }

    DrawModeController(Context context, PrivilegeBridge bridge, Consumer<String> launchTarget,
            Consumer<String> launchAssistant, Consumer<String> runAutomation, Consumer<String> sendIr) {
        this.context = context;
        this.bridge = bridge;
        this.launchTarget = launchTarget;
        this.launchAssistant = launchAssistant;
        this.runAutomation = runAutomation;
        this.sendIr = sendIr;
    }

    /** New points of stroke {@code strokeId} from index {@code start}; strokeId -1 = a whole path (older helper). */
    void onProgressDelta(int strokeId, int start, float[] points, int fingers, long sentUptime) {
        if (strokeId == -1) { live = points.clone(); liveCount = points.length / 2; }
        else {
            if (strokeId != liveStroke) {
                if (start != 0) return; // joined mid-stroke: wait for the next stroke
                liveStroke = strokeId;
                liveCount = 0;
                latencySum = 0; latencyMax = 0; latencyCount = 0;
            }
            if (start != liveCount) return; // a gap (rejected message): the finished stroke still arrives
            if (live.length < (liveCount + points.length / 2) * 2) live = Arrays.copyOf(live, Math.max(256, (liveCount + points.length / 2) * 4));
            System.arraycopy(points, 0, live, liveCount * 2, points.length);
            liveCount += points.length / 2;
            if (sentUptime > 0) {
                long delay = Math.max(0L, SystemClock.uptimeMillis() - sentUptime);
                latencySum += delay; latencyCount++; latencyMax = Math.max(latencyMax, delay);
            }
        }
        Recorder active = recorder;
        if (active != null && liveCount >= 1) active.progress(Arrays.copyOf(live, liveCount * 2), null, fingers);
    }

    // Live tracks (0 = midpoint, 1.. = each finger), assembled from the new points of every touch frame.
    private final float[][] trackPoints = new float[1 + DrawStrokeCapture.MAX_FINGERS][];
    private final int[] trackCount = new int[1 + DrawStrokeCapture.MAX_FINGERS];
    private int trackStroke = Integer.MIN_VALUE;

    void onProgressTracks(int strokeId, int[] starts, float[][] tracks, int fingers, long sentUptime) {
        if (starts == null || tracks == null || starts.length != tracks.length) return;
        if (tracks.length == 1 && starts[0] == 0 && tracks[0] != null && tracks[0].length == 0) {
            // The helper sent an empty midpoint marker at lift instead of reporting a stroke.
            if (strokeId == trackStroke && trackCount[0] > 0) {
                Arrays.fill(trackCount, 0);
                logPreviewDelay();
                Recorder active = recorder;
                if (active != null) active.discard();
            }
            return;
        }
        if (strokeId != trackStroke) {
            for (int t = 0; t < starts.length; t++) if (starts[t] != 0) return; // joined mid-stroke: wait for the next one
            trackStroke = strokeId;
            Arrays.fill(trackCount, 0);
            latencySum = 0; latencyMax = 0; latencyCount = 0;
        }
        for (int t = 0; t < tracks.length && t < trackPoints.length; t++) {
            float[] added = tracks[t];
            if (added == null || added.length == 0) continue;
            if (starts[t] != trackCount[t]) continue; // a gap (rejected message): the finished stroke still arrives
            int need = (trackCount[t] + added.length / 2) * 2;
            if (trackPoints[t] == null || trackPoints[t].length < need)
                trackPoints[t] = trackPoints[t] == null ? new float[Math.max(256, need * 2)] : Arrays.copyOf(trackPoints[t], need * 2);
            System.arraycopy(added, 0, trackPoints[t], trackCount[t] * 2, added.length);
            trackCount[t] += added.length / 2;
        }
        if (sentUptime > 0) {
            long delay = Math.max(0L, SystemClock.uptimeMillis() - sentUptime);
            latencySum += delay; latencyCount++; latencyMax = Math.max(latencyMax, delay);
        }
        Recorder active = recorder;
        if (active == null || trackCount[0] < 1) return;
        float[][] fingersSoFar = null;
        int tracked = 0;
        for (int t = 1; t < trackCount.length; t++) if (trackCount[t] > 0) tracked = t;
        if (fingers > 1 && tracked >= 2) {
            fingersSoFar = new float[tracked][];
            for (int t = 1; t <= tracked; t++)
                fingersSoFar[t - 1] = trackCount[t] > 0 ? Arrays.copyOf(trackPoints[t], trackCount[t] * 2) : new float[0];
        }
        active.progress(Arrays.copyOf(trackPoints[0], trackCount[0] * 2), fingersSoFar, fingers);
    }

    private void logPreviewDelay() {
        if (latencyCount > 0)
            Log.i(TAG, "preview delay updates=" + latencyCount + " avgMs=" + (latencySum / latencyCount) + " maxMs=" + latencyMax);
        latencyCount = 0; latencySum = 0; latencyMax = 0;
    }

    void onStroke(float[] points, int fingers, long durationMs, int tapFingers, int windowMode, int flags) {
        onStroke(points, null, fingers, durationMs, tapFingers, windowMode, flags);
    }

    /** {@code fingerPaths} is each finger's own path (Pod coordinates), null for one finger or a tap. */
    void onStroke(float[] points, float[][] fingerPaths, int fingers, long durationMs, int tapFingers, int windowMode, int flags) {
        logPreviewDelay();
        Recorder active = recorder;
        if (active != null) {
            if (tapFingers == 1) active.tap(points);
            else if (tapFingers == 2) active.done();
            else if (tapFingers == 0) active.sample(points, fingerPaths, fingers);
            else active.discard();
            return;
        }
        // An in-flight result from a recording or practice session must never run a saved gesture.
        if ((flags & DrawStrokeCapture.FLAG_RECORDER_ONLY) != 0 || tapFingers != 0) return;
        List<DrawGestureStore.Gesture> gestures = DrawGestureStore.all(context);
        if (gestures.isEmpty()) {
            showResult(points, fingerPaths, fingers, null, "No drawn gestures yet · record them in Toolkit", false);
            return;
        }
        DrawGestureStore.Gesture match = matchOf(points, fingerPaths, fingers, "lift");
        if (match == null) {
            showResult(points, fingerPaths, fingers, null, "Nothing ran · Hold 2 fingers for 2s to see the list", false);
            return;
        }
        int action = actionFor(match, windowMode);
        if (action < 0) {
            showResult(points, fingerPaths, fingers, match.name(), "Mode not known yet · nothing ran", false);
            return;
        }
        if (action == DrawActions.NOTHING) {
            showResult(points, fingerPaths, fingers, match.name(), "No action in " + ShortcutSlots.title(windowMode), false);
            return;
        }
        boolean held = (flags & DrawStrokeCapture.FLAG_HELD_AT_END) != 0;
        if (match.run() == DrawGestureStore.RUN_HOLD && !held) {
            showResult(points, fingerPaths, fingers, match.name(), "Hold still at the end, then lift to run", false);
            return;
        }
        run(windowMode, action, match.target(windowMode));
        showResult(points, fingerPaths, fingers, match.name(),
                DrawActions.label(action) + " · " + DrawThumbnail.fingersLabel(match.fingers()), true);
    }

    /** Matches against the enabled gestures and logs the scores (no coordinates). */
    private DrawGestureStore.Gesture matchOf(float[] points, float[][] fingerPaths, int fingers, String when) {
        List<DrawGestureStore.Gesture> gestures = DrawGestureStore.all(context);
        java.util.List<DrawGestureMatcher.Template> templates = new java.util.ArrayList<>();
        for (DrawGestureStore.Gesture gesture : gestures) if (gesture.enabled()) templates.add(gesture.template());
        int strictness = DrawGestureStore.strictness(context);
        DrawGestureMatcher.Result result = DrawGestureMatcher.match(points, fingerPaths, fingers, templates, strictness);
        Log.i(TAG, String.format(Locale.US, "match(%s) %s fingers=%d fingerPaths=%b strictness=%s distance=%.3f next=%.3f"
                        + " worst=%.3f cornerDiff=%d bendDiff=%.0f", when, result.reason(), fingers, fingerPaths != null,
                DrawGestureMatcher.strictnessName(strictness), finite(result.distance()), finite(result.runnerUp()),
                finite(result.worst()), result.cornerDiff(), result.bendDiff()));
        if (!result.matched()) return null;
        for (DrawGestureStore.Gesture gesture : gestures) if (gesture.id() == result.id()) return gesture;
        return null;
    }

    private static float finite(float value) { return Float.isFinite(value) && value < 1e6f ? value : -1f; }

    /** The action for this window mode; with the mode unknown, only an action that is the same in both. */
    static int actionFor(DrawGestureStore.Gesture gesture, int windowMode) {
        if (ShortcutSlots.valid(windowMode)) return gesture.action(windowMode);
        return -1;
    }

    private void run(int slot, int action, String target) {
        Log.i(TAG, "Drawn gesture matched action=" + action);
        if (action == DrawActions.LAUNCH_APP) launchTarget.accept(target);
        else if (action == DrawActions.VOICE_ASSISTANT) launchAssistant.accept(target);
        else if (action == DrawActions.RUN_AUTOMATION) runAutomation.accept(target);
        else if (action == DrawActions.SEND_IR) sendIr.accept(target);
        else bridge.runDrawAction(slot,action);
    }

    private void showResult(float[] points, float[][] fingerPaths, int fingers, String title, String hint, boolean ran) {
        // Draw settings choose whether the glasses show this card (always, only after a gesture ran, never).
        if (!DrawGestureStore.showsResult(DrawGestureStore.resultCard(context), ran)) return;
        byte[] png = DrawFeedbackRenderer.result(context, points, fingerPaths, fingers, title, hint);
        if (png == null) return;
        bridge.setControllerFeedbackAsset(GestureNoticePolicy.DRAW_RESULT, png);
        if (png.length <= CompactGestureNoticePolicy.MAX_PNG)
            bridge.setControllerFeedbackAsset(GestureNoticePolicy.DRAW_RESULT + "_notice", png);
        bridge.showDrawFeedback(GestureNoticePolicy.DRAW_RESULT, RESULT_MS);
    }

    /** Page pictures are rendered off the main thread; a newer push supersedes an unfinished one. */
    private static final java.util.concurrent.ExecutorService SHEET_WORKER =
            java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "draw-sheet");
                thread.setDaemon(true);
                return thread;
            });
    private static final java.util.concurrent.atomic.AtomicInteger SHEET_GENERATION =
            new java.util.concurrent.atomic.AtomicInteger();

    static void pushPreviewChoice(Context context, PrivilegeBridge bridge) {
        if (bridge != null && bridge.isConnected())
            bridge.setControllerFeedbackAsset(DrawGlassesPreview.SETTING, new byte[]{(byte)(DrawGestureStore.livePreview(context) ? 1 : 0)});
    }

    private static final java.util.concurrent.atomic.AtomicInteger HINT_GENERATION =
            new java.util.concurrent.atomic.AtomicInteger();

    static void pushHintChoice(Context context, PrivilegeBridge bridge) {
        int generation=HINT_GENERATION.incrementAndGet();
        if (bridge==null || !bridge.isConnected()) return;
        boolean early=DrawGestureStore.liveHint(context), held=DrawGestureStore.livePreview(context);
        // Withdraw old labels immediately. Never resolve app names or read automation titles on a touch.
        bridge.setControllerFeedbackAsset(DrawHintCatalog.KEY,DrawHintCatalog.OFF);
        if (!early && !held) return;
        Context app=context.getApplicationContext();
        Context labels=app==null?context:app;
        SHEET_WORKER.execute(()->{
            if (generation!=HINT_GENERATION.get()) return;
            byte[] catalog=DrawHintCatalog.encode(DrawGestureStore.all(labels),early,
                    DrawGestureStore.strictness(labels),held?(g,mode)->heldActionLabel(labels,g,mode):null);
            if (generation!=HINT_GENERATION.get() || !bridge.isConnected()) return;
            bridge.setControllerFeedbackAsset(DrawHintCatalog.KEY,catalog);
            // A switch may have changed while the binder call was in flight. The next catalog
            // is queued on this same worker, so it cannot be erased by this cleanup.
            if (generation!=HINT_GENERATION.get() && bridge.isConnected())
                bridge.setControllerFeedbackAsset(DrawHintCatalog.KEY,DrawHintCatalog.OFF);
        });
    }

    static String heldActionLabel(Context context, DrawGestureStore.Gesture gesture,int mode) {
        int action=gesture.action(mode);
        String target=gesture.target(mode);
        if (action==DrawActions.NOTHING) return "";
        try {
            if (action==DrawActions.LAUNCH_APP || action==DrawActions.VOICE_ASSISTANT) {
                boolean launch=action==DrawActions.LAUNCH_APP;
                LaunchTarget app=launch?LaunchTarget.parse(target):null;
                String name=launch?null:AssistantChoices.liveLabel(target);
                if (name==null && (!launch || app!=null)) {
                    android.content.pm.PackageManager pm=context.getPackageManager();
                    String pkg=AssistantChoices.appPackage(launch?app.packageName:target);
                    name=pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();
                }
                if (name!=null && !name.isBlank()) return (launch?"Open ":"Voice Assistant: ")+name;
            } else if (action==DrawActions.RUN_AUTOMATION && !target.isEmpty()) {
                return "Run "+AutomationRunner.title(context,target);
            } else if (action==DrawActions.SEND_IR && RemoteShortcut.valid(target)) {
                return "Send "+RemoteShortcut.title(context,target);
            }
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException unavailable) {
            // A missing target should still be recognizable by the name the user gave this drawing.
        }
        return DrawActions.label(action)+" · "+gesture.name();
    }

    /** Pushes the hold sheet pictures (call on connect and after any gesture change). */
    static void pushSheet(Context context, PrivilegeBridge bridge) {
        if (bridge == null || !bridge.isConnected()) return;
        pushHintChoice(context,bridge);
        List<DrawGestureStore.Gesture> gestures = DrawGestureStore.all(context);
        int generation = SHEET_GENERATION.incrementAndGet();
        SHEET_WORKER.execute(() -> pushSheetNow(context, bridge, gestures, generation));
    }

    private static void pushSheetNow(Context context, PrivilegeBridge bridge, List<DrawGestureStore.Gesture> gestures,
            int generation) {
        try {
            // The helper keeps the last pictures pushed, so an empty list pushes a "nothing yet" card, never nothing.
            byte[] compact = DrawFeedbackRenderer.compactSheet(context, gestures);
            byte[] sheet = gestures.isEmpty() ? compact : DrawFeedbackRenderer.sheet(context, gestures);
            if (generation != SHEET_GENERATION.get() || !bridge.isConnected()) return;
            if (sheet != null) bridge.setControllerFeedbackAsset(GestureNoticePolicy.DRAW_SHEET, sheet);
            if (compact != null && compact.length <= CompactGestureNoticePolicy.MAX_PNG)
                bridge.setControllerFeedbackAsset(GestureNoticePolicy.DRAW_SHEET + "_notice", compact);
            // More than 8 gestures: one picture per page (no bar steps), then the page count (1 = no paging).
            int pages = DrawSheetPaging.pages(gestures.size());
            if (pages >= 2) {
                for (int page = 0; page < pages; page++) {
                    byte[] png = DrawFeedbackRenderer.sheetPage(context, gestures, page, pages);
                    if (generation != SHEET_GENERATION.get() || !bridge.isConnected()) return;
                    if (png == null) { pages = 1; break; }
                    bridge.setControllerFeedbackAsset(DrawSheetPaging.key(page, 0), png);
                }
            }
            if (generation != SHEET_GENERATION.get()) return;
            bridge.setControllerFeedbackAsset(DrawSheetPaging.PAGES_KEY, DrawSheetPaging.encodePages(pages));
            Log.i(TAG, "Draw sheet pushed gestures=" + gestures.size() + " pages=" + Math.max(1, pages));
        } catch (RuntimeException failed) {
            Log.w(TAG, "Draw sheet pictures failed: " + failed.getClass().getSimpleName());
        }
    }
}
