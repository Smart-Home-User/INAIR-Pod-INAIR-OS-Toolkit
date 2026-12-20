package app.inairos.toolkit;

import java.util.List;

/**
 * Which buttons Toolkit presses, by their exact accessibility label, after opening a live choice.
 * Pure. The labels are fixed here (seen on the Pod with Grok 1.2.51 and the Google app that hosts
 * Gemini Live, 2026-10-29); nothing is taken from the caller, so the privileged helper can only
 * ever press these few buttons in these two apps. An app update that renames a button makes the
 * press fail with "button_missing" instead of pressing anything else.
 */
final class LiveButtonPlan {
    /**
     * One press. {@code skipWhenVisible}: if a button with that label is already showing, this
     * step's job is done (the pop-up is open, or Live is already running). {@code skipWhenChecked}:
     * a toggle that is already on is left alone, so a second press never turns it off. Gemini's
     * toggles don't report on/off to Android, so the plan is also guarded by {@link #capture}.
     */
    record Step(String label, String skipWhenVisible, boolean skipWhenChecked) { }

    /** Grok Voice and its capture pop-up. */
    static final String GROK_PACKAGE = AssistantChoices.GROK;
    static final String GROK_CAPTURE = "Choose capture source";
    static final String GROK_CAMERA = "Camera";
    static final String GROK_SCREEN = "Share Screen";
    /** Gemini Live runs inside the Google app on this Pod. */
    static final String GEMINI_UI_PACKAGE = GoogleVoiceRoute.PACKAGE;
    static final String GEMINI_OPEN_LIVE = "Open Gemini Live";
    static final String GEMINI_END_LIVE = "End Live mode";
    static final String GEMINI_CAMERA = "Toggle camera";
    static final String GEMINI_SCREEN = "Toggle screen share";

    /** What a plan turns on, so the presser can check it with Android first. */
    enum Capture {
        /** Android's active screen capture ({@link ScreenShareState}). */
        SCREEN,
        /** The app's open camera ({@link CameraUseState}). */
        CAMERA
    }

    final String watchPackage;
    final List<Step> steps;
    /**
     * What the plan turns on for {@link #watchPackage}, or null. The presser checks it with Android:
     * nothing is pressed while that app already has it on (the buttons are toggles), and after the
     * last press it must actually come on.
     */
    final Capture capture;
    /**
     * Opening the app for this plan ends a capture that is already on, so it is checked before the
     * launch and the launch is skipped when it is on. Grok's voice link restarts Voice, which
     * closes Grok's camera or screen share about 0.2 s later (Pod log, 2026-10-29); Gemini's launch
     * leaves Live running.
     */
    final boolean launchEndsCapture;

    private LiveButtonPlan(String watchPackage, List<Step> steps, Capture capture) {
        this.watchPackage = watchPackage;
        this.steps = steps;
        this.capture = capture;
        this.launchEndsCapture = capture != null && GROK_PACKAGE.equals(watchPackage);
    }

    /**
     * The presses for a choice, or null when the launch alone is enough: Grok voice (its link opens
     * Voice), Gemini with root (Gemini's own Live screen opens directly) and every non-live choice.
     */
    static LiveButtonPlan forChoice(String choice, boolean root) {
        AssistantChoices.LiveMode mode = AssistantChoices.liveMode(choice);
        if (mode == null) return null;
        if (AssistantChoices.isGrokLive(choice)) {
            return switch (mode) {
                case VOICE -> null;
                case VIDEO -> new LiveButtonPlan(GROK_PACKAGE, List.of(
                        new Step(GROK_CAPTURE, GROK_CAMERA, false),
                        new Step(GROK_CAMERA, null, false)), Capture.CAMERA);
                case SCREEN_SHARE -> new LiveButtonPlan(GROK_PACKAGE, List.of(
                        new Step(GROK_CAPTURE, GROK_SCREEN, false),
                        new Step(GROK_SCREEN, null, false)), Capture.SCREEN);
            };
        }
        if (root) return null;
        Step openLive = new Step(GEMINI_OPEN_LIVE, GEMINI_END_LIVE, false);
        return switch (mode) {
            case VOICE -> new LiveButtonPlan(GEMINI_UI_PACKAGE, List.of(openLive), null);
            case VIDEO -> new LiveButtonPlan(GEMINI_UI_PACKAGE, List.of(openLive,
                    new Step(GEMINI_CAMERA, null, true)), Capture.CAMERA);
            case SCREEN_SHARE -> new LiveButtonPlan(GEMINI_UI_PACKAGE, List.of(openLive,
                    new Step(GEMINI_SCREEN, null, true)), Capture.SCREEN);
        };
    }
}
