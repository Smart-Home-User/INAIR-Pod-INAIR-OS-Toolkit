package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import java.util.ArrayList;
import java.util.List;

/**
 * The fan and light pages: layouts that follow the buttons a remote has (its Buttons list). Each button has a fixed
 * slot, and every button drawn is bound, so a frame's bound slots tell the layout: the helper hit-tests from the keys
 * alone, and the app binds and draws from the remote. A ceiling fan (Off, Low/Med/High, Light, Timer chips) and a tower
 * fan (Slower, Power, Faster, Oscillate, Mode, Timer) share one page. A color light has Colors, Effects and My colors
 * pages; a Mode and Speed light has its own main page.
 */
final class IrPanels {
    private IrPanels() {}

    /** One button: its key (or an "@" page link), slot, shape and bounds. */
    record Spot(String key, int slot, IrFace.Shape shape, RectF rect) {
        IrFace.Button button() { return new IrFace.Button(key, shape, rect); }
    }

    static final String COLORS_PAGE = "@colors", EFFECTS_PAGE = "@effects", MINE_PAGE = "@mine";
    private static final int N = LgRemotePanel.LENGTH;

    // ----- Slots -----

    private static final String[] FAN = new String[N];
    static {
        FAN[2] = IrRemotes.POWER;
        FAN[3] = IrRemotes.SPEED_DOWN;
        FAN[4] = IrRemotes.SPEED_UP;
        FAN[5] = IrRemotes.OSCILLATE;
        FAN[6] = IrRemotes.TIMER;
        FAN[7] = IrRemotes.MODE;
        FAN[8] = IrRemotes.LOW;
        FAN[9] = IrRemotes.MED;
        FAN[10] = IrRemotes.HIGH;
        FAN[11] = IrRemotes.LIGHT;
        FAN[12] = IrRemotes.LIGHT_DIM;
        FAN[13] = IrRemotes.FAN_TIMERS[0];
        FAN[14] = IrRemotes.FAN_TIMERS[1];
        FAN[16] = IrRemotes.FAN_TIMERS[2];
        FAN[18] = IrRemotes.FAN_TIMERS[3];
    }
    private static final int[] TIMER_SLOTS = {13, 14, 16, 18};
    /** A light's top row: Power (or Off when On has its own button), Dimmer, Brighter, On. */
    private static final int POWER = 2, DIMMER = 3, BRIGHTER = 4, ON = 5;
    /** The color main page's 12 colors, then its two page links. */
    private static final int[] MAIN_COLORS = {6, 7, 8, 9, 10, 11, 12, 13, 14, 16, 18, 20};
    private static final int COLORS_LINK = 22, EFFECTS_LINK = 23;
    /** The Mode and Speed page: Mode down and up, Speed down and up, then the scenes. */
    private static final int[] WHEEL = {6, 7, 8, 9}, SCENES = {10, 11, 12, 13, 14, 16, 18, 20};
    /** The Colors page's 20 colors and its My colors link. */
    private static final int[] ALL_COLORS = {2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 16, 18, 20, 22, 23, 24, 25};
    private static final int MINE_LINK = 26;
    /** Effects: the nine effects, then Slower, Pause, Faster. My colors: red, green and blue up and down, then DIY 1-6. */
    private static final int SPEED_SLOT = 11;

    static boolean handles(int mode) {
        return mode == LgRemotePanel.IR_FAN || mode == LgRemotePanel.IR_LIGHT || mode == LgRemotePanel.IR_LIGHT_WHEEL
                || subPage(mode);
    }

    /** A page with a back chevron to the page it came from. */
    static boolean subPage(int mode) {
        return mode == LgRemotePanel.IR_LIGHT_COLORS || mode == LgRemotePanel.IR_LIGHT_EFFECTS
                || mode == LgRemotePanel.IR_LIGHT_MINE;
    }

    static String title(int mode) {
        return switch (mode) {
            case LgRemotePanel.IR_LIGHT_COLORS -> "Colors";
            case LgRemotePanel.IR_LIGHT_EFFECTS -> "Effects";
            case LgRemotePanel.IR_LIGHT_MINE -> "My colors";
            default -> "";
        };
    }

