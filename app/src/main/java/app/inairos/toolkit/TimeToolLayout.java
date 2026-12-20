package app.inairos.toolkit;

import java.util.Locale;

/** Time-page-only geometry in logical Pod pixels, shared by artwork and touch. */
final class TimeToolLayout {
    record Box(float left, float top, float right, float bottom) {
        boolean contains(float x, float y) {
            return Float.isFinite(x) && Float.isFinite(y)
                    && x >= left && x <= right && y >= top && y <= bottom;
        }
        float centerX() { return (left + right) / 2f; }
        float centerY() { return (top + bottom) / 2f; }
    }

    // All boxes are >=44x44, disjoint, below the y76 status chrome and above the y364 footer.
    static final Box TIMER = new Box(98,80,206,124);
    static final Box STOPWATCH = new Box(210,80,318,124);
    static final Box MINUS = new Box(124,252,172,296);
    static final Box PLUS = new Box(244,252,292,296);
    static final Box TOGGLE = new Box(96,304,224,348);
    static final Box RESET = new Box(236,304,320,348);
    static final Box[] FIELDS = {
        new Box(82,142,158,232), new Box(170,142,246,232),
        new Box(258,142,334,232)
    };
    /**
     * Touch areas for the tabs and fields (drawing keeps the boxes above). Taps aimed at "Timer" or "Stopwatch"
     * landed at y 127-146, in the dead gap between the tabs (bottom 124) and the fields (top 142), and did nothing.
     * The tab targets now reach y 146 and the field targets start at y 148: no gap, still disjoint.
     */
    static final Box TIMER_TOUCH = new Box(98,80,206,146);
    static final Box STOPWATCH_TOUCH = new Box(210,80,318,146);
    static final Box[] FIELD_TOUCH = {
        new Box(82,148,158,232), new Box(170,148,246,232),
        new Box(258,148,334,232)
    };
    static final float TAB_DIVIDER_X = 208f;
    static final float TAB_DIVIDER_TOP = 93f;
    static final float TAB_DIVIDER_BOTTOM = 111f;
    static final float TAB_LABEL_SIZE = 15f;
    static final float TAB_UNDERLINE_Y = 118f;
    static final float FIELD_DIGIT_CENTER_Y = 168f;
    static final float FIELD_UNDERLINE_Y = 194f;
    static final float FIELD_UNDERLINE_HALF_WIDTH = 24f;
    static final float FIELD_LABEL_BASELINE = 214f;
    static final float TIMER_STATUS_BASELINE = 244f;
    static final float TIMER_DIGIT_SIZE = 54f;
    static final float TIMER_DIGIT_WIDTH = 72f;
    static final float STOPWATCH_DIGIT_SIZE = 76f;
    static final float STOPWATCH_DIGIT_WIDTH = 258f;

    private TimeToolLayout() {}

    static int actionAt(int mode, float x, float y) {
        if (TIMER_TOUCH.contains(x,y)) return 1;
        if (STOPWATCH_TOUCH.contains(x,y)) return 2;
        if (TOGGLE.contains(x,y)) return 4;
        if (RESET.contains(x,y)) return 5;
        if (mode != 2) {
            if (MINUS.contains(x,y)) return 6;
            if (PLUS.contains(x,y)) return 7;
            for (int i=0;i<FIELD_TOUCH.length;i++) if (FIELD_TOUCH[i].contains(x,y)) return 10+i;
        }
        return 0;
    }

    static int tapAction(int mode, float downX, float downY, float x, float y) {
        int action = actionAt(mode,downX,downY);
        return action != 0 && action == actionAt(mode,x,y)
                && Math.hypot(x-downX,y-downY) <= 22f ? action : 0;
    }

    static boolean enabled(int action, int mode, long value, boolean running) {
        if (action == 1 || action == 2) return true;
        if (action == 4) return mode == 2 || running || value > 0;
        if (action == 5) return running || value > 0;
        if (mode == 2 || running) return false;
        if (action == 6) return value > 0;
        return action == 7 || (action >= 10 && action <= 12);
    }

    static float remainingFraction(long remaining, long total) {
        if (remaining <= 0 || total <= 0) return 0f;
        return (float)Math.min(1d, (double)remaining / total);
    }

    static long timerSeconds(long millis) {
        // A live countdown must not show 00 while there is still a partial second.
        return millis <= 0 ? 0 : 1 + (millis-1) / 1000;
    }

    static String stopwatchText(long millis) {
        long seconds = Math.max(0,millis / 1000);
        return seconds < 3600
                ? String.format(Locale.getDefault(),"%02d:%02d",seconds/60,seconds%60)
                : String.format(Locale.getDefault(),"%d:%02d:%02d",seconds/3600,
                        seconds/60%60,seconds%60);
    }
}
