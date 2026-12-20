package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * The USB Camera page: its state, artwork and tap rules. The app draws it and the helper uses the
 * same rules for taps. While live, the page centre is transparent so the helper's video layer
 * underneath shows through; controls are drawn on top and toggled by tapping.
 */
final class PodCameraWidget {
    static final int NO_CAMERA = 0, STARTING = 1, LIVE = 2, NO_ACCESS = 3, UNSUPPORTED = 4, ERROR = 5,
            /** Asking whether Toolkit may use USB cameras (Allow / Not now). */
            CONSENT = 6,
            /** The user chose Not now, or allowing failed: one Allow button. */
            DECLINED = 7;
    /** The user stopped a UVC camera by hand: Open camera starts it again. Not a test mode (8-14). */
    static final int CAMERA_OFF = 15;
    static final int TEST_ALLOW = 8, TEST_READY = 9, TEST_WAIT = 10, TEST_RUNNING = 11, TEST_VIDEO = 12, TEST_RESET = 13, TEST_HISTORY = 14;
    // Preserve the authenticated 0x57 callback family. Secondary is never a published primary token.
    // Only deliberate deck navigation emits this. No displayed button can combine Secondary and Release.
    static final int ENTER_CAMERA = 0x57f80000;
    static final int RECENT = 0x00800000, SECONDARY = 0x00400000, HELD = 0x00200000,
            RELEASE = 0x00100000, CONFIRM_RELEASE = 0x00080000, SEQUENCE = 0x0007ffff;
    // Live only. Never a history, release, or automatic entry token.
    static final int LENS = SECONDARY | RELEASE;
    // On a live shape this flag describes the image panel, never a USB release action.
    private static final int IMAGE_PANEL = HELD;
    static final int STOP_UVC = 0x57000000 | CONFIRM_RELEASE;
    static final int OPEN_UVC = STOP_UVC | SECONDARY;
    static boolean uvcPower(int action) {
        return action == STOP_UVC || (action & ~SEQUENCE) == OPEN_UVC;
    }
    static boolean hasHistory(int token) { return (token & RECENT) != 0; }
    static boolean historySource(int mode) {
        return mode == TEST_ALLOW || mode == TEST_READY || mode == TEST_RESET;
    }
    private static final float TEST_LEFT = 128f, TEST_RIGHT = 288f, TEST_TOP = 276f, TEST_BOTTOM = 320f;
    static boolean testMode(int mode) { return mode >= TEST_ALLOW && mode <= TEST_HISTORY; }
    static boolean testToken(int token) { return (token & 0xff000000) == 0x57000000; }
    static boolean testVideo(int[] shape) { return valid(shape) && shape[0] == TEST_VIDEO; }
    static final int TOGGLE = 360, PHOTO = 361, RETRY = 362, ALLOW = 363, NOT_NOW = 364,
            /** Start or stop a video; pause or resume one. */
            RECORD = 365, PAUSE = 366,
            /** Open or close the picture panel; previous/next control; one step down/up; reset all. */
            PICTURE = 367, PICTURE_PREV = 368, PICTURE_NEXT = 369, PICTURE_DOWN = 370, PICTURE_UP = 371,
            PICTURE_RESET = 372,
            /** Photo and video style picker segments (sliders panel, not recording): Full view, Round, Pod frame. */
            STYLE_FULL = 373, STYLE_ROUND = 374, STYLE_POD = 375, ROTATE = 376, ZOOM = 377, SIZE = 378;
    // Live only. Keep the borescope challenge in word 3 untouched. Old 0/1 shapes are still exact.
    private static final int TOOLS = 16, RAIL = 8;
    /**
     * The style picker's card, inside the round screen and clear of the title (y 73) and the panel's header touch
     * area (from PANEL_TOP 216). Its label sits on top; the three segments fill the lower part.
     */
    static final float STYLE_LEFT = 51f, STYLE_RIGHT = 365f, STYLE_TOP = 147f, STYLE_BOTTOM = 207f,
            STYLE_SEG_TOP = 168f, STYLE_SEG_BOTTOM = 203f;
    /**
     * A point along the picture bar while a finger drags it, PICTURE_SET + 0..1000 (left to
     * right). The same range for live values and the value at release.
     */
    static final int PICTURE_SET = 5000, PICTURE_SET_LAST = 6000;
    /** Notices for a recording that ended after its page stopped showing video (Pod notice bubble). */
    static final int NOTICE_SAVED = 1, NOTICE_EMPTY = 2, NOTICE_FAILED = 3;
    /** {@link State#recording}: not recording, recording, paused. */
    static final int REC_OFF = 0, REC_ON = 1, REC_PAUSED = 2;
    /** Not now and Allow, side by side on the consent page. */
    static final float NOT_NOW_LEFT = 98f, ALLOW_LEFT = 218f, CHOICE_WIDTH = 100f, CHOICE_TOP = 284f, CHOICE_BOTTOM = 322f;
    static final float SHUTTER_X = 208f, SHUTTER_Y = 298f, SHUTTER_RADIUS = 28f;
    /** Record sits right of the shutter; pause (only while recording) on the left. */
    static final float RECORD_X = 288f, PAUSE_X = 128f, SIDE_RADIUS = 22f;
    /** Picture controls button, top left (where other pages have Back). */
    static final float PICTURE_X = 116f, PICTURE_Y = 73f;
    // Top right, below Close and following the rim: the painted edge sits about 8 px inside it, as Close's does.
    static final float STOP_X = 361f, STOP_Y = 112f, STOP_TOUCH = 26f, STOP_DRAW_RADIUS = 19f;
    /** Picture panel, in place of the shutter row: one control's name between arrows, a bar between - and +, Reset all. */
    static final float PANEL_TOP = 216f, PANEL_LABEL_Y = 245f, PANEL_PREV_X = 110f, PANEL_NEXT_X = 306f,
            PANEL_STEP_Y = 290f, PANEL_DOWN_X = 94f, PANEL_UP_X = 322f, BAR_LEFT = 126f, BAR_RIGHT = 290f,
            RESET_LEFT = 160f, RESET_TOP = 310f, RESET_RIGHT = 256f, RESET_BOTTOM = 338f;
    /** Try again button; plain numbers so the tap rules stay free of Android types. */
    static final float RETRY_LEFT = 148f, RETRY_TOP = 282f, RETRY_RIGHT = 268f, RETRY_BOTTOM = 320f;
    private static final float TAP_SLOP = 12f, SHUTTER_TOUCH = 40f, SIDE_TOUCH = 34f, PANEL_TOUCH = 30f;
    /**
     * A finger lands on the bar from BAR_TOUCH above its line down to just above Reset all, and keeps moving
     * the value while it stays within BAR_FOLLOW of the line; further away the value holds. Both wider, after
     * the Pod's log showed drags starting 8-18 px below the line and drifting about 50 px further down.
     */
    static final float BAR_TOUCH = 20f, BAR_FOLLOW = 64f;
    private static final int RED = 0xFFEB4040;
    /** The recording timer's pill: a deeper red so its white text stays readable. */
    private static final int TIMER_RED = 0xFFD12F2F;
    /** The recording timer sits where the title is (the title steps aside while recording). */
    static final float TIMER_CENTER_Y = 73f, TIMER_HEIGHT = 34f, TIMER_TEXT = 18f;

