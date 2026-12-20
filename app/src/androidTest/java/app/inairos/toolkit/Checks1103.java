package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/**
 * 1103 emulator checks. A voice command's yes/no question has No and Yes buttons and stays until it's answered: the
 * external display's popup (drawn in the helper with its font) and the Pod screen's card (drawn by Toolkit; the helper
 * fills the bar and maps taps to its buttons). A tap on the Pod card is told apart from a swipe or a hold.
 * Pictures and input only; the helper's hosting and Toolkit's listening are source-checked.
 */
final class Checks1103 {
    private Checks1103() { }

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    static String run(Instrumentation test) throws Exception {
        layoutRules();
        podTaps();
        File folder = new File(test.getTargetContext().getExternalFilesDir(null), "audit/question1103");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        podCards(folder);
        onMain(test, () -> {
            DisplayModePanel panel = new DisplayModePanel(test.getTargetContext(), null);
            try { glassesPrompt(panel, folder); } finally { panel.destroy(); }
            return null;
        });
        require(!BluetoothMouseController.connectTimedOut(null), "No session: no timed-out Connect");
        require("Connection window ended".equals(BluetoothMouseController.CONNECT_WINDOW_ENDED),
                "The Re-pair hint matches the transport's timed-out Connect");
        return "the question's layout and Pod taps (same button at both ends, only taps the widgets owned), its Pod "
                + "cards (red Yes when it closes or turns off, blue otherwise, the bar track only while listening, the "
                + "plain card on INAIR's screen), the glasses popup (No and Yes answer once; a click beside it, a hold, "
                + "a drag off a button and back (also batched), a right click, or a cancelled press doesn't; "
                + "release-only clicks as Window controls; a press begun beside it keeps both releases; hover, the "
                + "microphone off state, a long Yes label falls back to Yes, straight quotes), and the Re-pair hint's "
                + "timed-out Connect";
    }

    // ---- Layout: where the Pod card's buttons and bar are ----

    private static void layoutRules() throws Exception {
        try {
            Class.forName("app.inairos.toolkit.VoiceQuestionLayout");
        } catch (ClassNotFoundException missing) {
            throw new AssertionError("No voice question");
        }
        float left = VoiceQuestionLayout.podLeft(), top = VoiceQuestionLayout.podTop(VoiceQuestionLayout.BUTTONS_HEIGHT);
        require(left == 50f && top == 94f, "The card sits in the middle of the Pod screen: " + left + "," + top);
        float y = top + (VoiceQuestionLayout.BUTTON_TOP + VoiceQuestionLayout.BUTTON_BOTTOM) / 2f;
        require(VoiceQuestionLayout.podHit(left + 86, y) == VoiceQuestionLayout.NO, "No takes a tap");
        require(VoiceQuestionLayout.podHit(left + 230, y) == VoiceQuestionLayout.YES, "Yes takes a tap");
        require(VoiceQuestionLayout.podHit(left + 157, y) != 0, "The gap between them goes to one of them");
        require(VoiceQuestionLayout.podHit(left + 158, top + 40) == 0, "The title takes no tap");
        require(VoiceQuestionLayout.podHit(left + 158, top + VoiceQuestionLayout.BAR_TOP) == 0, "The bar takes no tap");
        require(VoiceQuestionLayout.podHit(10, y) == 0 && VoiceQuestionLayout.podHit(410, y) == 0,
                "Beside the card takes no tap");
        require(VoiceQuestionLayout.podHit(left + 86, top + VoiceQuestionLayout.BUTTON_BOTTOM + 20) == 0,
                "Below the buttons takes no tap");
        require(VoiceQuestionLayout.podHit(Float.NaN, y) == 0, "No position, no answer");
        require(VoiceQuestionLayout.barLeft(1_000, 1_000, 11_000) == 1f, "The bar is full when it starts");
        require(Math.abs(VoiceQuestionLayout.barLeft(6_000, 1_000, 11_000) - .5f) < .001f, "Half way, half left");
        require(VoiceQuestionLayout.barLeft(12_000, 1_000, 11_000) == 0f, "Empty once the microphone stops");
        require(VoiceQuestionLayout.barLeft(500, 1_000, 1_000) == 0f, "No microphone time: no bar");
        require(VoiceCommandSession.QUESTION_MIC_MS == 10_000L, "The microphone listens 10 s");
        require(VoiceCommandSession.QUESTION_MAX_MS == 60_000L, "The question stays up to a minute");
        require(VoiceQuestionLayout.MAX_MS == 60_000L && VoiceQuestionLayout.TIMED_OUT == 6,
                "The helper ends an unanswered question itself after a minute, with its own event");
        // A tap answers only if it began and ended on the same button.
        float noX = left + 86, yesX = left + 230;
        require(VoiceQuestionLayout.podButton(yesX, y, yesX + 4, y + 3) == VoiceQuestionLayout.YES,
                "A tap that stays on Yes answers yes");
        require(VoiceQuestionLayout.podButton(noX, y, noX, y) == VoiceQuestionLayout.NO, "and on No, no");
        require(VoiceQuestionLayout.podButton(left + 150, y, left + 168, y) == 0,
                "A slide from No into Yes answers nothing");
        require(VoiceQuestionLayout.podButton(yesX, y, yesX, top + 40) == 0, "A slide off Yes answers nothing");
    }

