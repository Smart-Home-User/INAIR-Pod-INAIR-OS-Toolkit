package app.inairos.toolkit;

import android.app.Activity;
import android.graphics.Insets;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

/**
 * The pickers' window size. Width from the 1, 2 or 3 column rule (portrait, landscape, widescreen; the
 * Choose app picker's {@link LauncherAppPicker#dialogWidthDp}); height capped to the window's room below its top bar,
 * so the Cancel button stays on screen (the Launch app picker asked for 700 dp and lost its Cancel button on a
 * 1080 px tall emulator window, below its status bar).
 */
final class PickerSizing {
    private static final int MARGIN_DP = 16;

    private PickerSizing() {}

    /** Columns for this window: 1 portrait, 2 landscape, 3 widescreen. */
    static int columns(Activity activity) {
        int[] size = LauncherAppPicker.windowSize(activity);
        return LauncherAppPicker.columnsFor(activity, size[0] - PodUi.dp(activity, 2 * MARGIN_DP));
    }

    /** The dialog width (px) for {@code columns}, never wider than the window allows. */
    static int width(Activity activity, int columns) {
        int[] size = LauncherAppPicker.windowSize(activity);
        int available = size[0] - PodUi.dp(activity, 2 * MARGIN_DP);
        return Math.max(1, Math.min(PodUi.dp(activity, LauncherAppPicker.dialogWidthDp(columns)), available));
    }

    /** The tallest the dialog may be (px): the window less its system bars and cutout, less a margin on each side. */
    static int maxHeight(Activity activity) {
        int[] size = LauncherAppPicker.windowSize(activity);
        int bars = 0;
        WindowManager manager = activity.getSystemService(WindowManager.class);
        if (manager != null && android.os.Build.VERSION.SDK_INT >= 30) {
            try {
                WindowMetrics metrics = manager.getCurrentWindowMetrics();
                Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                bars = insets.top + insets.bottom;
            } catch (RuntimeException unavailable) {
                bars = 0;
            }
        }
        return Math.max(PodUi.dp(activity, 200), size[1] - bars - PodUi.dp(activity, 2 * MARGIN_DP));
    }

    /** Sizes a shown picker window: {@code wantedHeight} (px) capped to {@code capDp} and the window's room. */
    static void apply(Activity activity, Window window, int columns, int wantedHeight, int capDp) {
        if (window == null) return;
        int height = Math.max(1, Math.min(Math.min(PodUi.dp(activity, capDp), wantedHeight), maxHeight(activity)));
        window.setLayout(width(activity, columns), height);
    }
}
