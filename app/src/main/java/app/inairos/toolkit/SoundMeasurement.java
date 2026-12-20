package app.inairos.toolkit;

/**
 * PCM energy with a frequency weighting (A by default, or C / Z) and a time weighting (Slow 1 s or
 * Fast 125 ms, rising and falling), plus a per-input calibration offset. An estimate from an uncertified phone-class microphone, not a
 * certified sound level meter.
 *
 * <p>The time weighting runs per sample (it ran once per buffer: up to about 0.7 dB off on short sounds at 48 kHz
 * and 2 dB at 16 kHz); Z removes DC with a continuous 2 Hz high-pass (the per-buffer mean cut deep bass, about 3 dB
 * at 10 Hz); each reading also carries its buffer's own level and length, for a true 3 s average (Leq).
 */
final class SoundMeasurement {
    static final int READY = 2;
    static final int NO_SIGNAL = 3;
    static final int OVERLOAD = 4;
    /** IEC "Fast" time weighting. */
    static final double FAST_SECONDS = .125d;
    private static final double MIN_ENERGY = 1e-12d;
    private static final double ONE_COUNT_ENERGY = 1d / (32768d * 32768d);
    // A near-full-scale sample is conservatively treated as possible overload.
    private static final int OVERLOAD_SAMPLE = 32760;
    /** Z's DC blocker corner (a few hertz: under 0.2 dB at 10 Hz). */
    static final double DC_BLOCK_HZ = 2d;

    static final class Reading {
        final int status;
        final float db;
        final float minimumDb;
        final float maximumDb;
        final double energy;
        /** This buffer's own weighted level (offset included, no time weighting) and its length in seconds. */
        final float bufferDb;
        final double seconds;

        Reading(int status, float db, float minimumDb, float maximumDb, double energy) {
            this(status, db, minimumDb, maximumDb, energy, Float.NaN, 0d);
        }

        Reading(int status, float db, float minimumDb, float maximumDb, double energy, float bufferDb, double seconds) {
            this.status = status;
            this.db = db;
            this.minimumDb = minimumDb;
            this.maximumDb = maximumDb;
            this.energy = energy;
            this.bufferDb = bufferDb;
            this.seconds = seconds;
        }
    }

    private double averagedEnergy = Double.NaN;
    private float minimumDb = Float.NaN;
    private float maximumDb = Float.NaN;
    private int weighting;
    /** Slow (1 s) or Fast (125 ms) time weighting; the meter passes the saved choice (Slow by default). */
    private int response;
    /** The A / C filter for the current sample rate (null for Z, or until the next buffer re-primes it). */
    private SoundWeighting filter;
    /** Z's DC blocker state (previous input and output), its rate, and whether it is primed. */
    private double dcInput, dcOutput;
    private int dcRate;
    private boolean dcPrimed;
    /** Each sample's weighted square in the current buffer (reused). */
    private double[] weightedSquares = new double[0];
    /**
     * The high-pitch correction (Auto) and its filters for the current rate (null until the next buffer). Off here, so
     * the weighting stays the plain IEC curve; the meter turns it on from the saved setting (Auto by default). Auto only
     * lifts 2 to 6 kHz while that band is clearly above the microphone's hiss (SoundTrebleBoost).
     */
    private boolean trebleBoost;
    private SoundTrebleBoost boost;

    SoundMeasurement() { this(SoundWeighting.A); }

    SoundMeasurement(int weighting) { this(weighting, SoundResponse.FAST); }

    SoundMeasurement(int weighting, int response) {
        this.weighting = SoundWeighting.sanitize(weighting);
        this.response = SoundResponse.sanitize(response);
    }

    synchronized int weighting() { return weighting; }

    synchronized int response() { return response; }

    /** A different response keeps the running average (it only changes how fast it follows). */
    synchronized void setResponse(int value) {
        int next = SoundResponse.sanitize(value);
        if (next == response) return;
        response = next;
        minimumDb = Float.NaN;
        maximumDb = Float.NaN;
    }

    /** A different weighting starts the average and the min/max over (they are not comparable). */
    synchronized void setWeighting(int value) {
        int next = SoundWeighting.sanitize(value);
        if (next == weighting) return;
        weighting = next;
        filter = null;
        dcPrimed = false;
        averagedEnergy = Double.NaN;
        minimumDb = Float.NaN;
        maximumDb = Float.NaN;
    }

    synchronized boolean trebleBoost() { return trebleBoost; }

    /** How much of the high-pitch lift Auto uses now (0 to 1; 0 while off or before the first buffer). */
    synchronized float highPitchAmount() { return boost == null ? 0f : boost.amount(); }

    /** Turning the high-pitch correction on or off starts the average and the min/max over (they are not comparable). */
    synchronized void setTrebleBoost(boolean on) {
        if (on == trebleBoost) return;
        trebleBoost = on;
        boost = null;
        filter = null;
        dcPrimed = false;
        averagedEnergy = Double.NaN;
        minimumDb = Float.NaN;
        maximumDb = Float.NaN;
    }

