package app.inairos.toolkit;

/**
 * Approximate Android mouse-acceleration inverse, confined to relative counts.
 *
 * <p>Single owner thread only. Time is nonnegative monotonic nanoseconds at report
 * submission, not touch-event time. History contains successfully emitted nonzero
 * reports, including uncompensated reports. A finger lift must not reset it.
 * The LSQ2/curve model is validated offline, not an exact firmware contract.
 *
 * <p>prepare never changes motion history, signs or residual. Only a successful
 * transport may be followed by commit. A later prepare, abort, clearResidual or
 * reset invalidates a pending result. Prepared is immutable and allocated once
 * per prepare so retaining an old reference cannot accidentally commit a newer
 * report. All history, solver and search storage is fixed and reused.
 */
final class TrackpadAccelerationCompensation {
    static final int COUNT_LIMIT = 512;
    // Current held-drag gain/slop/carry can exceed512 (bounded below768).
    // Ordinary pointing keeps its original bound and inverse-search domain.
    static final int HELD_COUNT_LIMIT = 768;
    static final int MAX_EVALUATIONS = 512;
    private static final int HISTORY_CAPACITY = 20;
    private static final long HORIZON_NS = 100_000_000L;
    private static final long STOP_NS = 500_000_000L;
    private static final long ASSUME_STOPPED_NS = 40_000_000L;
    private static final double RESIDUAL_LIMIT = 3.0;
    private static final long NO_TIME = Long.MIN_VALUE;

    static final class Prepared {
        final int dx, dy;
        final boolean compensated;
        final int evaluations;
        final boolean budgetLimited, residualClipped;
        // Available only when compensated; NaN means the inverse was bypassed.
        final double predictedDx, predictedDy;
        private final TrackpadAccelerationCompensation owner;
        private final long nowNs;
        private final double residualX, residualY;
        private final int signX, signY;

        private Prepared(TrackpadAccelerationCompensation owner, long nowNs,
                int dx, int dy, boolean compensated, int evaluations, boolean budgetLimited,
                boolean residualClipped, double predictedDx, double predictedDy,
                double residualX, double residualY, int signX, int signY) {
            this.owner = owner;
            this.nowNs = nowNs;
            this.dx = dx;
            this.dy = dy;
            this.compensated = compensated;
            this.evaluations = evaluations;
            this.budgetLimited = budgetLimited;
            this.residualClipped = residualClipped;
            this.predictedDx = predictedDx;
            this.predictedDy = predictedDy;
            this.residualX = residualX;
            this.residualY = residualY;
            this.signX = signX;
            this.signY = signY;
        }
    }

    private final int workLimit;
    private final long[] times = new long[HISTORY_CAPACITY];
    private final double[] xs = new double[HISTORY_CAPACITY];
    private final double[] ys = new double[HISTORY_CAPACITY];
    private int historySize;
    private long lastNs = NO_TIME;
    private double rawX, rawY, residualX, residualY;
    private int previousSignX, previousSignY;
    private Prepared pending;

    // Scratch belongs to prepare only; no Prepared depends on its later contents.
    private final double[] matrix = new double[18]; // 3 rows, 3 coefficients + 3 RHS.
    private final double[] scanQ = new double[25];
    private final double[] scanValue = new double[25];
    private double alpha, offsetX, offsetY;
    private double targetX, targetY, bestError, bestPredictedX, bestPredictedY;
    private int bestX, bestY, signX, signY, evaluations;
    private boolean budgetLimited;

    TrackpadAccelerationCompensation() {
        this(MAX_EVALUATIONS);
    }

    /** A smaller work limit is allowed; the hard ceiling cannot be raised. */
    TrackpadAccelerationCompensation(int workLimit) {
        if (workLimit < 1 || workLimit > MAX_EVALUATIONS) {
            throw new IllegalArgumentException("Invalid candidate-work limit");
        }
        this.workLimit = workLimit;
    }

