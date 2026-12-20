package app.inairos.toolkit;

import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import java.util.ArrayList;
import java.util.List;

/**
 * Canvas artwork and hit tests for IR remotes on the 416 px round Pod page: the device dropdown with its Learn link (or
 * the learning instruction box), the AC, Light, Fan, Custom and IR Media faces, and the learning marks (dashed: not
 * learned yet; green dot: learned; cyan ring: waiting for the real remote). TV-style IR remotes use RemoteFace's TV
 * Remote and Navigate faces and the 123 keypad, with these marks. Hit tests use only the face's geometry, so the helper
 * can run them.
 */
final class IrFace {
    private IrFace() {}

    static final int LABEL = 0xffccdae3, LABEL_DIM = 0xffa8bccb, LABEL_OFF = 0xff69747c, NAME = 0xffe2edf3;
    static final int CHEVRON = 0xff78deef, DASH = 0xe69db2c2, DIM = 0x99070b0f, RING = PodUi.CYAN;
    // The centered learning control stays clear of Power, Source and the device picker.
    static boolean linkAt(float x, float y) {
        return x >= 158 && x < 258 && y >= 46 && y < 83;
    }
    // App-side actions that aren't learnable buttons.
    static final String AC_MINUS = "@ac-", AC_PLUS = "@ac+", AC_MODE = "@acmode", AC_FAN = "@acfan", AC_PANEL = "@acpanel",
            AC_MORE = "@acmore";

    /**
     * What one IR page shows. Keys are IrRemotes button keys. An AC also has its setting (ac) and a line for its display
     * (acNote, in acNoteColor; empty for none).
     */
    record View(IrRemotes.Remote remote, boolean learning, String waitingKey, String line1, String line2, int color1,
            int color2, String link, String acMode, int acTemp, String note, String caption, AcCodes.State ac,
            String acNote, int acNoteColor, String last, int hub) {
        View(IrRemotes.Remote remote, boolean learning, String waitingKey, String line1, String line2, int color1,
                int color2, String link, String acMode, int acTemp, String note, String caption, AcCodes.State ac,
                String acNote, int acNoteColor) {
            this(remote, learning, waitingKey, line1, line2, color1, color2, link, acMode, acTemp, note, caption, ac,
                    acNote, acNoteColor, "", HUB_NONE);
        }
        View(IrRemotes.Remote remote, boolean learning, String waitingKey, String line1, String line2, int color1,
                int color2, String link, String acMode, int acTemp, String note, String caption) {
            this(remote, learning, waitingKey, line1, line2, color1, color2, link, acMode, acTemp, note, caption, null, "", 0);
        }
        /** The same, with the fan speed or light color sent last (shown selected). */
        View withLast(String key) {
            return new View(remote, learning, waitingKey, line1, line2, color1, color2, link, acMode, acTemp, note, caption,
                    ac, acNote, acNoteColor, key == null ? "" : key, hub);
        }
        /** The same, with the hub link shown on the page (HUB_NONE: the remote doesn't send through the hub). */
        View withHub(int hubLink) {
            return new View(remote, learning, waitingKey, line1, line2, color1, color2, link, acMode, acTemp, note, caption,
                    ac, acNote, acNoteColor, last, hubLink);
        }
    }

    /** The hub link a page shows for a remote that sends through the IR hub; HUB_NONE for any other remote. */
    static final int HUB_NONE = -1, HUB_DISCONNECTED = 0, HUB_CONNECTING = 1, HUB_CONNECTED = 2;

    /** The hub's line in words. */
    static String hubLine(int hub) {
        return switch (hub) {
            case HUB_CONNECTED -> "IR hub connected";
            case HUB_CONNECTING -> "IR hub connecting…";
            case HUB_DISCONNECTED -> "IR hub not connected";
            default -> "";
        };
    }

    /** The dot before the hub's line: green connected, amber connecting, grey not connected. */
    static int hubDot(int hub) {
        return hub == HUB_CONNECTED ? PodUi.SUCCESS : hub == HUB_CONNECTING ? PodUi.WARNING : 0xff6b7680;
    }

    /**
     * The hub's line centred on {@code x} with its coloured dot before it, the text shrunk (down to 10) or shortened to
     * fit {@code max} with the dot.
     */
    static void hubStatus(Canvas c, Paint p, SafeBitmapText f, int hub, float x, float y, float size, int color, float max) {
        String s = hubLine(hub);
        if (s.isEmpty()) return;
        float dot = 3.5f, gap = 6f, room = max - dot * 2 - gap, z = size;
        while (z > 10 && f.width(s, z, false) > room) z -= .25f;
        s = f.ellipsize(s, room, z, false);
        float left = x - (dot * 2 + gap + f.width(s, z, false)) / 2;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(hubDot(hub));
        c.drawCircle(left + dot, y - z * .36f, dot, p);
        f.draw(c, p, s, left + dot * 2 + gap, y, z, color, Paint.Align.LEFT, false);
    }

    /**
     * A face or panel page's bottom line: the blaster's note (amber), else the hub's line while it isn't connected, else
     * the remote's caption, else the hub's line when connected.
     */
    static void bottomLine(Canvas c, Paint p, SafeBitmapText f, View v, float y, float max) {
        int hub = v.hub();
        if (!v.note().isEmpty()) fit(c, p, f, v.note(), 208, y, 12, PodUi.WARNING, false, max);
        else if (hub == HUB_CONNECTING || hub == HUB_DISCONNECTED || hub == HUB_CONNECTED && v.caption().isEmpty())
            hubStatus(c, p, f, hub, 208, y, 12, LABEL_DIM, max);
        else if (!v.caption().isEmpty()) fit(c, p, f, v.caption(), 208, y, 12, LABEL_DIM, false, max);
    }

