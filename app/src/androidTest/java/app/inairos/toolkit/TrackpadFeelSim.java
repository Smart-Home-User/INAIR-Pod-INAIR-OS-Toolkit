package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Synthetic finger traces for comparing Trackpad pointer feel, shared by the host test
 * (tools/tests/TrackpadFeelTest) and the emulator probe. No Android calls.
 *
 * <p>A finger is a stream of frames at a touch report rate, with sensor noise, coordinate
 * quantisation, a settling landing and a small roll as it lifts. Strokes follow a minimum-jerk
 * speed profile (how people move to a target). {@link AndroidMouse} copies Android 14/15's
 * mouse acceleration (VelocityControl with a least-squares velocity estimate) so counts can be
 * turned into cursor pixels off-device; the emulator probe measures the real one.
 */
final class TrackpadFeelSim {
    static final int HZ = 120;
    static final float NOISE = .2f, QUANTUM = .4f, LIFT_ROLL = 1.5f;

    /** One touch frame. {@code down=false} marks the lift. */
    static final class Frame {
        final long t; final float x, y; final boolean down;
        Frame(long t, float x, float y, boolean down) { this.t = t; this.x = x; this.y = y; this.down = down; }
    }

    private TrackpadFeelSim() {}

    private static float q(float v) { return Math.round(v / QUANTUM) * QUANTUM; }

    /** A whole contact: land, settle 2 frames, move (dx, dy) over {@code moveMs}, rest, lift. */
    static List<Frame> stroke(Random r, long start, float x0, float y0, float dx, float dy,
            long moveMs, long restMs, int hz) {
        List<Frame> frames = new ArrayList<>();
        long step = 1000L / hz;
        long t = start;
        // Landing: the contact centre settles by up to ~1 unit over the first frames.
        float settleX = (float) r.nextGaussian() * .6f, settleY = (float) r.nextGaussian() * .6f;
        for (int i = 0; i < 3; i++, t += step) {
            float k = 1f - i / 2f;
            frames.add(new Frame(t, q(x0 + settleX * k + noise(r)), q(y0 + settleY * k + noise(r)), true));
        }
        long moveStart = t;
        for (; t <= moveStart + moveMs; t += step) {
            float tau = moveMs == 0 ? 1f : Math.min(1f, (t - moveStart) / (float) moveMs);
            float s = tau * tau * tau * (10 - 15 * tau + 6 * tau * tau);
            frames.add(new Frame(t, q(x0 + dx * s + noise(r)), q(y0 + dy * s + noise(r)), true));
        }
        for (long end = t + restMs; t < end; t += step)
            frames.add(new Frame(t, q(x0 + dx + noise(r)), q(y0 + dy + noise(r)), true));
        // Lift: the last sample rolls a little as the finger peels off.
        double a = r.nextDouble() * Math.PI * 2;
        frames.add(new Frame(t, q(x0 + dx + (float) Math.cos(a) * LIFT_ROLL),
                q(y0 + dy + (float) Math.sin(a) * LIFT_ROLL), true));
        frames.add(new Frame(t + step, 0, 0, false));
        return frames;
    }

    /** A tap: ~90 ms touch with landing settle, small wobble and lift roll. */
    static List<Frame> tap(Random r, long start, float x0, float y0, int hz) {
        return stroke(r, start, x0, y0, (float) r.nextGaussian() * .8f, (float) r.nextGaussian() * .8f,
                40, 0, hz);
    }

    /** A steady stroke at a constant speed (units/s) after a short ramp, for gain curves. */
    static List<Frame> steady(Random r, long start, float x0, float y0, float unitsPerSecond,
            float distance, int hz) {
        List<Frame> frames = new ArrayList<>();
        long step = 1000L / hz;
        long t = start;
        frames.add(new Frame(t, q(x0), q(y0), true));
        float x = x0;
        float travelled = 0f;
        while (travelled < distance) {
            t += step;
            float d = unitsPerSecond * step / 1000f;
            travelled += Math.abs(d); x += d;
            frames.add(new Frame(t, q(x + noise(r)), q(y0 + noise(r)), true));
        }
        frames.add(new Frame(t + step, 0, 0, false));
        return frames;
    }

    private static float noise(Random r) { return (float) r.nextGaussian() * NOISE; }

    /** Counts Toolkit sends, with the frame time. */
    static final class Report { final long t; final int x, y; Report(long t, int x, int y) { this.t = t; this.x = x; this.y = y; } }

    /** What TrackpadMotion did with some frames. */
    static final class Result { final List<Report> reports = new ArrayList<>(); int clicks; }

    /** Runs frames through the real TrackpadMotion and returns the mouse reports. */
    static List<Report> reports(List<Frame> frames, boolean smooth, float speed) {
        return run(frames, smooth, speed).reports;
    }