    Prepared prepare(long nowNs, int dx, int dy, boolean compensate) {
        return prepare(nowNs, dx, dy, compensate, COUNT_LIMIT);
    }

    /** Observe one unchanged left-button drag report; never apply the pointer inverse. */
    Prepared prepareHeld(long nowNs, int dx, int dy) {
        return prepare(nowNs, dx, dy, false, HELD_COUNT_LIMIT);
    }

    private Prepared prepare(long nowNs, int dx, int dy, boolean compensate, int countLimit) {
        // Reject before invalidating a pending transaction or modifying scratch/state.
        if (nowNs < 0 || (lastNs != NO_TIME && nowNs < lastNs)) {
            throw new IllegalArgumentException("Invalid report time");
        }
        if (dx < -countLimit || dx > countLimit || dy < -countLimit || dy > countLimit) {
            throw new IllegalArgumentException("Movement exceeds report bounds");
        }
        if (!compensate || (dx == 0 && dy == 0)) {
            Prepared result = new Prepared(this, nowNs, dx, dy, compensate, 0, false,
                    false, compensate ? 0.0 : Double.NaN, compensate ? 0.0 : Double.NaN,
                    0.0, 0.0, 0, 0);
            pending = result;
            return result;
        }

        signX = Integer.compare(dx, 0);
        signY = Integer.compare(dy, 0);
        double carryX = signX == 0 || (previousSignX != 0 && signX != previousSignX) ? 0 : residualX;
        double carryY = signY == 0 || (previousSignY != 0 && signY != previousSignY) ? 0 : residualY;
        targetX = signX * Math.max(0, signX * (dx + carryX));
        targetY = signY * Math.max(0, signY * (dy + carryY));
        fit(nowNs);
        evaluations = 0;
        budgetLimited = false;
        bestX = bestY = 0;
        bestPredictedX = bestPredictedY = 0;
        bestError = targetX * targetX + targetY * targetY;

        // Evaluate a useful sign-safe report before spending work on root search.
        // Even a one-evaluation budget need not turn a large movement into zero.
        score(cheapCount(targetX, signX), cheapCount(targetY, signY));
        search();
        double remainderX = targetX - bestPredictedX;
        double remainderY = targetY - bestPredictedY;
        double nextX = clampResidual(remainderX);
        double nextY = clampResidual(remainderY);
        Prepared result = new Prepared(this, nowNs, bestX, bestY, true, evaluations,
                budgetLimited, nextX != remainderX || nextY != remainderY,
                bestPredictedX, bestPredictedY, nextX, nextY, signX, signY);
        pending = result;
        return result;
    }

    /** Returns false without mutation for stale, foreign, aborted or repeated commits. */
    boolean commit(Prepared prepared) {
        if (prepared == null || prepared.owner != this || prepared != pending) return false;
        if (prepared.dx != 0 || prepared.dy != 0) {
            if (lastNs != NO_TIME && prepared.nowNs - lastNs >= STOP_NS) {
                historySize = 0;
                rawX = rawY = 0;
            }
            if (historySize > 0 && prepared.nowNs - times[historySize - 1] > ASSUME_STOPPED_NS) {
                historySize = 0;
            }
            if (historySize == HISTORY_CAPACITY) {
                System.arraycopy(times, 1, times, 0, HISTORY_CAPACITY - 1);
                System.arraycopy(xs, 1, xs, 0, HISTORY_CAPACITY - 1);
                System.arraycopy(ys, 1, ys, 0, HISTORY_CAPACITY - 1);
                historySize--;
            }
            rawX += prepared.dx;
            rawY += prepared.dy;
            times[historySize] = prepared.nowNs;
            xs[historySize] = rawX;
            ys[historySize] = rawY;
            historySize++;
            lastNs = prepared.nowNs;
        }
        residualX = prepared.residualX;
        residualY = prepared.residualY;
        previousSignX = prepared.signX;
        previousSignY = prepared.signY;
        pending = null;
        return true;
    }

