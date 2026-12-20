package app.inairos.toolkit;

import android.app.Instrumentation;

/**
 * On 962 the Pod delivered the mode name's
 * tap (action 15) and the app's tap check refused it. Every target the Pod screen can hit on the Bluetooth Input page,
 * in every state, must pass the app's check; actions it can't send must not.
 */
final class ModeTap963Fixture {
    private int checks;

    private ModeTap963Fixture() {}

    static int run(Instrumentation inst) {
        ModeTap963Fixture fixture = new ModeTap963Fixture();
        fixture.modeName();
        fixture.everyTarget();
        fixture.refused();
        return fixture.checks;
    }

    private void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }

    /** Tap the mode name on the trackpad screen, then each row in the mode list. */
    private void modeName() {
        float[] r = BluetoothMouseLayout.modeRect();
        float x = (r[0] + r[2]) / 2f, y = (r[1] + r[3]) / 2f;
        int action = BluetoothMouseLayout.actionAt(true, false, 0, x, y);
        check(action == BluetoothMouseLayout.MODE, "The Pod screen reports the mode name as MODE, got " + action);
        check(PrivilegeBridge.podBluetoothActionAccepted(action, false, 0), "The app accepts a tap on the mode name");
        for (int i = 0; i < BluetoothInputMode.COUNT; i++) {
            check(PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.ROW_BASE + i, true, BluetoothInputMode.COUNT),
                    "The app accepts a tap on mode " + i + " in the mode list");
        }
        check(PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.PICKER_BACK, true, BluetoothInputMode.COUNT),
                "The app accepts Back in the mode list");
    }

    /** Every point of the 416 x 416 screen, in every state the page can be in. */
    private void everyTarget() {
        boolean[] flags = {false, true};
        int distinct = 0;
        for (boolean pad : flags) for (boolean picker : flags) for (int rows = 0; rows <= BluetoothMouseLayout.MAX_ROWS; rows++) {
            java.util.Set<Integer> seen = new java.util.HashSet<>();
            for (int y = 0; y < 416; y += 2) for (int x = 0; x < 416; x += 2) {
                int action = BluetoothMouseLayout.actionAt(pad, picker, rows, x + .5f, y + .5f);
                if (action == 0 || !seen.add(action)) continue;
                check(PrivilegeBridge.podBluetoothActionAccepted(action, picker, rows),
                        "The app refuses action " + action + " the Pod can send (pad=" + pad + ", list=" + picker
                                + ", rows=" + rows + ")");
                distinct++;
            }
            if (picker) for (int i = 0; i < rows; i++) {
                // Holding a device row sends ROW_MENU_BASE + row.
                check(PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.ROW_MENU_BASE + i, true, rows),
                        "The app accepts holding row " + i + " of " + rows);
            }
        }
        check(distinct >= 60, "The scan found the page's targets (" + distinct + ")");
    }

    /** Actions the Pod can't send for the page as the app last described it stay refused. */
    private void refused() {
        int[] never = {0, -1, 16, 50, 99, 199, 1000, BluetoothMouseLayout.ROW_MENU_BASE + BluetoothMouseLayout.MAX_ROWS};
        for (int action : never) {
            check(!PrivilegeBridge.podBluetoothActionAccepted(action, true, BluetoothMouseLayout.MAX_ROWS),
                    "The app refuses action " + action);
        }
        check(!PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.ROW_BASE, false, 3),
                "A row tap needs an open list");
        check(!PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.ROW_BASE + 2, true, 2),
                "A row tap past the list's rows is refused");
        check(!PrivilegeBridge.podBluetoothActionAccepted(BluetoothMouseLayout.ROW_MENU_BASE, false, 3),
                "Holding a row needs an open list");
    }
}
