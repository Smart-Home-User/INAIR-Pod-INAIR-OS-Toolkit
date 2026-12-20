package app.inairos.toolkit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Fixed-display persistent brightness access. Call only from a worker or Binder thread. */
public final class PodBrightnessBackend {
    private final Access access;

    public PodBrightnessBackend(Context context) {
        this(new AndroidAccess(context));
    }

    PodBrightnessBackend(Access access) {
        this.access = access;
    }

    /** Returns status and observed percentage, with -1 when the reading is unknown. */
    public synchronized int[] read() {
        try {
            if (!access.supported()) return result(PodBrightnessPolicy.UNSUPPORTED, -1);
            Reading reading = access.read();
            if (!valid(reading)) return result(PodBrightnessPolicy.UNAVAILABLE, -1);
            return result(PodBrightnessPolicy.OK, percent(reading));
        } catch (Exception failure) {
            return result(failureStatus(failure), -1);
        }
    }

    /** Performs at most one write and one confirmation read, without changing brightness mode. */
    public synchronized int[] setPercent(int percent) {
        if (!PodBrightnessPolicy.validPercent(percent)) {
            return result(PodBrightnessPolicy.INVALID, -1);
        }
        Reading before;
        try {
            if (!access.supported()) return result(PodBrightnessPolicy.UNSUPPORTED, -1);
            before = access.read();
            if (!valid(before)) return result(PodBrightnessPolicy.UNAVAILABLE, -1);
        } catch (Exception failure) {
            return result(failureStatus(failure), -1);
        }
        float target = PodBrightnessPolicy.brightnessForPercent(
                percent, before.minimum, before.maximum);
        try {
            access.write(target);
        } catch (Exception failure) {
            int status = failureStatus(failure) == PodBrightnessPolicy.DENIED
                    ? PodBrightnessPolicy.DENIED : PodBrightnessPolicy.UNCONFIRMED;
            return result(status, -1);
        }
        try {
            Reading after = access.read();
            if (!valid(after)) return result(PodBrightnessPolicy.UNCONFIRMED, -1);
            boolean confirmed = before.minimum == after.minimum
                    && before.maximum == after.maximum
                    && PodBrightnessPolicy.confirms(after.brightness, target,
                            after.minimum, after.maximum);
            return result(confirmed ? PodBrightnessPolicy.OK : PodBrightnessPolicy.UNCONFIRMED,
                    percent(after));
        } catch (Exception failure) {
            // The write may have taken effect. A failed read never authorizes a retry.
            return result(PodBrightnessPolicy.UNCONFIRMED, -1);
        }
    }

    private static boolean valid(Reading reading) {
        return reading != null && PodBrightnessPolicy.validReading(reading.displayId,
                reading.brightness, reading.minimum, reading.maximum);
    }

    private static int percent(Reading reading) {
        return PodBrightnessPolicy.percentForBrightness(
                reading.brightness, reading.minimum, reading.maximum);
    }

    private static int[] result(int status, int observedPercent) {
        return new int[] {status, observedPercent};
    }

    private static int failureStatus(Exception failure) {
        Throwable cause = failure;
        while (cause instanceof InvocationTargetException) {
            Throwable target = ((InvocationTargetException) cause).getTargetException();
            if (target == null || target == cause) break;
            cause = target;
        }
        return cause instanceof SecurityException
                ? PodBrightnessPolicy.DENIED : PodBrightnessPolicy.UNAVAILABLE;
    }

    interface Access {
        boolean supported() throws Exception;
        Reading read() throws Exception;
        void write(float brightness) throws Exception;
    }

    static final class Reading {
        final int displayId;
        final float brightness;
        final float minimum;
        final float maximum;

        Reading(int displayId, float brightness, float minimum, float maximum) {
            this.displayId = displayId;
            this.brightness = brightness;
            this.minimum = minimum;
            this.maximum = maximum;
        }
    }

    private static final class AndroidAccess implements Access {
        private final Context context;
        private Method getBrightness;
        private Method setBrightness;
        private Method getBrightnessInfo;
        private Field brightnessMinimum;
        private Field brightnessMaximum;
        private boolean resolved;
        private boolean supported;

        AndroidAccess(Context context) {
            this.context = context;
        }

        @Override
        public boolean supported() throws Exception {
            if (resolved) return supported;
            if (Build.VERSION.SDK_INT < 31) {
                resolved = true;
                return false;
            }
            try {
                getBrightness = DisplayManager.class.getMethod("getBrightness", int.class);
                setBrightness = DisplayManager.class.getMethod("setBrightness", int.class, float.class);
                getBrightnessInfo = Display.class.getMethod("getBrightnessInfo");
                Class<?> infoClass = getBrightnessInfo.getReturnType();
                brightnessMinimum = infoClass.getField("brightnessMinimum");
                brightnessMaximum = infoClass.getField("brightnessMaximum");
                supported = true;
            } catch (NoSuchMethodException | NoSuchFieldException | LinkageError missingApi) {
                supported = false;
            }
            resolved = true;
            return supported;
        }

        @Override
        public Reading read() throws Exception {
            DisplayManager manager = manager();
            Display display = podDisplay(manager);
            Object info = getBrightnessInfo.invoke(display);
            if (info == null) return null;
            float brightness = ((Number) getBrightness.invoke(manager, 0)).floatValue();
            return new Reading(display.getDisplayId(), brightness,
                    brightnessMinimum.getFloat(info), brightnessMaximum.getFloat(info));
        }

        @Override
        public void write(float brightness) throws Exception {
            DisplayManager manager = manager();
            podDisplay(manager);
            // Persistent API preserves the existing automatic/manual brightness mode.
            setBrightness.invoke(manager, 0, brightness);
        }

        private DisplayManager manager() {
            DisplayManager manager = context == null ? null
                    : context.getSystemService(DisplayManager.class);
            if (manager == null) throw new IllegalStateException("Display service unavailable");
            return manager;
        }

        private Display podDisplay(DisplayManager manager) {
            Display display = manager.getDisplay(0);
            if (display == null || display.getDisplayId() != 0 || !display.isValid()) {
                throw new IllegalStateException("Pod display unavailable");
            }
            return display;
        }
    }
}
