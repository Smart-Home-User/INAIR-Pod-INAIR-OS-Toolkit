package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;

/**
 * 1091: voice cards follow the screen Voice commands was started on (only the Pod card from the Pod's own screen; the
 * glasses card, INAIR's 800x110 notification banner and the Pod card as the last resort from the external display);
 * the timing log carries milliseconds, never words; Bluetooth Input's Voice Delete deletes one letter per tap and keeps
 * deleting while held, only on the connection it started on. Synthetic data only.
 */
final class Checks1091 {
    private static int checks;

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
        checks++;
    }

    private static <T> T onMain(Instrumentation test, Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        test.runOnMainSync(task);
        return task.get();
    }

    /** For exact 1090: Delete only took back a phrase typed by voice, so with nothing typed it deleted nothing. */
    static String previous(Instrumentation test) throws Exception {
        FakeHost host = new FakeHost();
        BluetoothVoice voice = onMain(test, () -> new BluetoothVoice(test.getTargetContext(), host));
        onMain(test, () -> { voice.open(true); voice.key(BluetoothMouseLayout.VOICE_DELETE_KEY); return null; });
        if (host.backspaces() != 1) throw new AssertionError("Delete with nothing typed deleted " + host.backspaces());
        onMain(test, () -> { voice.open(false); return null; });
        return "Delete deletes a letter";
    }

    static String run(Instrumentation test) throws Exception {
        checks = 0;
        try {
            cards(test);
            timing(test);
            delete(test);
        } catch (AssertionError failure) {
            throw failure;
        } catch (Throwable failure) {
            Throwable cause = failure;
            while ((cause instanceof java.lang.reflect.InvocationTargetException
                    || cause instanceof java.util.concurrent.ExecutionException) && cause.getCause() != null) {
                cause = cause.getCause();
            }
            if (cause instanceof AssertionError assertion) throw assertion;
            throw new AssertionError(cause.toString(), failure);
        }
        return checks + " checks: voice cards follow where Voice commands was started (Pod card only from the Pod's "
                + "screen; glasses card, 800x110 banner and Pod card from the external display, the help card too); "
                + "the timing log has milliseconds only; Voice Delete: one letter per tap (also with nothing typed by "
                + "voice), more while held, none after a hold or a slide off the key, stops on another connection; "
                + "Enter unchanged";
    }

    // ---- Voice cards ---------------------------------------------------------------------------------------------
    private static VoiceCommandSession session(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        return onMain(test, () -> new VoiceCommandSession(context, new VoiceCommandSession.Host() {
            @Override public PrivilegeBridge bridge() { return null; }
            @Override public boolean presenting() { return false; }
            @Override public Context renderContext() { return context; }
            @Override public void microphone(boolean on, Consumer<Boolean> ready) { ready.accept(false); }
            @Override public void launch(String packageName) { }
            @Override public void runAutomation(String key) { }
            @Override public String gestureMode(String mode) { return null; }
            @Override public String customGestures(boolean on) { return null; }
            @Override public String widgets(String what, int page) { return null; }
            @Override public String time(String command, int seconds) { return null; }
        }));
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static byte[] picture(Object card, String component) throws Exception {
        Method accessor = card.getClass().getDeclaredMethod(component);
        accessor.setAccessible(true);
        return (byte[]) accessor.invoke(card);
    }

    private static int[] size(byte[] png) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(png, 0, png.length, bounds);
        return new int[]{bounds.outWidth, bounds.outHeight};
    }

    private static void cards(Instrumentation test) throws Exception {
        VoiceCommandSession session = session(test);
        try {
            Method card = VoiceCommandSession.class.getDeclaredMethod("card", String.class, String.class, int.class);
            card.setAccessible(true);
            // Started on the Pod's own screen: only the Pod card, so the helper can't put it on the glasses.
            set(session, "presenting", false);
            Object pod = onMain(test, () -> card.invoke(session, "Listening…", "Say a command · press again to stop", PodUi.ACTIVE));
            require(picture(pod, "glasses") == null, "A Pod-screen press sends no glasses card");
            require(picture(pod, "banner") == null, "A Pod-screen press sends no banner");
            require(picture(pod, "pod") != null && size(picture(pod, "pod"))[0] > 0, "A Pod-screen press sends the Pod card");
            // Started on the external display: the glasses card, the banner (800x110) and the Pod card as a last resort.
            set(session, "presenting", true);
            Object external = onMain(test, () -> card.invoke(session, "Did you mean “Window controls”?",
                    "Say yes or no, or press again for yes", PodUi.ACTIVE));
            require(picture(external, "glasses") != null, "An external-display press sends the glasses card");
            byte[] banner = picture(external, "banner");
            require(banner != null, "An external-display press sends the banner");
            int[] bannerSize = size(banner);
            require(bannerSize[0] == 800 && bannerSize[1] == 110, "The banner is 800x110: " + bannerSize[0] + "x" + bannerSize[1]);
            require(banner.length <= CompactGestureNoticePolicy.MAX_PNG, "The banner fits the notice host's limit");
            require(picture(external, "pod") != null, "The Pod card stays as the last resort");
            save(test, "banner-question", banner);
            // A card without a hint, and a hint with line breaks, still make a one-line banner.
            Object done = onMain(test, () -> card.invoke(session, "Volume 50%", "", PodUi.SUCCESS));
            require(size(picture(done, "banner"))[1] == 110, "A card without a hint has a banner");
            save(test, "banner-done", picture(done, "banner"));
            Object lines = onMain(test, () -> card.invoke(session, "Try saying", "open Settings\nvolume 50", PodUi.ACTIVE));
            require(size(picture(lines, "banner"))[1] == 110, "Line breaks fit one banner line");
        } finally {
            onMain(test, () -> { session.close(); return null; });
        }
    }

    // ---- Timing log ----------------------------------------------------------------------------------------------
    private static void timing(Instrumentation test) throws Exception {
        VoiceCommandSession session = session(test);
        try {
            long now = SystemClock.uptimeMillis();
            set(session, "pressAt", now - 900L);
            set(session, "listenAt", now - 800L);
            set(session, "readyAt", now - 700L);
            set(session, "speechAt", now - 500L);
            set(session, "firstWordsAt", now - 400L);
            set(session, "lastWordsAt", now - 300L);
            set(session, "endAt", -1L);
            Method timing = VoiceCommandSession.class.getDeclaredMethod("timing", String.class);
            timing.setAccessible(true);
            String line = (String) timing.invoke(session, "pause");
            require(line.matches("via=pause listen=100 ready=100 speech=300 words=400\\.\\.500 end=- decided=\\d+"),
                    "Timing line: " + line);
            require(!line.contains("Listening") && !line.contains("settings"), "No words in the timing line");
        } finally {
            onMain(test, () -> { session.close(); return null; });
        }
    }

    // ---- Voice Delete ----------------------------------------------------------------------------------------------
    static final class FakeHost implements BluetoothVoice.Host {
        volatile long target = 7;
        volatile boolean idle = true;
        final List<long[]> typed = new ArrayList<>();
        @Override public long target() { return target; }
        @Override public boolean typingIdle(long on) { return idle; }
        @Override public synchronized boolean type(long on, int[] strokes) {
            if (on != target) return false;
            for (int stroke : strokes) typed.add(new long[]{on, stroke});
            return true;
        }
        @Override public void microphone(boolean on, boolean ask, Consumer<Boolean> ready) { }
        @Override public void awake() { }
        @Override public void changed() { }
        @Override public void haptic(int type) { }
        synchronized int backspaces() {
            int count = 0;
            for (long[] stroke : typed) if (stroke[1] == BluetoothTyping.BACKSPACE) count++;
            return count;
        }
        synchronized int count(int key) {
            int count = 0;
            for (long[] stroke : typed) if (stroke[1] == key) count++;
            return count;
        }
        synchronized void clear() { typed.clear(); }
    }

    private static void delete(Instrumentation test) throws Exception {
        FakeHost host = new FakeHost();
        BluetoothVoice voice = onMain(test, () -> new BluetoothVoice(test.getTargetContext(), host));
        onMain(test, () -> { voice.open(true); return null; });
        try {
            // A tap: one letter, also with nothing typed by voice.
            onMain(test, () -> { voice.key(BluetoothMouseLayout.VOICE_DELETE_KEY); return null; });
            require(host.backspaces() == 1, "A tap deletes one letter: " + host.backspaces());
            // A short touch on Delete: one letter when it lifts.
            host.clear();
            onMain(test, () -> { voice.deleteDown(); return null; });
            SystemClock.sleep(120L);
            onMain(test, () -> { voice.deleteUp(true); return null; });
            require(host.backspaces() == 1, "A short touch deletes one letter: " + host.backspaces());
            SystemClock.sleep(BluetoothVoice.HOLD_MS + 200L);
            require(host.backspaces() == 1, "Nothing more after the lift");
            // Held: after HOLD_MS it keeps deleting; lifting adds nothing more.
            host.clear();
            onMain(test, () -> { voice.deleteDown(); return null; });
            SystemClock.sleep(BluetoothVoice.HOLD_MS + 5 * BluetoothVoice.REPEAT_MS + 60L);
            int held = host.backspaces();
            require(held >= 3, "Holding keeps deleting: " + held);
            onMain(test, () -> { voice.deleteUp(true); return null; });
            int afterLift = host.backspaces();
            require(afterLift <= held + 1, "Lifting after a hold adds no extra letter: " + held + " then " + afterLift);
            SystemClock.sleep(300L);
            require(host.backspaces() == afterLift, "Deleting stops at the lift");
            // A slow link: while the last Backspace is still waiting, the hold adds none; it goes on once it's out.
            host.clear();
            host.idle = false;
            onMain(test, () -> { voice.deleteDown(); return null; });
            SystemClock.sleep(BluetoothVoice.HOLD_MS + 6 * BluetoothVoice.REPEAT_MS);
            require(host.backspaces() == 0, "A held Delete waits for the link: " + host.backspaces());
            host.idle = true;
            SystemClock.sleep(4 * BluetoothVoice.REPEAT_MS);
            int resumed = host.backspaces();
            require(resumed >= 1, "...and goes on once typing is through");
            host.idle = false;
            onMain(test, () -> { voice.deleteUp(true); return null; });
            SystemClock.sleep(300L);
            require(host.backspaces() <= resumed + 1, "Nothing piles up after the lift: " + resumed + " then " + host.backspaces());
            // A hold that only waited on the link adds nothing when it lifts (it wasn't a tap).
            host.clear();
            onMain(test, () -> { voice.deleteDown(); return null; });
            SystemClock.sleep(BluetoothVoice.HOLD_MS + 2 * BluetoothVoice.REPEAT_MS);
            onMain(test, () -> { voice.deleteUp(true); return null; });
            SystemClock.sleep(200L);
            require(host.backspaces() == 0, "A held Delete that never got through adds none at the lift: " + host.backspaces());
            host.idle = true;
            // The typing queue: idle until something is typed, busy while its press waits.
            BluetoothMouseReportQueue queue = new BluetoothMouseReportQueue();
            queue.activate(5, 1);
            require(queue.textIdle(5) && !queue.textIdle(6), "An empty queue is idle (for its own connection only)");
            require(queue.offerText(5, new int[]{BluetoothTyping.BACKSPACE}) && !queue.textIdle(5), "A queued Backspace isn't idle");
            require(queue.begin(5, SystemClock.elapsedRealtime()) != null && !queue.textIdle(5), "Nor while its release waits");
            // Sliding off the key: nothing (the lift is off the key).
            host.clear();
            onMain(test, () -> { voice.deleteDown(); return null; });
            SystemClock.sleep(100L);
            onMain(test, () -> { voice.deleteCancel(); voice.deleteUp(false); return null; });
            SystemClock.sleep(BluetoothVoice.HOLD_MS + 200L);
            require(host.backspaces() == 0, "A slide off Delete deletes nothing: " + host.backspaces());
            // Another connection during a hold: deleting stops; nothing is typed on the new one.
            host.clear();
            onMain(test, () -> { voice.deleteDown(); return null; });
            SystemClock.sleep(BluetoothVoice.HOLD_MS + 2 * BluetoothVoice.REPEAT_MS);
            int before = host.backspaces();
            require(before >= 1, "The hold deleted before the switch");
            host.target = 8;
            SystemClock.sleep(6 * BluetoothVoice.REPEAT_MS);
            require(host.backspaces() <= before + 1, "Another connection ends the hold");
            synchronized (host) {
                for (long[] stroke : host.typed) require(stroke[0] == 7, "Nothing typed on the new connection");
            }
            onMain(test, () -> { voice.deleteUp(true); return null; });
            host.target = 7;
            // Enter is unchanged: one Enter per tap.
            host.clear();
            onMain(test, () -> { voice.key(BluetoothMouseLayout.VOICE_ENTER_KEY); return null; });
            require(host.count(BluetoothTyping.ENTER) == 1 && host.backspaces() == 0, "Enter presses Enter once");
            // Closing the page while held stops it.
            host.clear();
            onMain(test, () -> { voice.deleteDown(); voice.open(false); return null; });
            SystemClock.sleep(BluetoothVoice.HOLD_MS + 4 * BluetoothVoice.REPEAT_MS);
            require(host.backspaces() == 0, "Closing the page stops a held Delete");
        } finally {
            onMain(test, () -> { voice.open(false); return null; });
        }
    }

    private static void save(Instrumentation test, String name, byte[] png) throws Exception {
        File dir = new File(test.getTargetContext().getExternalFilesDir(null), "audit/checks1091");
        require(dir.isDirectory() || dir.mkdirs(), "Picture directory");
        Bitmap check = BitmapFactory.decodeByteArray(png, 0, png.length);
        require(check != null, "Picture decodes");
        check.recycle();
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            out.write(png);
        }
    }
}