    /** KEY: a rounded square key (a ceiling fan's speeds). */
    enum Shape { CIRCLE, PILL, TOP, BOTTOM, KEY }

    /** One learnable control: its key, shape and bounds. */
    record Button(String key, Shape shape, RectF rect) {}

    // ----- The AC: its main page and More -----

    /** Main page slots. Extras 7..9 and More 10 fill the bottom two rows in that order, as far as they're bound. */
    static final int AC_DOWN = 2, AC_UP = 3, AC_POWER = 4, AC_MODE_SLOT = 5, AC_FAN_SLOT = 6, AC_EXTRA = 7, AC_MORE_SLOT = 10,
            AC_PANEL_SLOT = 11;
    /** More page slots: its buttons 2..7 (two columns). */
    static final int AC_MORE_FIRST = 2, AC_MORE_LAST = 7;
    static final float AC_PANEL_L = 92, AC_PANEL_T = 130, AC_PANEL_R = 324, AC_PANEL_B = 202, AC_ROW_A = 250,
            AC_ROW_B = 315, AC_ROW_C = 356, MORE_TOP = 176, MORE_PITCH = 50;

    /** The extras on the main page: the AC's own buttons among Swing, Sleep and Turbo. */
    static List<String> acMain(IrRemotes.Remote r) {
        List<String> out = new ArrayList<>();
        for (String k : r.acExtras()) if (java.util.Arrays.asList(IrRemotes.AC_EXTRAS).indexOf(k) < IrRemotes.AC_MAIN_EXTRAS) out.add(k);
        return out;
    }

    /** The More page's buttons. */
    static List<String> acMore(IrRemotes.Remote r) {
        List<String> out = new ArrayList<>(r.acExtras());
        out.removeAll(acMain(r));
        return out;
    }

    /** Whether the main page has More: more buttons than fit on the main page. */
    static boolean acHasMore(IrRemotes.Remote r) { return !acMore(r).isEmpty(); }

    /** The bound bottom-row slots (extras, then More), in page order. */
    private static List<Integer> acItems(int[] keys) {
        List<Integer> out = new ArrayList<>();
        for (int s = AC_EXTRA; s <= AC_MORE_SLOT; s++) if (keys != null && keys[s] != 0) out.add(s);
        return out;
    }

    /** Where an item sits: the first beside Mode and Fan speed, the rest centred in the row below. */
    private static RectF acItemRect(int index, int count) {
        if (index == 0) return rect(308, AC_ROW_B, 90, 34);
        int row = count - 1;
        float x = 208 + (index - 1 - (row - 1) / 2f) * 82;
        return rect(x, AC_ROW_C, 76, 30);
    }

    private static RectF moreRect(int index) {
        return rect(index % 2 == 0 ? 148 : 268, MORE_TOP + (index / 2) * MORE_PITCH, 112, 40);
    }

    private static RectF rect(float cx, float cy, float w, float h) {
        return new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
    }

    private static boolean inside(RectF r, float x, float y, float grow) {
        return x >= r.left - grow && x <= r.right + grow && y >= r.top - grow && y <= r.bottom + grow;
    }

    static int acSlotAt(int[] keys, float x, float y) {
        if (near(x, y, 116, AC_ROW_A, 30)) return AC_DOWN;
        if (near(x, y, 300, AC_ROW_A, 30)) return AC_UP;
        if (near(x, y, 208, AC_ROW_A, 32)) return AC_POWER;
        if (inside(rect(108, AC_ROW_B, 90, 34), x, y, 4)) return AC_MODE_SLOT;
        if (inside(rect(208, AC_ROW_B, 90, 34), x, y, 4)) return AC_FAN_SLOT;
        List<Integer> items = acItems(keys);
        for (int i = 0; i < items.size(); i++) if (inside(acItemRect(i, items.size()), x, y, 3)) return items.get(i);
        if (x >= AC_PANEL_L && x <= AC_PANEL_R && y >= AC_PANEL_T && y <= AC_PANEL_B) return AC_PANEL_SLOT;
        return 0;
    }

    static int acMoreSlotAt(int[] keys, float x, float y) {
        // Back to the AC's main page (the Pod's back chevron, top left).
        if (keys != null && keys[LgRemotePanel.NAVIGATE] != 0 && PodSettingsLayout.backAt(x, y)) return LgRemotePanel.NAVIGATE;
        int n = 0;
        for (int s = AC_MORE_FIRST; s <= AC_MORE_LAST; s++) {
            if (keys == null || keys[s] == 0) continue;
            if (inside(moreRect(n), x, y, 4)) return s;
            n++;
        }
        return 0;
    }

    static int mode(IrRemotes.Kind kind) {
        return switch (kind) {
            case AC -> LgRemotePanel.IR_AC;
            case LIGHT -> LgRemotePanel.IR_LIGHT;
            case FAN -> LgRemotePanel.IR_FAN;
            case CUSTOM -> LgRemotePanel.IR_CUSTOM;
            default -> LgRemotePanel.CONTROLS;
        };
    }

    // ----- Slots (shared by the app's binding and the helper's hit test) -----

    /** The key or action a face's slot stands for, or null. */
    static String key(int mode, int slot) {
        List<Button> list = layout(mode);
        int i = slot - 2;
        return i >= 0 && i < list.size() ? list.get(i).key() : null;
    }

