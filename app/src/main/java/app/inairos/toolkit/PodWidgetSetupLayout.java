package app.inairos.toolkit;

/**
 * Pure geometry for the Pod Settings child page "Widget setup" (page 15) in 416x416 Pod pixels. No Android.
 * Standard heading (baseline 78) and back chevron (96,54); the parent draws the status row and page indicator.
 *
 * Packing (836, four groups): keep-awake caption baseline 98 and three 28px rows y104..188; status row caption 204
 * and a three-part choice y210..238; page indicator caption 256 and choice y262..290; screenshots caption 308 and
 * choice y314..342. Everything stays inside the 208px circle with more than 8px to spare and clear of the indicator
 * band (y386..414).
 */
final class PodWidgetSetupLayout {
    /** Keep-awake rows reuse the hub's former action codes. */
    static final int AWAKE_DEBUGGING = PodSettingsLayout.AWAKE_DEBUGGING, AWAKE_UTILITIES = PodSettingsLayout.AWAKE_UTILITIES,
            AWAKE_REMOTE = PodSettingsLayout.AWAKE_REMOTE;
    static final int INDICATOR_ALWAYS = 2010, INDICATOR_TOUCH = 2011, INDICATOR_OFF = 2012,
            SHOTS_OFF = 2013, SHOTS_ROUND = 2014, SHOTS_POD = 2015,
            /** Status row (battery, Wi-Fi) at the top of the widgets. */
            STATUS_ALWAYS = 2016, STATUS_TOUCH = 2017, STATUS_OFF = 2018;
    static final int OPEN_CAPTURE = 2020, CAMERA_FULL = 2021, CAMERA_ROUND = 2022, CAMERA_POD = 2023;
    static final int CLOSE_TOUCH = 2024, CLOSE_ALWAYS = 2025;
    static final float SCREEN_CAPTURE_TOP = 144f, CAMERA_CAPTURE_TOP = 245f;
    /** Opened from the Pod Settings hub; drawn on this child page (Back returns to the hub). */
    static final String CAPTURE_TITLE = "Screenshot & camera styles";
    /** That title shrinks (never wraps) to fit between Back and Close. */
    static final float CAPTURE_TITLE_ROOM = 186f, CAPTURE_TITLE_MIN = 12f;
    static final String[] CAMERA_LABELS = {"Full view", "Round", "With Pod frame"};
    static final String TITLE = WidgetPages.WIDGET_SETUP_TITLE;
    static final String CAPTION_AWAKE = PodSettingsLayout.LABEL_KEEP_AWAKE, CAPTION_INDICATOR = PageIndicator.TITLE,
            CAPTION_SHOTS = WidgetScreenshotSettings.STYLE_TITLE, CAPTION_STATUS = StatusRowMode.TITLE; // "Screenshot style"
    /** Short Pod labels (the app uses the same "On touch"; it shows the longer screenshot style names). */
    static final String[] INDICATOR_LABELS = {"Always", "On touch", "Off"};
    static final String[] SHOTS_LABELS = {"Off", "Round", "With Pod frame"};
    /** A choice's text shrinks (never below this) so every label in the row fits without "…". */
    static final float CHOICE_TEXT_MIN = 10.5f;
    /** How to take one, under the Screenshot style choice while it is not Off (the parent clips at y 365). */
    static final String SHOTS_HINT = "Hold both volume buttons 1 s, then release";
    static final float SHOTS_HINT_BASELINE = 360f, SHOTS_HINT_SIZE = 11f;
    static final String[] STATUS_LABELS = {"Always", "On touch", "Off"};

    static final float CAPTION_X = 72f, CAPTION_SIZE = 12f;
    static final float AWAKE_CAPTION_BASELINE = 98f;
    static final float ROW_LEFT = 72f, ROW_RIGHT = 344f, ROW_HEIGHT = 28f, ROW_RADIUS = 8f;
    static final float ROW_TOP_DEBUGGING = 104f, ROW_TOP_UTILITIES = 132f, ROW_TOP_REMOTE = 160f;
    static final float CHECK_LEFT_OFFSET = 8f, CHECK_SIZE = 18f, CHECK_RADIUS = 3f;
    static final float ROW_TEXT_OFFSET = 36f, ROW_TEXT_SIZE = 13f;
    static final float STATUS_CAPTION_BASELINE = 204f, STATUS_TOP = 210f;
    static final float INDICATOR_CAPTION_BASELINE = 256f, INDICATOR_TOP = 262f;
    static final float SHOTS_CAPTION_BASELINE = 308f, SHOTS_TOP = 314f;
    static final float CHOICE_LEFT = 64f, CHOICE_RIGHT = 352f, CHOICE_HEIGHT = 28f, CHOICE_RADIUS = 10f,
            CHOICE_TEXT_SIZE = 12f;

    private PodWidgetSetupLayout() { }