    // ---- A tap on the Pod card, not a swipe or a hold ----

    private static void podTaps() {
        VoiceCardTap tap = new VoiceCardTap();
        tap.begin(true, 1_000L, 136f, 276f, true);
        tap.move(1, 138f, 278f);
        require(tap.end(1_200L) && tap.wasTap(), "A short still touch on the widgets is a tap");
        require(tap.x() == 136f && tap.y() == 276f, "Where the tap began");
        tap.begin(true, 2_000L, 136f, 276f, true);
        tap.move(1, 200f, 276f);
        require(tap.end(2_200L) && !tap.wasTap(), "A swipe on the widgets still closes a card, but isn't a tap");
        tap.begin(true, 3_000L, 136f, 276f, true);
        require(tap.end(3_000L + VoiceCardTap.MAX_TAP_MS + 1) && !tap.wasTap(), "A hold isn't a tap");
        tap.begin(true, 4_000L, 136f, 276f, true);
        tap.key();
        require(!tap.end(4_100L) && !tap.wasTap(), "A button during the touch (the voice button again): no tap");
        tap.begin(true, 5_000L, 136f, 276f, true);
        tap.untimed();
        require(!tap.wasTap() && tap.end(5_100L) && !tap.wasTap(), "Untrusted timing is never a tap");
        tap.begin(false, 6_000L, 136f, 276f, true);
        require(!tap.end(6_100L) && !tap.wasTap(), "No card: nothing");
        // Only a tap the widgets owned from its start can answer a question's buttons (elsewhere INAIR gets it too).
        tap.begin(true, 7_000L, 136f, 276f, true);
        tap.move(1, 140f, 280f);
        require(tap.end(7_100L) && tap.wasWidgetTap(), "A tap on the widgets can answer");
        require(tap.endX() == 140f && tap.endY() == 280f, "Where the tap lifted");
        tap.begin(true, 8_000L, 136f, 276f, false);
        require(tap.end(8_100L) && tap.wasTap() && !tap.wasWidgetTap(),
                "A tap on INAIR's own screen closes the card but can't answer a button");
        tap.begin(true, 9_000L, 136f, 276f, true);
        tap.move(1, 200f, 276f);
        require(tap.end(9_200L) && !tap.wasWidgetTap(), "A swipe on the widgets can't answer");
    }

    // ---- The Pod screen card ----

    private static Bitmap decode(byte[] png) {
        require(png != null && png.length > 0, "A picture");
        Bitmap image = BitmapFactory.decodeByteArray(png, 0, png.length);
        require(image != null, "A readable picture");
        return image;
    }

