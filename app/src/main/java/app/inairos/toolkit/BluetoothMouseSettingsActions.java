package app.inairos.toolkit;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.os.Build;

/** Shared explicit setup operations. Settings never create a mouse transport or choose a peer. */
final class BluetoothMouseSettingsActions {
    private static final int NEARBY_REQUEST = 770;
    enum Radio { UNKNOWN, UNAVAILABLE, OFF, ON }
    static final class State {
        final boolean permissionGranted, grantBusy;
        final Radio radio;
        final String permissionStatus;
        State(boolean granted, boolean busy, Radio radio, String status) {
            permissionGranted = granted; grantBusy = busy;
            this.radio = radio; permissionStatus = status;
        }
    }
    interface Listener { void onState(State state); }

    private final Activity host;
    private final Listener listener;
    private boolean active, closed, grantBusy, androidPromptPending;
    private long requestEpoch;
    private String notice = "";

    BluetoothMouseSettingsActions(Activity host, Listener listener) {
        this.host = host; this.listener = listener;
    }

    private boolean current() { return active && !closed && !host.isFinishing() && !host.isDestroyed(); }

    void setActive(boolean value) {
        if (closed || active == value) return;
        requestEpoch++;
        active = value; grantBusy = false; androidPromptPending = false; notice = "";
        if (active) refresh();
    }

    void refresh() {
        if (!current()) return;
        boolean granted = BluetoothMouseController.permissions(host);
        if (granted) notice = "";
        String status = granted
                ? "Nearby-device access is allowed. Pair and connect from the Bluetooth Input page."
                : grantBusy ? "Requesting nearby-device access…"
                : !notice.isEmpty() ? notice
                : "Allow nearby-device access to view paired devices and use Bluetooth Input.";
        Radio radio = Radio.UNKNOWN;
        if (granted) {
            try {
                BluetoothManager manager = host.getSystemService(BluetoothManager.class);
                BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
                radio = adapter == null ? Radio.UNAVAILABLE : adapter.isEnabled() ? Radio.ON : Radio.OFF;
            } catch (SecurityException denied) {
                status = "Bluetooth access was denied. Recheck nearby-device access before trying again.";
            } catch (RuntimeException unavailable) { /* Unknown is not proof that the radio is off. */ }
        }
        if (listener != null) listener.onState(new State(granted, grantBusy, radio, status));
    }

    void allowNearby() {
        if (!current() || grantBusy || androidPromptPending || BluetoothMouseController.permissions(host)) return;
        PrivilegeBridge bridge = PrivilegeBridge.get(host);
        if (!bridge.isConnected()) { requestNearbyFromAndroid(); return; }
        final long ticket = ++requestEpoch;
        grantBusy = true; notice = ""; refresh();
        if (ticket != requestEpoch || !current()) return;
        // The typed bridge owns its bounded deadline, helper identity/mode and single-job admission.
        try {
            bridge.grantToolkitBluetoothPermissions(result -> {
                if (ticket != requestEpoch || !current()) return;
                requestEpoch++; grantBusy = false;
                if (!BluetoothMouseController.permissions(host)) notice =
                        "Nearby-device access was not confirmed. Use the Android permission prompt, or check your selected helper.";
                refresh();
                BluetoothMouseController.refreshVisibleSettings();
            });
        } catch (RuntimeException uncertain) {
            if (ticket != requestEpoch || !current()) return;
            grantBusy = false;
            notice = "Nearby-device access was not confirmed. Check access before trying again.";
            refresh(); // An uncertain mutation is never retried or followed by an automatic prompt.
        }
    }

    void requestNearbyFromAndroid() {
        if (!current() || grantBusy || androidPromptPending || Build.VERSION.SDK_INT < 31
                || BluetoothMouseController.permissions(host)) return;
        androidPromptPending = true; notice = "";
        try {
            host.requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                    Manifest.permission.BLUETOOTH_ADVERTISE}, NEARBY_REQUEST);
        } catch (RuntimeException unavailable) {
            androidPromptPending = false;
            notice = "The Android permission prompt is unavailable. Check Nearby devices in Android app settings.";
            refresh();
        }
    }

    void requestBluetoothEnabled() {
        if (!current() || grantBusy) return;
        if (!BluetoothMouseController.permissions(host)) { refresh(); return; }
        try { host.startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); }
        catch (SecurityException denied) {
            if (listener != null && current()) listener.onState(new State(
                    BluetoothMouseController.permissions(host), false, Radio.UNKNOWN,
                    "Allow nearby-device access, then try again."));
        } catch (RuntimeException unavailable) {
            // No silent root toggle: this action remains an Android-owned confirmation.
            if (listener != null && current()) listener.onState(new State(
                    BluetoothMouseController.permissions(host), false, Radio.UNKNOWN,
                    "Open Android Bluetooth settings to turn Bluetooth on."));
        }
    }

    void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request != NEARBY_REQUEST || !current()) return;
        androidPromptPending = false;
        refresh(); // Read actual permission state, never infer success from the callback arrays.
        BluetoothMouseController.refreshVisibleSettings();
    }

    void close() {
        requestEpoch++; active = false; closed = true;
        grantBusy = false; androidPromptPending = false; notice = "";
    }
}