    /** The light's main page: Mode and Speed, or color buttons. */
    static int lightMain(IrRemotes.Remote r) {
        return (r.lightMask() & IrRemotes.L_WHEEL) != 0 ? LgRemotePanel.IR_LIGHT_WHEEL : LgRemotePanel.IR_LIGHT;
    }

    // ----- Which slots a remote shows -----

    /** The slots a remote's page has, from its Buttons list. */
    static boolean[] present(int mode, IrRemotes.Remote r) {
        boolean[] p = new boolean[N];
        if (mode == LgRemotePanel.IR_FAN) {
            int m = r.fanMask();
            p[2] = (m & IrRemotes.F_POWER) != 0;
            p[3] = p[4] = (m & IrRemotes.F_STEPS) != 0;
            p[5] = (m & IrRemotes.F_OSCILLATE) != 0;
            p[6] = (m & IrRemotes.F_TIMER) != 0;
            p[7] = (m & IrRemotes.F_MODE) != 0;
            p[8] = p[9] = p[10] = (m & IrRemotes.F_SPEEDS) != 0;
            p[11] = (m & IrRemotes.F_LIGHT) != 0;
            p[12] = (m & IrRemotes.F_DIM) != 0;
            for (int s : TIMER_SLOTS) p[s] = (m & IrRemotes.F_TIMERS) != 0;
            return p;
        }
        int m = r.lightMask(), colors = r.colorCount();
        switch (mode) {
            case LgRemotePanel.IR_LIGHT, LgRemotePanel.IR_LIGHT_WHEEL -> {
                p[POWER] = true;
                p[ON] = (m & IrRemotes.L_ON_OFF) != 0;
                p[DIMMER] = p[BRIGHTER] = (m & IrRemotes.L_DIM) != 0;
                if (mode == LgRemotePanel.IR_LIGHT_WHEEL) {
                    for (int s : WHEEL) p[s] = true;
                    for (int s : SCENES) p[s] = (m & IrRemotes.L_SCENES) != 0;
                } else {
                    for (int i = 0; i < Math.min(colors, MAIN_COLORS.length); i++) p[MAIN_COLORS[i]] = true;
                    p[COLORS_LINK] = colors > MAIN_COLORS.length || (m & IrRemotes.L_MINE) != 0;
                    p[EFFECTS_LINK] = (m & (IrRemotes.L_EFFECTS | IrRemotes.L_SPEED)) != 0;
                }
            }
            case LgRemotePanel.IR_LIGHT_COLORS -> {
                for (int i = 0; i < Math.min(colors, ALL_COLORS.length); i++) p[ALL_COLORS[i]] = true;
                p[MINE_LINK] = (m & IrRemotes.L_MINE) != 0;
            }
            case LgRemotePanel.IR_LIGHT_EFFECTS -> {
                for (int s = 2; s <= 10; s++) p[s] = (m & IrRemotes.L_EFFECTS) != 0;
                for (int s = SPEED_SLOT; s <= SPEED_SLOT + 2; s++) p[s] = (m & IrRemotes.L_SPEED) != 0;
            }
            case LgRemotePanel.IR_LIGHT_MINE -> { for (int s = 2; s <= 13; s++) p[s] = true; }
            default -> { }
        }
        return p;
    }

    /** The slots a frame has bound (what the helper sees). */
    static boolean[] present(int[] keys) {
        boolean[] p = new boolean[N];
        for (int s = 2; keys != null && s < Math.min(N, keys.length); s++) p[s] = keys[s] != 0;
        return p;
    }

    // ----- Layouts -----

    static List<Spot> spots(int mode, IrRemotes.Remote r) { return spots(mode, present(mode, r)); }

    static List<Spot> spots(int mode, int[] keys) { return spots(mode, present(keys)); }

