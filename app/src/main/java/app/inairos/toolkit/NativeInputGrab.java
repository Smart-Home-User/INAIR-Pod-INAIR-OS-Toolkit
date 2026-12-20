package app.inairos.toolkit;

import android.util.Log;

import java.io.FileDescriptor;

/** Small JNI bridge for Linux EVIOCGRAB. A grab is released automatically when its fd closes. */
final class NativeInputGrab {
    private static final String TAG = "INAIRRawInput";
    private static final int EINVAL = 22;
    private static final boolean AVAILABLE;

    static {
        boolean loaded;
        try {
            System.loadLibrary("inair_input");
            loaded = true;
        } catch (LinkageError error) {
            Log.e(TAG, "Exclusive input library is unavailable", error);
            loaded = false;
        }
        AVAILABLE = loaded;
    }

    private NativeInputGrab() {}

    static boolean setExclusive(FileDescriptor descriptor, boolean exclusive) {
        if (!AVAILABLE || descriptor == null || !descriptor.valid()) return false;
        int error = setExclusiveNative(descriptor, exclusive);
        // Linux returns EINVAL when EVIOCGRAB(0) is called for a descriptor that is
        // already ungrabbed. Releasing input is intentionally idempotent here: native
        // Air Mouse mode may ask us to release Volume Down before reserving Home only.
        if (!exclusive && error == EINVAL) return true;
        if (error != 0) {
            Log.e(TAG, (exclusive ? "Could not grab" : "Could not release")
                    + " input device; errno=" + error);
            return false;
        }
        return true;
    }

    private static native int setExclusiveNative(FileDescriptor descriptor, boolean exclusive);
}