    /** Invalidates only this pending result; estimator/sign/residual state is unchanged. */
    boolean abort(Prepared prepared) {
        if (prepared == null || prepared.owner != this || prepared != pending) return false;
        pending = null;
        return true;
    }

    /** Stop/mode/button handoff clears output error, retaining actual mouse history. */
    void clearResidual() {
        residualX = residualY = 0;
        previousSignX = previousSignY = 0;
        pending = null;
    }

    /** Use for mouse recreation, not finger lift. */
    void reset() {
        clearResidual();
        historySize = 0;
        rawX = rawY = 0;
        lastNs = NO_TIME;
    }

    private static int cheapCount(double target, int direction) {
        if (target == 0) return 0;
        return direction * Math.min(COUNT_LIMIT, Math.max(1, (int) Math.round(Math.abs(target) / 3.0)));
    }

    private static double clampResidual(double value) {
        return Math.max(-RESIDUAL_LIMIT, Math.min(RESIDUAL_LIMIT, value));
    }

    private boolean takeEvaluation() {
        if (evaluations >= workLimit) {
            budgetLimited = true;
            return false;
        }
        evaluations++;
        return true;
    }

    private double gain(double dx, double dy) {
        if ((dx == 0 && dy == 0) || !Double.isFinite(alpha)) return 1.0;
        double speed = Math.hypot(offsetX + alpha * dx, offsetY + alpha * dy);
        if (!Double.isFinite(speed) || speed <= 500.0) return 1.0;
        if (speed >= 3000.0) return 3.0;
        return 1.0 + (speed - 500.0) * .0008;
    }

    private void score(int dx, int dy) {
        if (!takeEvaluation()) return;
        double g = gain(dx, dy);
        double px = dx * g, py = dy * g;
        double ex = targetX - px, ey = targetY - py;
        double error = ex * ex + ey * ey;
        long norm = (long) dx * dx + (long) dy * dy;
        long bestNorm = (long) bestX * bestX + (long) bestY * bestY;
        if (error < bestError || (error == bestError && (norm < bestNorm
                || (norm == bestNorm && (dx < bestX || (dx == bestX && dy < bestY)))))) {
            bestX = dx;
            bestY = dy;
            bestError = error;
            bestPredictedX = px;
            bestPredictedY = py;
        }
    }

    private void neighborhood(double x, double y) {
        int lowX = signX == 0 ? 0 : Math.max(0, (int) Math.floor(Math.abs(x)) - 2);
        int highX = signX == 0 ? 0 : Math.min(COUNT_LIMIT, (int) Math.ceil(Math.abs(x)) + 2);
        int lowY = signY == 0 ? 0 : Math.max(0, (int) Math.floor(Math.abs(y)) - 2);
        int highY = signY == 0 ? 0 : Math.min(COUNT_LIMIT, (int) Math.ceil(Math.abs(y)) + 2);
        for (int a = lowX; a <= highX && !budgetLimited; a++) {
            for (int b = lowY; b <= highY && !budgetLimited; b++) score(signX * a, signY * b);
        }
    }

    private void search() {
        double length = Math.hypot(targetX, targetY);
        if (length == 0) return;
        double ux = targetX / length, uy = targetY / length;
        double maximum = length;
        if (ux != 0) maximum = Math.min(maximum, COUNT_LIMIT / Math.abs(ux));
        if (uy != 0) maximum = Math.min(maximum, COUNT_LIMIT / Math.abs(uy));
        int closest = 0;
        for (int i = 0; i < scanQ.length; i++) {
            if (!takeEvaluation()) return;
            double q = maximum * i / 24.0;
            scanQ[i] = q;
            scanValue[i] = q * gain(q * ux, q * uy) - length;
            if (Math.abs(scanValue[i]) < Math.abs(scanValue[closest])) closest = i;
        }
        neighborhood(scanQ[closest] * ux, scanQ[closest] * uy);
        for (int i = 0; i < 24 && !budgetLimited; i++) {
            double left = scanQ[i], right = scanQ[i + 1];
            double fl = scanValue[i], fr = scanValue[i + 1];
            if (fl == 0) neighborhood(left * ux, left * uy);
            if (fl * fr < 0 || fr == 0) {
                for (int iteration = 0; iteration < 24; iteration++) {
                    if (!takeEvaluation()) return;
                    double middle = (left + right) / 2.0;
                    double fm = middle * gain(middle * ux, middle * uy) - length;
                    if (fl * fm <= 0) right = middle;
                    else { left = middle; fl = fm; }
                }
                double q = (left + right) / 2.0;
                neighborhood(q * ux, q * uy);
            }
        }
    }