    static Result run(List<Frame> frames, boolean smooth, float speed) {
        Result result = new Result();
        List<Report> out = result.reports;
        long[] now = {0};
        TrackpadMotion motion = new TrackpadMotion(new TrackpadMotion.Output() {
            @Override public void move(int x, int y) { out.add(new Report(now[0], x, y)); }
            @Override public void click(int button) { result.clicks++; }
        });
        motion.configure(speed, true, true);
        // configure() quarantines the contact in progress; a lift clears it, as the helper does.
        motion.frame(0, 0, 0, 0, false);
        motion.setSmoothPointer(smooth);
        int id = 7;
        for (Frame f : frames) {
            now[0] = f.t;
            if (f.down) motion.frame(new int[]{id}, new float[]{f.x}, new float[]{f.y}, f.t, false);
            else { motion.frame(new int[0], new float[0], new float[0], f.t, false); id++; }
        }
        return result;
    }

    /**
     * Android's mouse acceleration as configured on the Pod and the emulator
     * (PointerVelocityControlParameters scale 1, 500 to 3000 counts/s, up to 3x), with a
     * degree-2 least-squares velocity over the last 100 ms (Android's LSQ2 strategy).
     */
    static final class AndroidMouse {
        static final float LOW = 500f, HIGH = 3000f, ACCEL = 3f;
        private static final long HORIZON_MS = 100, STOP_MS = 500, ASSUME_STOPPED_MS = 40;
        private final long[] times = new long[20];
        private final double[] xs = new double[20], ys = new double[20];
        private int size;
        private double rawX, rawY;
        private long lastMove = Long.MIN_VALUE / 2;
        float cursorX, cursorY;

        void move(long t, int dx, int dy) {
            if (dx == 0 && dy == 0) return;
            if (t >= lastMove + STOP_MS) { size = 0; rawX = rawY = 0; }
            if (size > 0 && t - times[size - 1] > ASSUME_STOPPED_MS) size = 0;
            lastMove = t;
            rawX += dx; rawY += dy;
            if (size == times.length) {
                System.arraycopy(times, 1, times, 0, size - 1);
                System.arraycopy(xs, 1, xs, 0, size - 1);
                System.arraycopy(ys, 1, ys, 0, size - 1);
                size--;
            }
            times[size] = t; xs[size] = rawX; ys[size] = rawY; size++;
            float scale = 1f;
            double vx = velocity(xs, t), vy = velocity(ys, t);
            if (!Double.isNaN(vx)) {
                float speed = (float) Math.hypot(vx, vy);
                if (speed >= HIGH) scale = ACCEL;
                else if (speed > LOW) scale = 1f + (speed - LOW) / (HIGH - LOW) * (ACCEL - 1f);
            }
            cursorX += dx * scale; cursorY += dy * scale;
        }

        /** Least squares fit of degree <= 2 over samples within the horizon; slope at {@code now}. */
        private double velocity(double[] values, long now) {
            int first = size - 1;
            while (first > 0 && now - times[first - 1] <= HORIZON_MS) first--;
            int n = size - first;
            if (n < 2) return Double.NaN;
            int degree = Math.min(2, n - 1);
            double s0 = 0, s1 = 0, s2 = 0, s3 = 0, s4 = 0, b0 = 0, b1 = 0, b2 = 0;
            for (int i = first; i < size; i++) {
                double t = (times[i] - now) / 1000.0, v = values[i];
                s0 += 1; s1 += t; s2 += t * t; s3 += t * t * t; s4 += t * t * t * t;
                b0 += v; b1 += v * t; b2 += v * t * t;
            }
            if (degree == 1) {
                double det = s0 * s2 - s1 * s1;
                return Math.abs(det) < 1e-12 ? Double.NaN : (s0 * b1 - s1 * b0) / det;
            }
            // Solve the 3x3 normal equations for [c0, c1, c2]; c1 is the slope at now.
            double[][] m = {{s0, s1, s2, b0}, {s1, s2, s3, b1}, {s2, s3, s4, b2}};
            for (int c = 0; c < 3; c++) {
                int pivot = c;
                for (int row = c + 1; row < 3; row++) if (Math.abs(m[row][c]) > Math.abs(m[pivot][c])) pivot = row;
                double[] swap = m[c]; m[c] = m[pivot]; m[pivot] = swap;
                if (Math.abs(m[c][c]) < 1e-15) return Double.NaN;
                for (int row = 0; row < 3; row++) {
                    if (row == c) continue;
                    double f = m[row][c] / m[c][c];
                    for (int k = c; k < 4; k++) m[row][k] -= f * m[c][k];
                }
            }
            return m[1][3] / m[1][1];
        }
    }

    /** Cursor position after each report, as {t, x, y} triples. */
    static float[] path(List<Report> reports) {
        AndroidMouse mouse = new AndroidMouse();
        float[] out = new float[reports.size() * 3];
        int i = 0;
        for (Report r : reports) {
            mouse.move(r.t, r.x, r.y);
            out[i++] = r.t; out[i++] = mouse.cursorX; out[i++] = mouse.cursorY;
        }
        return out;
    }

    /** Cursor pixels after Android's acceleration for a list of reports. */
    static float[] cursor(List<Report> reports) {
        AndroidMouse mouse = new AndroidMouse();
        for (Report r : reports) mouse.move(r.t, r.x, r.y);
        return new float[]{mouse.cursorX, mouse.cursorY};
    }
}
