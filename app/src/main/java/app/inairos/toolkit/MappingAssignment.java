package app.inairos.toolkit;

/** Compares configured action identities without depending on Android settings. */
final class MappingAssignment {
    private MappingAssignment() {}

    static boolean same(int codeA, String targetA, int codeB, String targetB,
            boolean targetDependent) {
        if (codeA != codeB) return false;
        if (!targetDependent) return true;
        String first = targetA == null ? "" : targetA.trim();
        String second = targetB == null ? "" : targetB.trim();
        // An unset app is not a configured assignment, even when both are unset.
        return !first.isEmpty() && first.equals(second);
    }
}
