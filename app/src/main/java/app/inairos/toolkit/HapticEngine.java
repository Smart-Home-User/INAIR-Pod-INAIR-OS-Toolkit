package app.inairos.toolkit;

import android.content.Context;
import android.os.Build;
import android.os.Binder;
import android.os.IBinder;
import android.os.Process;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

import androidx.annotation.RequiresApi;

import java.lang.reflect.Method;

/** Delivers gesture feedback from the app process, where the VIBRATE permission is reliable. */
final class HapticEngine {
    private static final String TAG = "INAIRHaptic";
    static final int TICK = 1;
    static final int ACTION = 2;
    static final int MODE = 3;
    static final int HOLD = 4;
    static final int ACTIVATE = 5;
    static final int ALERT = 6;
    static final int CRITICAL = 7;
    static final int MAGNET_ALERT = 8;
    static final int MAGNET_CRITICAL = 9;
    static final int SOUND_ALERT = 10;
    static final int SOUND_VERY_HIGH = 11;
    static final int VOLUME_STEP = 12;
    static final int VOLUME_LIMIT = 13;
    /** A key on the app drawer's built-in keypad. */
    static final int KEY = 14;
    private static boolean soundFeedbackActive;

    private HapticEngine() {}

    static boolean perform(Context context, int type) {
        AppPreferences.HapticStrength strength = AppPreferences.getHapticStrength(context);
        return perform(context, type, strength.amplitudeScale);
    }

