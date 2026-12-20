package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.SystemClock;

import java.lang.reflect.Field;

/**
 * A refused or missing root ends the root check at once with a clear reason instead of a 30-second
 * "Root connection not confirmed", and a later request from the user asks su again.
 */
final class RootRefusal933Fixture {
    private final Instrumentation inst;
    private int checks;

    private RootRefusal933Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        RootRefusal933Fixture fixture = new RootRefusal933Fixture(inst);
        fixture.decisions();
        fixture.forgetsRefusal();
        fixture.liveRequest();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private void decisions() {
        check(PrivilegeBridge.rootRefusal(null, null, true) == null, "While su can still answer it is not a refusal");
        check(PrivilegeBridge.rootRefusal(null, Boolean.FALSE, true) == null,
                "A plain shell alone, while su can still answer, is not a refusal");
        check(PrivilegeBridge.rootRefusal(Boolean.TRUE, Boolean.TRUE, true) == null, "Granted root is not a refusal");
        check(PrivilegeBridge.rootRefusal(Boolean.FALSE, Boolean.TRUE, true) == null,
                "A cached root shell wins over libsu's refused flag");
        check(PrivilegeBridge.ROOT_DENIED.equals(PrivilegeBridge.rootRefusal(Boolean.FALSE, Boolean.FALSE, true)),
                "With an su the app can run, a refusal reads Root permission denied");
        check(PrivilegeBridge.ROOT_DENIED.equals(PrivilegeBridge.rootRefusal(Boolean.FALSE, null, true)),
                "A refusal with no cached shell still reads Root permission denied");
        check(PrivilegeBridge.ROOT_UNAVAILABLE.equals(PrivilegeBridge.rootRefusal(Boolean.FALSE, null, false)),
                "Without an su the app can run it reads Root isn't available");
    }

    private void forgetsRefusal() throws Exception {
        Class<?> utils = Class.forName("com.topjohnwu.superuser.internal.Utils");
        Field state = utils.getDeclaredField("currentRootState");
        state.setAccessible(true);
        int original;
        synchronized (utils) { original = state.getInt(null); }
        try {
            synchronized (utils) { state.setInt(null, 0); }
            check(PrivilegeBridge.forgetRootRefusal(), "A remembered refusal is cleared");
            synchronized (utils) { check(state.getInt(null) == -1, "libsu's root state is back to unknown (-1)"); }
            synchronized (utils) { state.setInt(null, 2); }
            check(!PrivilegeBridge.forgetRootRefusal(), "A remembered grant is not touched");
            synchronized (utils) { check(state.getInt(null) == 2, "libsu's granted state stays"); }
        } finally {
            synchronized (utils) { state.setInt(null, original); }
        }
    }

    /** The real request path on the emulator: no su the app can run, so it must say so within about a second. */
    private void liveRequest() {
        PrivilegeBridge bridge = PrivilegeBridge.get(inst.getTargetContext());
        String expected = PrivilegeBridge.suPresent() ? PrivilegeBridge.ROOT_DENIED : PrivilegeBridge.ROOT_UNAVAILABLE;
        for (int attempt = 1; attempt <= 2; attempt++) {
            long start = SystemClock.uptimeMillis();
            inst.runOnMainSync(bridge::selectRoot);
            String status = null;
            while (SystemClock.uptimeMillis() - start < 5000) {
                String[] read = new String[1];
                inst.runOnMainSync(() -> read[0] = bridge.rootControlStatus());
                status = read[0];
                if (expected.equals(status) || "Root connection not confirmed".equals(status)) break;
                SystemClock.sleep(100);
            }
            long took = SystemClock.uptimeMillis() - start;
            check(expected.equals(status),
                    "Request root (attempt " + attempt + ") reads " + expected + ", got '" + status + "'");
            check(took < 2500, "It ends within about a second, not after 30 s (attempt " + attempt + ": " + took + " ms)");
            boolean[] denied = new boolean[1];
            boolean[] checking = new boolean[1];
            inst.runOnMainSync(() -> {
                denied[0] = bridge.startupAccessDenied(AppPreferences.PrivilegeMode.ROOT);
                checking[0] = bridge.isRootCheckInProgress();
            });
            check(denied[0] == PrivilegeBridge.ROOT_DENIED.equals(expected),
                    "The Pod widget startup denied state follows (attempt " + attempt + ")");
            check(!checking[0], "The root check has ended (attempt " + attempt + ")");
        }
    }
}
