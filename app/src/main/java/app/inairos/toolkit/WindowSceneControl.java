package app.inairos.toolkit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Process;
import android.provider.Settings;
import android.view.Display;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.concurrent.TimeUnit;

/** Narrow transport for the two Pod scene actions verified on physical firmware. */
final class WindowSceneControl {
    static final float MIN_DISTANCE = 1.3f;
    static final float MAX_DISTANCE = 9.0f;
    static final float DEFAULT_DISTANCE = 7.0f;
    private static final String DISTANCE_KEY = "window_distance";
    /** When the preferred distance applies in multi-window: every new app window, or only one
     *  that opens while no other app window is open. */
    static final int TIMING_EVERY_WINDOW = 0, TIMING_FIRST_WINDOW = 1;
    static final String[] TIMING_LABELS = {"Anytime an app window opens",
            "When first app window opens"};

    private WindowSceneControl() {}

    static boolean valid(float distance) {
        return Float.isFinite(distance) && distance >= MIN_DISTANCE && distance <= MAX_DISTANCE;
    }

    static boolean validTiming(int timing) {
        return timing == TIMING_EVERY_WINDOW || timing == TIMING_FIRST_WINDOW;
    }

    static float step(float distance) {
        if (!Float.isFinite(distance)) return DEFAULT_DISTANCE;
        return Math.round(Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, distance)) * 10f) / 10f;
    }

    static boolean supported(Context context) {
        return context != null && Build.VERSION.SDK_INT == 34
                && "INAIR".equals(Build.MANUFACTURER) && "Pod".equals(Build.MODEL);
    }

    static float readSaved(Context context) {
        if (!supported(context)) return Float.NaN;
        if (Process.myUid() >= 10000) {
            try {
                float value = Settings.Global.getFloat(context.getContentResolver(), DISTANCE_KEY);
                if (valid(value)) return value;
            } catch (Settings.SettingNotFoundException | RuntimeException failure) {
                // The ordinary app may still read this fixed setting with shell.
            }
        }
        String value = settingCommand("get", DISTANCE_KEY, null);
        if (value == null) return Float.NaN;
        try {
            float parsed = Float.parseFloat(value);
            return valid(parsed) ? parsed : Float.NaN;
        } catch (NumberFormatException malformed) { return Float.NaN; }
    }

    static boolean multiWindow(Context context) {
        return currentMode(context) == ExternalShortcutPolicy.MULTI;
    }

    static int currentMode(Context context) {
        if (!supported(context)) return ExternalShortcutPolicy.UNKNOWN;
        if (Process.myUid() >= 10000) try {
            int value = Settings.Global.getInt(context.getContentResolver(),
                    "dp_single_window_mode", -1);
            if (ExternalShortcutPolicy.validMode(value)) return value;
        } catch (RuntimeException unavailable) { /* Use the verified helper path. */ }
        String saved = settingCommand("get", "dp_single_window_mode", null);
        if (saved == null) return ExternalShortcutPolicy.UNKNOWN;
        try {
            int value = Integer.parseInt(saved);
            return ExternalShortcutPolicy.validMode(value)
                    ? value : ExternalShortcutPolicy.UNKNOWN;
        } catch (NumberFormatException unavailable) {
            return ExternalShortcutPolicy.UNKNOWN;
        }
    }

    private static String settingCommand(String verb, String key, String value) {
        if (!("get".equals(verb) || "put".equals(verb))
                || !(DISTANCE_KEY.equals(key) || "dp_single_window_mode".equals(key))
                || ("put".equals(verb) && value == null)) return null;
        if ("put".equals(verb)) {
            if (!DISTANCE_KEY.equals(key)) return null;
            try {
                float parsed = Float.parseFloat(value);
                if (!valid(parsed) || !Float.toString(parsed).equals(value)) return null;
            } catch (NumberFormatException malformed) { return null; }
        }
        java.lang.Process process = null;
        try {
            ProcessBuilder request = value == null
                    ? new ProcessBuilder("/system/bin/settings", verb, "global", key)
                    : new ProcessBuilder("/system/bin/settings", verb, "global", key, value);
            process = request
                    .redirectErrorStream(true).start();
            if (!process.waitFor(900L, TimeUnit.MILLISECONDS) || process.exitValue() != 0)
                return null;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line = reader.readLine();
                if (line == null) return "";
                line = line.trim();
                return line.length() <= 32 ? line : null;
            }
        } catch (IOException | InterruptedException failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        } finally {
            if (process != null) process.destroy();
        }
    }

    /** Submission only: DpManager has no rendered-state acknowledgement. */
    static boolean preview(Context context, float distance) {
        if (!supported(context) || !valid(distance)) return false;
        try {
            Class<?> channel = Class.forName("android.service.duoping.ChannelData");
            Class<?> api = Class.forName("android.duoping.IDpManager");
            Object service = Class.forName("android.duoping.DpManager")
                    .getMethod("getService").invoke(null);
            if (!api.isInstance(service)) return false;
            Object data = channel.getMethod("createInstance").invoke(null);
            channel.getMethod("setAction", int.class).invoke(data, 1012);
            Bundle payload = new Bundle();
            payload.putInt("action", 0);
            payload.putFloat(DISTANCE_KEY, distance);
            channel.getMethod("setBundle", Bundle.class).invoke(data, payload);
            return Integer.valueOf(0).equals(api.getMethod("writeChannel", long.class, channel)
                    .invoke(service, 16L, data));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }

    /** Save only after a submitted preview; readback is the durable receipt. */
    static boolean save(Context context, float distance) {
        if (!supported(context) || !valid(distance)) return false;
        float before = readSaved(context);
        if (!valid(before)) return false;
        if (settingCommand("put", DISTANCE_KEY, Float.toString(distance)) != null
                && Math.abs(readSaved(context) - distance) < .001f) return true;
        // The write result is uncertain. Best-effort restore the saved value.
        settingCommand("put", DISTANCE_KEY, Float.toString(before));
        return false;
    }

    /** This is full-scene recenter, not per-window positioning or Home. */
    static boolean recenter(Context context) {
        if (!supported(context)) return false;
        try {
            Class<?> channel = Class.forName("android.service.duoping.ChannelData");
            Class<?> api = Class.forName("android.duoping.IDpManager");
            Object service = Class.forName("android.duoping.DpManager")
                    .getMethod("getService").invoke(null);
            if (!api.isInstance(service)) return false;
            Object data = channel.getMethod("createInstance").invoke(null);
            channel.getMethod("setAction", int.class).invoke(data, 1009);
            Parcel parcel = Parcel.obtain();
            byte[] bytes;
            try {
                Method write = channel.getMethod("writeToParcel", Parcel.class, int.class);
                write.invoke(data, parcel, 0);
                bytes = parcel.marshall();
            } finally {
                parcel.recycle();
            }
            if (bytes.length == 0 || bytes.length > 4096) return false;
            return Integer.valueOf(0).equals(api.getMethod("writeParcel", long.class, byte[].class)
                    .invoke(service, 16L, bytes));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }

    /** INAIR cursor-only recenter. Submission is not a rendered-state receipt. */
    static boolean recenterCursor(Context context) {
        if (!supported(context) || (Process.myUid() != 0 && Process.myUid() != 2000))
            return false;
        try {
            Class<?> channel = Class.forName("android.service.duoping.ChannelData");
            Class<?> api = Class.forName("android.duoping.IDpManager");
            Object service = Class.forName("android.duoping.DpManager")
                    .getMethod("getService").invoke(null);
            if (!api.isInstance(service)) return false;
            Object data = channel.getMethod("createInstance").invoke(null);
            channel.getMethod("setAction", int.class).invoke(data, 1014);
            channel.getMethod("setBundle", Bundle.class).invoke(data, new Bundle());
            return Integer.valueOf(0).equals(api.getMethod("writeChannel", long.class, channel)
                    .invoke(service, 16L, data));
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }

    /**
     * INAIR's per-window "window setup" request (raw channel 16, action 0x3fe). The launcher
     * passes it to Main.OnWindowSetup, the routine its own Top button runs: true pins the
     * window to the front centre, false unpins it, which drops it to bottom centre.
     * Callers confirm multi-window first. Submission is not a rendered-state receipt.
     */
    static boolean setWindowPinned(Context context, int displayId, boolean pinned) {
        Bundle payload = new Bundle();
        payload.putBoolean("window_type", pinned);
        return sendAppWindowAction(context, displayId, 0x3fe, payload);
    }

    /**
     * INAIR's per-window centre request (raw channel 16, action 10), the message SystemUI's dock
     * sends when an open app's icon is tapped. The launcher moves that window to the middle of
     * the row and centers the group in view. A pinned window stays pinned while the layout is
     * centered around it (954 log: RefreshWindowToCenter for the pinned window). It ignores the
     * request for a fullscreen window and for 600 ms after any app starts. Submission is not a
     * rendered-state receipt.
     */
    static boolean moveWindowToCenter(Context context, int displayId) {
        return sendAppWindowAction(context, displayId, 10, new Bundle());
    }

    private static boolean sendAppWindowAction(Context context, int displayId, int action,
            Bundle payload) {
        if (!supported(context) || (Process.myUid() != 0 && Process.myUid() != 2000)
                || displayId <= 2) return false;
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display display = displays == null ? null : displays.getDisplay(displayId);
        if (display == null || display.getState() != Display.STATE_ON
                || !InairDisplaySurface.isApp(display.getName())) return false;
        try {
            Class<?> channelType = Class.forName("android.service.duoping.ChannelData");
            Object channel = channelType.getMethod("createInstance").invoke(null);
            channelType.getMethod("setAction", int.class).invoke(channel, action);
            payload.putInt("display_id", displayId);
            channelType.getMethod("setBundle", Bundle.class).invoke(channel, payload);
            Parcel parcel = Parcel.obtain();
            try {
                channelType.getMethod("writeToParcel", Parcel.class, int.class)
                        .invoke(channel, parcel, 0);
                byte[] bytes = parcel.marshall();
                if (bytes.length == 0 || bytes.length > 4096) return false;
                Object service = Class.forName("android.duoping.DpManager")
                        .getMethod("getService").invoke(null);
                if (service == null) return false;
                return Integer.valueOf(0).equals(Class.forName("android.duoping.IDpManager")
                        .getMethod("writeParcel", long.class, byte[].class)
                        .invoke(service, 16L, bytes));
            } finally {
                parcel.recycle();
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }

    /** The display of INAIR's fullscreen app window (-1 none, -2 unknown). */
    static int fullScreenDisplayId() {
        try {
            Class<?> taskManager = Class.forName("android.app.ActivityTaskManager");
            Object instance = taskManager.getMethod("getInstance").invoke(null);
            return (Integer) taskManager.getMethod("getFullScreenDisplayId").invoke(instance);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return -2;
        }
    }

    /** Make app fullscreen / Go to desktop outcomes. */
    static final int FULLSCREEN_SENT = 0, FULLSCREEN_ALREADY = 1, FULLSCREEN_OTHER = 2, FULLSCREEN_NONE = 3,
            FULLSCREEN_FAILED = 4;

    /** INAIR's focused-app fullscreen command, not a global window-mode switch. */
    static boolean toggleAppFullscreen(Context context, int displayId, int trackMode) {
        if (!supported(context) || (Process.myUid() != 0 && Process.myUid() != 2000)
                || currentMode(context) != ExternalShortcutPolicy.MULTI) return false;
        int fullscreenId = fullScreenDisplayId();
        if (fullscreenId != -1 && fullscreenId != displayId) return false;  // -2: unknown
        return sendFullscreen(context, displayId, trackMode, fullscreenId == -1);
    }

    /** Make app fullscreen: only ever enters fullscreen (never takes the window out). */
    static int enterAppFullscreen(Context context, int displayId, int trackMode) {
        if (!supported(context) || (Process.myUid() != 0 && Process.myUid() != 2000)
                || currentMode(context) != ExternalShortcutPolicy.MULTI) return FULLSCREEN_FAILED;
        int fullscreenId = fullScreenDisplayId();
        if (fullscreenId == displayId) return FULLSCREEN_ALREADY;
        if (fullscreenId >= 0) return FULLSCREEN_OTHER;
        if (fullscreenId != -1) return FULLSCREEN_FAILED;  // -2: unknown
        return sendFullscreen(context, displayId, trackMode, true) ? FULLSCREEN_SENT : FULLSCREEN_FAILED;
    }

    /**
     * Go to desktop: takes whichever app window is fullscreen back to the desktop, the request INAIR's
     * top-bar Go to desktop sends (verified on the Pod Nov 22: move_to_full=false ends fullscreen within 0.22 s).
     */
    static int exitAppFullscreen(Context context, int trackMode) {
        if (!supported(context) || (Process.myUid() != 0 && Process.myUid() != 2000)) return FULLSCREEN_FAILED;
        int fullscreenId = fullScreenDisplayId();
        if (fullscreenId == -1) return FULLSCREEN_NONE;
        if (fullscreenId < 0) return FULLSCREEN_FAILED;
        return sendFullscreen(context, fullscreenId, trackMode, false) ? FULLSCREEN_SENT : FULLSCREEN_FAILED;
    }

    private static boolean sendFullscreen(Context context, int displayId, int trackMode, boolean full) {
        if (displayId <= 2) return false;
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display display = displays == null ? null : displays.getDisplay(displayId);
        if (display == null || display.getState() != Display.STATE_ON
                || !InairDisplaySurface.isApp(display.getName())) return false;
        try {
            Class<?> channelType = Class.forName("android.service.duoping.ChannelData");
            Object channel = channelType.getMethod("createInstance").invoke(null);
            channelType.getMethod("setAction", int.class).invoke(channel, 1018);
            Bundle payload = new Bundle();
            payload.putInt("display_id", displayId);
            payload.putString("display_name", display.getName());
            Display.Mode mode = display.getMode();
            payload.putInt("orientation", mode != null
                    && mode.getPhysicalHeight() > mode.getPhysicalWidth() ? 1 : 0);
            payload.putBoolean("move_to_full", full);
            payload.putInt("track_mode", trackMode);
            channelType.getMethod("setBundle", Bundle.class).invoke(channel, payload);
            Parcel parcel = Parcel.obtain();
            try {
                channelType.getMethod("writeToParcel", Parcel.class, int.class)
                        .invoke(channel, parcel, 0);
                byte[] bytes = parcel.marshall();
                if (bytes.length == 0 || bytes.length > 4096) return false;
                Object service = Class.forName("android.duoping.DpManager")
                        .getMethod("getService").invoke(null);
                if (service == null) return false;
                return Integer.valueOf(0).equals(Class.forName("android.duoping.IDpManager")
                        .getMethod("writeParcel", long.class, byte[].class)
                        .invoke(service, 16L, bytes));
            } finally {
                parcel.recycle();
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return false;
        }
    }
}