    static List<Spot> spots(int mode, boolean[] p) {
        List<Spot> out = new ArrayList<>();
        switch (mode) {
            case LgRemotePanel.IR_FAN -> fan(out, p);
            case LgRemotePanel.IR_LIGHT -> {
                top(out, p);
                int n = 0;
                for (int s : MAIN_COLORS) if (p[s]) n++;
                for (int i = 0; i < n; i++) {
                    int row = i / 4, inRow = Math.min(4, n - row * 4);
                    float x = 208 + (i % 4 - (inRow - 1) / 2f) * 40;
                    out.add(circle(IrRemotes.LIGHT_COLORS[i], MAIN_COLORS[i], x, 222 + row * 36, 30));
                }
                links(out, p[COLORS_LINK] ? COLORS_LINK : 0, p[EFFECTS_LINK] ? EFFECTS_LINK : 0);
            }
            case LgRemotePanel.IR_LIGHT_WHEEL -> {
                top(out, p);
                out.add(circle(IrRemotes.MODE_DOWN, WHEEL[0], 146, 230, 36));
                out.add(circle(IrRemotes.MODE, WHEEL[1], 270, 230, 36));
                out.add(circle(IrRemotes.SPEED_DOWN, WHEEL[2], 146, 272, 36));
                out.add(circle(IrRemotes.SPEED_UP, WHEEL[3], 270, 272, 36));
                if (p[SCENES[0]])
                    for (int i = 0; i < SCENES.length; i++) out.add(circle(IrRemotes.scene(i), SCENES[i], 82 + i * 36, 318, 28));
            }
            case LgRemotePanel.IR_LIGHT_COLORS -> {
                int n = 0;
                for (int s : ALL_COLORS) if (p[s]) n++;
                for (int i = 0; i < n; i++) {
                    int row = i / 4, inRow = Math.min(4, n - row * 4);
                    float x = 208 + (i % 4 - (inRow - 1) / 2f) * 48;
                    out.add(circle(IrRemotes.LIGHT_COLORS[i], ALL_COLORS[i], x, 146 + row * 38, 31));
                }
                if (p[MINE_LINK]) out.add(new Spot(MINE_PAGE, MINE_LINK, IrFace.Shape.PILL, rect(208, 344, 176, 34)));
            }
            case LgRemotePanel.IR_LIGHT_EFFECTS -> {
                boolean effects = p[2], speed = p[SPEED_SLOT];
                if (effects)
                    for (int i = 0; i < IrRemotes.EFFECTS.length; i++)
                        out.add(pill(IrRemotes.EFFECTS[i], 2 + i, 128 + (i % 3) * 80, 148 + (i / 3) * 42, 74, 34));
                if (speed) {
                    float y = effects ? 288 : 210;
                    out.add(pill(IrRemotes.SPEED_DOWN, SPEED_SLOT, 122, y, 80, 34));
                    out.add(circle(IrRemotes.PAUSE, SPEED_SLOT + 1, 208, y, 44));
                    out.add(pill(IrRemotes.SPEED_UP, SPEED_SLOT + 2, 294, y, 80, 34));
                }
            }
            case LgRemotePanel.IR_LIGHT_MINE -> {
                for (int i = 0; i < 3; i++) {
                    float x = 148 + i * 60;
                    out.add(circle(IrRemotes.MY_COLORS[i * 2], 2 + i * 2, x, 152, 38));
                    out.add(circle(IrRemotes.MY_COLORS[i * 2 + 1], 3 + i * 2, x, 198, 38));
                }
                for (int i = 0; i < IrRemotes.DIY_COUNT; i++)
                    out.add(pill(IrRemotes.diy(i), 8 + i, 128 + (i % 3) * 80, 272 + (i / 3) * 42, 74, 34));
            }
            default -> { }
        }
        return out;
    }

