package app.inairos.toolkit;

import android.annotation.SuppressLint;
import android.hardware.usb.UsbDevice;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;

/**
 * Entry point for the short-lived child the helper starts for {@link PodCameraHost#grant}. It
 * runs with the helper's own uid but without the helper's system-style app setup, because
 * Android won't read USB device objects in a process set up that way (Shizuku and libsu set up
 * their helpers like that). Arguments: device name, Toolkit's pid and uid, and {@code ir} for the IR
 * blaster. Prints one line, {@code R<tab>code}, using {@link PodCameraHost}'s grant codes. Grants
 * only USB access for one verified UVC device, preview profile or supported IR blaster to Toolkit.
 */
@SuppressLint({"PrivateApi", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "NewApi"})
public final class PodCameraGrantChild {
    private PodCameraGrantChild() {}

    public static void main(String[] args) {
        int result;
        try {
            int me = Process.myUid();
            boolean preview = args.length == 4 && PodCameraHost.PREVIEW_PROFILE.equals(args[3]);
            boolean ir = args.length == 4 && PodCameraHost.IR_BLASTER.equals(args[3]);
            if (me != 0 && me != PodCameraHost.SHELL_UID) result = PodCameraHost.GRANT_REFUSED_CALLER;
            else if ((args.length != 3 && !ir && !preview) || !PodCameraHost.validDeviceName(args[0])
                    || !args[1].matches("[0-9]{1,7}") || !args[2].matches("[0-9]{1,7}"))
                result = PodCameraHost.GRANT_BAD_REQUEST;
            else result = grant(args[0], Integer.parseInt(args[1]), Integer.parseInt(args[2]), ir, preview);
        } catch (Throwable failure) {
            result = PodCameraHost.GRANT_FAILED;
        }
        System.out.println("R\t" + result);
    }

    private static int grant(String deviceName, int pid, int uid, boolean irBlaster, boolean preview) {
        if (uid <= 0) return PodCameraHost.GRANT_BAD_REQUEST;
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.setHiddenApiExemptions(
                    "Landroid/os/ServiceManager;", "Landroid/hardware/usb/IUsbManager");
        } catch (Throwable ignored) {
            // A plain app_process doesn't restrict these calls; the bypass is only a fallback.
        }
        Object usb;
        Class<?> api;
        try {
            IBinder binder = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "usb");
            if (binder == null) return PodCameraHost.GRANT_NO_BINDER;
            api = Class.forName("android.hardware.usb.IUsbManager");
            usb = Class.forName("android.hardware.usb.IUsbManager$Stub")
                    .getMethod("asInterface", IBinder.class).invoke(null, binder);
            if (usb == null) return PodCameraHost.GRANT_NO_BINDER;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return PodCameraHost.GRANT_API_MISSING;
        }
        UsbDevice device;
        try {
            Bundle devices = new Bundle();
            api.getMethod("getDeviceList", Bundle.class).invoke(usb, devices);
            device = devices.getParcelable(deviceName, UsbDevice.class);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return PodCameraHost.GRANT_NO_USB_SERVICE;
        }
        if (device == null) return PodCameraHost.GRANT_NO_DEVICE;
        if (!deviceName.equals(device.getDeviceName())) return PodCameraHost.GRANT_NO_DEVICE;
        // Three disjoint requests. A UVC or IR request can never authorize a vendor-only camera.
        if (preview ? DepstechTest.identify(device) == null
                : irBlaster ? !IrCodec.supported(device.getVendorId(), device.getProductId())
                : !PodCameraHost.videoDevice(device)) return PodCameraHost.GRANT_NOT_VIDEO;
        try {
            api.getMethod("grantDevicePermission", UsbDevice.class, int.class).invoke(usb, device, uid);
        } catch (java.lang.reflect.InvocationTargetException failure) {
            return failure.getCause() instanceof SecurityException
                    ? PodCameraHost.GRANT_DENIED : PodCameraHost.GRANT_FAILED;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return PodCameraHost.GRANT_API_MISSING;
        }
        if (pid <= 0) return PodCameraHost.GRANT_UNVERIFIED;
        try {
            Object kept = api.getMethod("hasDevicePermissionWithIdentity", UsbDevice.class, String.class,
                    int.class, int.class).invoke(usb, device, BuildConfig.APPLICATION_ID, pid, uid);
            return Boolean.TRUE.equals(kept) ? PodCameraHost.GRANT_VERIFIED : PodCameraHost.GRANT_NOT_KEPT;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return PodCameraHost.GRANT_UNVERIFIED;
        }
    }
}
