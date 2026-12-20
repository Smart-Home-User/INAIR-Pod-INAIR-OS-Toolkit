package app.inairos.toolkit;

/** Reader-owned contact lifetime; ordinary two-finger movement does not invalidate queued frames. */
final class PinchContactEpoch {
    private long value;
    private boolean pair;
    private int first, second;
    long update(int[] ids, int count, boolean valid) {
        if (!valid || count != 2 || ids.length < 2 || ids[0] < 0 || ids[1] < 0 || ids[0] == ids[1]) {
            pair = false;
            return ++value;
        }
        int a = Math.min(ids[0], ids[1]), b = Math.max(ids[0], ids[1]);
        if (!pair || a != first || b != second) value++;
        first = a; second = b; pair = true;
        return value;
    }
}