    private static int diff(int a, int b) {
        return Math.max(Math.abs(Color.red(a) - Color.red(b)),
                Math.max(Math.abs(Color.green(a) - Color.green(b)), Math.abs(Color.blue(a) - Color.blue(b))));
    }

    private static int lightPixels(Bitmap image, RectF box) {
        int n = 0;
        for (int y = Math.max(0, (int) box.top); y < Math.min(image.getHeight(), (int) box.bottom); y++)
            for (int x = Math.max(0, (int) box.left); x < Math.min(image.getWidth(), (int) box.right); x++) {
                int c = image.getPixel(x, y);
                if (Color.alpha(c) > 200 && Color.red(c) + Color.green(c) + Color.blue(c) > 360) n++;
            }
        return n;
    }

    private static void podCards(File folder) throws Exception {
        String title = "Close Settings?";
        Bitmap danger = decode(ModeChipRenderer.renderPodQuestion(title, true, true, true));
        Bitmap safe = decode(ModeChipRenderer.renderPodQuestion("Did you mean “Open Spotify”?", false, true, true));
        Bitmap off = decode(ModeChipRenderer.renderPodQuestion(title, true, false, true));
        Bitmap plain = decode(ModeChipRenderer.renderPodQuestion(title, true, true, false));
        Bitmap plainOff = decode(ModeChipRenderer.renderPodQuestion(title, true, false, false));
        try {
            for (Bitmap card : new Bitmap[]{danger, safe, off})
                require(card.getWidth() == VoiceQuestionLayout.CARD_WIDTH
                        && card.getHeight() == VoiceQuestionLayout.BUTTONS_HEIGHT, "The card with buttons is 316x228");
            for (Bitmap card : new Bitmap[]{plain, plainOff})
                require(card.getWidth() == VoiceQuestionLayout.CARD_WIDTH
                        && card.getHeight() == VoiceQuestionLayout.PLAIN_HEIGHT, "The plain card is 316x188");
            int buttonY = (int) ((VoiceQuestionLayout.BUTTON_TOP + VoiceQuestionLayout.BUTTON_BOTTOM) / 2);
            int noX = (int) VoiceQuestionLayout.NO_LEFT + 12, yesX = (int) VoiceQuestionLayout.YES_LEFT + 12;
            require(diff(danger.getPixel(yesX, buttonY), WindowPromptStyle.CLOSE) <= 8,
                    "Yes is red when it closes something: " + Integer.toHexString(danger.getPixel(yesX, buttonY)));
            require(diff(danger.getPixel(noX, buttonY), WindowPromptStyle.ACTIVE) <= 8, "No is then the blue default");
            require(diff(safe.getPixel(yesX, buttonY), WindowPromptStyle.ACTIVE) <= 8, "Otherwise Yes is the blue default");
            require(diff(safe.getPixel(noX, buttonY), WindowPromptStyle.BUTTON) <= 8, "and No is plain");
            int barX = (int) VoiceQuestionLayout.BAR_LEFT + 20, barY = (int) VoiceQuestionLayout.BAR_TOP + 2;
            require(diff(danger.getPixel(barX, barY), 0xFF26324A) <= 10, "The bar track while listening");
            require(diff(off.getPixel(barX, barY), 0xFF26324A) > 10, "No bar once the microphone is off");
            RectF titleArea = new RectF(22, VoiceQuestionLayout.TITLE_TOP, 294, VoiceQuestionLayout.TITLE_BOTTOM);
            RectF micLine = new RectF(22, VoiceQuestionLayout.MIC_BASELINE - 18, 294, VoiceQuestionLayout.MIC_BASELINE + 5);
            for (Bitmap card : new Bitmap[]{danger, safe, off, plain, plainOff}) {
                require(lightPixels(card, titleArea) > 40, "The question's title");
                require(lightPixels(card, micLine) > 0 || card == off || card == plainOff, "The microphone line");
            }
            // The cards as the Pod shows them (the helper fills the bar; here two thirds left).
            save(folder, "pod-danger.png", onPod(danger, .66f));
            save(folder, "pod-safe.png", onPod(safe, .66f));
            save(folder, "pod-mic-off.png", onPod(off, 0f));
            save(folder, "pod-plain.png", onPod(plain, .66f));
            save(folder, "pod-plain-mic-off.png", onPod(plainOff, 0f));
        } finally {
            danger.recycle(); safe.recycle(); off.recycle(); plain.recycle(); plainOff.recycle();
        }
    }