    static final class State {
        int mode = NO_CAMERA;
        boolean controls = true;
        String detail = "";
        String notice = "";
        int recording = REC_OFF;
        /** Recorded time shown while recording, such as "01:05". */
        String timer = "";
        /** The camera has picture controls; the panel is open; the control it shows. */
        boolean pictureAvailable, picture;
        String pictureLabel = "", pictureValue = "";
        float pictureFraction;
        /** Photo and video style: 0 Full view, 1 Round, 2 Pod frame. */
        int captureStyle;
        volatile int turns;
        boolean zoomOpen, canCycle;
        float zoomLevel = 1f;
        String sizeLabel = "", sizeValue = "";

        private int flags() {
            int flags = controls ? 1 : 0;
            if (live()) {
                flags |= turns << 1;
                if (controls && !picture && zoomOpen) flags |= RAIL;
            }
            return flags > 1 ? flags | TOOLS : flags;
        }

        boolean borescope;
        boolean switchLens;
        int previewToken;
        int[] shape() {
            if (mode == CAMERA_OFF) return new int[]{CAMERA_OFF, 1, REC_OFF, previewToken};
            if (borescope && mode == TEST_VIDEO)
                return new int[]{LIVE, flags(), recording,
                        previewToken | (controls && picture ? IMAGE_PANEL
                                : switchLens && controls && recording == REC_OFF ? LENS : 0)};
            if (testMode(mode)) return new int[]{mode, 1, REC_OFF, previewToken};
            return new int[]{mode, flags(), recording, (picture ? 1 : 0) | (pictureAvailable ? 2 : 0)};
        }
        boolean live() { return mode == LIVE || (borescope && mode == TEST_VIDEO); }
    }

    private PodCameraWidget() {}

    static boolean live(int[] shape) { return valid(shape) && shape[0] == LIVE; }
    static boolean controls(int[] shape) { return valid(shape) && (shape[1] & 1) != 0; }
    static int turns(int[] shape) { return live(shape) ? (shape[1] >> 1) & 3 : 0; }
    static boolean rail(int[] shape) { return live(shape) && (shape[1] & RAIL) != 0; }
    private static boolean validFlags(int[] shape) {
        int flags = shape[1];
        if (flags == 0 || flags == 1) return true;
        if (shape[0] != LIVE || flags < TOOLS + 2 || flags >= TOOLS * 2) return false;
        boolean panel = (shape[3] & (testToken(shape[3]) ? IMAGE_PANEL : 1)) != 0;
        return (flags & RAIL) == 0 || ((flags & 1) != 0 && !panel);
    }
    static boolean valid(int[] shape) {
        if (shape != null && shape.length == 4 && shape[0] == CAMERA_OFF)
            return shape[1] == 1 && shape[2] == REC_OFF && (shape[3] & ~SEQUENCE) == OPEN_UVC;
        if (shape != null && shape.length == 4 && testMode(shape[0]))
            return shape[1] == 1 && shape[2] == REC_OFF && testToken(shape[3]) && (shape[3] & (SECONDARY | RELEASE)) == 0
                    && ((shape[3] & CONFIRM_RELEASE) == 0 || (shape[3] & HELD) != 0)
                    && ((shape[3] & HELD) == 0 || (shape[0] == TEST_READY && hasHistory(shape[3])));
        return shape != null && shape.length == 4 && shape[0] >= NO_CAMERA && shape[0] <= DECLINED
                && validFlags(shape) && shape[2] >= REC_OFF && shape[2] <= REC_PAUSED
                && ((shape[3] >= 0 && shape[3] <= 3)
                    || (shape[0] == LIVE && ((shape[3] & ~SEQUENCE) == 0x57000000
                        || ((shape[1] & 1) != 0 && (shape[3] & ~SEQUENCE) == (0x57000000 | IMAGE_PANEL))
                        || ((shape[1] & 1) != 0 && shape[2] == REC_OFF
                            && (shape[3] & ~SEQUENCE) == (0x57000000 | LENS)))));
    }
    /** The picture panel is open (live, controls shown). */
    static boolean picture(int[] shape) {
        return controls(shape) && live(shape) && (shape[3] & (testToken(shape[3]) ? IMAGE_PANEL : 1)) != 0;
    }

    /** Live with controls hidden: the whole circle is video, so page chrome stays off. */
    static boolean chromeHidden(int[] shape) { return live(shape) && !controls(shape); }

    /**
     * What a completed tap means on this page, or 0 to leave it to the deck (close, footer,
     * swipes). A moved contact is never a tap.
     */
    // Keep the normal Close target on every other screen. On live video, reserve
    // a narrow neutral band between the two icons so a borderline tap does neither.
    static boolean reserveStop(float x, float y) {
        double stop = Math.hypot(x - STOP_X, y - STOP_Y);
        return stop <= STOP_TOUCH && stop <= Math.hypot(x - 320f, y - 54f) + 1f;
    }

    private static boolean hitStop(float x, float y) {
        double stop = Math.hypot(x - STOP_X, y - STOP_Y);
        return stop <= STOP_TOUCH && stop + 1f < Math.hypot(x - 320f, y - 54f);
    }

