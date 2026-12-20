package app.inairos.toolkit;

import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Bluetooth Input's three services (HID, Battery, Device Information), built the same way wherever they are
 * registered: by Toolkit itself, and by the helper while Toolkit is gone (BluetoothInputStandby). Identical layouts take
 * identical attribute handles, so a linked host that reads the Pod's services finds exactly what it stored.
 */
final class BluetoothMouseServices {
    /** One set of the services, with each characteristic's and descriptor's attribute. */
    static final class Layout {
        final List<BluetoothGattService> services = new ArrayList<>();
        final Map<BluetoothGattCharacteristic, BluetoothMouseAttributes.Attribute> characteristics = new IdentityHashMap<>();
        final Map<BluetoothGattDescriptor, BluetoothMouseAttributes.Attribute> descriptors = new IdentityHashMap<>();
        BluetoothGattCharacteristic controlPoint, protocolMode, report, boot, keyReport, mediaReport;
        BluetoothGattDescriptor inputCcc, bootCcc, keyCcc, mediaCcc;
    }

    private BluetoothMouseServices() {}

    /** {@code keys}: the keyboard and consumer reports, appended after the mouse's own characteristics. */
    static Layout build(boolean keys) {
        Layout l = new Layout();
        int read = BluetoothGattCharacteristic.PROPERTY_READ, notify = BluetoothGattCharacteristic.PROPERTY_NOTIFY;
        int write = BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE;
        int er = BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED, ew = BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED;
        int cccd = BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED | BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED;
        BluetoothGattService hid = new BluetoothGattService(uuid(BluetoothMouseAttributes.HID_SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY);
        hid.addCharacteristic(characteristic(l, BluetoothMouseAttributes.Attribute.REPORT_MAP, read, er));
        hid.addCharacteristic(characteristic(l, BluetoothMouseAttributes.Attribute.HID_INFORMATION, read, er));
        l.controlPoint = characteristic(l, BluetoothMouseAttributes.Attribute.CONTROL_POINT, write, ew);
        l.protocolMode = characteristic(l, BluetoothMouseAttributes.Attribute.PROTOCOL_MODE, read | write, er | ew);
        hid.addCharacteristic(l.controlPoint); hid.addCharacteristic(l.protocolMode);
        l.report = characteristic(l, BluetoothMouseAttributes.Attribute.INPUT_REPORT, read | notify, er);
        descriptor(l, l.report, BluetoothMouseAttributes.Attribute.REPORT_REFERENCE, BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED);
        l.inputCcc = descriptor(l, l.report, BluetoothMouseAttributes.Attribute.INPUT_CCCD, cccd);
        hid.addCharacteristic(l.report);
        l.boot = characteristic(l, BluetoothMouseAttributes.Attribute.BOOT_INPUT, read | notify, er);
        l.bootCcc = descriptor(l, l.boot, BluetoothMouseAttributes.Attribute.BOOT_CCCD, cccd);
        hid.addCharacteristic(l.boot);
        if (keys) {
            // Appended after the mouse's own characteristics, so the mouse report keeps its place in the service.
            l.keyReport = characteristic(l, BluetoothMouseAttributes.Attribute.KEY_REPORT, read | notify, er);
            descriptor(l, l.keyReport, BluetoothMouseAttributes.Attribute.KEY_REFERENCE, BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED);
            l.keyCcc = descriptor(l, l.keyReport, BluetoothMouseAttributes.Attribute.KEY_CCCD, cccd);
            hid.addCharacteristic(l.keyReport);
            l.mediaReport = characteristic(l, BluetoothMouseAttributes.Attribute.MEDIA_REPORT, read | notify, er);
            descriptor(l, l.mediaReport, BluetoothMouseAttributes.Attribute.MEDIA_REFERENCE, BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED);
            l.mediaCcc = descriptor(l, l.mediaReport, BluetoothMouseAttributes.Attribute.MEDIA_CCCD, cccd);
            hid.addCharacteristic(l.mediaReport);
        }
        l.services.add(hid);
        BluetoothGattService battery = new BluetoothGattService(uuid(BluetoothMouseAttributes.BATTERY_SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY);
        battery.addCharacteristic(characteristic(l, BluetoothMouseAttributes.Attribute.BATTERY_LEVEL, read, er));
        l.services.add(battery);
        BluetoothGattService information = new BluetoothGattService(uuid(BluetoothMouseAttributes.DEVICE_INFO_SERVICE), BluetoothGattService.SERVICE_TYPE_PRIMARY);
        information.addCharacteristic(characteristic(l, BluetoothMouseAttributes.Attribute.PNP_ID, read, er));
        l.services.add(information);
        return l;
    }

    private static BluetoothGattCharacteristic characteristic(Layout l, BluetoothMouseAttributes.Attribute a, int properties, int permissions) {
        BluetoothGattCharacteristic value = new BluetoothGattCharacteristic(uuid(a.characteristicUuid), properties, permissions);
        l.characteristics.put(value, a);
        return value;
    }

    private static BluetoothGattDescriptor descriptor(Layout l, BluetoothGattCharacteristic c, BluetoothMouseAttributes.Attribute a, int permissions) {
        BluetoothGattDescriptor value = new BluetoothGattDescriptor(uuid(a.descriptorUuid), permissions);
        if (!c.addDescriptor(value)) throw new IllegalStateException("Descriptor rejected");
        l.descriptors.put(value, a);
        return value;
    }

    static UUID uuid(int shortId) {
        return UUID.fromString(String.format(Locale.ROOT, "0000%04x-0000-1000-8000-00805f9b34fb", shortId));
    }
}
