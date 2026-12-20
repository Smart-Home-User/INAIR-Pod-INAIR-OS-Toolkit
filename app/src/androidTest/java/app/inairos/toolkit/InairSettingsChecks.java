package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.DialogInterface;
import android.content.Intent;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** The emulator injects settings and records command arguments without calling Pod services. */
final class InairSettingsChecks {
    static void run(Instrumentation instrumentation) throws Throwable {
        try {
            IPrivilegedService.class.getMethod("readInairSettings");
        } catch (NoSuchMethodException previousBuild) {
            throw new AssertionError("Protected INAIR settings read missing", previousBuild);
        }
        try { Class.forName("app.inairos.toolkit.InairArBackground"); }
        catch (ClassNotFoundException previous) { throw new AssertionError("AR Space background override is missing", previous); }
        verifyWrites();
        verifyBackground();
        Class<?> snapshotType;
        try {
            snapshotType = Class.forName("app.inairos.toolkit.InairSettings$Snapshot");
        } catch (ClassNotFoundException previousBuild) {
            throw new AssertionError("INAIR settings card missing", previousBuild);
        }
        Method card = SettingsHubActivity.class.getDeclaredMethod("inairSettingsCard", snapshotType,
                boolean.class);
        card.setAccessible(true);
        SettingsHubActivity activity = (SettingsHubActivity) instrumentation.startActivitySync(
                new Intent(instrumentation.getTargetContext(), SettingsHubActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Intent> launch = new AtomicReference<>();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!Settings.ACTION_SOUND_SETTINGS.equals(intent.getAction())) return null;
                launch.set(intent);
                return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        instrumentation.addMonitor(monitor);
        instrumentation.runOnMainSync(() -> {
            try {
                View fanless = (View) card.invoke(activity,
                        new InairSettings.Snapshot(3, true, true, false, false, -1), false);
                View withFan = (View) card.invoke(activity,
                        new InairSettings.Snapshot(3, true, true, false, true, 1, 1), true);
                View arOff = (View) card.invoke(activity,
                        new InairSettings.Snapshot(3, true, false, false, true, 1, 1), true);
                View onlyFan = (View) card.invoke(activity,
                        new InairSettings.Snapshot(0, true, false, false, true, 0), true);
                View sixDof = (View) card.invoke(activity,
                        new InairSettings.Snapshot(6, false, true, true, false, -1), true);
                View noHelper = (View) card.invoke(activity, null, false);
                check(label(fanless, InairSettings.TITLE) != null, "Card heading");
                check(label(fanless, "Fan mode") == null, "Fanless Pod has a fan control");
                check(label(withFan, "Fan mode") != null && label(withFan, "Silent") != null,
                        "Fan mode or its selection is missing");
                Switch ar = (Switch) label(fanless, "AR Space");
                Switch edge = (Switch) label(fanless, "Edge Fade Effect");
                check(ar.isChecked() && !edge.isChecked() && !ar.isEnabled() && !edge.isEnabled(),
                        "Read-only device settings should show their current values");
                check(label(withFan, "AR Space").isEnabled(), "Connected helper should allow editing");
                check(label(withFan, "Keep background visible") instanceof android.widget.CheckBox background
                        && background.isChecked()
                        && ((android.widget.LinearLayout.LayoutParams) background.getLayoutParams()).getMarginStart()
                                > ((android.widget.LinearLayout.LayoutParams) label(withFan, "AR Space").getLayoutParams())
                                        .getMarginStart()
                        && label(arOff, "Keep background visible") == null,
                        "Background choice is checked by default and only shown while AR Space is on");
                check(label(onlyFan, "AR Space") == null && label(onlyFan, "Edge Fade Effect") == null
                        && label(onlyFan, "Fan mode") != null, "0DoF should leave only the supported fan control");
                check(label(sixDof, "Edge Fade Effect").isEnabled(), "6DoF uses its own tracking controls");
                check(label(noHelper, "Connect Shizuku or Root to load INAIR settings.") != null,
                        "A missing helper must be identified without claiming unsupported firmware");
                verifyEdgeFadeDialog(activity, launch);
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        try {
            instrumentation.waitForIdleSync();
            if (failure.get() != null) throw failure.get();
            check(launch.get() != null && "com.android.settings".equals(launch.get().getPackage()),
                    "Confirmation opens only the stock Display & Sound settings");
        } finally {
            instrumentation.removeMonitor(monitor);
            instrumentation.runOnMainSync(activity::finish);
        }
        check(InairSettings.supported("Pod", "DP2_v3.10") && !InairSettings.supported("Other", "DP2_v3.10"),
                "Firmware gate");
        verifySnapshot();
    }

    private static void verifyEdgeFadeDialog(SettingsHubActivity activity, AtomicReference<Intent> launch)
            throws ReflectiveOperationException {
        Method create = SettingsHubActivity.class.getDeclaredMethod("inairEdgeFadeSettingsDialog", boolean.class);
        create.setAccessible(true);
        AlertDialog enable = (AlertDialog) create.invoke(activity, true);
        enable.show();
        check(label(enable.getWindow().getDecorView(),
                "Turn Field of View Boundary off to enable Edge Fade Effect.") != null,
                "Explain which stock setting enables the effect");
        enable.getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        enable.dismiss();
        check(launch.get() == null, "No Settings launch before confirmation");
        AlertDialog disable = (AlertDialog) create.invoke(activity, false);
        disable.show();
        check(label(disable.getWindow().getDecorView(),
                "Turn Field of View Boundary on to disable Edge Fade Effect.") != null,
                "Explain which stock setting disables the effect");
        disable.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    }

    private static void verifySnapshot() {
        Device device = new Device();
        device.values.put("global:" + InairSettings.DOF, "3");
        device.values.put("global:" + InairSettings.XR_SUPPORTED, "1");
        device.values.put("global:" + InairSettings.AR, "1");
        device.values.put("system:" + InairSettings.EDGE, "0");
        device.values.put("global:" + InairSettings.FAN_AVAILABLE, "0");
        InairSettings.Snapshot three = InairSettingsCommand.snapshot(device);
        check(three.equals(new InairSettings.Snapshot(3, true, true, false, false, -1, 1))
                && three.equals(InairSettings.fromWire(three.toWire())) && device.mutations == 0,
                "Protected 3DoF settings, exact fan flag and typed read only");
        device.values.put("global:" + InairSettings.DOF, "6");
        device.values.put("system:" + InairSettings.AR_6DOF, "0");
        device.values.put("system:" + InairSettings.EDGE_6DOF, "1");
        check(InairSettingsCommand.snapshot(device).equals(
                new InairSettings.Snapshot(6, true, false, true, false, -1, 1)), "6DoF uses its own keys");
        device.values.put("global:" + InairSettings.DOF, "0");
        device.values.put("global:" + InairSettings.FAN_AVAILABLE, "1");
        device.values.put("global:" + InairSettings.FAN, "1");
        check(InairSettingsCommand.snapshot(device).equals(
                new InairSettings.Snapshot(0, true, false, false, true, 1, 1)), "Fan state without tracking");
        device.failReadKey = InairSettings.FAN_AVAILABLE;
        check(InairSettingsCommand.snapshot(device) == null, "Failed read is not a fanless result");
    }

    private static void verifyWrites() {
        Device device = new Device();
        device.values.put("global:" + InairSettings.DOF, "3");
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 1, 6, false, device)
                == InairSettingsCommand.CHANGED && device.mutations == 0, "Reject stale DoF");
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 1, 0, false, device)
                == InairSettingsCommand.UNAVAILABLE && device.mutations == 0, "Reject inactive tracking");
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 1, 3, false, device)
                == InairSettingsCommand.APPLIED, "Apply AR Space");
        check("1".equals(device.value("global", InairSettings.AR))
                && "1".equals(device.value("system", InairSettings.AR_ACTIVE)), "AR Space preference and mirror");
        device.values.put("global:" + InairSettings.DOF, "6");
        int beforeEdge = device.mutations;
        device.denyMask = true;
        check(InairSettingsCommand.apply(InairSettings.EDGE_FADE, 1, 6, false, device)
                == InairSettingsCommand.OPEN_EDGE_FADE_SETTINGS && device.mutations == beforeEdge,
                "Shell Edge Fade must use INAIR Settings without partially saving");
        device.denyMask = false;
        check(InairSettingsCommand.apply(InairSettings.EDGE_FADE, 1, 6, false, device)
                == InairSettingsCommand.APPLIED && "1".equals(device.mask), "Apply directly when shell can verify the mask");
        check(InairSettingsCommand.apply(InairSettings.EDGE_FADE, 1, 6, true, device)
                == InairSettingsCommand.APPLIED, "Apply 6DoF Edge Fade through root");
        check("1".equals(device.value("system", InairSettings.EDGE_6DOF))
                && "1".equals(device.value("global", InairSettings.EDGE_ACTIVE))
                && "null".equals(device.value("system", InairSettings.EDGE))
                && "1".equals(device.mask), "6DoF key and renderer property");
        device.expireOnMask = true;
        check(InairSettingsCommand.apply(InairSettings.EDGE_FADE, 0, 6, true, device)
                == InairSettingsCommand.UNCONFIRMED && "1".equals(device.mask)
                && "1".equals(device.value("system", InairSettings.EDGE_6DOF))
                && "1".equals(device.value("global", InairSettings.EDGE_ACTIVE)),
                "Restore prior preferences when the forward deadline expires at the mask write");
        device.forwardExpired = false;
        device.expireOnMask = false;
        device.switchModeOnEdgeWrite = true;
        check(InairSettingsCommand.apply(InairSettings.EDGE_FADE, 0, 6, true, device)
                == InairSettingsCommand.CHANGED && "3".equals(device.value("global", InairSettings.DOF))
                && "1".equals(device.mask)
                && "1".equals(device.value("system", InairSettings.EDGE_6DOF))
                && "1".equals(device.value("global", InairSettings.EDGE_ACTIVE)),
                "Do not leave a mask or preference change after a tracking mode switch");
        device.switchModeOnEdgeWrite = false;
        device.values.put("global:" + InairSettings.DOF, "6");
        check(InairSettingsCommand.apply(InairSettings.EDGE_FADE, 0, 6, true, device)
                == InairSettingsCommand.APPLIED && "2".equals(device.mask), "Root edge mask");
        device.failKey = InairSettings.AR_ACTIVE;
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 0, 6, false, device)
                == InairSettingsCommand.UNCONFIRMED
                && "null".equals(device.value("system", InairSettings.AR_6DOF)),
                "An interrupted mirror write should restore the former missing preference");
        int before = device.mutations;
        check(InairSettingsCommand.apply(InairSettings.FAN_MODE, 2, 0, false, device)
                == InairSettingsCommand.UNAVAILABLE && device.mutations == before,
                "Missing fan flag permits no writes or broadcasts");
        device.values.put("global:" + InairSettings.FAN_AVAILABLE, "1");
        check(InairSettingsCommand.apply(InairSettings.FAN_MODE, 3, 0, false, device)
                == InairSettingsCommand.UNAVAILABLE && device.mutations == before, "Invalid fan mode");
        for (int mode = 0; mode < 3; mode++) {
            String value = Integer.toString(mode);
            check(InairSettingsCommand.apply(InairSettings.FAN_MODE, mode, 0, false, device)
                    == InairSettingsCommand.FAN_MODE_SAVED && value.equals(device.value("global", InairSettings.FAN))
                    && device.broadcast.equals(List.of("/system/bin/am", "broadcast", "--user", "0",
                            "-p", "android", "-a", "com.duoping.system.fans.ACTION_SET_FANS_PARAMS",
                            "--es", "com.duoping.system.fans.EXTRA_TYPE", "mode",
                            "--eia", "com.duoping.system.fans.EXTRA_PARAMS", value)), "Stock fan mode " + mode);
        }
        check(device.fanRequests == 3, "One command per accepted fan action");
        device.rejectBroadcast = true;
        check(InairSettingsCommand.apply(InairSettings.FAN_MODE, 1, 0, false, device)
                == InairSettingsCommand.UNCONFIRMED && "2".equals(device.value("global", InairSettings.FAN))
                && device.fanRequests == 4, "Restore the saved choice when fan dispatch fails without replay");
    }

    private static void verifyBackground() {
        Device device = new Device();
        device.values.put("global:" + InairSettings.DOF, "3");
        device.values.put("system:" + InairSettings.AUTO_IMMERSION, "1");
        device.values.put("system:" + InairSettings.IMMERSION_LEVEL, "48.5");
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 1, 3, false, device) == InairSettingsCommand.APPLIED
                && "0".equals(device.value("system", InairSettings.AUTO_IMMERSION))
                && "255".equals(device.value("system", InairSettings.IMMERSION_LEVEL))
                && InairArBackground.state(device) == 2, "AR Space applies the default background preference");
        device.values.put("system:" + InairSettings.IMMERSION_LEVEL, "255.0");
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 0, 3, false, device) == InairSettingsCommand.APPLIED
                && "1".equals(device.value("system", InairSettings.AUTO_IMMERSION))
                && "48.5".equals(device.value("system", InairSettings.IMMERSION_LEVEL))
                && InairArBackground.state(device) == 1, "AR Space off restores immersion and keeps the user's default");
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 1, 3, false, device) == InairSettingsCommand.APPLIED
                && InairSettingsCommand.apply(InairSettings.AR_BACKGROUND, 0, 3, false, device) == InairSettingsCommand.APPLIED
                && "1".equals(device.value("global", InairSettings.AR))
                && "1".equals(device.value("system", InairSettings.AUTO_IMMERSION))
                && "48.5".equals(device.value("system", InairSettings.IMMERSION_LEVEL)),
                "Switching off the hold restores immersion while AR Space remains enabled");
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 0, 3, false, device) == InairSettingsCommand.APPLIED
                && InairSettingsCommand.apply(InairSettings.AR_SPACE, 1, 3, false, device) == InairSettingsCommand.APPLIED
                && "48.5".equals(device.value("system", InairSettings.IMMERSION_LEVEL))
                && InairArBackground.state(device) == 0, "A saved opt-out survives an AR Space cycle");
        device.failKey = InairSettings.IMMERSION_LEVEL;
        check(InairSettingsCommand.apply(InairSettings.AR_BACKGROUND, 1, 3, false, device) == InairSettingsCommand.UNCONFIRMED
                && "1".equals(device.value("system", InairSettings.AUTO_IMMERSION))
                && "null".equals(device.value("global", InairSettings.IMMERSION_RESTORE)),
                "A failed level write restores Auto Immersion and clears the completed recovery marker");
        device.failKey = null;
        device.values.put("global:" + InairSettings.AR, "0");
        device.values.put("system:" + InairSettings.AR_ACTIVE, "0");
        device.switchModeOnArWrite = true;
        check(InairSettingsCommand.apply(InairSettings.AR_SPACE, 1, 3, false, device) == InairSettingsCommand.CHANGED
                && "0".equals(device.value("global", InairSettings.AR))
                && "0".equals(device.value("system", InairSettings.AR_ACTIVE))
                && "null".equals(device.value("global", InairSettings.IMMERSION_RESTORE)),
                "A tracking change rolls back the AR flags before holding immersion");
    }

    private static TextView label(View root, String name) {
        if (root instanceof TextView text
                && name.equals(text.getText().toString().replace(LastWords.NO_BREAK, ' '))) return text;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = label(group.getChildAt(i), name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Device implements InairSettingsCommand.Runner {
        final Map<String, String> values = new HashMap<>();
        int mutations, fanRequests;
        String mask = "2";
        String failKey, failReadKey;
        boolean rejectBroadcast, expireOnMask, forwardExpired, switchModeOnEdgeWrite, switchModeOnArWrite, denyMask;
        List<String> broadcast;

        String value(String table, String key) { return values.getOrDefault(table + ":" + key, "null"); }

        @Override public String run(String... command) {
            return forwardExpired ? null : execute(command);
        }

        public InairSettingsCommand.Runner recovery() { return this::execute; }

        private String execute(String... command) {
            switch (command[0]) {
                case "/system/bin/am":
                    fanRequests++;
                    mutations++;
                    broadcast = Arrays.asList(command);
                    return rejectBroadcast ? null : "Broadcast completed: result=0";
                case "/system/bin/setprop":
                    if (denyMask) return null;
                    mutations++;
                    if (expireOnMask) {
                        forwardExpired = true;
                        return null;
                    }
                    mask = command[2];
                    return "";
                case "/system/bin/getprop":
                    return mask;
                case "/system/bin/settings":
                    if ("get".equals(command[3])) {
                        return command[5].equals(failReadKey) ? null : value(command[4], command[5]);
                    }
                    mutations++;
                    if (command[5].equals(failKey)) return null;
                    String key = command[4] + ":" + command[5];
                    if ("delete".equals(command[3])) values.remove(key);
                    else values.put(key, command[6]);
                    if (switchModeOnEdgeWrite && InairSettings.EDGE_ACTIVE.equals(command[5])) {
                        values.put("global:" + InairSettings.DOF, "3");
                    }
                    if (switchModeOnArWrite && InairSettings.AR_ACTIVE.equals(command[5])) {
                        values.put("global:" + InairSettings.DOF, "6");
                    }
                    return "";
                default: throw new AssertionError(command[0]);
            }
        }
    }
}