    static int tapAction(int[] shape, float downX, float downY, float x, float y) {
        if (!valid(shape) || !Float.isFinite(downX) || !Float.isFinite(downY)
                || !Float.isFinite(x) || !Float.isFinite(y)) return 0;
        if (Math.hypot(x - downX, y - downY) > TAP_SLOP) return 0;
        if (Math.hypot(x - 208f, y - 208f) > 208f) return 0;
        if (testMode(shape[0])) {
            if (shape[0] == TEST_HISTORY) {
                if (downY < TEST_TOP || downY > TEST_BOTTOM || y < TEST_TOP || y > TEST_BOTTOM) return 0;
                if (downX >= DONE_LEFT && downX <= DONE_RIGHT && x >= DONE_LEFT && x <= DONE_RIGHT) return shape[3];
                if (hasHistory(shape[3]) && downX >= NEXT_LEFT && downX <= NEXT_RIGHT
                        && x >= NEXT_LEFT && x <= NEXT_RIGHT) return shape[3] | SECONDARY;
                return 0;
            }
            if ((shape[3] & HELD) != 0 && (shape[3] & CONFIRM_RELEASE) != 0) {
                // Only Release USB and Back are active on the options panel.
                if (downX >= RELEASE_LEFT && downX <= RELEASE_RIGHT && x >= RELEASE_LEFT && x <= RELEASE_RIGHT
                        && downY >= RELEASE_TOP && downY <= RELEASE_BOTTOM && y >= RELEASE_TOP && y <= RELEASE_BOTTOM)
                    return shape[3] | RELEASE;
                if (downX >= TEST_LEFT && downX <= TEST_RIGHT && x >= TEST_LEFT && x <= TEST_RIGHT
                        && downY >= TEST_TOP && downY <= TEST_BOTTOM && y >= TEST_TOP && y <= TEST_BOTTOM)
                    return shape[3];
                return 0;
            }
            if ((shape[3] & HELD) != 0 && downY >= HISTORY_TOP && downY <= HISTORY_BOTTOM
                    && y >= HISTORY_TOP && y <= HISTORY_BOTTOM) {
                if (downX >= HELD_HISTORY_LEFT && downX <= HELD_HISTORY_RIGHT
                        && x >= HELD_HISTORY_LEFT && x <= HELD_HISTORY_RIGHT) return shape[3] | SECONDARY;
                if (downX >= OPTIONS_LEFT && downX <= OPTIONS_RIGHT
                        && x >= OPTIONS_LEFT && x <= OPTIONS_RIGHT) return shape[3] | RELEASE;
                return 0;
            }
            if (historySource(shape[0]) && hasHistory(shape[3])
                    && downX >= HISTORY_LEFT && downX <= HISTORY_RIGHT && x >= HISTORY_LEFT && x <= HISTORY_RIGHT
                    && downY >= HISTORY_TOP && downY <= HISTORY_BOTTOM && y >= HISTORY_TOP && y <= HISTORY_BOTTOM)
                return shape[3] | SECONDARY;
            if (shape[0] == TEST_WAIT || downX < TEST_LEFT || downX > TEST_RIGHT
                    || downY < TEST_TOP || downY > TEST_BOTTOM) return 0;
            return x >= TEST_LEFT && x <= TEST_RIGHT && y >= TEST_TOP && y <= TEST_BOTTOM ? shape[3] : 0;
        }
        if (shape[0] == LIVE) {
            if (!controls(shape)) return TOGGLE;
            boolean scope = testToken(shape[3]);
            if (reserveStop(x, y))
                return !hitStop(x, y) || !hitStop(downX, downY) ? 0
                        : scope ? shape[3] & ~(LENS | IMAGE_PANEL) : STOP_UVC;
            if (!picture(shape)) {
                int from = tool(downX, downY), to = tool(x, y);
                if (from != 0 || to != 0)
                    return from == to && (to != ROTATE || shape[2] == REC_OFF) ? to : 0;
            }
            if (scope && (shape[3] & LENS) == LENS && Math.hypot(x - PAUSE_X, y - SHUTTER_Y) <= SIDE_TOUCH)
                return Math.hypot(downX - PAUSE_X, downY - SHUTTER_Y) <= SIDE_TOUCH ? shape[3] : 0;
            if ((scope || (shape[3] & 2) != 0 || shape[2] == REC_OFF) && Math.hypot(x - PICTURE_X, y - PICTURE_Y) <= 26f) return PICTURE;
            if (picture(shape)) {
                if (styleShown(shape) && (sizeHit(x,y) || sizeHit(downX,downY)))
                    return sizeHit(x,y) && sizeHit(downX,downY) ? SIZE : 0;
                if (styleShown(shape) && (y >= STYLE_TOP || downY >= STYLE_TOP) && Math.min(y, downY) < PANEL_TOP) {
                    int style = styleAt(x, y);
                    return style == styleAt(downX, downY) ? style : 0;
                }
                if (!scope && (shape[3] & 2) == 0) return y >= PANEL_TOP ? 0 : TOGGLE;
                if (!scope && Math.hypot(x - PANEL_PREV_X, y - PANEL_LABEL_Y) <= PANEL_TOUCH) return PICTURE_PREV;
                if (!scope && Math.hypot(x - PANEL_NEXT_X, y - PANEL_LABEL_Y) <= PANEL_TOUCH) return PICTURE_NEXT;
                if (Math.hypot(x - PANEL_DOWN_X, y - PANEL_STEP_Y) <= PANEL_TOUCH) return PICTURE_DOWN;
                if (Math.hypot(x - PANEL_UP_X, y - PANEL_STEP_Y) <= PANEL_TOUCH) return PICTURE_UP;
                if (x >= RESET_LEFT - 6f && x <= RESET_RIGHT + 6f && y >= RESET_TOP - 6f && y <= RESET_BOTTOM + 4f)
                    return PICTURE_RESET;
                // Between the panel's controls, close and the footer: nothing. The picture above closes it.
                if (Math.hypot(x - 320f, y - 54f) < 34f || y >= PANEL_TOP) return 0;
                return TOGGLE;
            }
            if (Math.hypot(x - SHUTTER_X, y - SHUTTER_Y) <= SHUTTER_TOUCH) return PHOTO;
            if (Math.hypot(x - RECORD_X, y - SHUTTER_Y) <= SIDE_TOUCH) return RECORD;
            if (shape[2] != REC_OFF && Math.hypot(x - PAUSE_X, y - SHUTTER_Y) <= SIDE_TOUCH) return PAUSE;
            if (Math.hypot(x - 320f, y - 54f) < 34f || y >= 344f) return 0;
            return TOGGLE;
        }
        boolean retryButton = x >= RETRY_LEFT - 8f && x <= RETRY_RIGHT + 8f && y >= RETRY_TOP - 8f && y <= RETRY_BOTTOM + 8f;
        if (shape[0] == CAMERA_OFF)
            return retryButton && downX >= RETRY_LEFT - 8f && downX <= RETRY_RIGHT + 8f
                    && downY >= RETRY_TOP - 8f && downY <= RETRY_BOTTOM + 8f ? shape[3] : 0;
        if ((shape[0] == NO_ACCESS || shape[0] == ERROR) && retryButton) return RETRY;
        if (shape[0] == DECLINED && retryButton) return ALLOW;
        if (shape[0] == CONSENT && y >= CHOICE_TOP - 8f && y <= CHOICE_BOTTOM + 8f) {
            if (x >= NOT_NOW_LEFT - 6f && x <= NOT_NOW_LEFT + CHOICE_WIDTH + 6f) return NOT_NOW;
            if (x >= ALLOW_LEFT - 6f && x <= ALLOW_LEFT + CHOICE_WIDTH + 6f) return ALLOW;
        }
        return 0;
    }

