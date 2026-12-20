package app.inairos.toolkit;

/** Both acquisition and release must happen between complete physical contacts. */
final class ModeHandoffPolicy {
    static int next(int position, int direction) {
        return Math.floorMod(position + Integer.signum(direction), 7);
    }
    static boolean ready(Boolean requestedActive, int contacts, boolean down, boolean up) {
        return requestedActive != null && contacts == 0 && !down && !up;
    }
}