    synchronized void resetRange() {
        minimumDb = Float.NaN;
        maximumDb = Float.NaN;
    }

    /** Resume fresh after a deliberately unmeasured interval, keeping valid extrema. */
    synchronized void resetAveraging() {
        averagedEnergy = Double.NaN;
        filter = null; // skipped audio: the filter starts again from the next buffer
        boost = null;
        dcPrimed = false;
    }

    synchronized Reading update(short[] samples, int count, int sampleRate, float offsetDb) {
        if (samples == null || count <= 0 || count > samples.length || sampleRate <= 0) {
            throw new IllegalArgumentException("Valid PCM, count and sample rate required");
        }
        double mean = 0d;
        boolean overloaded = false;
        for (int index = 0; index < count; index++) {
            mean += samples[index];
            overloaded |= Math.abs((int) samples[index]) >= OVERLOAD_SAMPLE;
        }
        mean /= count;
        double energy = 0d;
        for (int index = 0; index < count; index++) {
            double sample = (samples[index] - mean) / 32768d;
            energy += sample * sample;
        }
        energy /= count;
        if (!overloaded && energy <= ONE_COUNT_ENERGY) {
            averagedEnergy = Double.NaN;
            filter = null;
            boost = null;
            dcPrimed = false;
            return new Reading(NO_SIGNAL, Float.NaN, minimumDb, maximumDb, energy);
        }
        // A clipped buffer still gives a reading (status OVERLOAD: it may read low), like a meter's "over" mark,
        // instead of blanking the number.
        // The weighted energy drives the reading; the plain (DC-free) energy above still decides "no signal".
        // Each sample is weighted, then time-weighted on its own (exponential, rising and falling alike).
        if (weighting != SoundWeighting.Z
                && (filter == null || filter.sampleRate != sampleRate || filter.weighting != weighting)) {
            filter = new SoundWeighting(weighting, sampleRate);
            filter.prime(mean / 32768d);
        }
        // The high-pitch correction runs before the weighting (its gain is 1 at DC, so priming with the mean settles it).
        if (!trebleBoost) boost = null;
        else if (boost == null || boost.sampleRate != sampleRate) {
            boost = SoundTrebleBoost.forRate(sampleRate);
            if (boost != null) boost.prime(mean / 32768d);
        }
        if (weighting == SoundWeighting.Z && (!dcPrimed || dcRate != sampleRate)) {
            // Primed with this buffer's mean, so the blocker starts settled (no step from the microphone's DC offset).
            dcInput = mean / 32768d;
            dcOutput = 0d;
            dcRate = sampleRate;
            dcPrimed = true;
        }
        double pole = Math.exp(-2d * Math.PI * DC_BLOCK_HZ / sampleRate);
        double alpha = -Math.expm1(-1d / (sampleRate * SoundResponse.seconds(response)));
        if (weightedSquares.length < count) weightedSquares = new double[count];  // reused across buffers
        double weighted = 0d;
        for (int index = 0; index < count; index++) {
            double input = samples[index] / 32768d;
            if (boost != null) input = boost.process(input);
            double sample;
            if (weighting == SoundWeighting.Z) {
                sample = input - dcInput + pole * dcOutput;
                dcInput = input;
                dcOutput = sample;
            } else {
                sample = filter.process(input);
            }
            weightedSquares[index] = sample * sample;
            weighted += weightedSquares[index];
        }
        weighted = Math.max(MIN_ENERGY, weighted / count);
        // Auto: this buffer's 2 to 6 kHz level (calibrated) sets how much lift the next buffer gets.
        if (boost != null) boost.endBuffer(SoundCalibrationProfile.clampOffset(offsetDb), count / (double) sampleRate);
        // A fresh start begins at this buffer's level (no ramp up from silence).
        double running = Double.isNaN(averagedEnergy) ? weighted : averagedEnergy;
        for (int index = 0; index < count; index++) running += (weightedSquares[index] - running) * alpha;
        averagedEnergy = Math.max(MIN_ENERGY, running);
        double seconds = count / (double) sampleRate;
        float offset = SoundCalibrationProfile.clampOffset(offsetDb);
        // Still an estimate: the microphone's pressure sensitivity is unknown until calibrated against a meter.
        float db = (float) Math.max(0d, 94d + 10d * Math.log10(averagedEnergy) + offset);
        float bufferDb = (float) Math.max(0d, 94d + 10d * Math.log10(weighted) + offset);
        minimumDb = Float.isNaN(minimumDb) ? db : Math.min(minimumDb, db);
        maximumDb = Float.isNaN(maximumDb) ? db : Math.max(maximumDb, db);
        return new Reading(overloaded ? OVERLOAD : READY, db, minimumDb, maximumDb, energy, bufferDb, seconds);
    }
}