    /** The Pod's round screen with the card in the middle and the helper's bar fill. */
    private static Bitmap onPod(Bitmap card, float left) {
        Bitmap screen = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(screen);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF101318);
        canvas.drawCircle(208, 208, 208, paint);
        Bitmap frame = card.copy(Bitmap.Config.ARGB_8888, true);
        if (left > 0f) {
            paint.setColor(PodUi.CYAN);
            new Canvas(frame).drawRoundRect(new RectF(VoiceQuestionLayout.BAR_LEFT, VoiceQuestionLayout.BAR_TOP,
                    VoiceQuestionLayout.BAR_LEFT + (VoiceQuestionLayout.BAR_RIGHT - VoiceQuestionLayout.BAR_LEFT) * left,
                    VoiceQuestionLayout.BAR_BOTTOM), 2, 2, paint);
        }
        canvas.drawBitmap(frame, VoiceQuestionLayout.podLeft(), VoiceQuestionLayout.podTop(frame.getHeight()), null);
        frame.recycle();
        return screen;
    }

    private static void save(File folder, String name, Bitmap image) throws Exception {
        try (FileOutputStream out = new FileOutputStream(new File(folder, name))) {
            require(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Preview saved");
        } finally { image.recycle(); }
    }

    // ---- The popup on the external display ----

    private static Object field(Object owner, String name) throws Exception {
        Field f = VoiceQuestionPrompt.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static final int W = 1920, H = 1080;

    private static Bitmap draw(VoiceQuestionPrompt prompt) {
        Bitmap image = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(0xFF0B0D11);
        prompt.draw(canvas, W, H);
        return image;
    }

    /** A box of the prompt's card on the screen it was last drawn for. */
    private static RectF onScreen(VoiceQuestionPrompt prompt, RectF box) throws Exception {
        float scale = (Float) field(prompt, "scale"), left = (Float) field(prompt, "left"), top = (Float) field(prompt, "top");
        return new RectF(left + box.left * scale, top + box.top * scale, left + box.right * scale, top + box.bottom * scale);
    }

    private static void click(VoiceQuestionPrompt prompt, float downX, float downY, float upX, float upY) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, downX, downY, 0);
        MotionEvent press = MotionEvent.obtain(now, now, MotionEvent.ACTION_BUTTON_PRESS, downX, downY, 0);
        MotionEvent release = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_BUTTON_RELEASE, upX, upY, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, upX, upY, 0);
        try {
            for (MotionEvent event : new MotionEvent[]{down, press, release, up}) prompt.pointer(event, W, H);
        } finally { down.recycle(); press.recycle(); release.recycle(); up.recycle(); }
    }

    private static void glassesPrompt(DisplayModePanel panel, File folder) throws Exception {
        List<Boolean> answers = new ArrayList<>();
        VoiceQuestionPrompt prompt = new VoiceQuestionPrompt(panel, "Close Settings?", "Yes, close Settings", true,
                10_000L, answers::add);
        long now = SystemClock.uptimeMillis();
        prompt.startMic(now - 3_000L, now + 7_000L);  // 70% of the microphone's time left
        Bitmap listening = draw(prompt);
        RectF no = onScreen(prompt, (RectF) field(prompt, "noBox"));
        RectF yes = onScreen(prompt, (RectF) field(prompt, "yesBox"));
        RectF card = onScreen(prompt, (RectF) field(prompt, "card"));
        require(card.centerX() > W / 2f - 2 && card.centerX() < W / 2f + 2 && card.centerY() > H / 2f - 2
                && card.centerY() < H / 2f + 2, "The popup is centered");
        require("Yes, close Settings".equals(field(prompt, "yesLabel")), "The long Yes label fits");
        require(diff(listening.getPixel((int) yes.left + 14, (int) yes.centerY()), WindowPromptStyle.CLOSE) <= 8,
                "Yes is red when it closes something");
        require(diff(listening.getPixel((int) no.left + 14, (int) no.centerY()), WindowPromptStyle.ACTIVE) <= 8,
                "No is the blue default then");
        float micY = (Float) field(prompt, "micY"), barY = (Float) field(prompt, "barY");
        RectF barFull = onScreen(prompt, new RectF(32, barY, 528, barY + 4));
        int cyan = 0, track = 0;
        for (int x = (int) barFull.left + 2; x < (int) barFull.right - 2; x++) {
            int c = listening.getPixel(x, (int) barFull.centerY());
            if (diff(c, PodUi.CYAN) <= 30) cyan++; else if (diff(c, 0xFF26324A) <= 12) track++;
        }
        float filled = cyan / (float) (cyan + track);
        require(filled > .6f && filled < .8f, "The bar shows the microphone's time left: " + filled);
        RectF micIcon = onScreen(prompt, new RectF(30, micY - 22, 58, micY + 8));
        int micCyan = 0;
        for (int y = (int) micIcon.top; y < (int) micIcon.bottom; y++)
            for (int x = (int) micIcon.left; x < (int) micIcon.right; x++)
                if (diff(listening.getPixel(x, y), PodUi.CYAN) <= 40) micCyan++;
        require(micCyan > 20, "A cyan microphone while listening");
        // A click beside it, or pressed on Yes and let go on No: nothing.
        click(prompt, card.left - 40, card.centerY(), card.left - 40, card.centerY());
        click(prompt, card.centerX(), card.top + 20, card.centerX(), card.top + 20);
        click(prompt, yes.centerX(), yes.centerY(), no.centerX(), no.centerY());
        require(answers.isEmpty(), "Only a click on No or Yes answers: " + answers);
        // Hover lights a button.
        long t = SystemClock.uptimeMillis();
        MotionEvent hover = MotionEvent.obtain(t, t, MotionEvent.ACTION_HOVER_MOVE, yes.centerX(), yes.centerY(), 0);
        try { prompt.pointer(hover, W, H); } finally { hover.recycle(); }
        prompt.micOff();
        Bitmap hovered = draw(prompt);
        require(diff(hovered.getPixel((int) yes.left + 14, (int) yes.centerY()), WindowPromptStyle.CLOSE_ACTIVE) <= 8,
                "Hover lights Yes");
        int barAfter = 0;
        for (int x = (int) barFull.left + 2; x < (int) barFull.right - 2; x++)
            if (diff(hovered.getPixel(x, (int) barFull.centerY()), PodUi.CYAN) <= 30) barAfter++;
        require(barAfter == 0, "No bar once the microphone is off");
        int micGrey = 0, micCyanAfter = 0;
        for (int y = (int) micIcon.top; y < (int) micIcon.bottom; y++)
            for (int x = (int) micIcon.left; x < (int) micIcon.right; x++) {
                int c = hovered.getPixel(x, y);
                if (diff(c, PodUi.DISABLED_TEXT) <= 30) micGrey++;
                if (diff(c, PodUi.CYAN) <= 40) micCyanAfter++;
            }
        require(micGrey > 20 && micCyanAfter == 0, "A grey crossed-out microphone once it's off");
        click(prompt, yes.centerX(), yes.centerY(), yes.centerX(), yes.centerY());
        require(answers.size() == 1 && answers.get(0), "Yes answers yes, once: " + answers);
        click(prompt, no.centerX(), no.centerY(), no.centerX(), no.centerY());
        require(answers.size() == 2 && !answers.get(1), "No answers no");
        save(folder, "glasses-listening.png", listening);
        save(folder, "glasses-mic-off-hover.png", hovered);

        VoiceQuestionPrompt open = new VoiceQuestionPrompt(panel, "Did you mean “Open Spotify”?",
                "Yes, close a very long application name that cannot fit here", false, 10_000L, answers::add);
        open.startMic(now, now + 10_000L);
        Bitmap safe = draw(open);
        require("Yes".equals(field(open, "yesLabel")), "A Yes label that doesn't fit falls back to Yes");
        @SuppressWarnings("unchecked") List<String> lines = (List<String>) field(open, "titleLines");
        require(!String.join(" ", lines).contains("“"), "Straight quotes in the helper's font");
        RectF safeYes = onScreen(open, (RectF) field(open, "yesBox"));
        RectF safeNo = onScreen(open, (RectF) field(open, "noBox"));
        require(diff(safe.getPixel((int) safeYes.left + 14, (int) safeYes.centerY()), WindowPromptStyle.ACTIVE) <= 8,
                "Yes is the blue default when nothing closes");
        require(diff(safe.getPixel((int) safeNo.left + 14, (int) safeNo.centerY()), WindowPromptStyle.BUTTON) <= 8,
                "and No is plain");
        save(folder, "glasses-closest-match.png", safe);
        prompt.release();
        open.release();
        clickRules(panel);
    }

    private static void send(VoiceQuestionPrompt prompt, int action, float x, float y, long time) {
        MotionEvent event = MotionEvent.obtain(time, time, action, x, y, 0);
        try { prompt.pointer(event, W, H); } finally { event.recycle(); }
    }

    /** Only a short click that stays on its button answers; INAIR's release-only clicks answer as in Window controls. */
    private static void clickRules(DisplayModePanel panel) throws Exception {
        List<Boolean> answers = new ArrayList<>();
        VoiceQuestionPrompt prompt = new VoiceQuestionPrompt(panel, "Close Settings?", "Yes", true, 0L, answers::add);
        draw(prompt).recycle();
        RectF yes = onScreen(prompt, (RectF) field(prompt, "yesBox"));
        RectF no = onScreen(prompt, (RectF) field(prompt, "noBox"));
        long t = SystemClock.uptimeMillis() + 100_000L;
        // Held on Yes for a second and a half.
        send(prompt, MotionEvent.ACTION_DOWN, yes.centerX(), yes.centerY(), t);
        send(prompt, MotionEvent.ACTION_UP, yes.centerX(), yes.centerY(), t + 1_500L);
        require(answers.isEmpty(), "A hold on Yes doesn't answer");
        // Pressed on Yes, dragged onto No and back.
        t += 10_000L;
        send(prompt, MotionEvent.ACTION_DOWN, yes.centerX(), yes.centerY(), t);
        send(prompt, MotionEvent.ACTION_MOVE, no.centerX(), no.centerY(), t + 50L);
        send(prompt, MotionEvent.ACTION_MOVE, yes.centerX(), yes.centerY(), t + 100L);
        send(prompt, MotionEvent.ACTION_UP, yes.centerX(), yes.centerY(), t + 150L);
        require(answers.isEmpty(), "A drag off Yes and back doesn't answer");
        // A press the popup lost (cancelled), then its release on Yes.
        t += 10_000L;
        send(prompt, MotionEvent.ACTION_DOWN, yes.centerX(), yes.centerY(), t);
        send(prompt, MotionEvent.ACTION_CANCEL, yes.centerX(), yes.centerY(), t + 50L);
        send(prompt, MotionEvent.ACTION_UP, yes.centerX(), yes.centerY(), t + 100L);
        send(prompt, MotionEvent.ACTION_BUTTON_RELEASE, yes.centerX(), yes.centerY(), t + 110L);
        require(answers.isEmpty(), "A cancelled press's release doesn't answer");
        // A short click with a slight wobble on Yes answers.
        t += 10_000L;
        send(prompt, MotionEvent.ACTION_DOWN, yes.centerX(), yes.centerY(), t);
        send(prompt, MotionEvent.ACTION_MOVE, yes.centerX() + 3, yes.centerY() + 2, t + 40L);
        send(prompt, MotionEvent.ACTION_UP, yes.centerX() + 3, yes.centerY() + 2, t + 90L);
        require(answers.size() == 1 && answers.get(0), "A short click on Yes answers yes: " + answers);
        // INAIR's release without its press, on No.
        t += 10_000L;
        send(prompt, MotionEvent.ACTION_BUTTON_RELEASE, no.centerX(), no.centerY(), t);
        send(prompt, MotionEvent.ACTION_UP, no.centerX(), no.centerY(), t + 5L);
        require(answers.size() == 2 && !answers.get(1), "A release-only click on No answers no, once: " + answers);
        // A right click on Yes.
        t += 10_000L;
        MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties()};
        props[0].id = 0;
        props[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords()};
        coords[0].x = yes.centerX();
        coords[0].y = yes.centerY();
        MotionEvent right = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 1, props, coords, 0,
                MotionEvent.BUTTON_SECONDARY, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_MOUSE, 0);
        try { prompt.pointer(right, W, H); } finally { right.recycle(); }
        send(prompt, MotionEvent.ACTION_UP, yes.centerX(), yes.centerY(), t + 80L);
        require(answers.size() == 2, "A right click doesn't answer: " + answers);
        // Pressed on Yes, a batched move that went over No and came back to Yes, released on Yes.
        t += 10_000L;
        send(prompt, MotionEvent.ACTION_DOWN, yes.centerX(), yes.centerY(), t);
        MotionEvent batch = MotionEvent.obtain(t, t + 40L, MotionEvent.ACTION_MOVE, no.centerX(), no.centerY(), 0);
        batch.addBatch(t + 60L, yes.centerX(), yes.centerY(), 1f, 1f, 0);
        try { prompt.pointer(batch, W, H); } finally { batch.recycle(); }
        send(prompt, MotionEvent.ACTION_UP, yes.centerX(), yes.centerY(), t + 90L);
        require(answers.size() == 2, "A batched move over No and back doesn't answer: " + answers);
        prompt.release();
        outsideFence();
    }

    /** The popup host's fence: a press that began beside the popup keeps both of its releases. */
    private static void outsideFence() {
        PopupOutsidePress fence = new PopupOutsidePress();
        long t = 1_000L;
        require(fence.event(PopupOutsidePress.Action.PRESS, true, 0, 10f, 10f, 1, 8f, t).consume(),
                "A press beside the popup is kept");
        require(fence.event(PopupOutsidePress.Action.RELEASE, false, 0, 900f, 500f, 1, 8f, t + 300L).consume(),
                "Its release over the popup is kept");
        require(fence.event(PopupOutsidePress.Action.RELEASE, false, 0, 900f, 500f, 1, 8f, t + 305L).consume(),
                "and the paired second release too (not a release-only click)");
        t += 5_000L;
        require(!fence.event(PopupOutsidePress.Action.PRESS, false, 0, 900f, 500f, 1, 8f, t).consume()
                        && !fence.event(PopupOutsidePress.Action.RELEASE, false, 0, 900f, 500f, 1, 8f, t + 80L).consume()
                        && !fence.event(PopupOutsidePress.Action.RELEASE, false, 0, 900f, 500f, 1, 8f, t + 85L).consume(),
                "A click on the popup still reaches it");
        t += 5_000L;
        require(!fence.event(PopupOutsidePress.Action.RELEASE, false, 0, 900f, 500f, 1, 8f, t).consume(),
                "INAIR's release-only click on the popup still reaches it");
    }
}
