package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Bluetooth Mouse page artwork. Draws only its title and controls from the supplied state; the parent draws
 * the background, status, exit and navigation. No transport calls. All geometry comes from
 * {@link BluetoothMouseLayout}, which also performs hit testing.
 */
final class BluetoothMouseArtwork {
    static final int CONNECTED_INK = Color.rgb(166, 187, 197);
    static final int CONNECTED_ACCENT = Color.rgb(155, 194, 205);
    static final int CONNECTED_SHADE = Color.argb(205, 4, 12, 17);
    // Semitransparent control fills aligned with the shared Pod palette; local to Pod widget controls.
    private static final int FILL = PodWidgetControlPalette.FILL;
    private static final int STROKE = PodWidgetControlPalette.BORDER;
    private static final int ACCENT_FILL = PodWidgetControlPalette.SELECTED_FILL;
    private static final int ACCENT_STROKE = PodWidgetControlPalette.SELECTED_BORDER;
    private static final int OFF_FILL = PodWidgetControlPalette.DISABLED_FILL;
    private static final int OFF_STROKE = PodWidgetControlPalette.DISABLED_BORDER;
    private static final float MUTED_SIZE = 11f, BODY_SIZE = 12f;
    /** Amber for the Restart Bluetooth offer and the turn-off warning. */
    private static final int WARNING_TEXT = PodUi.WARNING;
    private static final float SURFACE_RADIUS = 207f; // decorative touch-surface face, just inside the 208 edge

    /** The page's name, and the mode list's title. */
    static final String TITLE = "Bluetooth Input", MODE_LIST_TITLE = "Input mode";

    private BluetoothMouseArtwork() {}

    static void draw(Context context, Canvas canvas, BluetoothMouseUiState state) {
        if (context == null || canvas == null || state == null) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        SafeBitmapText font = SafeBitmapText.get(context);
        if (state.connectedPad && !state.pickerOpen) {
            connected(context, canvas, p, font, state);
            return;
        }
        // Bluetooth Mouse is now Bluetooth Input; the mode list has its own title.
        String title = state.modeMenu ? MODE_LIST_TITLE : state.pickerOpen ? "Paired devices" : TITLE;
        if (state.groupMenu()) {
            // Device groups: the group shown, in a dropdown where the title was; a tap opens the others.
            RemoteFace.picker(canvas, p, BluetoothMouseLayout.GROUP_Y, 150f, 30f);
            float size = 14f;
            while (size > 11f && font.width(state.groupLabel, size, true) > 108f) size -= .5f;
            font.draw(canvas, p, state.groupLabel, BluetoothMouseLayout.CENTER - 9f, BluetoothMouseLayout.GROUP_Y + size * .36f,
                    size, PodUi.TEXT, Paint.Align.CENTER, true);
            PodKeyArtwork.chevron(canvas, BluetoothMouseLayout.CENTER + 56f, BluetoothMouseLayout.GROUP_Y, 180, .46f, PodUi.CYAN, 2.3f);
        } else {
            font.draw(canvas, p, title, BluetoothMouseLayout.CENTER, WidgetPages.TITLE_BASELINE,
                    WidgetPages.TITLE_SIZE, PodUi.TEXT, Paint.Align.CENTER, true);
        }
        if (state.pickerOpen) picker(canvas, p, font, state);
        else main(context, canvas, p, font, state);
    }

    // ---- connected trackpad view ----

    /**
     * Borderless finger area over the whole circular face. Purely decorative artwork with a full-face dot texture and
     * one top row: Back (drawn by the parent), a pale Gesture guide in the centre and Settings. No "Connected"
     * label; this screen only shows while the chosen device is connected.
     */
    private static void connected(Context context, Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        float cx = BluetoothMouseLayout.CENTER;
        boolean air = s.inputMode == BluetoothInputMode.AIR_MOUSE;
        // Every mode keeps this screen (top row, mode name, the whole face to touch); the art inside
        // tells them apart: dots for Trackpad, a ring for Air mouse.
        surface(c, p, cx, cx, s.inputMode == BluetoothInputMode.TRACKPAD);
        if (air) airHint(context, c, p, font);
        else if (s.needsRepair(s.inputMode)) repairFace(c, p, font, s);
        else if (s.inputMode == BluetoothInputMode.VOICE) voiceFace(c, p, font, s);
        else if (BluetoothInputMode.needsKeys(s.inputMode))
            BluetoothGestureArtwork.draw(context, c, p, font, s.inputMode, s.armed != BluetoothKeyGestures.ARMED_NONE, keysFaceHint(s));
        modeName(c, p, font, s.inputMode);

        c.save();c.translate(BluetoothMouseLayout.CONNECTED_SETTINGS_X,BluetoothMouseLayout.CONNECTED_SETTINGS_Y);
        c.scale(.9f,.9f);gear(c,p,-.35f,-.75f,CONNECTED_SHADE);gear(c,p,0f,0f,CONNECTED_INK);c.restore();
        if (s.inputMode == BluetoothInputMode.VOICE) return; // Its page says what to do
        // Guide cyan (as on the main page) and a little larger: book 22 px, word 13 px,
        // 6 px apart, centred as a group; the dark shade stays for contrast on the dots.
        final float bookSize = 22f, wordSize = 13f;
        float guideLeft = cx - (bookSize + 6f + font.width("Guide",wordSize,true)) / 2f;
        c.save();c.translate(guideLeft + bookSize / 2f,BluetoothMouseLayout.CONNECTED_GUIDE_Y);
        c.scale(bookSize / 24f,bookSize / 24f);
        guide(context,c,-.35f,-.75f,CONNECTED_SHADE);guide(context,c,0f,0f,PodUi.CYAN);c.restore();
        font.draw(c,p,"Guide",guideLeft+bookSize+6f-.35f,BluetoothMouseLayout.CONNECTED_GUIDE_Y+3.75f,
                wordSize,CONNECTED_SHADE,Paint.Align.LEFT,true);
        font.draw(c,p,"Guide",guideLeft+bookSize+6f,BluetoothMouseLayout.CONNECTED_GUIDE_Y+4.5f,
                wordSize,PodUi.CYAN,Paint.Align.LEFT,true);
    }

