package app.inairos.toolkit;

/**
 * One gate in front of every call to Toolkit's
 * privileged helper. Only Toolkit itself (its own app UID) may call the helper's AIDL methods; 59 of them had no caller
 * check of their own, and in Root mode the helper is also reachable from shell through libsu's daemon service. The
 * helper lifecycle's destroy transaction keeps its own check (ShizukuHelperPolicy.mayDestroy), and Binder's own
 * transactions (interface, ping, dump) stay with Binder. Pure.
 */
final class HelperCallerGate {
    private HelperCallerGate() {}

    /** android.os.IBinder.FIRST_CALL_TRANSACTION / LAST_CALL_TRANSACTION (copied so this class stays pure). */
    static final int FIRST_CALL = 0x00000001, LAST_CALL = 0x00ffffff;

    /** An AIDL method call (the range AIDL stubs use), as opposed to Binder's own transactions. */
    static boolean isMethodCall(int code) {
        return code >= FIRST_CALL && code <= LAST_CALL;
    }

    /** The caller is Toolkit: a known Toolkit UID (unknown is 0 or less: nobody passes) and the same calling UID. */
    static boolean allowed(int callingUid, int toolkitUid) {
        return toolkitUid > 0 && callingUid == toolkitUid;
    }

    /** Whether a transaction may reach the helper's methods: Binder's own pass, method calls only from Toolkit. */
    static boolean admit(int code, int callingUid, int toolkitUid) {
        return !isMethodCall(code) || allowed(callingUid, toolkitUid);
    }
}