    /** Allows the persistent Shizuku/root helper to use the app-selected strength. */
    static synchronized boolean perform(Context context, int type, float amplitudeScale) {
        if (context == null || amplitudeScale <= 0f) return true;
        Vibrator vibrator = context.getSystemService(Vibrator.class);
        if (vibrator == null || !vibrator.hasVibrator()) return false;
        float scale = Math.max(.1f, Math.min(2f, amplitudeScale));
        VibrationEffect effect = effect(type, scale);
        try {
            soundFeedbackActive = type == SOUND_ALERT || type == SOUND_VERY_HIGH;
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(effect, new VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_TOUCH)
                        .build());
            } else {
                vibrator.vibrate(effect);
            }
            return true;
        } catch (RuntimeException ignored) {
            soundFeedbackActive = false;
            // Haptics are optional and must never interrupt input handling.
            return false;
        }
    }

    /** Stop only this process's current sound warning, not newer gesture feedback. */
    static synchronized void cancelSoundFeedback(Context context) {
        if (soundFeedbackActive) {
            Vibrator vibrator = context.getSystemService(Vibrator.class);
            if (vibrator != null) {
                try { vibrator.cancel(); } catch (RuntimeException ignored) { }
            }
        }
        soundFeedbackActive = false;
    }

    /**
     * Shell helpers are classified as background and ordinary Vibrator calls are ignored.
     * Attribute the privileged request to Android's foreground system UID, matching the
     * Pod launcher's own hardware-feedback path. If firmware rejects UID delegation, the
     * caller can fall back to the regular app callback while that process is alive.
     */
    static boolean performPrivileged(Context context, int type, float amplitudeScale) {
        if (context == null || amplitudeScale <= 0f) return true;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false;
        return performPrivilegedApi30(context, type, amplitudeScale);
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private static boolean performPrivilegedApi30(
            Context context, int type, float amplitudeScale) {
        try {
            Class<?> serviceManager = Class.forName("android.os.ServiceManager");
            IBinder binder = (IBinder) serviceManager
                    .getMethod("getService", String.class)
                    .invoke(null, "vibrator_manager");
            if (binder == null) return false;
            Class<?> stub = Class.forName("android.os.IVibratorManagerService$Stub");
            Object manager = stub.getMethod("asInterface", IBinder.class)
                    .invoke(null, binder);
            Class<?> combinedType = Class.forName("android.os.CombinedVibration");
            Object combined = combinedType
                    .getMethod("createParallel", VibrationEffect.class)
                    .invoke(null, effect(type, Math.max(.1f, Math.min(2f, amplitudeScale))));
            VibrationAttributes attributes = new VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build();
            for (Method method : manager.getClass().getMethods()) {
                if (!"vibrate".equals(method.getName())) continue;
                Class<?>[] types = method.getParameterTypes();
                Object[] args = new Object[types.length];
                int integerIndex = 0;
                int stringIndex = 0;
                boolean compatible = true;
                for (int index = 0; index < types.length; index++) {
                    Class<?> parameter = types[index];
                    if (parameter == int.class) {
                        args[index] = integerIndex++ == 0 ? Process.SYSTEM_UID : 0;
                    } else if (parameter == String.class) {
                        args[index] = stringIndex++ == 0 ? "android" : "INAIR OS Toolkit";
                    } else if (parameter.isInstance(combined)) {
                        args[index] = combined;
                    } else if (parameter == VibrationAttributes.class) {
                        args[index] = attributes;
                    } else if (IBinder.class.isAssignableFrom(parameter)) {
                        args[index] = new Binder();
                    } else {
                        compatible = false;
                        break;
                    }
                }
                if (!compatible) continue;
                method.invoke(manager, args);
                Log.i(TAG, "Privileged helper haptic requested as system feedback");
                return true;
            }
        } catch (ReflectiveOperationException | RuntimeException exception) {
            Log.w(TAG, "Privileged haptic route unavailable", exception);
        }
        return false;
    }

    private static VibrationEffect effect(int type, float scale) {
        if (type == VOLUME_LIMIT) {
            return VibrationEffect.createOneShot(22L, amplitude(150, scale));
        }
        if (type == KEY) {
            return VibrationEffect.createOneShot(12L, amplitude(110, scale));
        }
        if (type == VOLUME_STEP) {
            return VibrationEffect.createOneShot(16L, amplitude(120, scale));
        }
        if (type == SOUND_ALERT) {
            return VibrationEffect.createOneShot(110L, amplitude(190, scale));
        }
        if (type == SOUND_VERY_HIGH) {
            return VibrationEffect.createWaveform(
                    new long[]{0L, 120L, 80L, 140L},
                    new int[]{0, amplitude(235, scale), 0, amplitude(255, scale)}, -1);
        }
        if (type == TICK) {
            return VibrationEffect.createOneShot(8L, amplitude(48, scale));
        }
        if (type == MODE) {
            return VibrationEffect.createWaveform(
                    new long[]{0L, 12L, 48L, 18L},
                    new int[]{0, amplitude(105, scale), 0, amplitude(165, scale)}, -1);
        }
        if (type == HOLD) {
            return VibrationEffect.createOneShot(28L, amplitude(155, scale));
        }
        if (type == ACTIVATE) {
            return VibrationEffect.createWaveform(
                    new long[]{0L, 15L, 42L, 24L},
                    new int[]{0, amplitude(115, scale), 0, amplitude(185, scale)}, -1);
        }
        if (type == ALERT) {
            return VibrationEffect.createWaveform(
                    new long[]{0L, 24L, 48L, 30L},
                    new int[]{0, amplitude(165, scale), 0, amplitude(215, scale)}, -1);
        }
        if (type == CRITICAL) {
            return VibrationEffect.createWaveform(
                    new long[]{0L, 30L, 42L, 36L, 42L, 42L},
                    new int[]{0, amplitude(195, scale), 0, amplitude(225, scale),
                            0, amplitude(245, scale)}, -1);
        }
        if (type == MAGNET_ALERT) {
            return VibrationEffect.createWaveform(
                    new long[]{0L, 70L, 65L, 105L},
                    new int[]{0, amplitude(220, scale), 0, amplitude(255, scale)}, -1);
        }
        if (type == MAGNET_CRITICAL) {
            return VibrationEffect.createWaveform(
                    new long[]{0L, 100L, 60L, 115L, 60L, 145L},
                    new int[]{0, amplitude(235, scale), 0, amplitude(250, scale),
                            0, amplitude(255, scale)}, -1);
        }
        return VibrationEffect.createOneShot(15L, amplitude(105, scale));
    }

    private static int amplitude(int base, float scale) {
        return Math.max(1, Math.min(255, Math.round(base * scale)));
    }
}