    /**
     * The mode's name with a down chevron, centred under the top row (BluetoothMouseLayout.MODE), over a dark
     * shade like the Guide's for contrast on the dots. A tap opens the mode list.
     */
    /**
     * The mode's name in a dropdown pill (as the compass's north selector and the device selector), so it
     * reads as something to tap. Inside the MODE target, clear of the top row.
     */
    private static void modeName(Canvas c, Paint p, SafeBitmapText font, int mode) {
        drawModePill(c, p, font, mode, BluetoothMouseLayout.CENTER, BluetoothMouseLayout.MODE_Y, false);
    }

    /** The mode pill's height (the Guide's pill matches the controls screen's). */
    static final float MODE_PILL_HEIGHT = 30f;

    /** The mode pill's width for a mode. */
    static float modePillWidth(SafeBitmapText font, int mode) {
        return 16f + font.width(BluetoothInputMode.label(mode), 14f, true) + 10f + 9f + 16f;
    }

    /**
     * The mode's name with a down chevron in a pill, centred on (cx, cy). Shared with the Pod Guide's mode
     * dropdown; {@code open} (its list is showing) gives it the selected edge.
     */
    static void drawModePill(Canvas c, Paint p, SafeBitmapText font, int mode, float cx, float cy, boolean open) {
        String name = BluetoothInputMode.label(mode);
        final float size = 14f, chevronGap = 10f, chevronHalf = 4.5f, side = 16f, height = MODE_PILL_HEIGHT;
        float width = font.width(name, size, true);
        float total = modePillWidth(font, mode);
        RectF pill = new RectF(cx - total / 2f, cy - height / 2f, cx + total / 2f, cy + height / 2f);
        box(c, p, pill, Color.argb(200, 18, 28, 37), open ? ACCENT_STROKE : STROKE, height / 2f);
        float left = pill.left + side;
        font.draw(c, p, name, left, cy + 5f, size, PodUi.TEXT, Paint.Align.LEFT, true);
        chevron(c, p, left + width + chevronGap + chevronHalf, cy - .5f, chevronHalf, PodUi.CYAN, 0);
    }

    private static final float SURFACE_HINT_BASELINE = 305f;