    /** Learnable buttons of a face in slot order (from slot 2). */
    static List<Button> layout(int mode) {
        List<Button> b = new ArrayList<>();
        switch (mode) {
            case LgRemotePanel.IR_CUSTOM -> {
                for (int i = 0; i < IrRemotes.CUSTOM_BUTTONS; i++)
                    b.add(pill(IrRemotes.custom(i), 126 + (i % 3) * 82, 158 + (i / 3) * 42, 76, 34));
            }
            case LgRemotePanel.IR_MEDIA -> {
                b.add(circle(IrRemotes.PLAY, MediaWidgetLayout.CENTER_X, MediaWidgetLayout.CENTER_Y, 88));
                b.add(circle(IrRemotes.PREVIOUS, MediaWidgetLayout.TRACK_LEFT, MediaWidgetLayout.TRACK_Y, 46));
                b.add(circle(IrRemotes.NEXT, MediaWidgetLayout.TRACK_RIGHT, MediaWidgetLayout.TRACK_Y, 46));
                b.add(circle(IrRemotes.REWIND, MediaWidgetLayout.SIDE_LEFT, MediaWidgetLayout.SEEK_Y, 50));
                b.add(circle(IrRemotes.FORWARD, MediaWidgetLayout.SIDE_RIGHT, MediaWidgetLayout.SEEK_Y, 50));
                b.add(circle(IrRemotes.STOP, STOP_X, STOP_Y, 44));
            }
            default -> { }
        }
        return b;
    }

    static final float STOP_X = 208, STOP_Y = 328, REMOTE_X = 90, REMOTE_Y = 325;

    /** The slot at (x, y) on an IR face (Learn/Done is tested before this). The AC's layout follows its bound keys. */
    static int slotAt(int[] keys, float x, float y) {
        int mode = keys[0];
        if (IrPanels.handles(mode)) return IrPanels.slotAt(mode, keys, x, y);
        if (mode == LgRemotePanel.IR_AC_MORE && keys[LgRemotePanel.NAVIGATE] != 0 && PodSettingsLayout.backAt(x, y))
            return LgRemotePanel.NAVIGATE;
        if (x >= 98 && x <= 318 && y >= 86 && y <= 124) return LgRemotePanel.DEVICE;
        if (mode == LgRemotePanel.IR_AC) return acSlotAt(keys, x, y);
        if (mode == LgRemotePanel.IR_AC_MORE) return acMoreSlotAt(keys, x, y);
        if (mode == LgRemotePanel.IR_MEDIA) {
            if (Math.abs(y - REMOTE_Y) <= 29 && x >= REMOTE_X - 38 && x <= REMOTE_X + 38) return LgRemotePanel.NAVIGATE;
            if (near(x, y, STOP_X, STOP_Y, 28)) return 7;
            int action = MediaWidgetLayout.actionAt(x, y, 0L);
            return action >= 1 && action <= 5 ? action + 1 : 0;
        }
        List<Button> list = layout(mode);
        for (int i = 0; i < list.size(); i++) {
            Button b = list.get(i);
            RectF r = b.rect();
            boolean hit = b.shape() == Shape.CIRCLE ? near(x, y, r.centerX(), r.centerY(), r.width() / 2 + 6)
                    : x >= r.left - 3 && x <= r.right + 3 && y >= r.top - 3 && y <= r.bottom + 3;
            if (hit) return 2 + i;
        }
        return 0;
    }

    private static Button circle(String key, float cx, float cy, float size) {
        return new Button(key, Shape.CIRCLE, new RectF(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2));
    }

