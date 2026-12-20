package app.inairos.toolkit;
public final class CenterChordInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            check(CenterChordPolicy.inside(208, 208, 96));
            check(CenterChordPolicy.inside(304, 208, 96));
            check(!CenterChordPolicy.inside(305, 208, 96));
            check(!CenterChordPolicy.inside(Float.NaN, 208, 96));
            // Native retention uses the absolute exit ring, not distance from
            // where a finger first entered the center zone.
            check(CenterChordPolicy.inside(250, 208, 126));
            check(CenterChordPolicy.inside(334, 208, 126));
            check(!CenterChordPolicy.inside(335, 208, 126));
            check(!CenterChordPolicy.ownedKey(false, false, 115));
            check(!CenterChordPolicy.ownedKey(true, true, 114));
            check(!CenterChordPolicy.ownedKey(true, true, 116));
            check(CenterChordPolicy.ownedKey(true, true, 115));
            check(CenterChordPolicy.ownedKey(true, false, 114));
            result.putString("result", "PASS: center bounds and native/owned key routing policy; no injected input");
            finish(-1, result);
        } catch (Throwable error) { result.putString("result", "FAIL: " + error); finish(0, result); }
    }
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
}