    /**
     * Air mouse's face: the Pod's own Air Mouse symbol (the Pod tilted between two cyan arcs) on a soft
     * glow, and one line of what to do. No gyroscope: the symbol greys and an amber line says so.
     */
    private static void airHint(Context context, Canvas c, Paint p, SafeBitmapText font) {
        float cx = BluetoothMouseLayout.CENTER, cy = 212f, r = 70f;
        boolean gyro = context == null || BluetoothAirMouse.available(context);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(cx, cy, r, new int[]{Color.argb(gyro ? 46 : 24, 72, 201, 231),
                Color.argb(gyro ? 14 : 8, 72, 201, 231), Color.argb(0, 72, 201, 231)},
                new float[]{0f, .6f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        GestureIconRenderer.draw(c, p, new Path(), GestureIconRenderer.Type.AIR_MOUSE, cx, cy,
                gyro ? PodUi.CYAN : PodUi.SECONDARY, 2.6f);
        p.setStyle(Paint.Style.FILL);
        font.draw(c, p, gyro ? "Tap to click" : "Pointing needs a gyroscope", cx, SURFACE_HINT_BASELINE,
                BODY_SIZE + 1f, gyro ? CONNECTED_INK : WARNING_TEXT, Paint.Align.CENTER, true);
    }

    /** Full-face dot matrix with consistent dots and soft edge/header fades. */
    private static void surface(Canvas c, Paint p, float cx, float cy) { surface(c, p, cx, cy, true); }

    /** {@code dots} false keeps the face and its shading without the trackpad's dots (Air mouse). */
    private static void surface(Canvas c, Paint p, float cx, float cy, boolean dots) {
        final float r = SURFACE_RADIUS;
        Path face = new Path();
        face.addCircle(cx, cy, r, Path.Direction.CW);
        c.save();
        c.clipPath(face);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF000000);

        // Calm dark Toolkit base: slightly lifted blue-slate centre falling to a deeper edge.
        p.setShader(new RadialGradient(cx, cy - 10f, r * 1.05f,
                new int[]{Color.rgb(17, 27, 36), Color.rgb(11, 19, 26), Color.rgb(6, 12, 17)},
                new float[]{0f, .62f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);

        // Evenly spaced dot matrix across the whole face. Alpha fades toward the rim and, smoothly,
        // behind the header band, with one size and tone throughout the field.
        final float pitch = DOT_PITCH;
        final int n = dots ? (int) (r / pitch) : -1;
        for (int iy = -n; iy <= n; iy++) {
            float y = cy + iy * pitch;
            float header = smooth(DOT_HEADER_CLEAR, DOT_HEADER_FULL, y);
            if (header <= 0f) continue;
            for (int ix = -n; ix <= n; ix++) {
                float x = cx + ix * pitch;
                float dx = x - cx, dy = y - cy;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float edge = 1f - smooth(r - DOT_RIM_FADE, r - 10f, d);
                if (edge <= 0f) continue;
                float a = 112f * edge * header;
                if (a < 4f) continue;
                p.setColor(Color.argb(Math.round(a), 150, 176, 198));
                c.drawCircle(x, y, 2f, p);
            }
        }

        // Soft edge shade for restrained depth; no hard bezel.
        p.setColor(0xFF000000);
        p.setShader(new RadialGradient(cx, cy, r,
                new int[]{Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(0x66, 0, 4, 9)},
                new float[]{0f, .72f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        c.restore();

        // Hairline rim, very quiet.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f);
        p.setColor(Color.argb(0x1C, 140, 175, 200));
        c.drawCircle(cx, cy, r - 1f, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static final float DOT_PITCH = 24f;
    // Dots reach the top, fading in from y 24 (none) to y 140 (full), faint behind the top row (was: none above
    // y 100, full from 152). The rim fade covers the outer 90 px, so the bottom fades as softly as the top.
    private static final float DOT_HEADER_CLEAR = 24f;
    private static final float DOT_HEADER_FULL = 140f;
    private static final float DOT_RIM_FADE = 90f;

    /** Smoothstep of v between lo and hi. */
    private static float smooth(float lo, float hi, float v) {
        float t = Math.max(0f, Math.min(1f, (v - lo) / (hi - lo)));
        return t * t * (3f - 2f * t);
    }

    // ---- main page ----

    private static void main(Context context, Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        selector(c, p, font, s);
        status(c, p, font, s);
        // Disconnect under the status line while a device is connected (muted red, as in the device list).
        if (s.disconnectShown()) button(c, p, font, BluetoothMouseLayout.DISCONNECT, "Disconnect", true, true, false);
        radio(c, p, font, s);
        guideButton(context, c, p, font, s);
        resume(c, p, font, s);
        utility(context, c, p, BluetoothMouseLayout.SETTINGS, true);
    }

    /**
     * Guide on the button row: the guide book with "Guide" under it, both cyan, no outline; laid out like the
     * round Bluetooth button (icon above centre, word below). Right of the wide button, or beside Bluetooth as a
     * centred pair when there is no wide button.
     */
    private static void guideButton(Context context, Canvas c, Paint p, SafeBitmapText font,
            BluetoothMouseUiState s) {
        float cx = s.radioAlone() ? BluetoothMouseLayout.GUIDE_PAIR_CX : BluetoothMouseLayout.GUIDE_CX;
        drawGuideButton(context, c, p, font, cx);
    }

    static void drawGuideButton(Context context, Canvas c, Paint p, SafeBitmapText font, float cx) {
        float cy = BluetoothMouseLayout.RADIO_CY;
        // Full-size book (24 px, was 19) a pixel higher, and a 12 px word on the same baseline.
        guide(context, c, cx, cy - 8f, PodUi.CYAN);
        font.draw(c, p, "Guide", cx, cy + 17f, BODY_SIZE, PodUi.CYAN, Paint.Align.CENTER, true);
    }

    private static void selector(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        RectF r = rect(false, BluetoothMouseLayout.SELECTOR);
        box(c, p, r, FILL, STROKE, 14f);
        float textRight = r.right - 34f;
        String name = font.ellipsize(s.hostName, textRight - (r.left + 16f), 14f, true);
        font.draw(c, p, name, r.left + 16f, r.centerY() + 5f, 14f, PodUi.TEXT, Paint.Align.LEFT, true);
        chevron(c, p, r.right - 20f, r.centerY() - 1f, 5f, PodUi.CYAN, 0);
    }

    private static void status(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        int color = s.ready ? PodUi.SUCCESS : s.pairing ? PodUi.ACTIVE
                : attention(s.status) ? PodUi.WARNING : PodUi.SECONDARY;
        String text = font.ellipsize(s.statusAt(android.os.SystemClock.elapsedRealtime()), 236f, 13f, true);
        float width = font.width(text, 13f, true), total = 14f + width;
        float x = BluetoothMouseLayout.CENTER - total / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawCircle(x + 3.5f, 143.5f, 3.5f, p);
        Countdown.draw(c, p, font, text, x + 14f + width / 2f, 148f, 13f, color, true);
        // Ready detail is intentionally not repeated: the status line already says it.
    }

    /** Presentation-only colour hint from the supplied wording; behavior never depends on it. */
    private static boolean attention(String status) {
        String t = status == null ? "" : status.toLowerCase(java.util.Locale.ROOT);
        return t.contains("fail") || t.contains("error") || t.contains("denied") || t.contains("permission")
                || t.contains("unavailable") || t.contains("off") || t.contains("turn on")
                || t.contains("lost") || t.contains("not allowed") || t.contains("connection ended");
    }

    /**
     * The wide button right of the Bluetooth button, with a hint or explanation under the row. Connected:
     * "Use trackpad". Otherwise Connect / Cancel / Choose device (BluetoothMainButtonPolicy), or no button.
     * The controller matches a tap to what was drawn.
     */
    private static void resume(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        float cx = BluetoothMouseLayout.CENTER, top = BluetoothMouseLayout.MESSAGE_BASELINE;
        // While the Bluetooth button asks to be tapped again, say what that does.
        String warning = "Tap Bluetooth again to turn it off. Phones, PCs and headphones will disconnect.";
        float lineHeight = 17f;
        if (s.ready) {
            // Opens the controls in the current mode ("Use trackpad" / "Use air mouse").
            button(c, p, font, BluetoothMouseLayout.RESUME_PAD, BluetoothInputMode.useLabel(s.inputMode), true, true, false);
            if (s.radioConfirm) {
                String[] lines = wrap(font, warning, 220f, BODY_SIZE, 3);
                for (int i = 0; i < lines.length; i++)
                    font.draw(c, p, lines[i], cx, top + i * lineHeight, BODY_SIZE, WARNING_TEXT,
                            Paint.Align.CENTER, false);
            } else font.draw(c, p, font.ellipsize(BluetoothInputMode.useHint(s.inputMode, s.airTouchOnly), 250f,
                    MUTED_SIZE, false), cx, top, MUTED_SIZE, PodUi.SECONDARY, Paint.Align.CENTER, false);
            return;
        }
        BluetoothMainButtonPolicy.Kind kind = s.mainButton;
        boolean shown = kind != BluetoothMainButtonPolicy.Kind.NONE;
        if (shown) {
            boolean connect = kind == BluetoothMainButtonPolicy.Kind.CONNECT
                    || kind == BluetoothMainButtonPolicy.Kind.CONNECT_DISABLED || kind == BluetoothMainButtonPolicy.Kind.REPAIR;
            button(c, p, font, BluetoothMouseLayout.RESUME_PAD, BluetoothMainButtonPolicy.label(kind),
                    kind != BluetoothMainButtonPolicy.Kind.CONNECT_DISABLED, connect, false);
        }
        String message = s.radioConfirm ? warning
                : s.detail.isEmpty() ? "The touchpad works once a device is connected." : s.detail;
        // The row moved down, so with the device-menu hint underneath the message keeps to three lines.
        boolean hint = !shown && !s.pairing && !s.radioConfirm;
        String[] lines = wrap(font, message, 220f, BODY_SIZE, hint ? 3 : 4);
        for (int i = 0; i < lines.length; i++)
            font.draw(c, p, lines[i], cx, top + i * lineHeight, BODY_SIZE,
                    s.radioConfirm ? WARNING_TEXT : PodUi.SECONDARY, Paint.Align.CENTER, false);
        if (hint)
            font.draw(c, p, font.ellipsize("Open the device menu above to set up or connect.", 250f,
                    MUTED_SIZE, false), cx, top + lines.length * lineHeight + 8f, MUTED_SIZE,
                    PodUi.SECONDARY, Paint.Align.CENTER, false);
    }

    /**
     * Round Bluetooth button: the Bluetooth symbol with a short status word under it, inside;
     * left of the wide button, or centred when it is the only button on the row.
     * Blue symbol when on, grey when off or changing. Red "Off?" while it asks to be tapped again (the
     * explanation is under the button row); "Restart" when pairing found Bluetooth stuck.
     */
    private static void radio(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        // Centred when it is the only button on the row. With Guide, as a centred pair.
        float cx = s.radioAlone() ? BluetoothMouseLayout.RADIO_PAIR_CX : BluetoothMouseLayout.RADIO_CX;
        float cy = BluetoothMouseLayout.RADIO_CY, radius = BluetoothMouseLayout.RADIO_RADIUS;
        RectF r = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);
        boolean on = s.radio == BluetoothMouseUiState.RADIO_ON;
        boolean off = s.radio == BluetoothMouseUiState.RADIO_OFF;
        if (s.radioConfirm) box(c, p, r, Color.argb(24, 235, 110, 118), Color.argb(90, 235, 110, 118), radius);
        else box(c, p, r, off ? OFF_FILL : FILL, off ? OFF_STROKE : STROKE, radius);
        // While turning on or off, or restarting, the word is an animated "..." (see radioDots).
        boolean changing = s.radio == BluetoothMouseUiState.RADIO_RESTARTING
                || s.radio == BluetoothMouseUiState.RADIO_TURNING_ON || s.radio == BluetoothMouseUiState.RADIO_TURNING_OFF;
        String label = s.radioConfirm ? "Off?"
                : changing ? ""
                : s.radioRestart ? "Restart"
                : on ? "On" : off ? "Off" : "";
        int danger = Color.rgb(225, 150, 154);
        int iconColor = s.radioConfirm ? danger : on ? PodUi.ACTIVE : PodUi.SECONDARY;
        int textColor = s.radioConfirm ? danger : s.radioRestart ? WARNING_TEXT
                : on ? PodUi.TEXT : off ? Color.rgb(188, 201, 212) : PodUi.SECONDARY;
        bluetoothSymbol(c, p, cx, cy - 7f, iconColor);
        if (changing && !s.radioConfirm) radioDots(c, p, font, cx, cy + 17f, textColor);
        else if (!label.isEmpty())
            font.draw(c, p, font.ellipsize(label, 44f, MUTED_SIZE, true), cx, cy + 17f, MUTED_SIZE, textColor,
                    Paint.Align.CENTER, true);
    }

    /** One dot step of the changing animation; the service repaints at this interval while it runs. */
    static final long RADIO_DOTS_MS = 350L;

    /** ".", "..", "..." in turn, the dots in fixed places (left-aligned in the width of "..."), centred. */
    private static void radioDots(Canvas c, Paint p, SafeBitmapText font, float cx, float baseline, int color) {
        int count = 1 + (int) ((android.os.SystemClock.elapsedRealtime() / RADIO_DOTS_MS) % 3);
        float full = font.width("...", MUTED_SIZE, true);
        font.draw(c, p, "...".substring(0, count), cx - full / 2f, baseline, MUTED_SIZE, color, Paint.Align.LEFT, true);
    }
    /** The Bluetooth rune, about 10 x 17 px, centred on (x, y). */
    private static void bluetoothSymbol(Canvas c, Paint p, float x, float y, int color) {
        Path rune = new Path();
        rune.moveTo(x - 4.5f, y - 4f);
        rune.lineTo(x + 4.5f, y + 4f);
        rune.lineTo(x, y + 8.5f);
        rune.lineTo(x, y - 8.5f);
        rune.lineTo(x + 4.5f, y - 4f);
        rune.lineTo(x - 4.5f, y + 4f);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.8f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
        c.drawPath(rune, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStrokeJoin(Paint.Join.MITER);
        p.setStyle(Paint.Style.FILL);
    }

    static void button(Canvas c, Paint p, SafeBitmapText font, int action, String label,
            boolean enabled, boolean primary, boolean picker) {
        RectF r = rect(picker, action);
        boolean disconnect = enabled && primary && "Disconnect".equals(label);
        if (disconnect) box(c, p, r, Color.argb(24, 235, 110, 118), Color.argb(90, 235, 110, 118), 18f);
        else if (primary) box(c, p, r, enabled ? ACCENT_FILL : OFF_FILL, enabled ? ACCENT_STROKE : OFF_STROKE, 18f);
        else box(c, p, r, enabled ? FILL : OFF_FILL, enabled ? STROKE : OFF_STROKE, 18f);
        int color = disconnect ? Color.rgb(225, 150, 154)
                : !enabled ? PodUi.DISABLED_TEXT : primary ? PodUi.TEXT : PodUi.CYAN;
        font.draw(c, p, font.ellipsize(label, r.width() - 16f, BODY_SIZE + (primary ? 1f : 0f), true),
                r.centerX(), r.centerY() + 4.5f, BODY_SIZE + (primary ? 1f : 0f), color,
                Paint.Align.CENTER, true);
    }

    /** Icon-only target left of the selector (Settings gear; Guide moved to the button row). */
    private static void utility(Context context, Canvas c, Paint p, int action, boolean gear) {
        RectF r = rect(false, action);
        if (gear) gear(c, p, r.centerX(), r.centerY(), Color.rgb(188, 201, 212), 22f); // 22 px
        else guide(context, c, r.centerX(), r.centerY(), PodUi.CYAN);
    }

    // ---- picker ----

    private static void picker(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        // No Back of its own on any list: the Pod's top-left chevron already goes back.
        if (s.modeMenu && s.menuTitle.isEmpty()) { p.setStyle(Paint.Style.FILL); modeList(c, p, font, s); return; }
        p.setStyle(Paint.Style.FILL);
        boolean menu = !s.menuTitle.isEmpty();
        if (menu) {
            // The long-press menu names its device above its option rows, centred on those rows.
            RectF primary = rect(true, BluetoothMouseLayout.PRIMARY);
            float titleX = (BluetoothMouseLayout.ROW_LEFT + BluetoothMouseLayout.ROW_RIGHT) / 2f;
            float half = (BluetoothMouseLayout.ROW_RIGHT - BluetoothMouseLayout.ROW_LEFT) / 2f;
            // Grey (secondary), so the device name reads as the menu's header, not another white option.
            font.draw(c, p, font.ellipsize(s.menuTitle, 2f * half, 13f, true),
                    titleX, primary.centerY() + 4.5f, 13f, PodUi.SECONDARY, Paint.Align.CENTER, true);
        } else if (s.pickerPrimaryVisible()) {
            button(c, p, font, BluetoothMouseLayout.PRIMARY, s.primaryLabel, s.primaryEnabled, true, true);
        } else {
            RectF primary = rect(true, BluetoothMouseLayout.PRIMARY);
            if (s.refreshAnimating(android.os.SystemClock.elapsedRealtime()) || s.refreshing) {
                font.draw(c, p, s.refreshing && !s.refreshAnimating(android.os.SystemClock.elapsedRealtime())
                        ? "Refresh pending" : "Refreshing…", primary.centerX(), primary.centerY() + 4f,
                        11f, PodUi.SECONDARY, Paint.Align.CENTER, false);
            } else {
                // "Tap: Connect · Hold: More options", labels bold, left of Refresh.
                RectF refreshSlot = rect(true, BluetoothMouseLayout.REFRESH);
                // Centred over the rows, as wide as Refresh allows.
                float centre = (BluetoothMouseLayout.ROW_LEFT + BluetoothMouseLayout.ROW_RIGHT) / 2f;
                hint(c, p, font, centre, primary.centerY() + 4f, 2f * (refreshSlot.left - 8f - centre));
            }
        }
        if (!menu) {
        RectF refresh = rect(true, BluetoothMouseLayout.REFRESH);
        c.save();
        c.translate(refresh.centerX(), refresh.centerY());
        c.scale(.56f, .56f);
        float rotation = s.refreshAnimating(android.os.SystemClock.elapsedRealtime())
                ? (android.os.SystemClock.elapsedRealtime() % 1000L) * .36f : 0f;
        PodWifiBrowser.drawRefresh(c, p, 0f, 0f, PodUi.CYAN, rotation);
        c.restore();
        }

        int rows = Math.min(s.rows.length, BluetoothMouseLayout.MAX_ROWS);
        if (rows == 0) {
            // Empty list is not proof of "unpaired": the supplied status/detail say why nothing is listed.
            int color = s.pairing ? PodUi.ACTIVE : attention(s.status) ? PodUi.WARNING : PodUi.SECONDARY;
            font.draw(c, p, font.ellipsize(s.statusAt(android.os.SystemClock.elapsedRealtime()), 250f, 13f, true), BluetoothMouseLayout.CENTER, 192f,
                    13f, color, Paint.Align.CENTER, true);
            String message = !s.detail.isEmpty() ? s.detail
                    : attention(s.status) ? "Devices can't be listed right now."
                    : "No devices to show. Use Pair new device below.";
            String[] lines = wrap(font, message, 250f, BODY_SIZE, 4);
            for (int i = 0; i < lines.length; i++)
                font.draw(c, p, lines[i], BluetoothMouseLayout.CENTER, 218f + i * 17f, BODY_SIZE,
                        PodUi.SECONDARY, Paint.Align.CENTER, false);
        }
        for (int i = 0; i < rows; i++) {
            RectF r = rect(true, BluetoothMouseLayout.ROW_BASE + i);
            if (menu) { menuRow(c, p, font, r, s.rows[i], i == s.menuDangerRow, BluetoothInputChoice.TITLE.equals(s.menuTitle)); continue; }
            boolean selected = i == s.selectedRow;
            boolean connected = i == s.connectedRow;
            deviceRow(c,p,font,r,s.rows[i],selected,connected);
        }
        if (s.modeMenu) return;
        if (s.previous || s.next) rail(c, p, s);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1f);
        p.setColor(Color.argb(24, 188, 201, 212));
        c.drawLine(84f, 321f, 332f, 321f, p);

        pagerButton(c, p, font, BluetoothMouseLayout.PREVIOUS, "Previous", s.previous);
        button(c, p, font, BluetoothMouseLayout.PAIR, "Pair new device", s.pairEnabled, true, true);
        pagerButton(c, p, font, BluetoothMouseLayout.NEXT, "Next", s.next);
    }

    /**
     * The mode list, opened from the mode name on the trackpad screen. The Pod's top-left chevron closes it
     * (the list's own Back is gone). One
     * row per mode in the device rows' places, the current one selected with a check, a short line under each name.
     */
    private static void modeList(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        // Each mode with the Pod's own icon for it, in a grid of tiles (two across) in the
        // device rows' area, in the saved order; the Pod hit-tests the same tiles (BluetoothMouseLayout.modeTile).
        Path path = new Path();
        int tiles = Math.min(s.modes.length, BluetoothInputMode.COUNT);
        font.draw(c, p, "Hold a tile to arrange or hide", BluetoothMouseLayout.CENTER, BluetoothMouseLayout.modeHintBaseline(tiles),
                12f, PodUi.SECONDARY, Paint.Align.CENTER, false);
        for (int i = 0; i < tiles; i++) {
            int mode = s.modes[i];
            float[] t = BluetoothMouseLayout.modeTile(i, tiles);
            RectF r = new RectF(t[0], t[1] + 1f, t[2], t[3] - 1f);
            boolean needs = s.needsRepair(mode);
            drawModeTile(c, p, font, path, r, mode, mode == s.inputMode,
                    needs ? BluetoothInputMode.NEEDS_KEYS_NOTE : BluetoothInputMode.note(mode), needs);
        }
    }

    /**
     * One mode tile: the Pod's icon for the mode, its name, a short line under it, the selected one with a check
     * in the top-right corner. Shared with the Pod Guide's mode list.
     */
    static void drawModeTile(Canvas c, Paint p, SafeBitmapText font, Path path, RectF r, int mode, boolean selected,
            String note, boolean warn) {
        box(c, p, r, selected ? ACCENT_FILL : FILL, selected ? ACCENT_STROKE : STROKE, 14f);
        GestureIconRenderer.draw(c, p, path, BluetoothInputMode.icon(mode), r.left + 22f, r.centerY(),
                selected ? PodUi.ACTIVE : Color.rgb(170, 182, 194), .82f);
        p.setStyle(Paint.Style.FILL);
        // The check sits in the top-right corner, beside the name; the note's line below runs to the edge.
        float textLeft = r.left + 41f, nameRoom = r.right - textLeft - (selected ? 24f : 8f), noteRoom = r.right - textLeft - 8f;
        font.draw(c, p, font.ellipsize(BluetoothInputMode.label(mode), nameRoom, 13f, true), textLeft, r.centerY() - 1.75f,
                13f, selected ? PodUi.TEXT : Color.rgb(205, 214, 224), Paint.Align.LEFT, true);
        font.draw(c, p, font.ellipsize(note, noteRoom, MUTED_SIZE, false), textLeft, r.centerY() + 11.25f, MUTED_SIZE,
                warn ? WARNING_TEXT : PodUi.SECONDARY, Paint.Align.LEFT, false);
        if (selected) check(c, p, r.right - 14f, r.top + 14f, PodUi.ACTIVE);
    }

    /**
     * A device paired before the Pod offered keys: the icon greyed, what's needed in amber and a Re-pair button
     * (BluetoothMouseLayout.repairRect; a second tap confirms, as the Bluetooth button's turn-off does).
     */
    private static void repairFace(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        float cx = BluetoothMouseLayout.CENTER;
        boolean voice = s.inputMode == BluetoothInputMode.VOICE;
        GestureIconRenderer.draw(c, p, new Path(), BluetoothInputMode.icon(s.inputMode), cx, 172f, PodUi.SECONDARY, 1.7f);
        p.setStyle(Paint.Style.FILL);
        font.draw(c, p, font.ellipsize(voice ? "Re-pair once to type here" : REPAIR_HINT, 300f, BODY_SIZE + 1f, true), cx, 238f, BODY_SIZE + 1f, WARNING_TEXT,
                Paint.Align.CENTER, true);
        font.draw(c, p, font.ellipsize(voice ? "This device paired before the Pod could type" : REPAIR_REASON, 280f, MUTED_SIZE, false), cx, 256f, MUTED_SIZE, PodUi.SECONDARY,
                Paint.Align.CENTER, false);
        float[] b = BluetoothMouseLayout.repairRect();
        RectF r = new RectF(b[0], b[1] + VISUAL_INSET, b[2], b[3] - VISUAL_INSET);
        box(c, p, r, ACCENT_FILL, s.repairConfirm ? WARNING_TEXT : ACCENT_STROKE, r.height() / 2f);
        String label = s.repairConfirm ? REPAIR_CONFIRM : REPAIR_LABEL;
        font.draw(c, p, font.ellipsize(label, r.width() - 16f, BODY_SIZE + 1f, true), cx, r.centerY() + 4.5f, BODY_SIZE + 1f,
                PodUi.TEXT, Paint.Align.CENTER, true);
        if (voice) font.draw(c, p, "Phones may hide their on-screen keyboard", cx, 344f, MUTED_SIZE, PodUi.SECONDARY,
                Paint.Align.CENTER, false);
    }

    /** Voice: what was heard above the mic, between Delete and Enter. */
    private static void voiceFace(Canvas c, Paint p, SafeBitmapText font, BluetoothMouseUiState s) {
        BluetoothMouseUiState.Voice v = s.voice;
        float cx = BluetoothMouseLayout.CENTER, y = BluetoothMouseLayout.VOICE_Y, mic = BluetoothMouseLayout.VOICE_MIC;
        boolean typed = !v.listening() && v.undo() && v.status().isEmpty();
        String status = typed ? "Typed on " + s.hostName : v.status();
        if (status.isEmpty())
            font.draw(c, p, font.ellipsize("Your words are typed on " + s.hostName, 296f, 14f, false), cx, 140f, 14f,
                    CONNECTED_INK, Paint.Align.CENTER, false);
        else {
            font.draw(c, p, font.ellipsize(status, 250f, 13f, true), cx, v.text().isEmpty() ? 140f : 118f, 13f,
                    typed ? PodUi.SUCCESS : v.listening() ? PodUi.ACTIVE : WARNING_TEXT, Paint.Align.CENTER, true);
            String[] lines = wrap(font, v.text(), 270f, 17f, 200);
            int from = Math.max(0, lines.length - 2);
            for (int i = from; i < lines.length; i++) {
                String line = i == from && from > 0 ? "…" + lines[i] : lines[i];
                font.draw(c, p, line, cx, 145f + (i - from) * 22f, 17f, PodUi.TEXT, Paint.Align.CENTER, false);
            }
        }
        boolean delete = !v.listening(), enter = !v.listening();  // Delete: one letter per tap, more while held
        PodKeyArtwork.key(c, BluetoothMouseLayout.VOICE_DELETE_X, y, 2 * BluetoothMouseLayout.VOICE_SIDE, delete);
        PodKeyArtwork.key(c, BluetoothMouseLayout.VOICE_ENTER_X, y, 2 * BluetoothMouseLayout.VOICE_SIDE, enter);
        voiceGlyph(c, BluetoothMouseLayout.VOICE_DELETE_X, y, false, delete);
        voiceGlyph(c, BluetoothMouseLayout.VOICE_ENTER_X, y, true, enter);
        font.draw(c, p, "Delete", BluetoothMouseLayout.VOICE_DELETE_X, y + 45f, 13f, delete ? CONNECTED_INK : PodUi.DISABLED_TEXT,
                Paint.Align.CENTER, false);
        font.draw(c, p, "Enter", BluetoothMouseLayout.VOICE_ENTER_X, y + 45f, 13f, enter ? CONNECTED_INK : PodUi.DISABLED_TEXT,
                Paint.Align.CENTER, false);
        if (v.listening()) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(26, 72, 201, 231)); c.drawCircle(cx, y, mic + 12f, p);
            p.setColor(Color.argb(52, 72, 201, 231)); c.drawCircle(cx, y, mic + 6f, p);
        }
        PodKeyArtwork.blue(c, cx, y, 2 * mic, 2 * mic, true, v.listening());
        GestureIconRenderer.draw(c, p, new Path(), GestureIconRenderer.Type.VOICE, cx, y, Color.WHITE, 1.75f);
        p.setStyle(Paint.Style.FILL);
        if (v.listening()) font.draw(c, p, "Stops when you pause or let go", cx, 331f, 13f, CONNECTED_INK, Paint.Align.CENTER, false);
        else {
            voiceHint(c, p, font, "Tap:", " listens until you pause", 320f);
            voiceHint(c, p, font, "Hold:", " listens until you let go", 341f);
        }
    }
    private static void voiceHint(Canvas c, Paint p, SafeBitmapText font, String bold, String rest, float baseline) {
        float first = font.width(bold, 13f, true), left = BluetoothMouseLayout.CENTER - (first + font.width(rest, 13f, false)) / 2f;
        font.draw(c, p, bold, left, baseline, 13f, PodUi.TEXT, Paint.Align.LEFT, true);
        font.draw(c, p, rest, left + first, baseline, 13f, CONNECTED_INK, Paint.Align.LEFT, false);
    }
    private static void voiceGlyph(Canvas c, float x, float y, boolean enter, boolean enabled) {
        Path mark = new Path();
        if (enter) {
            mark.moveTo(x + 10f, y - 8f); mark.lineTo(x + 10f, y + 2f); mark.lineTo(x - 9f, y + 2f);
            mark.moveTo(x - 4f, y - 3.5f); mark.lineTo(x - 9.5f, y + 2f); mark.lineTo(x - 4f, y + 7.5f);
        } else {
            mark.moveTo(x - 12f, y); mark.lineTo(x - 5.5f, y - 7.5f); mark.lineTo(x + 10.5f, y - 7.5f);
            mark.lineTo(x + 10.5f, y + 7.5f); mark.lineTo(x - 5.5f, y + 7.5f); mark.close();
            mark.moveTo(x - .6f, y - 3.2f); mark.lineTo(x + 5.8f, y + 3.2f);
            mark.moveTo(x + 5.8f, y - 3.2f); mark.lineTo(x - .6f, y + 3.2f);
        }
        c.drawPath(mark, PodKeyArtwork.line(enabled ? PodKeyArtwork.GLYPH : PodKeyArtwork.GLYPH_OFF, 2f));
    }
    static final String REPAIR_LABEL = "Re-pair", REPAIR_CONFIRM = "Tap again to re-pair";
    static final String REPAIR_HINT = "Re-pair once to use keys", REPAIR_REASON = "This device paired before the Pod had keys";
    private static final float VISUAL_INSET = BluetoothMouseLayout.VISUAL_INSET;

    static String keysFaceHint(BluetoothMouseUiState s) {
        if (s.armed == BluetoothKeyGestures.ARMED_HOLD) {
            if (s.inputMode == BluetoothInputMode.MEDIA) return "Hold again to stop playback";
            if (s.inputMode == BluetoothInputMode.DPAD || s.inputMode == BluetoothInputMode.READER)
                return "Hold again to go back";
        }
        return BluetoothGestureArtwork.HINT;
    }

    /**
     * The device list's hint, "Tap: Connect · Hold: More options" with bold labels, centred on x. Steps
     * down one size, then to "Hold: Options", rather than overflowing {@code room}.
     */
    private static void hint(Canvas c, Paint p, SafeBitmapText font, float x, float baseline, float room) {
        String[][] variants = {
                {"Tap:", " Connect · ", "Hold:", " More options"},
                {"Tap:", " Connect · ", "Hold:", " Options"}};
        for (String[] parts : variants) {
            for (float size : new float[]{11f, 10f}) {
                float total = 0f;
                for (int i = 0; i < parts.length; i++) total += font.width(parts[i], size, i % 2 == 0);
                if (total > room && !(parts == variants[variants.length - 1] && size == 10f)) continue;
                float left = x - Math.min(total, room) / 2f;
                for (int i = 0; i < parts.length; i++) {
                    boolean bold = i % 2 == 0;
                    font.draw(c, p, parts[i], left, baseline, size, bold ? Color.rgb(188, 201, 212) : PodUi.SECONDARY,
                            Paint.Align.LEFT, bold);
                    left += font.width(parts[i], size, bold);
                }
                return;
            }
        }
    }

    /** One long-press menu option in a device-row slot; Remove is drawn like Disconnect. */
    private static void menuRow(Canvas c, Paint p, SafeBitmapText font, RectF r, String label, boolean danger, boolean inputChoice) {
        if (inputChoice && BluetoothInputChoice.note(label)) {
            font.draw(c, p, font.ellipsize(label, r.width() - 8f, BODY_SIZE, false), r.centerX(), r.centerY() + 4.5f,
                    BODY_SIZE, PodUi.SECONDARY, Paint.Align.CENTER, false);
            return;
        }
        if (danger) box(c, p, r, Color.argb(24, 235, 110, 118), Color.argb(90, 235, 110, 118), 14f);
        else box(c, p, r, FILL, STROKE, 14f);
        font.draw(c, p, font.ellipsize(label, r.width() - 24f, BODY_SIZE + 1f, true), r.centerX(), r.centerY() + 4.5f,
                BODY_SIZE + 1f, danger ? Color.rgb(225, 150, 154) : PodUi.TEXT, Paint.Align.CENTER, true);
    }

    static void pagerButton(Canvas c, Paint p, SafeBitmapText font, int action, String label,
            boolean enabled) {
        RectF r = rect(true, action);
        box(c, p, r, enabled ? FILL : OFF_FILL, enabled ? STROKE : OFF_STROKE, 18f);
        font.draw(c, p, font.ellipsize(label, r.width() - 8f, BODY_SIZE, false), r.centerX(),
                r.centerY() + 4.5f, BODY_SIZE, enabled ? PodUi.CYAN : PodUi.DISABLED_TEXT,
                Paint.Align.CENTER, false);
    }

    /**
     * The state carries no row totals, so the thumb position is derived from the paging flags:
     * top (only Next), middle (both) or bottom (only Previous). Page count is not shown.
     */
    private static void rail(Canvas c, Paint p, BluetoothMouseUiState s) {
        float x = BluetoothMouseLayout.RAIL_X, w = BluetoothMouseLayout.RAIL_WIDTH;
        float top = BluetoothMouseLayout.RAIL_TOP, bottom = BluetoothMouseLayout.RAIL_BOTTOM;
        p.setStyle(Paint.Style.FILL);
        p.setColor(ScrollRailArtwork.POD.track());
        c.drawRoundRect(new RectF(x, top, x + w, bottom), w / 2f, w / 2f, p);
        float thumb = (bottom - top) * .36f, span = bottom - top - thumb;
        float offset = s.previous && s.next ? span / 2f : s.previous ? span : 0f;
        p.setColor(PodUi.ACTIVE);
        c.drawRoundRect(new RectF(x, top + offset, x + w, top + offset + thumb), w / 2f, w / 2f, p);
    }

    static void deviceRow(Canvas c,Paint p,SafeBitmapText font,RectF r,String title,boolean selected,boolean connected){
            box(c, p, r, selected ? ACCENT_FILL : FILL, selected ? ACCENT_STROKE : STROKE, 14f);
            float textRight = r.right - (selected ? 34f : 14f);
            font.draw(c, p, font.ellipsize(title, textRight - (r.left + 16f), 13f, selected),
                    r.left + 16f, r.centerY() + (connected ? -1.75f : 4.5f), 13f, selected ? PodUi.TEXT : Color.rgb(205, 214, 224),
                    Paint.Align.LEFT, selected);
            if (connected) font.draw(c, p, "Connected", r.left + 16f, r.centerY() + 11.25f,
                    11f, PodUi.SUCCESS, Paint.Align.LEFT, false);
            if (selected) check(c, p, r.right - 22f, r.centerY(), PodUi.ACTIVE);
    }

    // ---- shared drawing ----

    static RectF rect(boolean picker, int action) {
        float[] v = BluetoothMouseLayout.visual(picker, action);
        return new RectF(v[0], v[1], v[2], v[3]);
    }

    static void box(Canvas c, Paint p, RectF r, int fill, int stroke, float radius) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawRoundRect(r, radius, radius, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(stroke);
        c.drawRoundRect(r, radius, radius, p);
        p.setStyle(Paint.Style.FILL);
    }

    /** direction 0 = down, 1 = left. */
    static void chevron(Canvas c, Paint p, float x, float y, float size, int color, int direction) {
        Path path = new Path();
        if (direction == 0) {
            path.moveTo(x - size, y - size / 2f); path.lineTo(x, y + size / 2f); path.lineTo(x + size, y - size / 2f);
        } else {
            path.moveTo(x + size / 2f, y - size); path.lineTo(x - size / 2f, y); path.lineTo(x + size / 2f, y + size);
        }
        stroke(p, color, 1.8f);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void check(Canvas c, Paint p, float x, float y, int color) {
        Path path = new Path();
        path.moveTo(x - 5f, y); path.lineTo(x - 1.5f, y + 4f); path.lineTo(x + 5.5f, y - 4f);
        stroke(p, color, 2f);
        c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL);
    }

    private static void gear(Canvas c, Paint p, float x, float y, int color) { gear(c, p, x, y, color, 20f); }

    /** The gear drawn {@code size} px across (the trackpad screen keeps 20; the main page uses 22). */
    static void gear(Canvas c, Paint p, float x, float y, int color, float size) {
        Path outline = new Path(), hub = new Path();
        WidgetNavigationGlyphs.settingsGear(outline, hub);
        stroke(p, color, 1.9f);
        p.setStrokeJoin(Paint.Join.ROUND);
        float unit = size / 24f;
        c.save();
        c.translate(x - 12f * unit, y - 12f * unit);
        c.scale(unit, unit);
        c.drawPath(outline, p);
        c.drawPath(hub, p);
        c.restore();
        p.setStyle(Paint.Style.FILL);
    }

    static void guide(Context context, Canvas c, float x, float y, int color) {
        Drawable icon = context.getDrawable(R.drawable.ic_guide_book).mutate();
        icon.setTint(color);
        icon.setBounds(Math.round(x - 12f), Math.round(y - 12f), Math.round(x + 12f), Math.round(y + 12f));
        icon.draw(c);
    }

    private static void stroke(Paint p, int color, float width) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(width);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(color);
    }

    /** Greedy word wrap; the final permitted line is ellipsized, over-long words are cut. */
    private static String[] wrap(SafeBitmapText font, String text, float width, float size, int maxLines) {
        String[] words = text.trim().split("\\s+");
        java.util.ArrayList<String> lines = new java.util.ArrayList<>();
        String line = "";
        for (int i = 0; i < words.length; i++) {
            String candidate = line.isEmpty() ? words[i] : line + " " + words[i];
            if (font.width(candidate, size, false) <= width) { line = candidate; continue; }
            if (line.isEmpty()) { line = font.ellipsize(words[i], width, size, false); continue; }
            if (lines.size() == maxLines - 1) {
                // Out of lines: fold everything left into this last line and ellipsize it.
                StringBuilder rest = new StringBuilder(line);
                for (int j = i; j < words.length; j++) rest.append(' ').append(words[j]);
                lines.add(font.ellipsize(rest.toString(), width, size, false));
                return lines.toArray(new String[0]);
            }
            lines.add(line);
            line = font.width(words[i], size, false) <= width ? words[i]
                    : font.ellipsize(words[i], width, size, false);
        }
        if (!line.isEmpty() || lines.isEmpty()) lines.add(line);
        String[] wrapped = lines.toArray(new String[0]);
        // Short messages: lines of about the same width (BalancedLines). Long typed text keeps filling each line.
        return maxLines <= 4 ? BalancedLines.balance(wrapped, width, s -> font.width(s, size, false)) : wrapped;
    }
}
