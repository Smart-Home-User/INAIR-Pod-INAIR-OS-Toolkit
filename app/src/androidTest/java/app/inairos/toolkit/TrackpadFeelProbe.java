package app.inairos.toolkit;

import android.os.SystemClock;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Emulator-only shell probe for 746 (run by TrackpadFeelChecks through app_process as shell, the
 * way the helper runs). Opens Toolkit's real virtual mouse (NativeTrackpad's JNI, /dev/uhid),
 * plays simulated finger strokes through the real TrackpadMotion in real time and prints one
 * line per scenario: name, uptime start/end, counts sent and the Android-model cursor prediction.
 * Moves only; never presses a button. Refuses anything but the API 35 emulator.
 */
public final class TrackpadFeelProbe {
    private static Method report;
    private static int fd = -1;

    public static void main(String[] args) throws Exception {
        String qemu = (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class)
                .invoke(null, "ro.kernel.qemu");
        if (!"1".equals(qemu) || android.os.Build.VERSION.SDK_INT != 35) {
            System.out.println("REFUSED not the API 35 emulator");
            return;
        }
        System.load(args[0] + "/libinair_input.so");
        Class<?> trackpad = Class.forName("app.inairos.toolkit.NativeTrackpad");
        Method open = trackpad.getDeclaredMethod("openNative");
        Method poll = trackpad.getDeclaredMethod("pollNative", int.class);
        report = trackpad.getDeclaredMethod("reportNative", int.class, int.class, int.class, int.class);
        Method close = trackpad.getDeclaredMethod("closeNative", int.class);
        for (Method m : new Method[]{open, poll, report, close}) m.setAccessible(true);
        fd = (int) open.invoke(null);
        if (fd < 0) { System.out.println("FAIL uhid open"); return; }
        try {
            long deadline = SystemClock.uptimeMillis() + 5000;
            int state = 0;
            while (state != 1 && SystemClock.uptimeMillis() < deadline) {
                state = (int) poll.invoke(null, fd);
                if (state < 0) { System.out.println("FAIL uhid state"); return; }
                Thread.sleep(25);
            }
            if (state != 1) { System.out.println("FAIL uhid not opened by Android"); return; }
            Thread.sleep(1200); // Android adds the pointer and shows the cursor.
            System.out.println("READY " + SystemClock.uptimeMillis());
            int direction = 1;
            for (boolean smooth : new boolean[]{false, true}) {
                String mode = smooth ? "smooth" : "classic";
                Random r = new Random(746);
                for (int i = 0; i < 12; i++)
                    play(mode + " tap" + i, TrackpadFeelSim.tap(r, 0, 208, 208, TrackpadFeelSim.HZ), smooth);
                // Fast moves three times each: the emulator's acceleration jumps when the real-time
                // playback happens to send a burst, so the checks compare the middle result.
                for (float speed : new float[]{20, 60, 120, 250, 500}) {
                    float distance = speed <= 20 ? 30 : speed <= 60 ? 40 : speed <= 120 ? 50 : 60;
                    for (int rep = 0; rep < (speed >= 500 ? 3 : 1); rep++) {
                        play(mode + " steady" + (int) speed + "#" + rep, TrackpadFeelSim.steady(new Random(1000 + (int) speed),
                                0, direction > 0 ? 40 : 376, 208, speed * direction, distance, TrackpadFeelSim.HZ), smooth);
                        direction = -direction;
                    }
                }
                for (long ms : new long[]{600, 300, 150}) {
                    for (int rep = 0; rep < (ms <= 150 ? 3 : 1); rep++) {
                        play(mode + " reach" + ms + "#" + rep, TrackpadFeelSim.stroke(new Random(77), 0, direction > 0 ? 100 : 316, 208,
                                60 * direction, 0, ms, 0, TrackpadFeelSim.HZ), smooth);
                        direction = -direction;
                    }
                }
            }
            System.out.println("DONE " + SystemClock.uptimeMillis());
        } finally {
            close.invoke(null, fd);
        }
    }

    /** Plays one contact in real time; prints name start end sentX sentY modelX modelY. */
    private static void play(String name, List<TrackpadFeelSim.Frame> frames, boolean smooth) throws Exception {
        List<TrackpadFeelSim.Report> sent = new ArrayList<>();
        long[] now = {0};
        TrackpadMotion motion = new TrackpadMotion(new TrackpadMotion.Output() {
            @Override public void move(int x, int y) {
                try {
                    int result = (int) report.invoke(null, fd, 0, x, y);
                    if (result != 0) throw new IllegalStateException("report failed");
                } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
                sent.add(new TrackpadFeelSim.Report(now[0], x, y));
            }
            @Override public void click(int button) {} // never clicks on the emulator
        });
        motion.configure(2f, true, true);
        motion.frame(0, 0, 0, 0, false);
        motion.setSmoothPointer(smooth);
        long start = SystemClock.uptimeMillis() + 20;
        int id = 1;
        for (TrackpadFeelSim.Frame f : frames) {
            long at = start + f.t;
            long wait = at - SystemClock.uptimeMillis();
            if (wait > 0) Thread.sleep(wait);
            now[0] = SystemClock.uptimeMillis();
            if (f.down) motion.frame(new int[]{id}, new float[]{f.x}, new float[]{f.y}, now[0], false);
            else motion.frame(new int[0], new float[0], new float[0], now[0], false);
        }
        long end = SystemClock.uptimeMillis();
        int sx = 0, sy = 0;
        for (TrackpadFeelSim.Report s : sent) { sx += s.x; sy += s.y; }
        float[] model = TrackpadFeelSim.cursor(sent);
        System.out.println("SCENARIO " + name.replace(' ', '_') + " " + start + " " + end + " " + sx + " " + sy
                + " " + model[0] + " " + model[1]);
        Thread.sleep(650); // past Android's 500 ms stop time, so each scenario starts fresh
    }
}