    /** Velocity is affine in this report's candidate dx/dy; solve its coefficients once. */
    private void fit(long nowNs) {
        alpha = Double.NaN;
        offsetX = offsetY = 0;
        if (historySize == 0 || nowNs - lastNs > ASSUME_STOPPED_NS) return;
        int first = Math.max(0, historySize - (HISTORY_CAPACITY - 1));
        while (first < historySize && nowNs - times[first] > HORIZON_NS) first++;
        int n = historySize - first + 1;
        if (n < 2) return;
        double s0 = 1, s1 = 0, s2 = 0, s3 = 0, s4 = 0;
        double bx0 = rawX, bx1 = 0, bx2 = 0, by0 = rawY, by1 = 0, by2 = 0;
        for (int i = first; i < historySize; i++) {
            double t = (times[i] - nowNs) / 1_000_000_000.0;
            double t2 = t * t, t3 = t2 * t, t4 = t3 * t;
            s0++;
            s1 += t; s2 += t2; s3 += t3; s4 += t4;
            bx0 += xs[i]; bx1 += xs[i] * t; bx2 += xs[i] * t2;
            by0 += ys[i]; by1 += ys[i] * t; by2 += ys[i] * t2;
        }
        if (n == 2) {
            double det = s0 * s2 - s1 * s1;
            if (Math.abs(det) < 1e-12) return;
            alpha = -s1 / det;
            offsetX = (s0 * bx1 - s1 * bx0) / det;
            offsetY = (s0 * by1 - s1 * by0) / det;
            return;
        }
        matrix[0] = s0; matrix[1] = s1; matrix[2] = s2;
        matrix[3] = bx0; matrix[4] = by0; matrix[5] = 1;
        matrix[6] = s1; matrix[7] = s2; matrix[8] = s3;
        matrix[9] = bx1; matrix[10] = by1; matrix[11] = 0;
        matrix[12] = s2; matrix[13] = s3; matrix[14] = s4;
        matrix[15] = bx2; matrix[16] = by2; matrix[17] = 0;
        for (int c = 0; c < 3; c++) {
            int pivot = c;
            for (int row = c + 1; row < 3; row++) {
                if (Math.abs(matrix[row * 6 + c]) > Math.abs(matrix[pivot * 6 + c])) pivot = row;
            }
            if (pivot != c) {
                for (int k = 0; k < 6; k++) {
                    double swap = matrix[c * 6 + k];
                    matrix[c * 6 + k] = matrix[pivot * 6 + k];
                    matrix[pivot * 6 + k] = swap;
                }
            }
            if (Math.abs(matrix[c * 6 + c]) < 1e-15) return;
            for (int row = 0; row < 3; row++) {
                if (row == c) continue;
                double f = matrix[row * 6 + c] / matrix[c * 6 + c];
                for (int k = c; k < 6; k++) matrix[row * 6 + k] -= f * matrix[c * 6 + k];
            }
        }
        alpha = matrix[11] / matrix[7];
        offsetX = matrix[9] / matrix[7];
        offsetY = matrix[10] / matrix[7];
        if (!Double.isFinite(offsetX) || !Double.isFinite(offsetY)) alpha = Double.NaN;
    }
}