    private static Button pill(String key, float cx, float cy, float w, float h) {
        return new Button(key, Shape.PILL, new RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2));
    }

    private static boolean near(float x, float y, float cx, float cy, float r) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= r * r;
    }

    // ----- TV-style IR remotes on RemoteFace's pages and the 123 keypad -----

    /** The TV Remote, Navigate and keypad buttons an IR remote can learn, with their slot. */
    static List<Button> tvLayout(int mode) {
        List<Button> b = new ArrayList<>();
        if (mode == LgRemotePanel.CONTROLS) {
            b.add(circle(IrRemotes.POWER, 308, 158, 48));
            b.add(circle(IrRemotes.INPUT, 108, 158, 48));
            b.add(new Button(IrRemotes.VOL_UP, Shape.TOP, new RectF(75, 212, 141, 272)));
            b.add(new Button(IrRemotes.VOL_DOWN, Shape.BOTTOM, new RectF(75, 300, 141, 360)));
            b.add(new Button(IrRemotes.CH_UP, Shape.TOP, new RectF(275, 212, 341, 266)));
            b.add(new Button(IrRemotes.CH_DOWN, Shape.BOTTOM, new RectF(275, 306, 341, 360)));
            b.add(circle(IrRemotes.MUTE, 208, 329, 48));
        } else if (mode == LgRemotePanel.NAV) {
            float arrow = 32, reach = (PodKeyArtwork.PAD_RADIUS + PodKeyArtwork.PAD_WELL) / 2f + 1f;
            b.add(circle(IrRemotes.UP, PodKeyArtwork.PAD_X, PodKeyArtwork.PAD_Y - reach, arrow));
            b.add(circle(IrRemotes.LEFT, PodKeyArtwork.PAD_X - reach, PodKeyArtwork.PAD_Y, arrow));
            b.add(circle(IrRemotes.OK, PodKeyArtwork.PAD_X, PodKeyArtwork.PAD_Y, 2 * PodKeyArtwork.PAD_SELECT));
            b.add(circle(IrRemotes.RIGHT, PodKeyArtwork.PAD_X + reach, PodKeyArtwork.PAD_Y, arrow));
            b.add(circle(IrRemotes.DOWN, PodKeyArtwork.PAD_X, PodKeyArtwork.PAD_Y + reach, arrow));
            b.add(circle(IrRemotes.BACK, 76, 163, 46));
            b.add(circle(IrRemotes.HOME, 340, 163, 46));
            b.add(circle(IrRemotes.MENU, 340, 323, 46));
        } else if (mode == LgRemotePanel.NAME_ENTRY) {
            for (int i = 0; i < 11; i++) {
                float x = 208 + (i % 3 - 1) * TvDevicePickerFace.KEY_W, y = TvDevicePickerFace.KEY_TOP
                        + TvDevicePickerFace.KEY_H * (i / 3 + .5f);
                String key = i < 9 ? IrRemotes.digit(i + 1) : i == 9 ? IrRemotes.DASH : IrRemotes.digit(0);
                b.add(pill(key, x, y, 70, 35));
            }
        }
        return b;
    }

    /** The slot a TV-style button is bound to. */
    static int tvSlot(int mode, String key) {
        if (mode == LgRemotePanel.CONTROLS) {
            return switch (key) {
                case IrRemotes.POWER -> LgRemotePanel.POWER;
                case IrRemotes.INPUT -> LgRemotePanel.INPUT;
                case IrRemotes.VOL_UP -> LgRemotePanel.VOL_UP;
                case IrRemotes.VOL_DOWN -> LgRemotePanel.VOL_DOWN;
                case IrRemotes.CH_UP -> LgRemotePanel.CHANNEL_UP;
                case IrRemotes.CH_DOWN -> LgRemotePanel.CHANNEL_DOWN;
                case IrRemotes.MUTE -> LgRemotePanel.MUTE;
                default -> 0;
            };
        }
        if (mode == LgRemotePanel.NAV) {
            return switch (key) {
                case IrRemotes.UP -> 2;
                case IrRemotes.LEFT -> 3;
                case IrRemotes.OK -> 4;
                case IrRemotes.RIGHT -> 5;
                case IrRemotes.DOWN -> 6;
                case IrRemotes.BACK -> 7;
                case IrRemotes.HOME -> 8;
                case IrRemotes.MENU -> LgRemotePanel.MENU;
                default -> 0;
            };
        }
        if (mode == LgRemotePanel.NAME_ENTRY) {
            if (IrRemotes.DASH.equals(key)) return 10;
            if (key.startsWith("digit")) {
                int d = key.charAt(5) - '0';
                return d == 0 ? 11 : d;
            }
        }
        return 0;
    }

    /** The marks on a TV-style IR page while learning (normal use leaves unlearned buttons drawn off). */
    static void tvMarks(Canvas c, Paint p, LgRemotePanel.Frame frame) {
        View v = frame.ir();
        if (v == null || !v.learning() || v.remote() == null) return;
        List<String> allowed = IrRemotes.buttons(v.remote().kind);
        for (Button b : tvLayout(frame.keys()[0])) {
            if (!allowed.contains(b.key())) continue;
            mark(c, p, b, v.remote().has(b.key()), true, b.key().equals(v.waitingKey())
                    || (b.key() + IrRemotes.HOLD).equals(v.waitingKey()));
        }
    }

    // ----- Header -----

    private static final Path PATH = new Path();

    static void learnLink(Canvas c, Paint p, SafeBitmapText f, View v) {
        if (v.link().isEmpty()) return;
        PodKeyArtwork.key(c, 208, 65, 84, 28, true, false);
        f.draw(c, p, v.link(), 208, 69.6f, 13, PodUi.CYAN, Paint.Align.CENTER, true);
    }

    static void header(Canvas c, Paint p, SafeBitmapText f, View v, String name) {
        learnLink(c, p, f, v);
        if (!v.learning()) {
            picker(c, p, 208, 104, 218, 36, false);
            f.draw(c, p, f.ellipsize(name, 172, 16, false), 199, 110, 16, NAME, Paint.Align.CENTER, false);
            chevron(c, p, 298, 104);
            return;
        }
        fit(c, p, f, v.line1(), 208, 99, 13.5f, v.color1(), true, 252);
        fit(c, p, f, v.line2(), 208, 116, 12f, v.color2(), false, 252);
    }

    private static void fit(Canvas c, Paint p, SafeBitmapText f, String s, float x, float y, float size, int color,
            boolean bold, float max) {
        if (s == null || s.isEmpty()) return;
        float z = size;
        while (z > 10 && f.width(s, z, bold) > max) z -= .25f;
        f.draw(c, p, f.ellipsize(s, max, z, bold), x, y, z, color, Paint.Align.CENTER, bold);
    }

    private static final Shader PICKER = new LinearGradient(0, -25, 0, 25, 0xff182129, 0xff151d24, Shader.TileMode.CLAMP);

    static void picker(Canvas c, Paint p, float cx, float cy, float w, float h, boolean learning) {
        int saved = c.save();
        c.translate(cx, cy);
        float l = -w / 2, t = -h / 2, r = w / 2, b = h / 2, radius = h / 2;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xff05090c);
        c.drawRoundRect(l, t + 2, r, b + 2, radius, radius, p);
        p.setColor(0xffffffff);
        p.setShader(PICKER);
        c.drawRoundRect(l, t, r, b, radius, radius, p);
        p.setShader(null);
        stroke(p, learning ? 1.5f : 1.05f, learning ? 0xcc65e6ff : 0xff35434f);
        c.drawRoundRect(l + .5f, t + .5f, r - .5f, b - .5f, radius - .5f, radius - .5f, p);
        p.setStyle(Paint.Style.FILL);
        c.restoreToCount(saved);
    }

    private static void chevron(Canvas c, Paint p, float x, float y) {
        int saved = c.save();
        c.translate(x, y);
        c.rotate(180);
        c.scale(.58f, .58f);
        stroke(p, 2.6f, CHEVRON);
        PATH.reset();
        PATH.moveTo(-6, 3);
        PATH.lineTo(0, -3);
        PATH.lineTo(6, 3);
        c.drawPath(PATH, p);
        p.setStyle(Paint.Style.FILL);
        c.restoreToCount(saved);
    }

    // ----- Learning marks -----

    private static Path shape(Button b, float grow) {
        RectF r = new RectF(b.rect().left - grow, b.rect().top - grow, b.rect().right + grow, b.rect().bottom + grow);
        Path path = new Path();
        float round = Math.min(r.width(), r.height()) / 2, square = 4 + grow;
        switch (b.shape()) {
            case CIRCLE -> path.addCircle(r.centerX(), r.centerY(), r.width() / 2, Path.Direction.CW);
            case PILL -> path.addRoundRect(r, r.height() / 2, r.height() / 2, Path.Direction.CW);
            case TOP -> path.addRoundRect(r, new float[]{round, round, round, round, square, square, square, square},
                    Path.Direction.CW);
            case BOTTOM -> path.addRoundRect(r, new float[]{square, square, square, square, round, round, round, round},
                    Path.Direction.CW);
            case KEY -> path.addRoundRect(r, 16 + grow, 16 + grow, Path.Direction.CW);
        }
        return path;
    }

    /** Green dot (learned), dashed outline and dimmed face (not learned), or the cyan ring (waiting). */
    static void mark(Canvas c, Paint p, Button b, boolean learned, boolean learning, boolean waiting) {
        RectF r = b.rect();
        if (waiting) {
            stroke(p, 2.4f, RING);
            c.drawPath(shape(b, b.shape() == Shape.CIRCLE ? 3.5f : 3f), p);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        if (learned) {
            if (!learning) return;
            float dx, dy;
            if (b.shape() == Shape.CIRCLE) {
                float rad = r.width() / 2;
                dx = r.centerX() + rad * .72f;
                dy = r.centerY() - rad * .72f;
            } else if (b.shape() == Shape.BOTTOM) {
                dx = r.right - 9;
                dy = r.bottom - 12;
            } else {
                dx = r.right - Math.min(r.height(), r.width()) * .3f;
                dy = r.top + Math.min(r.height(), r.width()) * .16f + (b.shape() == Shape.TOP ? 6 : 0);
            }
            dot(c, p, dx, dy);
            return;
        }
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(DIM);
        c.drawPath(shape(b, 0), p);
        if (!learning) return;
        stroke(p, 1.5f, DASH);
        p.setPathEffect(new DashPathEffect(new float[]{4.5f, 4f}, 0));
        c.drawPath(shape(b, b.shape() == Shape.CIRCLE ? 3.5f : -.75f), p);
        p.setPathEffect(null);
        p.setStyle(Paint.Style.FILL);
    }

    static void dot(Canvas c, Paint p, float x, float y) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xff0b1014);
        c.drawCircle(x, y, 6.2f, p);
        p.setColor(PodUi.SUCCESS);
        c.drawCircle(x, y, 4.2f, p);
    }

    // ----- AC, Light, Fan, Custom and Media faces -----

    static void draw(Canvas c, Paint p, SafeBitmapText f, LgRemotePanel.Frame frame) {
        View v = frame.ir();
        if (v == null || v.remote() == null) return;
        int mode = frame.keys()[0];
        if (IrPanels.handles(mode)) {
            IrPanels.draw(c, p, f, v, frame);
            return;
        }
        header(c, p, f, v, frame.device());
        switch (mode) {
            case LgRemotePanel.IR_AC -> {
                ac(c, p, f, v, frame.keys());
                return;
            }
            case LgRemotePanel.IR_AC_MORE -> {
                acMorePage(c, p, f, v, frame.keys());
                return;
            }
            case LgRemotePanel.IR_CUSTOM -> custom(c, p, f, v);
            case LgRemotePanel.IR_MEDIA -> media(c, p, f, v);
            default -> { }
        }
        List<String> allowed = IrRemotes.buttons(v.remote().kind);
        for (Button b : layout(mode)) {
            if (!allowed.contains(b.key())) continue;
            boolean waiting = b.key().equals(v.waitingKey()) || (b.key() + IrRemotes.HOLD).equals(v.waitingKey());
            mark(c, p, b, v.remote().has(b.key()), v.learning(), waiting);
        }
        if (mode == LgRemotePanel.IR_MEDIA) return;
        bottomLine(c, p, f, v, 369, 250);
    }

    // ----- The AC -----

    private static final int PANEL_FILL = 0xff070d11, PANEL_EDGE = 0xff2a3842, FAINT = 0xff46525c, OFF_TEXT = 0xff7d8a94,
            FAN_LABEL = 0xff6f7c86;

    /** The display (mode, temperature, fan speed), Temp down, Power, Temp up, Mode, Fan speed, and the AC's own buttons. */
    private static void ac(Canvas c, Paint p, SafeBitmapText f, View v, int[] keys) {
        IrRemotes.Remote r = v.remote();
        AcCodes.State s = v.ac() != null ? v.ac() : AcCodes.defaults(r.fahrenheit);
        String key = IrRemotes.ac(s.mode(), s.temp(), s.shownFan());
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(PANEL_FILL);
        c.drawRoundRect(AC_PANEL_L, AC_PANEL_T, AC_PANEL_R, AC_PANEL_B, 20, 20, p);
        stroke(p, 1f, PANEL_EDGE);
        c.drawRoundRect(AC_PANEL_L + .5f, AC_PANEL_T + .5f, AC_PANEL_R - .5f, AC_PANEL_B - .5f, 19.5f, 19.5f, p);
        p.setStyle(Paint.Style.FILL);
        String note = v.acNote();
        int noteColor = v.acNoteColor() == 0 ? PodUi.SECONDARY : v.acNoteColor();
        if (note.isEmpty() && !v.learning() && !r.has(key)) {
            note = IrSession.settingName(s) + " isn’t learned yet";
            noteColor = PodUi.WARNING;
        }
        if (!note.isEmpty()) fit(c, p, f, note, 208, 148, 11.5f, noteColor, false, 200);
        else modeStrip(c, p, f, r.acModeList(), s.mode());
        modeIcon(c, p, f, s.mode(), 142, 178, 12, PodUi.TEXT);
        if (AcCodes.FAN.equals(s.mode())) f.draw(c, p, "– –", 208, 190, 28, OFF_TEXT, Paint.Align.CENTER, true);
        else f.draw(c, p, s.temp() + "°", 213, 191, 36, PodUi.TEXT, Paint.Align.CENTER, true);
        fanBars(c, p, 274, 182, s.shownFan());
        String fan = AcCodes.fanName(s.shownFan()).toUpperCase(java.util.Locale.ROOT);
        float fw = f.width("FAN ", 9.5f, true), vw = f.width(fan, 9.5f, true), fx = 274 - (fw + vw) / 2;
        f.draw(c, p, "FAN ", fx, 197, 9.5f, FAN_LABEL, Paint.Align.LEFT, true);
        f.draw(c, p, fan, fx + fw, 197, 9.5f, PodUi.TEXT, Paint.Align.LEFT, true);
        if (v.learning()) {
            RectF panel = new RectF(AC_PANEL_L - 3, AC_PANEL_T - 3, AC_PANEL_R + 3, AC_PANEL_B + 3);
            if (key.equals(v.waitingKey())) {
                stroke(p, 2.4f, RING);
                c.drawRoundRect(panel, 22, 22, p);
            } else if (r.has(key)) {
                dot(c, p, AC_PANEL_R - 10, AC_PANEL_T + 10);
            } else {
                stroke(p, 1.5f, DASH);
                p.setPathEffect(new DashPathEffect(new float[]{4.5f, 4f}, 0));
                c.drawRoundRect(panel, 22, 22, p);
                p.setPathEffect(null);
            }
            p.setStyle(Paint.Style.FILL);
        }
        // Temp down, Power, Temp up.
        boolean temp = !AcCodes.FAN.equals(s.mode());
        int glyph = temp ? PodKeyArtwork.GLYPH : PodKeyArtwork.GLYPH_OFF;
        PodKeyArtwork.key(c, 116, AC_ROW_A, 46, temp);
        PodKeyArtwork.key(c, 300, AC_ROW_A, 46, temp);
        PodKeyArtwork.chevron(c, 116, AC_ROW_A + 1, 180, .95f, glyph, 2.6f);
        PodKeyArtwork.chevron(c, 300, AC_ROW_A - 1, 0, .95f, glyph, 2.6f);
        f.draw(c, p, "Temp", 116, 289, 12, LABEL_DIM, Paint.Align.CENTER, false);
        f.draw(c, p, "Temp", 300, 289, 12, LABEL_DIM, Paint.Align.CENTER, false);
        PodKeyArtwork.key(c, 208, AC_ROW_A, 52, true);
        power(c, p, 208, AC_ROW_A, 0xffe5736e);
        mark(c, p, circle(IrRemotes.POWER, 208, AC_ROW_A, 52), r.has(IrRemotes.POWER), v.learning(),
                IrRemotes.POWER.equals(v.waitingKey()) || (IrRemotes.POWER + IrRemotes.HOLD).equals(v.waitingKey()));
        // Mode, Fan speed, then the AC's own buttons and More.
        pillKey(c, p, f, "Mode", 108, AC_ROW_B, 90, 34, 14, true);
        pillKey(c, p, f, "Fan speed", 208, AC_ROW_B, 90, 34, 14, true);
        List<String> main = acMain(r);
        List<Integer> items = acItems(keys);
        for (int i = 0; i < items.size(); i++) {
            RectF b = acItemRect(i, items.size());
            float size = i == 0 ? 14 : 13.5f;
            int slot = items.get(i);
            if (slot == AC_MORE_SLOT) {
                PodKeyArtwork.key(c, b.centerX(), b.centerY(), b.width(), b.height(), true, false);
                f.draw(c, p, "More", b.centerX() - 7, b.centerY() + size * .36f, size, PodUi.TEXT, Paint.Align.CENTER, true);
                PodKeyArtwork.chevron(c, b.centerX() + 19, b.centerY(), 90, .5f, PodUi.TEXT, 2.4f);
                continue;
            }
            int index = slot - AC_EXTRA;
            if (index >= main.size()) continue;
            String k = main.get(index);
            pillKey(c, p, f, IrRemotes.label(r, k), b.centerX(), b.centerY(), b.width(), b.height(), size, true);
            mark(c, p, new Button(k, Shape.PILL, b), r.has(k), v.learning(), k.equals(v.waitingKey()));
        }
    }

    /** More: the AC's other buttons, two to a row. */
    private static void acMorePage(Canvas c, Paint p, SafeBitmapText f, View v, int[] keys) {
        IrRemotes.Remote r = v.remote();
        f.draw(c, p, "More buttons", 208, 146, 15, PodUi.TEXT, Paint.Align.CENTER, true);
        List<String> more = acMore(r);
        boolean grey = false;
        for (int i = 0; i < more.size() && i <= AC_MORE_LAST - AC_MORE_FIRST; i++) {
            RectF b = moreRect(i);
            String k = more.get(i);
            pillKey(c, p, f, IrRemotes.label(r, k), b.centerX(), b.centerY(), b.width(), b.height(), 14.5f, true);
            boolean can = r.has(k);
            mark(c, p, new Button(k, Shape.PILL, b), can, v.learning(), k.equals(v.waitingKey()));
            grey |= !can;
        }
        if (grey && !v.learning()) {
            f.draw(c, p, "Grey: tap Learn, then press", 208, 349, 12, PodUi.SECONDARY, Paint.Align.CENTER, false);
            f.draw(c, p, "that button on your remote", 208, 364, 12, PodUi.SECONDARY, Paint.Align.CENTER, false);
        }
    }

    private static void pillKey(Canvas c, Paint p, SafeBitmapText f, String label, float x, float y, float w, float h,
            float size, boolean enabled) {
        PodKeyArtwork.key(c, x, y, w, h, enabled, false);
        float z = size;
        while (z > 10 && f.width(label, z, true) > w - 14) z -= .25f;
        f.draw(c, p, label, x, y + z * .36f, z, enabled ? PodUi.TEXT : PodKeyArtwork.GLYPH_OFF, Paint.Align.CENTER, true);
    }

    /** The modes the AC has, the current one lit, as on the remote's own display. */
    private static void modeStrip(Canvas c, Paint p, SafeBitmapText f, List<String> modes, String current) {
        int n = modes.size();
        float[] w = new float[n];
        float sum = 0;
        for (int i = 0; i < n; i++) sum += w[i] = f.width(AcCodes.modeName(modes.get(i)).toUpperCase(java.util.Locale.ROOT), 10.5f, true);
        float span = n < 5 ? 160 : 190, gap = n > 1 ? (span - sum) / (n - 1) : 0, x = n > 1 ? 208 - span / 2 : 208 - sum / 2;
        for (int i = 0; i < n; i++) {
            String m = modes.get(i);
            f.draw(c, p, AcCodes.modeName(m).toUpperCase(java.util.Locale.ROOT), x + w[i] / 2, 148, 10.5f,
                    m.equals(current) ? PodUi.TEXT : FAINT, Paint.Align.CENTER, true);
            x += w[i] + gap;
        }
    }

    private static void modeIcon(Canvas c, Paint p, SafeBitmapText f, String mode, float x, float y, float r, int color) {
        stroke(p, 1.9f, color);
        switch (mode) {
            case AcCodes.COOL -> {
                for (int k = 0; k < 3; k++) {
                    double a = k * Math.PI / 3;
                    float dx = (float) Math.cos(a) * r, dy = (float) Math.sin(a) * r;
                    c.drawLine(x - dx, y - dy, x + dx, y + dy, p);
                    for (int side : new int[]{1, -1}) {
                        float ex = x + side * dx * .62f, ey = y + side * dy * .62f;
                        for (double t : new double[]{.6, -.6}) {
                            double b = a + (side > 0 ? 0 : Math.PI) + Math.PI + t;
                            c.drawLine(ex, ey, ex + (float) Math.cos(b) * r * .32f, ey + (float) Math.sin(b) * r * .32f, p);
                        }
                    }
                }
            }
            case AcCodes.HEAT -> {
                c.drawCircle(x, y, r * .42f, p);
                for (int k = 0; k < 8; k++) {
                    double a = k * Math.PI / 4;
                    c.drawLine(x + (float) Math.cos(a) * r * .66f, y + (float) Math.sin(a) * r * .66f,
                            x + (float) Math.cos(a) * r, y + (float) Math.sin(a) * r, p);
                }
            }
            case AcCodes.DRY -> {
                Path drop = new Path();
                drop.moveTo(x, y - r);
                drop.cubicTo(x + r * .2f, y - r * .45f, x + r * .72f, y, x + r * .72f, y + r * .3f);
                drop.arcTo(new RectF(x - r * .72f, y + r * .3f - r * .72f, x + r * .72f, y + r * .3f + r * .72f), 0, 180, false);
                drop.cubicTo(x - r * .72f, y, x - r * .2f, y - r * .45f, x, y - r);
                c.drawPath(drop, p);
            }
            case AcCodes.FAN -> {
                for (int k = 0; k < 3; k++) {
                    int saved = c.save();
                    c.rotate(k * 120, x, y);
                    c.rotate(20, x, y - r * .52f);
                    c.drawOval(x - r * .26f, y - r * .52f - r * .5f, x + r * .26f, y - r * .52f + r * .5f, p);
                    c.restoreToCount(saved);
                }
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(x, y, 2, p);
            }
            default -> {
                c.drawCircle(x, y, r * .92f, p);
                p.setStyle(Paint.Style.FILL);
                f.draw(c, p, "A", x, y + r * .42f, r * 1.15f, color, Paint.Align.CENTER, true);
            }
        }
        p.setStyle(Paint.Style.FILL);
    }

    /** Low, Med and High as one, two or three filled bars; Auto as three outlines. */
    private static void fanBars(Canvas c, Paint p, float x, float bottom, String fan) {
        int level = AcCodes.LOW.equals(fan) ? 1 : AcCodes.MED.equals(fan) ? 2 : AcCodes.HIGH.equals(fan) ? 3 : 0;
        float[] heights = {6, 11, 16};
        for (int i = 0; i < 3; i++) {
            float l = x - 13 + i * 9.5f;
            RectF bar = new RectF(l, bottom - heights[i], l + 6, bottom);
            if (level > i) {
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColor(PodUi.TEXT);
                c.drawRoundRect(bar, 1.5f, 1.5f, p);
            } else {
                stroke(p, 1.2f, level == 0 ? 0xff7f8c96 : 0xff3b4750);
                c.drawRoundRect(bar, 1.5f, 1.5f, p);
            }
        }
        p.setStyle(Paint.Style.FILL);
    }
    private static void custom(Canvas c, Paint p, SafeBitmapText f, View v) {
        IrRemotes.Remote r = v.remote();
        for (int i = 0; i < IrRemotes.CUSTOM_BUTTONS; i++) {
            float x = 126 + (i % 3) * 82, y = 158 + (i / 3) * 42;
            PodKeyArtwork.key(c, x, y, 76, 34, true, false);
            String name = f.ellipsize(IrRemotes.label(r, IrRemotes.custom(i)), 66, 12.5f, false);
            f.draw(c, p, name, x, y + 4.4f, 12.5f, LABEL, Paint.Align.CENTER, false);
        }
    }

    /** Media Controls' full layout (previous, rewind, Play, fast forward, next) plus Stop, for an IR remote. */
    private static void media(Canvas c, Paint p, SafeBitmapText f, View v) {
        IrRemotes.Remote r = v.remote();
        f.draw(c, p, "Media controls", 208, 147, 19, PodUi.TEXT, Paint.Align.CENTER, true);
        boolean separate = r.has(IrRemotes.PLAY + IrRemotes.HOLD);
        if (!v.learning() && v.note().isEmpty() && (v.hub() == HUB_NONE || v.hub() == HUB_CONNECTED) && separate) {
            fit(c, p, f, v.hub() == HUB_CONNECTED ? "Hub · Tap Play · Hold Pause" : "Tap for Play · Hold for Pause", 208, 172, 13, PodUi.SECONDARY, false, 262);
        } else if (!v.learning() && v.note().isEmpty() && v.hub() != HUB_NONE) {
            hubStatus(c, p, f, v.hub(), 208, 172, 13, PodUi.SECONDARY, 262);
        } else {
            String sub = v.learning() ? "Dashed: not learned yet · Green dot: learned"
                    : !v.note().isEmpty() ? v.note() : "IR remote · Point the blaster at the TV";
            fit(c, p, f, sub, 208, 172, 13, !v.learning() && !v.note().isEmpty() ? PodUi.WARNING : PodUi.SECONDARY, false,
                    262);
        }
        long flags = 0;
        boolean all = v.learning();
        if (all || r.has(IrRemotes.PLAY)) flags |= 512;
        if (all || r.has(IrRemotes.PREVIOUS)) flags |= 16;
        if (all || r.has(IrRemotes.NEXT)) flags |= 32;
        if (all || r.has(IrRemotes.REWIND)) flags |= 8;
        if (all || r.has(IrRemotes.FORWARD)) flags |= 64;
        MediaWidgetArtwork.controls(c, flags, true, 0);
        boolean stop = all || r.has(IrRemotes.STOP);
        PodKeyArtwork.key(c, STOP_X, STOP_Y, 44, stop);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(stop ? PodKeyArtwork.GLYPH : PodKeyArtwork.GLYPH_OFF);
        c.drawRoundRect(STOP_X - 7, STOP_Y - 7, STOP_X + 7, STOP_Y + 7, 2.5f, 2.5f, p);
        int saved = c.save();
        c.translate(REMOTE_X, REMOTE_Y);
        c.scale(.92f, .92f);
        PodKeyArtwork.chevron(c, -13f, 0f, -90, .85f, PodUi.CYAN, 2.6f);
        RemoteHubSymbols.remote(c, p, 7f, 0f, PodUi.CYAN);
        c.restoreToCount(saved);
    }

    // ----- Glyphs -----

    static void power(Canvas c, Paint p, float x, float y, int color) {
        stroke(p, 2.4f, color);
        c.drawArc(x - 10, y - 10, x + 10, y + 10, -52, 284, false, p);
        c.drawLine(x, y - 13, x, y - 1, p);
        p.setStyle(Paint.Style.FILL);
    }

    static void plusMinus(Canvas c, Paint p, float x, float y, boolean plus, int color) {
        stroke(p, 2.4f, color);
        c.drawLine(x - 8, y, x + 8, y, p);
        if (plus) c.drawLine(x, y - 8, x, y + 8, p);
        p.setStyle(Paint.Style.FILL);
    }

    static void sun(Canvas c, Paint p, float x, float y, boolean bright) {
        float core = bright ? 5.5f : 4.5f, inner = bright ? 9f : 8f, outer = bright ? 13f : 10.5f;
        p.setShader(null);
        if (bright) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(PodKeyArtwork.GLYPH);
            c.drawCircle(x, y, core, p);
        } else {
            stroke(p, 2.1f, PodKeyArtwork.GLYPH);
            c.drawCircle(x, y, core, p);
        }
        stroke(p, 2.1f, PodKeyArtwork.GLYPH);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            c.drawLine(x + (float) Math.cos(a) * inner, y + (float) Math.sin(a) * inner,
                    x + (float) Math.cos(a) * outer, y + (float) Math.sin(a) * outer, p);
        }
        p.setStyle(Paint.Style.FILL);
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