    /** A light's top row: Dimmer, Power (or Off and On), Brighter. */
    private static void top(List<Spot> out, boolean[] p) {
        boolean dim = p[DIMMER], onOff = p[ON];
        if (onOff) {
            float off = dim ? 170 : 172, on = dim ? 246 : 244;
            if (dim) out.add(circle(IrRemotes.DIMMER, DIMMER, 92, 156, 44));
            out.add(circle(IrRemotes.OFF, POWER, off, 156, 48));
            out.add(circle(IrRemotes.ON, ON, on, 156, 48));
            if (dim) out.add(circle(IrRemotes.BRIGHTER, BRIGHTER, 324, 156, 44));
            return;
        }
        if (dim) out.add(circle(IrRemotes.DIMMER, DIMMER, 116, 156, 44));
        out.add(circle(IrRemotes.POWER, POWER, 208, 156, 50));
        if (dim) out.add(circle(IrRemotes.BRIGHTER, BRIGHTER, 300, 156, 44));
    }

    private static void links(List<Spot> out, int a, int b) {
        if (a != 0 && b != 0) {
            out.add(new Spot(COLORS_PAGE, a, IrFace.Shape.PILL, rect(150, 336, 104, 34)));
            out.add(new Spot(EFFECTS_PAGE, b, IrFace.Shape.PILL, rect(266, 336, 104, 34)));
        } else if (a != 0) {
            out.add(new Spot(COLORS_PAGE, a, IrFace.Shape.PILL, rect(208, 336, 120, 34)));
        } else if (b != 0) {
            out.add(new Spot(EFFECTS_PAGE, b, IrFace.Shape.PILL, rect(208, 336, 120, 34)));
        }
    }

    // ----- The fan -----

    private static final float FAN_BOTTOM = 360, LIGHT_BAND = 72, PILL_ROW = 44, TIMER_BAND = 56, MIN_GAP = 4,
            MAX_GAP = 30;

    /** The fan page: its top row, then the Light row, button rows and Timer chips, spaced evenly below. */
    private static void fan(List<Spot> out, boolean[] p) {
        boolean ceiling = p[8], power = p[2], steps = p[3];
        float topEnd;
        if (ceiling) {
            if (power) out.add(circle(IrRemotes.POWER, 2, 100, 166, 48));
            float[] xs = power ? new float[]{174, 246, 318} : new float[]{136, 208, 280};
            for (int i = 0; i < 3; i++)
                out.add(new Spot(IrRemotes.FAN_SPEEDS[i], 8 + i, IrFace.Shape.KEY, rect(xs[i], 166, 64, 52)));
            topEnd = 212;
        } else {
            if (steps) {
                out.add(circle(IrRemotes.SPEED_DOWN, 3, 112, 184, 46));
                out.add(circle(IrRemotes.SPEED_UP, 4, 304, 184, 46));
            }
            if (power) out.add(circle(IrRemotes.POWER, 2, 208, 184, 52));
            topEnd = power || steps ? 232 : 130;
        }
        List<Integer> pills = pills(p);
        boolean light = p[11] || p[12], timers = p[13];
        int rows = (pills.size() + 2) / 3, bands = (light ? 1 : 0) + rows + (timers ? 1 : 0);
        float total = (light ? LIGHT_BAND : 0) + rows * PILL_ROW + (timers ? TIMER_BAND : 0);
        float gap = bands == 0 ? 0 : Math.max(MIN_GAP, Math.min(MAX_GAP, (FAN_BOTTOM - topEnd - total) / (bands + 1)));
        float y = topEnd + gap;
        if (light) {
            boolean both = p[11] && p[12];
            if (p[11]) out.add(circle(IrRemotes.LIGHT, 11, both ? 170 : 208, y + 26, 52));
            if (p[12]) out.add(circle(IrRemotes.LIGHT_DIM, 12, both ? 246 : 208, y + 26, 52));
            y += LIGHT_BAND + gap;
        }
        for (int row = 0; row < rows; row++) {
            int n = Math.min(3, pills.size() - row * 3);
            for (int i = 0; i < n; i++) {
                int slot = pills.get(row * 3 + i);
                out.add(pill(FAN[slot], slot, 208 + (i - (n - 1) / 2f) * 90, y + 20, 84, 36));
            }
            y += PILL_ROW + gap;
        }
        if (timers)
            for (int i = 0; i < TIMER_SLOTS.length; i++)
                out.add(pill(FAN[TIMER_SLOTS[i]], TIMER_SLOTS[i], 130 + i * 52, y + 40, 46, 32));
    }

