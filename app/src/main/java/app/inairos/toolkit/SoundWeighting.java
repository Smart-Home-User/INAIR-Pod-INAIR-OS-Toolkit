package app.inairos.toolkit;

/**
 * Sound Meter frequency weighting: the IEC 61672 A and C curves, or Z (none). Pure (no Android).
 *
 * <p>The analog prototype (poles at 20.6, 107.7, 737.9 and 12194 Hz; zeros at 0 Hz) becomes second-order sections at
 * the input's sample rate, normalised to 0 dB at 1 kHz. The low poles use the bilinear transform (no warping there).
 * The 12.2 kHz double pole uses the matched z-transform (poles at exp(-w / fs), so nothing is squeezed under
 * Nyquist) with one real zero fitted so the curve follows the IEC shape from 2 kHz up to near Nyquist. The bilinear
 * version read up to 6.4 dB low at 16 kHz (48 kHz input) and the 16 kHz input left the pole out (up to +2 dB at
 * 6.3 kHz); now within about 0.35 dB from 10 Hz to 16 kHz at 44.1 and 48 kHz, and 0.15 dB up to 7 kHz at 16 kHz.
 * Process samples in order; the state carries across buffers.
 */
final class SoundWeighting {
    static final int A = 0, C = 1, Z = 2;
    private static final String[] LABELS = {"A", "C", "Z"};
    private static final double F1 = 20.598997, F2 = 107.65265, F3 = 737.86223, F4 = 12194.217;
    /** The IEC 61672 one-third-octave frequencies the high section is fitted on (from 2 kHz up). */
    private static final double[] FIT = {2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000};

    static int sanitize(int weighting) { return weighting == C || weighting == Z ? weighting : A; }
    static int next(int weighting) { return (sanitize(weighting) + 1) % 3; }
    static String label(int weighting) { return LABELS[sanitize(weighting)]; }
    /** "dB(A)", "dB(C)" or "dB(Z)". */
    static String unit(int weighting) { return "dB(" + label(weighting) + ")"; }

    final int weighting;
    final int sampleRate;
    /** Each {b0, b1, b2, a1, a2} (a0 = 1). */
    private final double[][] sections;
    /** Transposed direct form II state per section {z1, z2}. */
    private final double[][] state;
    private final double gain;

    SoundWeighting(int weighting, int sampleRate) {
        if (sampleRate <= 0) throw new IllegalArgumentException("Sample rate required");
        this.weighting = sanitize(weighting);
        this.sampleRate = sampleRate;
        double k = 2d * sampleRate;
        double w1 = 2d * Math.PI * F1, w2 = 2d * Math.PI * F2, w3 = 2d * Math.PI * F3;
        java.util.List<double[]> list = new java.util.ArrayList<>();
        if (this.weighting == A) {
            list.add(highPassPair(k, w1, w1));
            list.add(highPassPair(k, w2, w3));
        } else if (this.weighting == C) {
            list.add(highPassPair(k, w1, w1));
        }
        if (this.weighting != Z) list.add(highSection(list.toArray(new double[0][]), this.weighting, sampleRate));
        sections = list.toArray(new double[0][]);
        state = new double[sections.length][2];
        double raw = magnitude(sections, 1000d, sampleRate);
        gain = sections.length == 0 || !(raw > 0d) ? 1d : 1d / raw;
    }

    /** s^2 / ((s + a)(s + b)) by the bilinear transform s = k (1 - z^-1) / (1 + z^-1). */
    private static double[] highPassPair(double k, double a, double b) {
        double a0 = (k + a) * (k + b);
        double a1 = (k + a) * (b - k) + (a - k) * (k + b);
        double a2 = (a - k) * (b - k);
        double g = k * k / a0;
        return new double[]{g, -2d * g, g, a1 / a0, a2 / a0};
    }

    /**
     * The 12.2 kHz double pole, (1 - q z^-1) / (1 - p z^-1)^2 with p = exp(-w4 / fs), unity at DC; the zero q
     * (between 0 and -1) is the one that keeps the whole curve closest to the analog one from 2 kHz to 0.95 x Nyquist.
     */
    private static double[] highSection(double[][] low, int weighting, int sampleRate) {
        double p = Math.exp(-2d * Math.PI * F4 / sampleRate);
        double[] best = null;
        double bestError = Double.MAX_VALUE;
        for (int step = 0; step <= 1000; step++) {
            double q = -step / 1000d;
            double g = (1d - p) * (1d - p) / (1d - q);
            double[] trial = {g, -g * q, 0d, -2d * p, p * p};
            double[][] all = java.util.Arrays.copyOf(low, low.length + 1);
            all[low.length] = trial;
            double reference = 20d * Math.log10(magnitude(all, 1000d, sampleRate));
            double error = 0d;
            for (double f : FIT) {
                if (f >= 0.475d * sampleRate) break;
                double got = 20d * Math.log10(magnitude(all, f, sampleRate)) - reference;
                error = Math.max(error, Math.abs(got - analogDb(weighting, f)));
            }
            if (error < bestError) {
                bestError = error;
                best = trial;
            }
        }
        return best;
    }

    /** The IEC analog curve in dB, 0 at 1 kHz. */
    static double analogDb(int weighting, double frequency) {
        return rawAnalogDb(weighting, frequency) - rawAnalogDb(weighting, 1000d);
    }

    private static double rawAnalogDb(int weighting, double f) {
        double f2 = f * f;
        double high = 10d * Math.log10(f2 / (f2 + F1 * F1)) * 2d + 10d * Math.log10(F4 * F4 / (f2 + F4 * F4)) * 2d;
        if (sanitize(weighting) != A) return high;
        return high + 10d * Math.log10(f2 / (f2 + F2 * F2)) + 10d * Math.log10(f2 / (f2 + F3 * F3));
    }

    private static double magnitude(double[][] sections, double frequency, int sampleRate) {
        double w = 2d * Math.PI * frequency / sampleRate;
        double c1 = Math.cos(w), s1 = Math.sin(w), c2 = Math.cos(2d * w), s2 = Math.sin(2d * w);
        double total = 1d;
        for (double[] q : sections) {
            double nr = q[0] + q[1] * c1 + q[2] * c2, ni = -(q[1] * s1 + q[2] * s2);
            double dr = 1d + q[3] * c1 + q[4] * c2, di = -(q[3] * s1 + q[4] * s2);
            total *= Math.sqrt((nr * nr + ni * ni) / (dr * dr + di * di));
        }
        return total;
    }

    /** The weighting's gain at {@code frequency} in dB (0 at 1 kHz; Z is 0 everywhere). */
    double gainDb(double frequency) {
        if (sections.length == 0) return 0d;
        return 20d * Math.log10(magnitude(sections, frequency, sampleRate) * gain);
    }

    /** Starts as if a steady {@code level} had been playing (no startup step from a DC offset). */
    void prime(double level) {
        double x = level;
        for (int i = 0; i < sections.length; i++) {
            double[] q = sections[i];
            double dc = (q[0] + q[1] + q[2]) / (1d + q[3] + q[4]);
            double y = dc * x;
            state[i][1] = q[2] * x - q[4] * y;
            state[i][0] = q[1] * x - q[3] * y + state[i][1];
            x = y;
        }
    }

    /** One sample through the weighting. */
    double process(double sample) {
        double x = sample;
        for (int i = 0; i < sections.length; i++) {
            double[] q = sections[i];
            double[] z = state[i];
            double y = q[0] * x + z[0];
            z[0] = q[1] * x - q[3] * y + z[1];
            z[1] = q[2] * x - q[4] * y;
            x = y;
        }
        return x * gain;
    }
}
