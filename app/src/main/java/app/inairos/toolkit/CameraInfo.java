package app.inairos.toolkit;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What Toolkit last learned about each USB camera (name, frame sizes and rates) and the video size
 * chosen for it. Written when a camera starts streaming; read by the camera settings page, which
 * can't open the camera itself. Device-specific, so not part of settings backups or resets.
 */
final class CameraInfo {
    static final String PREFS = "usb_camera_device";
    private static final String LAST = "last";

    /** One frame size the camera offers, with its best rate. */
    record Size(int width, int height, int fps) {
        String label() { return width + " × " + height + " · up to " + fps + " fps"; }
        boolean same(int w, int h) { return width == w && height == h; }
    }

    /** A camera as remembered: its id ("090c:037c"), name and sizes; null fields if unknown. */
    record Camera(String id, String name, List<Size> sizes) {}

    // This profile has no UVC frame descriptor. These are save sizes only.
    // Local device preferences only. This consent is for the single supported model,
    // never a serial number, Android camera permission or a portable backup setting.
    private static final String RECONNECT = "pod_reconnect_3301_200a";
    static boolean reconnect(Context context) {
        if (!prefs(context).getBoolean(RECONNECT, false)) return false;
        if (context.checkSelfPermission(android.Manifest.permission.CAMERA)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
        reconnect(context, false);
        return false;
    }
    static void reconnect(Context context, boolean allow) {
        SharedPreferences.Editor editor = prefs(context).edit();
        if (allow) editor.putBoolean(RECONNECT, true);
        else editor.remove(RECONNECT);
        editor.apply();
    }

    static final String SCOPE_OUTPUT = "depstech_output";
    static final Size QHD = new Size(2560, 1440, 25);
    static final Size FHD = new Size(1920, 1080, 30);

    static final Size HD = new Size(1280, 720, 30);
    static final List<Size> SCOPE_SIZES = List.of(QHD, FHD, HD);

    static Size scopeSize(Context context) {
        int[] saved = videoSize(context, SCOPE_OUTPUT);
        if (saved != null) {
            for (Size size : SCOPE_SIZES) if (size.same(saved[0], saved[1])) return size;
        }
        return QHD;
    }

    private CameraInfo() {}

    static String id(int vendor, int product) {
        return String.format(Locale.ROOT, "%04x:%04x", vendor & 0xffff, product & 0xffff);
    }

    /** The camera that streamed and what it offers; it becomes the "last camera". */
    static void remember(Context context, String id, String name, List<UvcDescriptors.Frame> frames) {
        StringBuilder sizes = new StringBuilder();
        for (UvcDescriptors.Frame frame : frames) {
            if (sizes.length() > 0) sizes.append(';');
            sizes.append(frame.width()).append('x').append(frame.height()).append('@').append(UvcDescriptors.fps(frame.interval()));
        }
        prefs(context).edit().putString(LAST, id).putString(id + ".name", clean(name))
                .putString(id + ".sizes", sizes.toString()).apply();
    }

    /** The last camera that streamed, or null if none has. */
    static Camera last(Context context) {
        SharedPreferences prefs = prefs(context);
        String id = prefs.getString(LAST, null);
        if (id == null) return null;
        return new Camera(id, prefs.getString(id + ".name", ""), parse(prefs.getString(id + ".sizes", "")));
    }

    /** The video size chosen for this camera, {width, height}; null for the default (closest to 640 × 480). */
    static int[] videoSize(Context context, String id) {
        String value = prefs(context).getString(id + ".video", null);
        if (value == null) return null;
        int x = value.indexOf('x');
        try {
            int w = Integer.parseInt(value.substring(0, x)), h = Integer.parseInt(value.substring(x + 1));
            return w > 0 && h > 0 ? new int[]{w, h} : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    static void setVideoSize(Context context, String id, int width, int height) {
        prefs(context).edit().putString(id + ".video", width + "x" + height).apply();
    }

    static void clearVideoSize(Context context, String id) {
        prefs(context).edit().remove(id + ".video").apply();
    }

    /** "640x480@30;800x600@15" back to sizes; unreadable entries are skipped. */
    static List<Size> parse(String value) {
        List<Size> sizes = new ArrayList<>();
        if (value == null || value.isEmpty()) return sizes;
        for (String part : value.split(";")) {
            int x = part.indexOf('x'), at = part.indexOf('@');
            if (x <= 0 || at <= x) continue;
            try {
                int w = Integer.parseInt(part.substring(0, x)), h = Integer.parseInt(part.substring(x + 1, at));
                int fps = Integer.parseInt(part.substring(at + 1));
                if (w > 0 && h > 0 && fps > 0) sizes.add(new Size(w, h, fps));
            } catch (RuntimeException ignored) {}
        }
        return sizes;
    }

    /** The default size Toolkit streams when none was chosen: exactly 640 × 480, else the closest in pixels. */
    static Size defaultSize(List<Size> sizes) {
        Size best = null;
        long want = (long) UvcDescriptors.WANT_WIDTH * UvcDescriptors.WANT_HEIGHT;
        for (Size size : sizes) {
            long distance = Math.abs((long) size.width() * size.height() - want);
            if (best == null || distance < Math.abs((long) best.width() * best.height() - want)) best = size;
        }
        return best;
    }

    /** A camera's name as shown: its USB product name, trimmed and kept short. */
    private static String clean(String name) {
        String value = name == null ? "" : name.trim();
        return value.length() > 40 ? value.substring(0, 40) : value;
    }

    static void attachHistory(Context context) {
        SharedPreferences local = context.getApplicationContext().getSharedPreferences(
                "usb_preview_history_v1", Context.MODE_PRIVATE);
        PreviewHistory.attach(new PreviewHistory.Store() {
            @Override public String read() { return local.getString("recent", ""); }
            @Override public void write(String value) {
                SharedPreferences.Editor edit = local.edit();
                if (value.isEmpty()) edit.remove("recent");
                else edit.putString("recent", value);
                edit.apply();
            }
        });
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
