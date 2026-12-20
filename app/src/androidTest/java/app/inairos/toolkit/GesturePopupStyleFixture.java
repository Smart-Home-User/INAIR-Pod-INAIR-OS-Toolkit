package app.inairos.toolkit;

/** Pure policy checks; no real display, privilege, surface or input. */
final class GesturePopupStyleFixture {
    private GesturePopupStyleFixture() { }

    static void run() {
        check(GesturePopupStylePolicy.sanitize(99) == GesturePopupStylePolicy.AUTOMATIC,
                "Unknown style must preserve Automatic");
        for (String key : new String[]{"mode_trackpad", "release_TRACKPAD_1", "release_DPAD_3",
                BottomRecenterFeedbackPolicy.progressKey(0), ControllerFeedbackAssets.RECENTER_LIFT}) {
            check(GesturePopupStylePolicy.styledFeedback(key), "Gesture and recenter cues share the style");
            check(GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.FULL_GUIDE, key,
                    StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION), "Explicit full can assume mono");
            check(!GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.AUTOMATIC, key,
                    StartupChooserMonitor.AutomaticStatus.NO_CONFIGURATION), "Automatic cannot assume mono");
            check(!GesturePopupStylePolicy.assumeTwoD(GesturePopupStylePolicy.FULL_GUIDE, key,
                    StartupChooserMonitor.AutomaticStatus.CONFIGURATION_MISMATCH), "Contradictory evidence cannot be overridden");
        }
        check(!GesturePopupStylePolicy.gesture("center_service_stop"), "Non-gesture helper feedback is unchanged");
        check(!GesturePopupStylePolicy.gesture(ControllerFeedbackAssets.RECENTER_LIFT),
                "Recenter is styled without being a gesture-mode guide");
        check(!GesturePopupStylePolicy.styledFeedback("center_service_stop"),
                "Other helper notices remain outside the style choice");
        check(GesturePopupStylePolicy.sanitize(2) == GesturePopupStylePolicy.COMPACT,
                "Persisted numeric compact style remains valid");
        for (String key : new String[]{"mode_dpad", "release_TRACKPAD_1", "release_DPAD_3",
                BottomRecenterFeedbackPolicy.progressKey(0), ControllerFeedbackAssets.RECENTER_LIFT})
            check(GesturePopupStylePolicy.preferCompact(GesturePopupStylePolicy.COMPACT, key),
                    "Compact applies to gesture and recenter hold/lift regardless of 2D or 3D");
        check(!GesturePopupStylePolicy.preferCompact(GesturePopupStylePolicy.AUTOMATIC, "mode_dpad")
                && !GesturePopupStylePolicy.preferCompact(GesturePopupStylePolicy.FULL_GUIDE, "mode_dpad")
                && !GesturePopupStylePolicy.preferCompact(GesturePopupStylePolicy.COMPACT, "center_service_stop"),
                "Automatic, Full and non-gesture notices do not force Compact");
        check(GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.COMPACT,
                "release_TRACKPAD_1", "USER_COMPACT_CHOICE", 800L, 1600L),
                "Compact preference includes lift instruction");
        check(GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.COMPACT,
                BottomRecenterFeedbackPolicy.progressKey(0), "USER_COMPACT_CHOICE", 0L, 1600L),
                "Compact recenter hold can appear before its first half-second step");
        check(GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.AUTOMATIC,
                ControllerFeedbackAssets.RECENTER_LIFT, "NO_CONFIGURATION", 800L, 1600L),
                "Automatic recenter can use a mode-independent compact notice");
        check(!GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.AUTOMATIC,
                ControllerFeedbackAssets.RECENTER_LIFT, "NO_CONFIGURATION", 400L, 1600L),
                "Automatic retains rich-display grace");
        check(GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.FULL_GUIDE,
                "mode_dpad", "RICH_RENDER_FAILED", 800L, 1600L),
                "Detectable rich render failure can fall back");
        check(GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.FULL_GUIDE,
                "mode_dpad", "NO_VERIFIED_RENDERER", 800L, 1600L),
                "Native notice may independently verify a missing rich renderer");
        for (String unsafe : new String[]{"MULTIPLE_OUTPUTS", "OUTPUT_OR_PERMISSION_CHANGED",
                "NO_LIVE_OUTPUT", "OWNER_UNAVAILABLE", "SNAPSHOT_STALE"}) {
            check(!GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.FULL_GUIDE,
                    "mode_dpad", unsafe, 800L, 1600L),
                    "Explicit full must not bypass unsafe failure: " + unsafe);
            check(!GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.COMPACT,
                    ControllerFeedbackAssets.RECENTER_LIFT, unsafe, 800L, 1600L),
                    "Compact recenter must not bypass unsafe failure: " + unsafe);
        }
        check(!GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.AUTOMATIC,
                "mode_dpad", "RICH_RENDER_FAILED", 800L, 1600L),
                "Automatic keeps its existing fallback policy");
        check(!GesturePopupStylePolicy.compactEligible(GesturePopupStylePolicy.FULL_GUIDE,
                "mode_dpad", "NO_CONFIGURATION", 800L, 0L), "Off stays off");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
}
