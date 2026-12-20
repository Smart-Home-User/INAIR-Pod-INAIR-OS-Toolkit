package app.inairos.toolkit;

import android.content.ComponentName;
import android.content.Context;
import java.util.Arrays;

final class Bundle1002Checks {
    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }

    static void heldTile(Context context) {
        var controller = new BluetoothMouseController(context, new BluetoothMouseController.Host() {
            public void changed() {}
            public void settings(boolean guide) { throw new AssertionError("Unexpected settings"); }
            public boolean prepareConnection() { throw new AssertionError("Unexpected connection"); }
        });
        try {
            var picker = BluetoothMouseController.class.getDeclaredField("picker");
            var modes = BluetoothMouseController.class.getDeclaredField("modeMenu");
            picker.setAccessible(true);
            modes.setAccessible(true);
            picker.setBoolean(controller,true);
            modes.setBoolean(controller,true);
            int[] shown = controller.shownModes();
            int last = shown.length - 1;
            int active = controller.inputMode();
            var action = BluetoothMouseController.class.getDeclaredMethod("modeMenuAction",int.class);
            action.setAccessible(true);
            action.invoke(controller,BluetoothMouseLayout.ROW_MENU_BASE+last);
            check(BluetoothInputMode.label(shown[last]).equals(controller.uiState().menuTitle),
                    "Holding a mode tile opens its own menu");
            check(controller.inputMode() == active, "Hold keeps the active input mode");
            action.invoke(controller,BluetoothMouseLayout.PICKER_BACK);
            check(controller.uiState().menuTitle.isEmpty() && controller.pickerOpen(), "Back returns to mode tiles");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            controller.close();
        }
    }

    static void run(Context context) {
        String label = "Switch to multi-window layout first if an app is fullscreen";
        for (String query : new String[]{"go to desktop first", "multi-window layout", "fullscreen"}) {
            check(SettingsSearch.search(query).stream().anyMatch(e -> e.title().equals(label))
                    && AllSettingsCatalog.DESCRIPTIONS.containsKey(label), "Automation label and legacy search");
        }
        home();
        for (int row = 0; row < 6; row++) {
            int count = BluetoothMouseLayout.modeGridRows(6);
            float[] tile = BluetoothMouseLayout.modeTile(row, 6);
            int tap = BluetoothMouseLayout.actionAt(false, true, count, (tile[0]+tile[2])/2, (tile[1]+tile[3])/2);
            check(BluetoothMouseLayout.holdableRow(tap, count)
                    && BluetoothMouseLayout.deliverable(BluetoothMouseLayout.ROW_MENU_BASE + row, true, count),
                    "Hold all six tiles");
        }
        check(!BluetoothMouseLayout.holdableRow(BluetoothMouseLayout.ROW_BASE + 5, 5), "Five device rows");
        int[] before = BluetoothMouseSettings.order(context);
        boolean[] hidden = BluetoothMouseSettings.hidden(context);
        try {
            BluetoothMouseSettings.resetOrder(context);
            BluetoothMouseSettings.showAll(context);
            apply(context, 5, "Move earlier");
            check(BluetoothMouseSettings.order(context)[4] == 5, "Moved sixth tile");
            apply(context, 5, "Hide mode");
            check(BluetoothMouseSettings.hidden(context)[5], "Hidden tile");
            apply(context, 4, "Move earlier");
            check(BluetoothMouseSettings.order(context)[3] == 4, "Moved past hidden tile");
            apply(context, 0, "Hide after switching");
            check(BluetoothInputMode.shown(BluetoothMouseSettings.order(context), BluetoothMouseSettings.hidden(context), 0)[0] == 0,
                    "Hidden active mode remains available");
            apply(context, 0, "Show mode");
            apply(context, 0, "Show all modes");
            check(BluetoothMouseSettings.allShown(context), "Show all modes");
            var stale = menu(context, 0);
            BluetoothMouseSettings.setShown(context, 1, false);
            stale.apply(context, Arrays.asList(stale.labels()).indexOf("Move later"), 0);
            check(BluetoothMouseSettings.order(context)[0] == 0, "Stale tile action ignored");
            for (int i=1; i<6; i++) BluetoothMouseSettings.setShown(context,i,false);
            check(!Arrays.asList(menu(context,0).labels()).contains("Hide after switching"), "Last visible mode kept");
        } finally {
            BluetoothMouseSettings.setOrder(context, before);
            BluetoothMouseSettings.showAll(context);
            for (int i=0; i<hidden.length; i++) if (hidden[i]) BluetoothMouseSettings.setShown(context,i,false);
        }
    }

    private static BluetoothModeTileMenu menu(Context c, int mode) {
        return new BluetoothModeTileMenu(mode,0,BluetoothMouseSettings.order(c),BluetoothMouseSettings.hidden(c));
    }

    private static void apply(Context c, int mode, String choice) {
        var menu = menu(c,mode);
        int index = Arrays.asList(menu.labels()).indexOf(choice);
        check(index >= 0, choice);
        menu.apply(c,index,0);
    }

    private static void home() {
        var app = new NativePopupSession.Surface(12,"virtual_display_second",5,1440,1080,2);
        var home = new NativePopupSession.Surface(14,"vitual_display_launcher",5,2304,1296,1);
        var host = new NativePopupSession.Surface(15,"vitual_display_system_window",5,1920,1080,2);
        var out = new NativePopupSession.Surface(2,"HDMI",2,1920,1080,2);
        var owner = new NativePopupSession(new NativePopupSession.Snapshot(host,out,app,12,true,true,true));
        var parked = new NativePopupSession.Binding(home,null);
        var task = new NativePopupTask.Identity(new Object(),14,7,new ComponentName("com.android.inairlauncher3","Home"),new int[]{7});
        var observed = new NativePopupTask.Observation(task,NativePopupTask.ReadStatus.READY);
        var focus = new NativePopupSession.Snapshot(host,out,home,14,true,true,false);
        var bound = owner.confirmedHome(focus,parked,observed,true);
        check(bound != null && !owner.hasTaskIdentity(), "Confirmed stock Home after promotion");
        check(owner.confirmedHome(focus,parked,observed,false) == null, "System Home required");
        check(owner.confirmedHome(new NativePopupSession.Snapshot(host,out,home,15,true,true,false),parked,observed,true) == null,
                "Popup focus cannot verify Home");
        check(owner.confirmedHome(new NativePopupSession.Snapshot(host,out,home,14,true,false,false),parked,observed,true) == null,
                "Keyguard prevents Home handoff");
        var foreign = new NativePopupTask.Identity(new Object(),14,7,new ComponentName("example.other","Home"),new int[]{7});
        check(owner.confirmedHome(focus,parked,new NativePopupTask.Observation(foreign,NativePopupTask.ReadStatus.READY),true) == null,
                "Foreign Home task denied");
        var reused = new NativePopupTask.Identity(new Object(),14,7,new ComponentName("com.android.inairlauncher3","Home"),new int[]{7});
        check(owner.confirmedHome(focus,bound,new NativePopupTask.Observation(reused,NativePopupTask.ReadStatus.READY),true) == null,
                "Replaced pinned task denied");
        check(!owner.transfer(focus,bound,new NativePopupTask.Observation(reused,NativePopupTask.ReadStatus.READY)),
                "Replaced Home between observations cannot commit");
        check(owner.transfer(focus,bound,observed) && owner.hasTaskIdentity(), "Transfer binds the confirmed task");
    }
}