    /**
     * A sideways swipe starting here doesn't turn the page: the open picture panel (its control names, bar,
     * buttons and Reset all), above the bottom strip whose swipes still turn pages.
     */
    private static int tool(float x, float y) {
        if (Math.hypot(x-55f, y-SHUTTER_Y) <= 26f) return ROTATE;
        return Math.hypot(x-361f, y-SHUTTER_Y) <= 26f ? ZOOM : 0;
    }
    private static boolean sizeHit(float x,float y) {
        return x >= 94f && x <= 322f && y >= 107f && y <= 143f;
    }
    static boolean panelGuards(int[] shape, float x, float y) {
        return picture(shape) && Float.isFinite(x) && Float.isFinite(y) && y >= (styleShown(shape) ? 107f : PANEL_TOP) && y < SWIPE_STRIP;
    }
    /** Swipes along this bottom strip always turn pages (the footer's page dots and chevrons sit below it). */
    static final float SWIPE_STRIP = 344f;

    /** The style picker is on screen: picture panel open and not recording (UVC and borescope alike). */
    static boolean styleShown(int[] shape) { return picture(shape) && shape[2] == REC_OFF; }

    /** STYLE_FULL, STYLE_ROUND or STYLE_POD for a point on a picker segment, else 0. Caller checks {@link #styleShown}. */
    static int styleAt(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y)) return 0;
        if (x < STYLE_LEFT || x > STYLE_RIGHT || y < STYLE_SEG_TOP - 4f || y > STYLE_BOTTOM) return 0;
        int index = Math.min(2, (int) ((x - STYLE_LEFT) / ((STYLE_RIGHT - STYLE_LEFT) / 3f)));
        return STYLE_FULL + index;
    }

    /** A dragged-bar value (PICTURE_SET range). */
    static boolean pictureSet(int action) { return action >= PICTURE_SET && action <= PICTURE_SET_LAST; }

    /**
     * A finger landing here grabs the picture bar: the panel is open, the point is on the
     * bar's line and not on the - or + button beside it.
     */
    static boolean onBar(int[] shape, float x, float y) {
        if (!picture(shape) || (!testToken(shape[3]) && (shape[3] & 2) == 0) || !Float.isFinite(x) || !Float.isFinite(y)) return false;
        if (y < PANEL_STEP_Y - BAR_TOUCH || y >= RESET_TOP || x < BAR_LEFT - 6f || x > BAR_RIGHT + 6f) return false;
        return Math.hypot(x - PANEL_DOWN_X, y - PANEL_STEP_Y) > PANEL_TOUCH
                && Math.hypot(x - PANEL_UP_X, y - PANEL_STEP_Y) > PANEL_TOUCH;
    }

    /** A held bar follows the finger only while it stays this close to the bar's line. */
    static boolean nearBar(float y) { return Float.isFinite(y) && Math.abs(y - PANEL_STEP_Y) <= BAR_FOLLOW; }

    /** Where along the bar a finger is, 0 (left end) to 1000 (right end). */
    static int barPermille(float x) {
        if (!Float.isFinite(x)) return -1;
        float fraction = (x - BAR_LEFT) / (BAR_RIGHT - BAR_LEFT);
        return Math.round(Math.max(0f, Math.min(1f, fraction)) * 1000f);
    }

    /** The notice for how a recording ended, from the recorder's result. */
    static int noticeFor(boolean saved, String message) {
        if (saved) return NOTICE_SAVED;
        return message != null && message.startsWith("Recording was empty") ? NOTICE_EMPTY : NOTICE_FAILED;
    }

    /** The bubble's text for a {@link #noticeFor} code, or null for anything else. */
    static String noticeText(int kind) {
        return switch (kind) {
            case NOTICE_SAVED -> "Video saved";
            case NOTICE_EMPTY -> "Recording was empty";
            case NOTICE_FAILED -> "Couldn't save video";
            default -> null;
        };
    }

    /**
     * Whether an ended recording's result goes to the Pod's notice bubble: when the page isn't
     * showing its video any more (left, closed, camera unplugged or stopped), its own notice
     * wouldn't be seen.
     */
    static boolean noticeInBubble(boolean visible, boolean live, boolean streamStopped) {
        return !visible || !live || streamStopped;
    }

    /** Dark bands behind the live controls, so they stay readable over any picture. */
    static void drawScrim(Canvas c, State s) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0f, 0f, 0f, 124f, Color.argb(190, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, 416f, 124f, p);
        // The picture panel reaches higher, and wants a little more contrast behind its text.
        boolean panel = s != null && s.picture && (s.pictureAvailable || s.recording == REC_OFF);
        float top = panel ? 196f : 250f;
        // The panel's band is dark from its first line down, so its text reads over a bright picture.
        p.setShader(panel
                ? new LinearGradient(0f, top, 0f, 416f, new int[]{Color.TRANSPARENT, Color.argb(205, 0, 0, 0),
                        Color.argb(225, 0, 0, 0)}, new float[]{0f, 0.16f, 1f}, Shader.TileMode.CLAMP)
                : new LinearGradient(0f, top, 0f, 416f, Color.TRANSPARENT, Color.argb(200, 0, 0, 0), Shader.TileMode.CLAMP));
        c.drawRect(0f, top, 416f, 416f, p);
    }

    /** The page's heading for a state without video (also used by the camera settings preview). */
    static final String SCOPE_SETUP = "Preview in USB Camera settings";
    static String title(State s) {
        return switch (s.mode) {
            case STARTING -> "Starting camera…";
            case NO_ACCESS -> "Couldn't get USB access";
            case UNSUPPORTED -> SCOPE_SETUP.equals(s.detail) ? "DEPSTECH borescope" : "Camera not supported yet";
            case ERROR, CAMERA_OFF -> "Camera stopped";
            case DECLINED -> "Camera access not allowed";
            case CONSENT -> "Allow USB cameras?";
            default -> "Connect a USB camera";
        };
    }

    /** The line under {@link #title}. */
    static String detail(State s) {
        return !s.detail.isEmpty() ? s.detail
                : s.mode == NO_CAMERA ? "Plug it into the Pod's USB port."
                : s.mode == DECLINED ? "Tap Allow to use USB cameras."
                : s.mode == CAMERA_OFF ? "Tap to start live video" : "";
    }

    static void draw(Context context, Canvas c, State s) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        SafeBitmapText font = SafeBitmapText.get(context);
        if (s.live()) {
            boolean panel = s.controls && s.picture && (s.pictureAvailable || s.recording == REC_OFF);
            boolean recording = s.recording != REC_OFF;
            // With the controls hidden, a thin red ring round the screen edge shows a running recording
            // out of the corner of the eye. With them showing, the red timer pill and stop button do,
            // and the ring would run through the picture button, the X and the page footer.
            if (s.recording == REC_ON && !s.controls) recordingRing(c, p);
            if (s.controls) {
                if (!recording) font.draw(c, p, WidgetPages.CAMERA_TITLE, 208f, WidgetPages.TITLE_BASELINE,
                        WidgetPages.TITLE_SIZE, PodUi.TEXT, Paint.Align.CENTER, true);
                if (s.pictureAvailable || !recording) pictureButton(c, p, panel);
                stopCameraButton(c, p);
                if (panel) {
                    panel(c, p, font, s);
                } else {
                    if (!recording) CameraToolsArtwork.rotate(c, p);
                    CameraToolsArtwork.zoom(c, p, font, s.zoomLevel, s.zoomOpen);
                    shutter(c, p);
                    record(c, p, s.recording != REC_OFF);
                    if (s.recording != REC_OFF) pause(c, p, s.recording == REC_PAUSED);
                    else if (s.borescope && s.switchLens) switchLens(c, p);
                }
            }
            // The timer stays in the same spot while the controls are hidden, so a running recording is
            // never invisible.
            if (recording) timer(c, p, font, s.recording == REC_PAUSED, s.timer);
            if (!s.notice.isEmpty() && !panel) notice(c, p, font, s.notice, s.zoomOpen ? 156f : 218f);
            return;
        }
        font.draw(c, p, WidgetPages.CAMERA_TITLE, 208f, WidgetPages.TITLE_BASELINE,
                WidgetPages.TITLE_SIZE, PodUi.TEXT, Paint.Align.CENTER, true);
        if (testMode(s.mode)) { drawTest(c, p, font, s); return; }
        if (s.mode == CONSENT) { consent(c, p, font); return; }
        cameraGlyph(c, p, 208f, 168f, s.mode == ERROR || s.mode == NO_ACCESS ? PodUi.WARNING : PodUi.SECONDARY);
        String title = title(s), detail = detail(s);
        font.draw(c, p, title, 208f, 236f, 16f, PodUi.TEXT, Paint.Align.CENTER, true);
        if (!detail.isEmpty()) font.draw(c, p, ellipsize(font, detail, 13f, 280f), 208f, 260f, 13f,
                PodUi.SECONDARY, Paint.Align.CENTER, false);
        if (s.mode == NO_ACCESS || s.mode == ERROR || s.mode == DECLINED || s.mode == CAMERA_OFF) {
            boolean primary = s.mode == DECLINED || s.mode == CAMERA_OFF;
            p.setStyle(Paint.Style.FILL); p.setColor(primary ? PodUi.PRIMARY_FILL : PodUi.SURFACE);
            c.drawRoundRect(new RectF(RETRY_LEFT, RETRY_TOP, RETRY_RIGHT, RETRY_BOTTOM), 19f, 19f, p);
            font.draw(c, p, s.mode == DECLINED ? "Allow" : s.mode == CAMERA_OFF ? "Open camera" : "Try again",
                    208f, 306f, 14f, primary ? PodUi.TEXT : PodUi.CYAN, Paint.Align.CENTER, false);
        }
    }

    static String testButton(int mode) {
        return switch (mode) {
            case TEST_ALLOW -> "Allow & open";
            case TEST_READY -> "Open camera";
            case TEST_RESET -> "Reset & test";
            case TEST_RUNNING, TEST_VIDEO -> "Stop preview";
            default -> "";
        };
    }

    private static void drawTest(Canvas c, Paint p, SafeBitmapText font, State s) {
        if (s.mode == TEST_HISTORY) { history(c, p, font, s); return; }
        if (s.mode != TEST_VIDEO) {
            String[] lines = s.detail.split("\\n", 5);
            boolean recent = historySource(s.mode)
                    && hasHistory(s.previewToken);
            // With the Recent tests button up top, the lines start lower and sit a little closer so five still fit.
            float top = recent ? Math.max(176f, 205f - (lines.length - 1) * 13f) : 205f - (lines.length - 1) * 13f;
            float step = recent && lines.length > 3 ? 21f : 26f;
            if (recent && s.mode == TEST_READY && (s.previewToken & HELD) != 0 && (s.previewToken & CONFIRM_RELEASE) != 0) {
                // Keep Release USB clear of all three normal tap targets.
                for (int i = 0; i < lines.length && i < 2; i++) {
                    float size = i == 0 ? 18f : 14f;
                    font.draw(c, p, ellipsize(font, lines[i], size, 326f), 208f, 170f + 26f * i, size,
                            i == 0 ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, false);
                }
                secondaryButton(c, p, font, "Release USB", RELEASE_LEFT, RELEASE_TOP, RELEASE_RIGHT, RELEASE_BOTTOM);
                primaryButton(c, p, font, "Back", false);
                return;
            }
            if (recent && s.mode == TEST_READY && (s.previewToken & HELD) != 0) {
                secondaryButton(c, p, font, "Recent tests", HELD_HISTORY_LEFT, HISTORY_TOP, HELD_HISTORY_RIGHT, HISTORY_BOTTOM);
                secondaryButton(c, p, font, "USB options", OPTIONS_LEFT, HISTORY_TOP, OPTIONS_RIGHT, HISTORY_BOTTOM);
            } else if (recent) secondaryButton(c, p, font, "Recent tests", HISTORY_LEFT, HISTORY_TOP, HISTORY_RIGHT, HISTORY_BOTTOM);
            else font.draw(c, p, "DEPSTECH", 208f, top - 38f, 14f, PodUi.CYAN, Paint.Align.CENTER, true);
            for (int i = 0; i < lines.length; i++) {
                float size = i == 0 ? 18f : 14f;
                font.draw(c, p, ellipsize(font, lines[i], size, 326f), 208f, top + step * i, size,
                        i == 0 ? PodUi.TEXT : PodUi.SECONDARY, Paint.Align.CENTER, false);
            }
        }
        String label = testButton(s.mode);
        if (!label.isEmpty()) primaryButton(c, p, font, label, s.mode == TEST_VIDEO);
    }

    private static void primaryButton(Canvas c, Paint p, SafeBitmapText font, String label, boolean video) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(video ? PodUi.SURFACE : PodUi.PRIMARY_FILL);
        c.drawRoundRect(new RectF(TEST_LEFT, TEST_TOP, TEST_RIGHT, TEST_BOTTOM), 22f, 22f, p);
        font.draw(c, p, label, 208f, 304f, 16f, PodUi.TEXT, Paint.Align.CENTER, true);
    }

    /** Options panel Release USB: 120 x 44, 16 px above Back (276) and ~16 px below the text (baseline 196). */
    private static final float RELEASE_LEFT = 148f, RELEASE_RIGHT = 268f, RELEASE_TOP = 216f, RELEASE_BOTTOM = 260f;

    private static final float HISTORY_LEFT = 128f, HISTORY_TOP = 100f, HISTORY_RIGHT = 288f, HISTORY_BOTTOM = 144f;
    /** Held-camera row: two 120 px buttons with a 24 px gap, centred on 208, inside the round screen. */
    private static final float HELD_HISTORY_LEFT = 76f, HELD_HISTORY_RIGHT = 196f, OPTIONS_LEFT = 220f, OPTIONS_RIGHT = 340f;
    private static final float NEXT_LEFT = 91f, NEXT_RIGHT = 199f, DONE_LEFT = 217f, DONE_RIGHT = 325f;

    /**
     * Read-only list entry: attempt line, result, reset outcome, then the three measurements, and when supplied a
     * seventh line with the camera input. Next only with several results.
     */
    private static void history(Canvas c, Paint p, SafeBitmapText font, State s) {
        String[] lines = s.detail.split("\\n", 7);
        boolean input = lines.length == 7 && !lines[6].trim().isEmpty();
        if (!input) lines = s.detail.split("\\n", 6);
        // The seven-line list tightens the rows below the result so the last line clears the buttons (top 276).
        float[] baselines = input ? new float[]{112f, 141f, 167f, 190f, 213f, 236f, 259f}
                : new float[]{116f, 148f, 178f, 206f, 232f, 258f};
        for (int i = 0; i < lines.length && i < baselines.length; i++) {
            float size = i == 1 ? 19f : i == 2 ? 15f : 14f;
            int color = i == 1 || i == 2 ? PodUi.TEXT : PodUi.SECONDARY;
            font.draw(c, p, ellipsize(font, lines[i], size, i <= 1 ? 319f : 344f), 208f, baselines[i], size, color,
                    Paint.Align.CENTER, i == 1);
        }
        boolean several = hasHistory(s.previewToken);
        if (several) secondaryButton(c, p, font, "Next", NEXT_LEFT, TEST_TOP, NEXT_RIGHT, TEST_BOTTOM);
        secondaryButton(c, p, font, "Done", DONE_LEFT, TEST_TOP, DONE_RIGHT, TEST_BOTTOM);
    }

    /** Quiet button: dark surface, cyan label, so it never reads as the blue primary action. */
    private static void secondaryButton(Canvas c, Paint p, SafeBitmapText font, String label,
                                        float left, float top, float right, float bottom) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(PodUi.SURFACE);
        c.drawRoundRect(new RectF(left, top, right, bottom), 22f, 22f, p);
        font.draw(c, p, label, (left + right) / 2f, (top + bottom) / 2f + 5f, 15f, PodUi.CYAN, Paint.Align.CENTER, false);
    }

    /** Asks once on the Pod screen; Allow lets Shizuku or Root turn on Toolkit's Camera permission. */
    private static void consent(Canvas c, Paint p, SafeBitmapText font) {
        cameraGlyph(c, p, 208f, 152f, PodUi.SECONDARY);
        font.draw(c, p, "Allow USB cameras?", 208f, 220f, 16f, PodUi.TEXT, Paint.Align.CENTER, true);
        font.draw(c, p, "Toolkit needs Android's Camera permission.", 208f, 244f, 12.5f,
                PodUi.SECONDARY, Paint.Align.CENTER, false);
        font.draw(c, p, "Shizuku or Root turns it on.", 208f, 263f, 12.5f,
                PodUi.SECONDARY, Paint.Align.CENTER, false);
        p.setStyle(Paint.Style.FILL);
        p.setColor(PodUi.SURFACE);
        c.drawRoundRect(new RectF(NOT_NOW_LEFT, CHOICE_TOP, NOT_NOW_LEFT + CHOICE_WIDTH, CHOICE_BOTTOM), 19f, 19f, p);
        p.setColor(PodUi.PRIMARY_FILL);
        c.drawRoundRect(new RectF(ALLOW_LEFT, CHOICE_TOP, ALLOW_LEFT + CHOICE_WIDTH, CHOICE_BOTTOM), 19f, 19f, p);
        font.draw(c, p, "Not now", NOT_NOW_LEFT + CHOICE_WIDTH / 2f, 308f, 14f, PodUi.CYAN, Paint.Align.CENTER, false);
        font.draw(c, p, "Allow", ALLOW_LEFT + CHOICE_WIDTH / 2f, 308f, 14f, PodUi.TEXT, Paint.Align.CENTER, true);
    }

    private static void shutter(Canvas c, Paint p) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(70, 0, 0, 0));
        c.drawCircle(SHUTTER_X, SHUTTER_Y, SHUTTER_RADIUS, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3.5f); p.setColor(Color.WHITE);
        c.drawCircle(SHUTTER_X, SHUTTER_Y, SHUTTER_RADIUS, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(SHUTTER_X, SHUTTER_Y, SHUTTER_RADIUS - 7f, p);
    }

    /** White ring; a red dot to start, a red square to stop. */
    private static void record(Canvas c, Paint p, boolean recording) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(70, 0, 0, 0));
        c.drawCircle(RECORD_X, SHUTTER_Y, SIDE_RADIUS, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3f); p.setColor(Color.WHITE);
        c.drawCircle(RECORD_X, SHUTTER_Y, SIDE_RADIUS, p);
        p.setStyle(Paint.Style.FILL); p.setColor(RED);
        if (recording) c.drawRoundRect(new RectF(RECORD_X - 8f, SHUTTER_Y - 8f, RECORD_X + 8f, SHUTTER_Y + 8f), 3f, 3f, p);
        else c.drawCircle(RECORD_X, SHUTTER_Y, 11f, p);
    }

    /** Two bars to pause; a play triangle to resume. */
    private static void pause(Canvas c, Paint p, boolean paused) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(70, 0, 0, 0));
        c.drawCircle(PAUSE_X, SHUTTER_Y, SIDE_RADIUS, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3f); p.setColor(Color.WHITE);
        c.drawCircle(PAUSE_X, SHUTTER_Y, SIDE_RADIUS, p);
        p.setStyle(Paint.Style.FILL);
        if (paused) {
            Path play = new Path();
            play.moveTo(PAUSE_X - 5f, SHUTTER_Y - 9f);
            play.lineTo(PAUSE_X + 9f, SHUTTER_Y);
            play.lineTo(PAUSE_X - 5f, SHUTTER_Y + 9f);
            play.close();
            c.drawPath(play, p);
        } else {
            c.drawRoundRect(new RectF(PAUSE_X - 7f, SHUTTER_Y - 9f, PAUSE_X - 2f, SHUTTER_Y + 9f), 1.5f, 1.5f, p);
            c.drawRoundRect(new RectF(PAUSE_X + 2f, SHUTTER_Y - 9f, PAUSE_X + 7f, SHUTTER_Y + 9f), 1.5f, 1.5f, p);
        }
    }

    /** Switch camera: two curved white arrows chasing each other round a ring, in the pause button's slot. */
    private static void switchLens(Canvas c, Paint p) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(70, 0, 0, 0));
        c.drawCircle(PAUSE_X, SHUTTER_Y, SIDE_RADIUS, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3f); p.setColor(Color.WHITE);
        c.drawCircle(PAUSE_X, SHUTTER_Y, SIDE_RADIUS, p);
        float r = 9.5f;
        RectF ring = new RectF(PAUSE_X - r, SHUTTER_Y - r, PAUSE_X + r, SHUTTER_Y + r);
        p.setStrokeWidth(2.5f); p.setStrokeCap(Paint.Cap.ROUND);
        // Two 120 degree clockwise arcs, half a turn apart; each ends in a filled head pointing along the ring.
        for (int i = 0; i < 2; i++) {
            float start = 205f + 180f * i, end = start + 120f;
            c.drawArc(ring, start, 120f, false, p);
            double a = Math.toRadians(end);
            float rx = (float) Math.cos(a), ry = (float) Math.sin(a);
            float tx = -ry, ty = rx;
            float bx = PAUSE_X + r * rx, by = SHUTTER_Y + r * ry;
            Path head = new Path();
            head.moveTo(bx + tx * 5.5f, by + ty * 5.5f);
            head.lineTo(bx + rx * 4.5f, by + ry * 4.5f);
            head.lineTo(bx - rx * 4.5f, by - ry * 4.5f);
            head.close();
            p.setStyle(Paint.Style.FILL);
            c.drawPath(head, p);
            p.setStyle(Paint.Style.STROKE);
        }
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
    }

    /**
     * The recording timer, on the title line: white "● 01:05" on red while recording, amber
     * "Paused 01:05" on dark while paused.
     */
    private static void timer(Canvas c, Paint p, SafeBitmapText font, boolean paused, String time) {
        boolean longTime = time.length() > 5;
        String text = paused && !longTime ? "Paused  " + time : time;
        float dot = paused && !longTime ? 0f : 16f;
        float size = TIMER_TEXT;
        RectF ink = font.bounds(text, size, true);
        while (ink.width() + dot > 84f && size > 10f) ink = font.bounds(text, --size, true);
        float half = Math.min(49f, ink.width() / 2f + (paused ? 10f : 15f) + dot / 2f);
        float top = TIMER_CENTER_Y - TIMER_HEIGHT / 2f, bottom = TIMER_CENTER_Y + TIMER_HEIGHT / 2f;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(paused ? Color.argb(215, 12, 16, 22) : TIMER_RED);
        c.drawRoundRect(new RectF(208f - half, top, 208f + half, bottom), TIMER_HEIGHT / 2f, TIMER_HEIGHT / 2f, p);
        if (dot > 0f) {
            float x = 208f - (ink.width() + dot) / 2f + 5f;
            p.setColor(paused ? PodUi.WARNING : Color.WHITE);
            if (paused) {
                c.drawRect(x - 4f, TIMER_CENTER_Y - 5f, x - 1f, TIMER_CENTER_Y + 5f, p);
                c.drawRect(x + 1f, TIMER_CENTER_Y - 5f, x + 4f, TIMER_CENTER_Y + 5f, p);
            } else c.drawCircle(x, TIMER_CENTER_Y, 5f, p);
        }
        font.draw(c, p, text, 208f + dot / 2f, TIMER_CENTER_Y - ink.centerY(), size,
                paused ? PodUi.WARNING : Color.WHITE, Paint.Align.CENTER, true);
    }

    /**
     * Ring radius: the Pod panel hides about the outer 5 px on its right side, so the ring's outer edge
     * (radius + half the stroke) stays 2.5 px inside that.
     */
    static final float RING_RADIUS = 199f, RING_STROKE = 3f;

    /** A thin red ring just inside the round screen's edge while a video is being recorded, controls hidden. */
    private static void recordingRing(Canvas c, Paint p) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(RING_STROKE);
        p.setColor(Color.argb(220, 235, 64, 64));
        c.drawCircle(208f, 208f, RING_RADIUS, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void notice(Canvas c, Paint p, SafeBitmapText font, String text, float top) {
        RectF ink = font.bounds(text, 13f, false);
        float half = Math.min(150f, ink.width() / 2f + 14f);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(200, 12, 16, 22));
        c.drawRoundRect(new RectF(208f - half, top, 208f + half, top + 28f), 14f, 14f, p);
        font.draw(c, p, text, 208f, top + 19f, 13f, PodUi.TEXT, Paint.Align.CENTER, false);
    }

    /** Stop camera: white power glyph on a dark round button at STOP_X, STOP_Y (any camera, controls shown). */
    private static void stopCameraButton(Canvas c, Paint p) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(215, 12, 16, 22));
        c.drawCircle(STOP_X, STOP_Y, STOP_DRAW_RADIUS, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(Color.argb(120, 255, 255, 255));
        c.drawCircle(STOP_X, STOP_Y, STOP_DRAW_RADIUS, p);
        p.setStrokeWidth(2.5f); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(Color.WHITE);
        c.drawArc(new RectF(STOP_X - 7.5f, STOP_Y - 6.5f, STOP_X + 7.5f, STOP_Y + 8.5f), -55f, 290f, false, p);
        c.drawLine(STOP_X, STOP_Y - 9f, STOP_X, STOP_Y - 1f, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** Three slider lines in a round button; filled blue while the panel is open. */
    private static void pictureButton(Canvas c, Paint p, boolean open) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(open ? PodUi.PRIMARY_FILL : Color.argb(110, 0, 0, 0));
        c.drawCircle(PICTURE_X, PICTURE_Y, 19f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2f); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(Color.WHITE);
        float[] knobs = {4f, -3f, 2f};
        for (int i = 0; i < 3; i++) {
            float y = PICTURE_Y - 6f + 6f * i;
            c.drawLine(PICTURE_X - 9f, y, PICTURE_X + 9f, y, p);
        }
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 3; i++) c.drawCircle(PICTURE_X + knobs[i], PICTURE_Y - 6f + 6f * i, 2.6f, p);
    }

    /** One picture control at a time, so the picture above stays in view while it's adjusted. */
    private static void panel(Canvas c, Paint p, SafeBitmapText font, State s) {
        p.setShader(null);
        if (s.recording == REC_OFF) {
            if (!s.sizeLabel.isEmpty()) CameraToolsArtwork.resolution(c, p, font, s.sizeLabel, s.sizeValue, s.canCycle);
            stylePicker(c, p, font, s.captureStyle);
        }
        if (!s.pictureAvailable) return;
        // The borescope has one control (Image brightness): no previous/next arrows.
        if (!s.borescope) {
            chevron(c, p, PANEL_PREV_X, PANEL_LABEL_Y, true);
            chevron(c, p, PANEL_NEXT_X, PANEL_LABEL_Y, false);
        }
        font.draw(c, p, s.borescope ? "Image brightness" : ellipsize(font, s.pictureLabel, 15f, 160f), 208f, PANEL_LABEL_Y + 1f, 15f,
                PodUi.TEXT, Paint.Align.CENTER, true);
        font.draw(c, p, s.pictureValue, 208f, PANEL_LABEL_Y + 21f, 13f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        stepButton(c, p, PANEL_DOWN_X, false);
        stepButton(c, p, PANEL_UP_X, true);
        float fraction = Math.max(0f, Math.min(1f, s.pictureFraction));
        float knob = BAR_LEFT + (BAR_RIGHT - BAR_LEFT) * fraction;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(90, 255, 255, 255));
        c.drawRoundRect(new RectF(BAR_LEFT, PANEL_STEP_Y - 2.5f, BAR_RIGHT, PANEL_STEP_Y + 2.5f), 2.5f, 2.5f, p);
        p.setColor(Color.WHITE);
        c.drawRoundRect(new RectF(BAR_LEFT, PANEL_STEP_Y - 2.5f, Math.max(BAR_LEFT + 5f, knob), PANEL_STEP_Y + 2.5f), 2.5f, 2.5f, p);
        c.drawCircle(knob, PANEL_STEP_Y, 7f, p);
        p.setColor(Color.argb(170, 30, 34, 40));
        c.drawRoundRect(new RectF(RESET_LEFT, RESET_TOP, RESET_RIGHT, RESET_BOTTOM), 14f, 14f, p);
        font.draw(c, p, s.borescope ? "Reset" : "Reset all", 208f, RESET_TOP + 19f, 13f, PodUi.CYAN, Paint.Align.CENTER, false);
    }

    /**
     * Segmented Full view / Round / Pod frame on a dark card above the sliders. The chosen segment is blue with a
     * cyan outline, a cyan check and bold cyan text, so it reads without colour alone.
     */
    private static void stylePicker(Canvas c, Paint p, SafeBitmapText font, int selected) {
        String[] names = {"Full view", "Round", "Pod frame"};
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(190, 12, 16, 22));
        c.drawRoundRect(new RectF(STYLE_LEFT, STYLE_TOP, STYLE_RIGHT, STYLE_BOTTOM), 22f, 22f, p);
        font.draw(c, p, "Photo & video style", 208f, STYLE_TOP + 15f, 12f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        float inset = 4f, width = (STYLE_RIGHT - STYLE_LEFT - 2f * inset) / 3f, midY = (STYLE_SEG_TOP + STYLE_SEG_BOTTOM) / 2f;
        for (int i = 0; i < 3; i++) {
            float left = STYLE_LEFT + inset + width * i, right = left + width;
            boolean on = i == selected;
            RectF seg = new RectF(left + 1f, STYLE_SEG_TOP, right - 1f, STYLE_SEG_BOTTOM);
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? PodUi.PRIMARY_FILL : PodUi.SURFACE);
            c.drawRoundRect(seg, 13f, 13f, p);
            if (on) {
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(PodUi.CYAN);
                c.drawRoundRect(seg, 13f, 13f, p);
            }
            float cx = (left + right) / 2f + (on ? 7f : 0f);
            font.draw(c, p, names[i], cx, midY + 4.5f, 12.5f, on ? PodUi.CYAN : PodUi.TEXT, Paint.Align.CENTER, on);
            if (on) {
                float kx = left + 14f;
                Path check = new Path();
                check.moveTo(kx - 4f, midY); check.lineTo(kx - 1f, midY + 3.5f); check.lineTo(kx + 4.5f, midY - 4f);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f);
                p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(PodUi.CYAN);
                c.drawPath(check, p);
            }
        }
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private static void chevron(Canvas c, Paint p, float x, float y, boolean left) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3f);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(Color.WHITE);
        Path arrow = new Path();
        float d = left ? 1f : -1f;
        arrow.moveTo(x + 4f * d, y - 8f);
        arrow.lineTo(x - 4f * d, y);
        arrow.lineTo(x + 4f * d, y + 8f);
        c.drawPath(arrow, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** A round minus or plus button beside the bar. */
    private static void stepButton(Canvas c, Paint p, float x, boolean plus) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(110, 0, 0, 0));
        c.drawCircle(x, PANEL_STEP_Y, 19f, p);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.5f); p.setColor(Color.WHITE);
        c.drawCircle(x, PANEL_STEP_Y, 19f, p);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeWidth(3f);
        c.drawLine(x - 7f, PANEL_STEP_Y, x + 7f, PANEL_STEP_Y, p);
        if (plus) c.drawLine(x, PANEL_STEP_Y - 7f, x, PANEL_STEP_Y + 7f, p);
        p.setStyle(Paint.Style.FILL);
    }

    static void cameraGlyph(Canvas c, Paint p, float x, float y, int color) {
        p.setShader(null); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3f);
        p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(color);
        c.drawRoundRect(new RectF(x - 34f, y - 22f, x + 22f, y + 24f), 8f, 8f, p);
        c.drawCircle(x - 6f, y + 1f, 12f, p);
        Path cable = new Path(); cable.moveTo(x + 22f, y); cable.lineTo(x + 34f, y); cable.lineTo(x + 34f, y + 28f);
        c.drawPath(cable, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static String ellipsize(SafeBitmapText font, String text, float size, float width) {
        if (font.bounds(text, size, false).width() <= width) return text;
        String value = text;
        while (value.length() > 1 && font.bounds(value + "…", size, false).width() > width)
            value = value.substring(0, value.length() - 1);
        return value + "…";
    }
}