    /** The fan's buttons drawn as keys in rows: Slower and Faster (beside a ceiling fan's speeds), Oscillate, Mode, Timer. */
    private static List<Integer> pills(boolean[] p) {
        List<Integer> out = new ArrayList<>();
        if (p[8] && p[3]) { out.add(3); out.add(4); }
        if (p[5]) out.add(5);
        if (p[7]) out.add(7);
        if (p[6]) out.add(6);
        return out;
    }

    /** Whether a fan with these buttons fits its page (the Buttons list refuses a change that doesn't). */
    static boolean fanFits(int mask) {
        if ((mask & IrRemotes.FAN_ALL) == 0) return false;
        IrRemotes.Remote probe = new IrRemotes.Remote("ir:0", "", IrRemotes.Kind.FAN);
        probe.fanButtons = mask;
        boolean[] p = present(LgRemotePanel.IR_FAN, probe);
        boolean ceiling = p[8], light = p[11] || p[12], timers = p[13];
        float topEnd = ceiling ? 212 : p[2] || p[3] ? 232 : 130;
        int rows = (pills(p).size() + 2) / 3, bands = (light ? 1 : 0) + rows + (timers ? 1 : 0);
        float total = (light ? LIGHT_BAND : 0) + rows * PILL_ROW + (timers ? TIMER_BAND : 0);
        return total + (bands + 1) * MIN_GAP <= FAN_BOTTOM - topEnd;
    }

    // ----- Hit tests -----

    static int slotAt(int mode, int[] keys, float x, float y) {
        if (subPage(mode) && keys[LgRemotePanel.NAVIGATE] != 0 && PodSettingsLayout.backAt(x, y))
            return LgRemotePanel.NAVIGATE;
        if (!subPage(mode) && x >= 98 && x <= 318 && y >= 86 && y <= 124) return LgRemotePanel.DEVICE;
        for (Spot s : spots(mode, keys)) {
            RectF r = s.rect();
            boolean hit = s.shape() == IrFace.Shape.CIRCLE
                    ? Math.hypot(x - r.centerX(), y - r.centerY()) <= r.width() / 2 + (r.width() < 34 ? 4 : 6)
                    : x >= r.left - 3 && x <= r.right + 3 && y >= r.top - 3 && y <= r.bottom + 3;
            if (hit) return s.slot();
        }
        return 0;
    }

    // ----- Artwork -----

    static void draw(Canvas c, Paint p, SafeBitmapText f, IrFace.View v, LgRemotePanel.Frame frame) {
        IrRemotes.Remote r = v.remote();
        int mode = frame.keys()[0];
        List<Spot> spots = spots(mode, frame.keys());
        if (subPage(mode) && !v.learning()) {
            f.draw(c, p, f.ellipsize(frame.device(), 230, 13, false), 208, 98, 13, PodUi.SECONDARY, Paint.Align.CENTER, false);
            f.draw(c, p, title(mode), 208, 118, 18, PodUi.TEXT, Paint.Align.CENTER, true);
            IrFace.learnLink(c, p, f, v);
        } else {
            IrFace.header(c, p, f, v, frame.device());
        }
        boolean ceiling = mode == LgRemotePanel.IR_FAN && present(frame.keys())[8];
        for (Spot s : spots) drawSpot(c, p, f, r, s, ceiling, v.last());
        if (mode == LgRemotePanel.IR_FAN) fanCaptions(c, p, f, spots);
        if (mode == LgRemotePanel.IR_LIGHT_WHEEL) {
            f.draw(c, p, "Mode", 208, 235, 14, IrFace.LABEL, Paint.Align.CENTER, true);
            f.draw(c, p, "Speed", 208, 277, 14, IrFace.LABEL, Paint.Align.CENTER, true);
            if (frame.keys()[SCENES[0]] != 0) f.draw(c, p, "Scenes", 208, 350, 12, PodUi.SECONDARY, Paint.Align.CENTER, false);
        }
        if (mode == LgRemotePanel.IR_LIGHT_MINE) {
            String[] names = {"Red", "Green", "Blue"};
            for (int i = 0; i < 3; i++) f.draw(c, p, names[i], 148 + i * 60, 236, 12, PodUi.SECONDARY, Paint.Align.CENTER, false);
        }
        if (mode == LgRemotePanel.IR_LIGHT_EFFECTS && frame.keys()[SPEED_SLOT + 1] != 0) {
            float y = frame.keys()[2] != 0 ? 288 : 210;
            f.draw(c, p, "Pause", 208, y + 39, 12, PodUi.SECONDARY, Paint.Align.CENTER, false);
        }
        // Learning marks: dashed and dimmed until learned, a green dot once learned, the cyan ring while waiting.
        for (Spot s : spots) {
            if (s.key().startsWith("@")) continue;
            boolean waiting = s.key().equals(v.waitingKey()) || (s.key() + IrRemotes.HOLD).equals(v.waitingKey());
            IrFace.mark(c, p, s.button(), r.has(s.key()), v.learning(), waiting);
        }
        IrFace.bottomLine(c, p, f, v, 369, 250);
    }

