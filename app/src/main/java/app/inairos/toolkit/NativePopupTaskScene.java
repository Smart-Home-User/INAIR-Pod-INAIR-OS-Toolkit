package app.inairos.toolkit;

import java.util.Map;

/** Read-only diagnostic baseline. Never consulted for retention, input or task selection. */
final class NativePopupTaskScene {
    enum Relation { UNAVAILABLE, NOT_CAPTURED, BASELINE_UNAVAILABLE, CURRENT_UNAVAILABLE,
        UNCHANGED, CHANGED }
    private final Map<Integer,NativePopupTask.Observation> baseline;
    NativePopupTaskScene(Map<Integer,NativePopupTask.Observation> baseline) {
        if (baseline == null || baseline.size() > 16 || baseline.keySet().stream().anyMatch(id -> id < 3))
            throw new IllegalArgumentException("Bounded diagnostic baseline required");
        this.baseline = Map.copyOf(baseline);
    }
    Relation compare(int display, NativePopupTask.Observation current) {
        NativePopupTask.Observation before = baseline.get(display);
        if (before == null) return Relation.NOT_CAPTURED;
        if (before.status() != NativePopupTask.ReadStatus.READY) return Relation.BASELINE_UNAVAILABLE;
        if (current == null || current.status() != NativePopupTask.ReadStatus.READY) return Relation.CURRENT_UNAVAILABLE;
        return NativePopupTask.same(before.identity(),current.identity()) ? Relation.UNCHANGED : Relation.CHANGED;
    }
}