    /** Control under the point, or 0. BACK is answered by {@link PodSettingsLayout#backAt}. */
    static int actionAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        for (int action : new int[]{AWAKE_DEBUGGING, AWAKE_UTILITIES, AWAKE_REMOTE, STATUS_ALWAYS, STATUS_TOUCH,
                STATUS_OFF, INDICATOR_ALWAYS, INDICATOR_TOUCH, INDICATOR_OFF, CLOSE_TOUCH, CLOSE_ALWAYS})
            if (PodSettingsLayout.inRect(bounds(action), x, y)) return action;
        return 0;
    }

    static int captureActionAt(float x, float y) {
        for (int first : new int[]{SHOTS_OFF, CAMERA_FULL}) {
            for (int i = 0; i < 3; i++)
                if (PodSettingsLayout.inRect(bounds(first + i), x, y)) return first + i;
        }
        return 0;
    }

    /** {left, top, right, bottom} of the action's painted and touch shape, or null. */
    static float[] bounds(int action) {
        return switch (action) {
            case AWAKE_DEBUGGING -> row(ROW_TOP_DEBUGGING);
            case AWAKE_UTILITIES -> row(ROW_TOP_UTILITIES);
            case AWAKE_REMOTE -> row(ROW_TOP_REMOTE);
            case INDICATOR_ALWAYS, INDICATOR_TOUCH, INDICATOR_OFF -> segment(INDICATOR_TOP, action - INDICATOR_ALWAYS);
            case CLOSE_TOUCH, CLOSE_ALWAYS -> {
                float left=160f+96f*(action-CLOSE_TOUCH);
                yield new float[]{left,298f,left+96f,327f};
            }
            case SHOTS_OFF, SHOTS_ROUND, SHOTS_POD -> captureSegment(SCREEN_CAPTURE_TOP, action - SHOTS_OFF);
            case CAMERA_FULL, CAMERA_ROUND, CAMERA_POD -> captureSegment(CAMERA_CAPTURE_TOP, action - CAMERA_FULL);
            case STATUS_ALWAYS, STATUS_TOUCH, STATUS_OFF -> segment(STATUS_TOP, action - STATUS_ALWAYS);
            default -> null;
        };
    }

    /** The whole three-part choice for a caption row (indicator or screenshots). */
    static float[] choice(boolean indicator) {
        return choiceAt(indicator ? INDICATOR_ALWAYS : SHOTS_OFF);
    }

    /** The whole three-part choice whose first part is {@code first} (STATUS_ALWAYS, INDICATOR_ALWAYS, SHOTS_OFF). */
    static float[] choiceAt(int first) {
        if(first==CLOSE_TOUCH)return new float[]{160f,298f,352f,327f};
        float top = first == STATUS_ALWAYS ? STATUS_TOP : first == INDICATOR_ALWAYS ? INDICATOR_TOP : first == CAMERA_FULL ? CAMERA_CAPTURE_TOP : SCREEN_CAPTURE_TOP;
        return new float[]{CHOICE_LEFT, top, CHOICE_RIGHT, top + CHOICE_HEIGHT};
    }

    static int indicatorAction(int mode) { return INDICATOR_ALWAYS + PageIndicator.sanitize(mode); }
    static int shotsAction(int mode) { return SHOTS_OFF + Math.max(0, Math.min(2, mode)); }
    static boolean isIndicator(int action) { return action >= INDICATOR_ALWAYS && action <= INDICATOR_OFF; }
    static boolean isShots(int action) { return action >= SHOTS_OFF && action <= SHOTS_POD; }
    static boolean isAwake(int action) { return action >= AWAKE_DEBUGGING && action <= AWAKE_REMOTE; }
    static int statusAction(int mode) { return STATUS_ALWAYS + StatusRowMode.sanitize(mode); }
    static boolean isStatus(int action) { return action >= STATUS_ALWAYS && action <= STATUS_OFF; }
    static boolean isAction(int action) { return (action >= CAMERA_FULL && action <= CAMERA_POD) || isAwake(action) || isIndicator(action) || isShots(action) || isStatus(action) || action==CLOSE_TOUCH || action==CLOSE_ALWAYS; }

    private static float[] row(float top) { return new float[]{ROW_LEFT, top, ROW_RIGHT, top + ROW_HEIGHT}; }

    private static float[] captureSegment(float top, int index) {
        // Reserve the wider last segment for the shared "With Pod frame" label.
        float left = index == 0 ? CHOICE_LEFT : index == 1 ? 150f : 228f;
        float right = index == 0 ? 150f : index == 1 ? 228f : CHOICE_RIGHT;
        return new float[]{left, top, right, top + CHOICE_HEIGHT};
    }

    private static float[] segment(float top, int index) {
        float width = (CHOICE_RIGHT - CHOICE_LEFT) / 3f;
        float left = CHOICE_LEFT + width * index;
        return new float[]{left, top, left + width, top + CHOICE_HEIGHT};
    }
}
