package app.inairos.toolkit;

/** No cursor/input commands are sent by this test. */
public final class NativeCursorInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            NativeCursorRequest state = new NativeCursorRequest();
            check(state.transition(true) == 0, "No unsolicited Home on startup");
            check(state.transition(false) == 3, "Native triple event for hide");
            state.accepted(3, true);
            check(state.nativeHideAccepted(), "Accepted hide request");
            for (int i = 0; i < 50; i++) check(state.transition(false) == 0, "No settle retries");
            check(state.transition(true) == 1, "Show once after hiding");
            check(!state.nativeHideAccepted(), "Clear hidden request");
            check(state.transition(true) == 0, "No repeated recenter");
            check(state.transition(false) == 3, "Second hide episode");
            state.accepted(3, false);
            check(!state.nativeHideAccepted(), "Failed send enables fallback");
            check(state.transition(false) == 0, "No automatic retry after failure");
            result.putString("result", "PASS: native cursor transition gating; no real input injected");
            finish(-1, result);
        } catch (Throwable error) { result.putString("result", "FAIL: " + error); finish(0, result); }
    }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
