package app.inairos.toolkit;

/** Which INAIR window layout may receive an automatic per-app AI 3D rule. */
final class Ai3dWindowScope {
    static final int SINGLE = 1;
    static final int MULTI = 2;
    static final int BOTH = 3;

    static boolean valid(int scope) {
        return scope == SINGLE || scope == MULTI || scope == BOTH;
    }

    /** Unknown or transitioning vendor mode is never treated as Single. */
    static boolean allows(int scope, int vendorSingleSetting) {
        if (!valid(scope)) return false;
        return (vendorSingleSetting == 1 && (scope & SINGLE) != 0)
                || (vendorSingleSetting == 0 && (scope & MULTI) != 0);
    }

    static String label(int scope) {
        return scope == MULTI ? "Multi-window only"
                : scope == BOTH ? "Both modes" : "Single-window only";
    }

    private Ai3dWindowScope() {}
}
