package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.SurfaceControl;

import java.lang.reflect.Method;

/**
 * Helper side of the USB Camera page. Owns one video layer on the Pod screen, just under the
 * widget layer, and hands its Surface to Toolkit, which streams the camera into it. The widget
 * page above is transparent in the middle while live. Main thread only, except {@link #grant}.
 * Like {@link PodWindowHost}, it runs only in the helper on the Pod (Android 14), so the layer
 * calls' API level and private access are known to be available.
 */
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "NewApi"})
final class PodCameraHost {
    private static final String TAG = "INAIRPodCamera";
    /** Directly under the widget layer (MAX-40), so the page's controls draw over the video. */
    private static final int Z = Integer.MAX_VALUE - 41;
    private SurfaceControl control;
    private Surface surface;
    private int frameWidth, frameHeight;
    /** The page's pinch zoom; kept across layers, set only by the page ({@link #zoom}). */
    private CameraZoom.View zoom = CameraZoom.View.NONE;
    private static Method setMatrix;
    private int turns;

    void orient(int angle) {
        if (turns == angle) return;
        turns = angle;
        zoom(zoom);
    }
    /** Told when the video layer appears or goes (the Pod screen stays awake only while it's up). */
    private Runnable changed;

    void onChange(Runnable listener) { changed = listener; }

    private void notifyChanged() {
        Runnable listener = changed;
        if (listener != null) try { listener.run(); } catch (RuntimeException ignored) {}
    }

