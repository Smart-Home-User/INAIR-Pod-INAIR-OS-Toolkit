package app.inairos.toolkit;

/**
 * The Sound Meter's high-pitch correction for the Pod's microphone ("Auto", on by default; Off in its settings),
 * applied to the raw samples before the A / C / Z weighting.
 *
 * <p>Same-spot comparisons with a reference meter (the Pod's hole aimed at the speaker, Dec 8) read the Pod about
 * 5 dB low at 2 to 4 kHz relative to 1 kHz and about 18 dB low at 8 kHz. The correction is a gentle broad lift: a
 * peaking filter of 6.3 dB at 2.6 kHz (Q 0.4) with a 3.48 dB dip at 1 kHz (Q 1) that keeps 1 kHz, where calibration is
 * set, at 0 dB. The result: 0 dB to 1 kHz, about +5 dB at 2 kHz, +5.8 dB at 3 kHz, +5.3 dB at 4 kHz, +3.7 dB at 6 kHz,
 * +2.5 dB at 8 kHz, easing to 0 above. 8 kHz and above stay low (lifting them would turn the microphone's own hiss into
 * the reading). Only at 32 kHz and above.
 *
 * <p>Auto: the lift is faded in only when the 2 to 6 kHz band itself is clearly above the microphone's hiss (about
 * 31 dB there): none below {@link #AUTO_FROM_DB}, all of it from {@link #AUTO_FULL_DB}, smoothed over about a second,
 * so quiet rooms don't read higher.
 */
final class SoundTrebleBoost {
    static final double PEAK_HZ = 2600d, PEAK_DB = 6.3d, PEAK_Q = .4d;
    static final double DIP_HZ = 1000d, DIP_DB = -3.48d, DIP_Q = 1d;
    /** The 2 to 6 kHz band (centre 3.46 kHz) that decides how much of the lift Auto uses. */
    static final double BAND_HZ = Math.sqrt(2000d * 6000d), BAND_Q = BAND_HZ / 4000d;
    /** Band level (calibrated dB) where Auto starts fading the lift in, and where all of it is used. */
    static final float AUTO_FROM_DB = 40f, AUTO_FULL_DB = 55f;
    /** How fast the band level and the amount follow (seconds). */
    static final double FOLLOW_SECONDS = 1d;
    /** Lower rates leave the samples as they are. */
    static final int MIN_RATE = 32000;

    final int sampleRate;
    private final Biquad peak, dip, band;
    private double bandEnergy = Double.NaN;
    private float amount;

    private SoundTrebleBoost(int sampleRate) {
        this.sampleRate = sampleRate;
        peak = new Biquad(sampleRate, PEAK_HZ, PEAK_DB, PEAK_Q);
        dip = new Biquad(sampleRate, DIP_HZ, DIP_DB, DIP_Q);
        band = Biquad.bandPass(sampleRate, BAND_HZ, BAND_Q);
    }

    /** The correction for this rate, or null where it doesn't apply. */
    static SoundTrebleBoost forRate(int sampleRate) {
        return sampleRate >= MIN_RATE ? new SoundTrebleBoost(sampleRate) : null;
    }

    /** Starts settled on a steady input (the microphone's DC offset), so the first samples carry no step. */
    void prime(double value) {
        peak.prime(value);
        dip.prime(value);
        band.primeStill(value);  // A steady input: the band-pass has nothing at its output
    }

    /** How much of the lift is in use now, 0 to 1. */
    float amount() { return amount; }

    /** One sample: the input with {@code amount()} of the lift, and the band's energy collected for Auto. */
    double process(double input) {
        double b = band.process(input);
        bandSum += b * b;
        bandCount++;
        if (amount <= 0f) { dip.process(peak.process(input)); return input; }  // keeps the filters settled
        double lifted = dip.process(peak.process(input));
        return input + amount * (lifted - input);
    }
    private double bandSum;
    private int bandCount;