    private static void drawSpot(Canvas c, Paint p, SafeBitmapText f, IrRemotes.Remote r, Spot s, boolean ceiling, String last) {
        RectF b = s.rect();
        float x = b.centerX(), y = b.centerY();
        String k = s.key();
        if (k.startsWith("@")) {
            if (MINE_PAGE.equals(k)) {
                float w = f.width("My colors", 15, true);
                f.draw(c, p, "My colors", x - 6, y + 5, 15, PodUi.CYAN, Paint.Align.CENTER, true);
                PodKeyArtwork.chevron(c, x - 6 + w / 2 + 9, y, 90, .5f, PodUi.CYAN, 2.4f);
                return;
            }
            String label = COLORS_PAGE.equals(k) ? "Colors" : "Effects";
            PodKeyArtwork.key(c, x, y, b.width(), b.height(), true, false);
            float w = f.width(label, 14, true);
            f.draw(c, p, label, x - 6, y + 5, 14, PodUi.TEXT, Paint.Align.CENTER, true);
            PodKeyArtwork.chevron(c, x - 6 + w / 2 + 9, y, 90, .5f, PodUi.TEXT, 2.4f);
            return;
        }
        int color = colorIndex(k);
        if (color >= 0) {
            swatch(c, p, f, x, y, b.width() / 2, color);
            if (k.equals(last)) ring(c, p, x, y, b.width() / 2 + 4.5f, PodUi.TEXT, 2);
            return;
        }
        if (s.shape() == IrFace.Shape.KEY) {  // A ceiling fan's speed: bars for its level, the name under them
            PodKeyArtwork.key(c, x, y, b.width(), b.height(), 16, true);
            if (k.equals(last)) selected(c, p, b);
            int level = k.equals(IrRemotes.LOW) ? 1 : k.equals(IrRemotes.MED) ? 2 : 3;
            bars(c, p, x, b.top + 22, level);
            f.draw(c, p, IrRemotes.label(r, k), x, b.top + 43, 13.5f, PodUi.TEXT, Paint.Align.CENTER, true);
            return;
        }
        if (s.shape() == IrFace.Shape.PILL) {
            String label = k.startsWith("timer_") ? IrRemotes.FAN_TIMER_NAMES[java.util.Arrays.asList(IrRemotes.FAN_TIMERS).indexOf(k)]
                    : IrRemotes.label(r, k);
            PodKeyArtwork.key(c, x, y, b.width(), b.height(), true, false);
            float z = b.height() <= 32 ? 13.5f : 14;
            while (z > 10 && f.width(label, z, true) > b.width() - 14) z -= .25f;
            f.draw(c, p, label, x, y + z * .36f, z, PodUi.TEXT, Paint.Align.CENTER, true);
            return;
        }
        PodKeyArtwork.key(c, x, y, b.width(), true);
        String label = null;
        switch (k) {
            case IrRemotes.POWER, IrRemotes.OFF -> {
                IrFace.power(c, p, x, y, 0xffe5736e);
                label = IrRemotes.OFF.equals(k) || ceiling ? "Off" : "Power";
            }
            case IrRemotes.ON -> {
                IrFace.power(c, p, x, y, 0xff7fd39a);
                label = "On";
            }
            case IrRemotes.SPEED_DOWN, IrRemotes.MODE_DOWN -> IrFace.plusMinus(c, p, x, y, false, PodKeyArtwork.GLYPH);
            case IrRemotes.SPEED_UP, IrRemotes.MODE -> IrFace.plusMinus(c, p, x, y, true, PodKeyArtwork.GLYPH);
            case IrRemotes.DIMMER -> { IrFace.sun(c, p, x, y, false); label = "Dimmer"; }
            case IrRemotes.BRIGHTER -> { IrFace.sun(c, p, x, y, true); label = "Brighter"; }
            case IrRemotes.LIGHT -> { bulb(c, p, x, y, 0xfff3d27a); label = "Light"; }
            case IrRemotes.LIGHT_DIM -> { IrFace.sun(c, p, x, y, false); label = "Dimmer"; }
            case IrRemotes.PAUSE -> playPause(c, p, x + 1, y, PodKeyArtwork.GLYPH);
            default -> {
                if (k.startsWith("scene")) f.draw(c, p, k.substring(5), x, y + 5, 13, PodKeyArtwork.GLYPH, Paint.Align.CENTER, true);
                else if (k.endsWith("_up") || k.endsWith("_down")) arrow(c, p, x, y, k.endsWith("_up"), myColor(k));
            }
        }
        // Fan and light top rows have their names under them (a tower fan's Slower and Faster too).
        if (r.kind == IrRemotes.Kind.FAN && (k.equals(IrRemotes.SPEED_DOWN) || k.equals(IrRemotes.SPEED_UP)))
            label = k.equals(IrRemotes.SPEED_DOWN) ? "Slower" : "Faster";
        if (label != null) {
            float below = b.width() >= 50 ? 42 : 39;
            f.draw(c, p, label, x, y + below, 12.5f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        }
    }

    /** The Timer caption over a ceiling fan's chips. */
    private static void fanCaptions(Canvas c, Paint p, SafeBitmapText f, List<Spot> spots) {
        for (Spot s : spots) {
            if (s.slot() != TIMER_SLOTS[0]) continue;
            float y = s.rect().top - 12;
            clock(c, p, 183, y - 5, 5.5f, PodUi.SECONDARY);
            f.draw(c, p, "Timer", 192, y, 12.5f, PodUi.SECONDARY, Paint.Align.LEFT, false);
        }
    }

    static int colorIndex(String key) {
        for (int i = 0; i < IrRemotes.LIGHT_COLORS.length; i++) if (IrRemotes.LIGHT_COLORS[i].equals(key)) return i;
        return -1;
    }

    private static int myColor(String key) {
        return key.startsWith("red") ? 0xffff5a52 : key.startsWith("green") ? 0xff3ad37a : 0xff4f86ff;
    }

    private static Spot circle(String key, int slot, float cx, float cy, float size) {
        return new Spot(key, slot, IrFace.Shape.CIRCLE, rect(cx, cy, size, size));
    }

    private static Spot pill(String key, int slot, float cx, float cy, float w, float h) {
        return new Spot(key, slot, IrFace.Shape.PILL, rect(cx, cy, w, h));
    }

    private static RectF rect(float cx, float cy, float w, float h) {
        return new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
    }

    // ----- Glyphs -----

    /** A color button: the color with a soft top light, its letter for R, G, B and W. */
    private static void swatch(Canvas c, Paint p, SafeBitmapText f, float x, float y, float r, int index) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xff05090c);
        c.drawCircle(x, y + 2, r + 1, p);
        p.setColor(IrRemotes.COLOR_SWATCHES[index]);
        c.drawCircle(x, y, r, p);
        p.setShader(new android.graphics.LinearGradient(0, y - r, 0, y + r, new int[]{0x38ffffff, 0x00ffffff, 0x2e000000},
                new float[]{0, .5f, 1}, android.graphics.Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, p);
        p.setShader(null);
        stroke(p, 1, 0x59ffffff);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.FILL);
        if (index < 4) {
            String letter = new String[]{"R", "G", "B", "W"}[index];
            f.draw(c, p, letter, x, y + 5, 14, index == 3 ? 0xff0b0e12 : 0xffffffff, Paint.Align.CENTER, true);
        }
    }

    private static void ring(Canvas c, Paint p, float x, float y, float r, int color, float width) {
        stroke(p, width, color);
        c.drawCircle(x, y, r, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** The speed last sent: a blue tint and edge, like a selected choice. */
    private static void selected(Canvas c, Paint p, RectF b) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x384678c8);
        c.drawRoundRect(b, 16, 16, p);
        stroke(p, 2, PodUi.SELECTED_FOCUS);
        c.drawRoundRect(b.left + 1, b.top + 1, b.right - 1, b.bottom - 1, 15, 15, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** One, two or three filled bars for Low, Med and High. */
    private static void bars(Canvas c, Paint p, float x, float bottom, int level) {
        float[] heights = {5, 9, 13};
        for (int i = 0; i < 3; i++) {
            float l = x - 11.5f + i * 8.5f;
            if (level > i) {
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(PodUi.TEXT);
                c.drawRoundRect(l, bottom - heights[i], l + 5.5f, bottom, 1.5f, 1.5f, p);
            } else {
                stroke(p, 1.2f, 0xff5a6872);
                c.drawRoundRect(l, bottom - heights[i], l + 5.5f, bottom, 1.5f, 1.5f, p);
            }
        }
        p.setStyle(Paint.Style.FILL);
    }

    private static void bulb(Canvas c, Paint p, float x, float y, int color) {
        stroke(p, 2.2f, color);
        float r = 8.5f;
        android.graphics.Path path = new android.graphics.Path();
        path.addArc(new RectF(x - r, y - 4 - r, x + r, y - 4 + r), 140, 260);
        c.drawPath(path, p);
        c.drawLine(x - 4.5f, y + 6.5f, x + 4.5f, y + 6.5f, p);
        c.drawLine(x - 3.5f, y + 10, x + 3.5f, y + 10, p);
        c.drawLine(x - 4.5f, y + 2.3f, x - 4.5f, y + 6.5f, p);
        c.drawLine(x + 4.5f, y + 2.3f, x + 4.5f, y + 6.5f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void clock(Canvas c, Paint p, float x, float y, float r, int color) {
        stroke(p, 1.6f, color);
        c.drawCircle(x, y, r, p);
        c.drawLine(x, y, x, y - r * .6f, p);
        c.drawLine(x, y, x + r * .45f, y, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void playPause(Canvas c, Paint p, float x, float y, int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        android.graphics.Path t = new android.graphics.Path();
        t.moveTo(x - 9, y - 7);
        t.lineTo(x - 1, y);
        t.lineTo(x - 9, y + 7);
        t.close();
        c.drawPath(t, p);
        c.drawRoundRect(x + 1.5f, y - 7, x + 4.5f, y + 7, 1, 1, p);
        c.drawRoundRect(x + 6.5f, y - 7, x + 9.5f, y + 7, 1, 1, p);
    }

    private static void arrow(Canvas c, Paint p, float x, float y, boolean up, int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        int saved = c.save();
        c.translate(x, y);
        if (!up) c.rotate(180);
        android.graphics.Path a = new android.graphics.Path();
        a.moveTo(-7.5f, -.5f);
        a.lineTo(0, -9);
        a.lineTo(7.5f, -.5f);
        a.lineTo(2.6f, -.5f);
        a.lineTo(2.6f, 8);
        a.lineTo(-2.6f, 8);
        a.lineTo(-2.6f, -.5f);
        a.close();
        c.drawPath(a, p);
        c.restoreToCount(saved);
    }

    private static void stroke(Paint p, float w, int color) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(w);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
    }
}