    /** A fresh video layer sized for {@code width} x {@code height} frames, filling the circle. */
    Surface open(int width, int height) {
        release();
        SurfaceControl created = new SurfaceControl.Builder()
                .setName("INAIR OS USB Camera")
                .setBufferSize(width, height)
                .setFormat(PixelFormat.RGBA_8888)
                .build();
        Surface createdSurface = null;
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            createdSurface = new Surface(created);
            Method stack = SurfaceControl.Transaction.class.getDeclaredMethod("setLayerStack", SurfaceControl.class, int.class);
            stack.setAccessible(true);
            stack.invoke(transaction, created, Display.DEFAULT_DISPLAY);
            Method trusted = SurfaceControl.Transaction.class.getDeclaredMethod("setTrustedOverlay", SurfaceControl.class, boolean.class);
            trusted.setAccessible(true);
            trusted.invoke(transaction, created, true);
            place(transaction, created, width, height);
            transaction.setLayer(created, Z);
            SurfaceControl.Transaction.class.getMethod("show", SurfaceControl.class).invoke(transaction, created);
            transaction.apply();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (createdSurface != null) createdSurface.release();
            created.release();
            Log.w(TAG, "Camera layer unavailable: " + failure.getClass().getSimpleName());
            return null;
        }
        control = created;
        surface = createdSurface;
        frameWidth = width;
        frameHeight = height;
        notifyChanged();
        return surface;
    }

    CameraZoom.View zoomView() { return zoom; }

    /** Shows {@code view} of the picture: the layer scaled and moved; 1x is the plain cover fit. */
    void zoom(CameraZoom.View view) {
        zoom = view == null ? CameraZoom.View.NONE : view;
        if (control == null) return;
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            place(transaction, control, frameWidth, frameHeight);
            transaction.apply();
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Log.w(TAG, "Camera zoom not applied: " + failure.getClass().getSimpleName());
        }
    }

    private void place(SurfaceControl.Transaction transaction, SurfaceControl layer, int width, int height)
            throws ReflectiveOperationException {
        float[] placement = CameraZoom.transform(width, height, zoom, turns);
        Method matrix = setMatrix;
        if (matrix == null) {
            matrix = SurfaceControl.Transaction.class.getDeclaredMethod("setMatrix",
                    SurfaceControl.class, float.class, float.class, float.class, float.class);
            matrix.setAccessible(true);
            setMatrix = matrix;
        }
        matrix.invoke(transaction, layer, placement[0], placement[3], placement[1], placement[4]);
        transaction.setPosition(layer, placement[2], placement[5]);
    }

    /** Scale and offset that fill the 416px circle with the frame, cropping the long sides. */
    static float[] placement(int width, int height) {
        float scale = Math.max(416f / Math.max(1, width), 416f / Math.max(1, height));
        return new float[]{scale, (416f - width * scale) / 2f, (416f - height * scale) / 2f};
    }

    boolean open() { return control != null; }

    /** Releases the layer only if {@code made} is still its Surface (a timed-out request's own layer). */
    void releaseIf(Surface made) {
        if (made != null && made == surface) release();
    }

    void release() {
        SurfaceControl old = control;
        Surface oldSurface = surface;
        control = null;
        surface = null;
        if (old == null) return;
        try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
            SurfaceControl.Transaction.class.getMethod("remove", SurfaceControl.class).invoke(transaction, old);
            transaction.apply();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Releasing the control below still drops our reference to the layer.
        } finally {
            if (oldSurface != null) try { oldSurface.release(); } catch (RuntimeException ignored) {}
            try { old.release(); } catch (RuntimeException ignored) {}
            notifyChanged();
        }
    }

    /** Results of {@link #grant}: positive means granted; each failure names the step that failed. */
    static final int GRANT_VERIFIED = 1, GRANT_UNVERIFIED = 2, GRANT_REFUSED_CALLER = 0, GRANT_BAD_REQUEST = -1,
            GRANT_NO_USB_SERVICE = -2, GRANT_NO_DEVICE = -3, GRANT_NOT_VIDEO = -4, GRANT_NO_BINDER = -5,
            GRANT_API_MISSING = -6, GRANT_DENIED = -7, GRANT_FAILED = -8, GRANT_NOT_KEPT = -9,
            GRANT_NO_CHILD = -10;
    static final int SHELL_UID = 2000;
    /** The child's fourth argument for the IR blaster (IrUsbGrant) instead of a camera. */
    static final String IR_BLASTER = "ir";
    private static final long CHILD_TIMEOUT_MS = 8000L;

    /**
     * Grants Toolkit ({@code uid}) Android's USB permission for one attached video-class device,
     * so the system dialog (hidden under the widget layer) isn't needed, then asks Android whether
     * Toolkit ({@code pid}) now has it. Nothing else is granted. The work runs in
     * {@link PodCameraGrantChild}, a short-lived child with the helper's uid: this helper process
     * is set up like Android's system process, and there Android refuses to read the USB device
     * objects the grant needs (UsbDevice checks ActivityThread.isSystem()).
     */
    static int grant(Context context, String deviceName, int pid, int uid) {
        return grant(context, deviceName, pid, uid, false);
    }

    /** As {@link #grant(Context, String, int, int)}; {@code irBlaster} checks for the IR blaster family instead. */
    static int grant(Context context, String deviceName, int pid, int uid, boolean irBlaster) {
        return grant(context, deviceName, pid, uid, irBlaster ? IR_BLASTER : null);
    }

    static final String PREVIEW_PROFILE = "depstech-preview";
    static int grantPreview(Context context, String deviceName, int pid, int uid) {
        return grant(context, deviceName, pid, uid, PREVIEW_PROFILE);
    }

    private static int grant(Context context, String deviceName, int pid, int uid, String profile) {
        if (context == null || !validDeviceName(deviceName) || pid < 0 || uid <= 0) return GRANT_BAD_REQUEST;
        String apk = context.getApplicationInfo().sourceDir;
        if (apk == null || !apk.matches("/data/app/[A-Za-z0-9/._=~+-]+\\.apk")) return GRANT_NO_CHILD;
        java.util.List<String> command = new java.util.ArrayList<>(java.util.List.of("/system/bin/app_process",
                "/system/bin", PodCameraGrantChild.class.getName(), deviceName, Integer.toString(pid),
                Integer.toString(uid)));
        if (profile != null) command.add(profile);
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(new java.io.File("/dev/null"));
        builder.environment().put("CLASSPATH", apk);
        java.lang.Process child = null;
        try {
            child = builder.start();
            child.getOutputStream().close();
            StringBuilder output = new StringBuilder();
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(CHILD_TIMEOUT_MS);
            try (java.io.InputStream in = child.getInputStream()) {
                byte[] buffer = new byte[256];
                while (System.nanoTime() < deadline && output.length() < 256) {
                    if (in.available() > 0) {
                        int read = in.read(buffer, 0, Math.min(buffer.length, in.available()));
                        if (read < 0) break;
                        output.append(new String(buffer, 0, read, java.nio.charset.StandardCharsets.US_ASCII));
                    } else if (!child.isAlive()) {
                        int read = in.read(buffer);
                        if (read <= 0) break;
                        output.append(new String(buffer, 0, read, java.nio.charset.StandardCharsets.US_ASCII));
                    } else Thread.sleep(25L);
                }
            }
            for (String line : output.toString().split("\n")) {
                if (line.matches("R\t-?[0-9]{1,3}")) return Integer.parseInt(line.substring(2));
            }
            Log.w(TAG, "USB grant child gave no result" + (child.isAlive() ? " (timed out)" : ""));
            return GRANT_NO_CHILD;
        } catch (java.io.IOException failure) {
            Log.w(TAG, "USB grant child couldn't start: " + failure.getClass().getSimpleName());
            return GRANT_NO_CHILD;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return GRANT_NO_CHILD;
        } finally {
            if (child != null) child.destroyForcibly();
        }
    }

    /** A USB host device path as Android names them, e.g. /dev/bus/usb/002/006. */
    static boolean validDeviceName(String deviceName) {
        return deviceName != null && deviceName.matches("/dev/bus/usb/[0-9]{3}/[0-9]{3}");
    }

    /** Short words for a {@link #grant} result, for the camera page and the log. */
    static String grantProblem(int result) {
        return switch (result) {
            case GRANT_REFUSED_CALLER -> "Helper refused the request";
            case GRANT_BAD_REQUEST -> "Helper got a bad request";
            case GRANT_NO_USB_SERVICE -> "Helper can't reach USB service";
            case GRANT_NO_DEVICE -> "Helper can't see the camera";
            case GRANT_NOT_VIDEO -> "Helper sees no video device";
            case GRANT_NO_BINDER, GRANT_API_MISSING -> "Helper can't use USB service";
            case GRANT_DENIED -> "Android refused the helper";
            case GRANT_FAILED -> "USB service failed";
            case GRANT_NOT_KEPT -> "Android didn't keep access";
            case GRANT_NO_CHILD -> "Helper couldn't run USB step";
            case GRANT_VERIFIED, GRANT_UNVERIFIED -> "";
            default -> "Shizuku or Root not connected";
        };
    }

    /**
     * Turns on Android's Camera permission for Toolkit only (fixed package and permission, no
     * caller input), which Android requires before it allows USB video devices. Bounded to 6 s.
     */
    static boolean grantCameraPermission(Context context) {
        if (context == null) return false;
        String permission = android.Manifest.permission.CAMERA;
        java.lang.Process request = null;
        try {
            request = new ProcessBuilder("/system/bin/timeout", "5", "/system/bin/pm", "grant",
                    BuildConfig.APPLICATION_ID, permission).redirectErrorStream(true).start();
            if (!request.waitFor(6, java.util.concurrent.TimeUnit.SECONDS)) return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (java.io.IOException unavailable) {
            return false;
        } finally {
            if (request != null) request.destroy();
        }
        return context.getPackageManager().checkPermission(permission, BuildConfig.APPLICATION_ID)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static boolean videoDevice(UsbDevice device) {
        if (device == null) return false;
        for (int index = 0; index < device.getInterfaceCount(); index++) {
            if (device.getInterface(index).getInterfaceClass() == UsbConstants.USB_CLASS_VIDEO) return true;
        }
        return false;
    }
}