    /**
     * After a buffer: the band's level with the calibration offset decides the amount for the next buffer.
     * @param seconds the buffer's length
     */
    void endBuffer(float offsetDb, double seconds) {
        if (bandCount == 0) return;
        double energy = Math.max(1e-12d, bandSum / bandCount);
        bandSum = 0d;
        bandCount = 0;
        double follow = -Math.expm1(-seconds / FOLLOW_SECONDS);
        boolean first = Double.isNaN(bandEnergy);
        bandEnergy = first ? energy : bandEnergy + (energy - bandEnergy) * follow;
        float target = amountFor((float) (94d + 10d * Math.log10(bandEnergy) + offsetDb));
        // The amount always moves by the same 1 s smoothing, from 0 after a start or reset too: Auto fades in.
        amount = (float) (amount + (target - amount) * follow);
    }

    /** Auto's rule: none at or below AUTO_FROM_DB, all of it from AUTO_FULL_DB, in between in a straight line. */
    static float amountFor(float bandDb) {
        if (!(bandDb > AUTO_FROM_DB)) return 0f;
        return Math.min(1f, (bandDb - AUTO_FROM_DB) / (AUTO_FULL_DB - AUTO_FROM_DB));
    }

    /** The full lift's gain in dB at {@code hz} (for checks). */
    static double gainDb(int sampleRate, double hz) {
        return new Biquad(sampleRate, PEAK_HZ, PEAK_DB, PEAK_Q).gainDb(hz)
                + new Biquad(sampleRate, DIP_HZ, DIP_DB, DIP_Q).gainDb(hz);
    }

    /** Peaking EQ or band-pass (RBJ audio EQ cookbook), direct form I. */
    private static final class Biquad {
        private final double b0, b1, b2, a1, a2;
        private final int rate;
        private double x1, x2, y1, y2;

        /** Peaking EQ: its gain at DC is 1. */
        Biquad(int rate, double hz, double db, double q) {
            this.rate = rate;
            double a = Math.pow(10d, db / 40d), w = 2d * Math.PI * hz / rate;
            double alpha = Math.sin(w) / (2d * q), cos = Math.cos(w), a0 = 1d + alpha / a;
            b0 = (1d + alpha * a) / a0;
            b1 = -2d * cos / a0;
            b2 = (1d - alpha * a) / a0;
            a1 = -2d * cos / a0;
            a2 = (1d - alpha / a) / a0;
        }

        private Biquad(int rate, double b0, double b1, double b2, double a1, double a2) {
            this.rate = rate; this.b0 = b0; this.b1 = b1; this.b2 = b2; this.a1 = a1; this.a2 = a2;
        }

        /** Band-pass with 0 dB at its centre. */
        static Biquad bandPass(int rate, double hz, double q) {
            double w = 2d * Math.PI * hz / rate, alpha = Math.sin(w) / (2d * q), a0 = 1d + alpha;
            return new Biquad(rate, alpha / a0, 0d, -alpha / a0, -2d * Math.cos(w) / a0, (1d - alpha) / a0);
        }

        void prime(double value) {
            x1 = x2 = y1 = y2 = value;
        }

        /** Settled on a steady input with nothing at the output (a band-pass blocks DC). */
        void primeStill(double value) {
            x1 = x2 = value;
            y1 = y2 = 0d;
        }

        double process(double x) {
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1;
            x1 = x;
            y2 = y1;
            y1 = y;
            return y;
        }

        double gainDb(double hz) {
            double w = 2d * Math.PI * hz / rate;
            double cr = Math.cos(w), ci = -Math.sin(w), c2r = Math.cos(2d * w), c2i = -Math.sin(2d * w);
            double nr = b0 + b1 * cr + b2 * c2r, ni = b1 * ci + b2 * c2i;
            double dr = 1d + a1 * cr + a2 * c2r, di = a1 * ci + a2 * c2i;
            return 10d * Math.log10((nr * nr + ni * ni) / (dr * dr + di * di));
        }
    }
}
