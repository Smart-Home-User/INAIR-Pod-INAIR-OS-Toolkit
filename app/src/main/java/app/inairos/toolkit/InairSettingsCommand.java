package app.inairos.toolkit;

import java.util.ArrayList;
import java.util.List;

/** The stock INAIR Settings write paths, executed by the selected privileged helper. */
final class InairSettingsCommand {
    static final int APPLIED = 0;
    static final int UNAVAILABLE = 1;
    static final int CHANGED = 2;
    static final int UNCONFIRMED = 3;
    static final int FAN_MODE_SAVED = 4;
    static final int OPEN_EDGE_FADE_SETTINGS = 5;
    static final int BACKGROUND_UNCONFIRMED = 6;
    /** The caller's check failed just before the fan's first write: nothing was written. */
    static final int CANCELLED = 7;

    private static final String GLOBAL = "global";
    private static final String SYSTEM = "system";
    private static final String PROPERTY = "property";
    private static final String EDGE_MASK = "debug.sxr.gEnableOverlayMask";
    private static final String FANS = "com.duoping.system.fans.";
    private static final long TIMEOUT_MS = 1800;

    interface Runner {
        String run(String... command);
        default Runner recovery() { return this; }
    }

    private record Write(String table, String key, String value) {}
    private record Change(Write write, String before) {}

    static InairSettings.Snapshot snapshot() {
        return InairSettings.supported() ? snapshot(boundedRunner()) : null;
    }

    static InairSettings.Snapshot snapshot(Runner runner) {
        String dofValue = read(runner, GLOBAL, InairSettings.DOF);
        String xr = read(runner, GLOBAL, InairSettings.XR_SUPPORTED);
        String fan = read(runner, GLOBAL, InairSettings.FAN_AVAILABLE);
        if (dofValue == null || fan == null) return null;
        int dof = "null".equals(dofValue) ? 0 : Integer.parseInt(dofValue);
        boolean hasFan = "1".equals(fan);
        boolean ar = false;
        boolean edge = false;
        int fanMode = -1;
        if (InairSettings.trackingMode(dof)) {
            boolean six = dof == 6;
            String arValue = read(runner, six ? SYSTEM : GLOBAL, six ? InairSettings.AR_6DOF : InairSettings.AR);
            String edgeValue = read(runner, SYSTEM, six ? InairSettings.EDGE_6DOF : InairSettings.EDGE);
            if (arValue == null || edgeValue == null) return null;
            ar = "1".equals(arValue);
            edge = "1".equals(edgeValue);
            if (!dofValue.equals(read(runner, GLOBAL, InairSettings.DOF))) return null;
        }
        if (hasFan) {
            String mode = read(runner, GLOBAL, InairSettings.FAN);
            if (mode == null) return null;
            if ("null".equals(mode)) mode = "0";
            int value = Integer.parseInt(mode);
            if (InairSettings.valid(InairSettings.FAN_MODE, value)) fanMode = value;
        }
        return new InairSettings.Snapshot(dof, "1".equals(xr), ar, edge, hasFan, fanMode,
                InairArBackground.state(runner));
    }

    static int apply(int setting, int value, int expectedDof) {
        return apply(setting, value, expectedDof, null);
    }

    /** {@code wanted} (null: none): checked again after the fan mode's reads, just before its first write. */
    static int apply(int setting, int value, int expectedDof, java.util.function.BooleanSupplier wanted) {
        if (!InairSettings.supported()) return UNAVAILABLE;
        return apply(setting, value, expectedDof, android.os.Process.myUid() == 0, boundedRunner(), wanted);
    }

    private static Runner boundedRunner() {
        long deadline = android.os.SystemClock.elapsedRealtime() + 6500;
        return new Runner() {
            @Override public String run(String... command) {
                long timeLeft = deadline - android.os.SystemClock.elapsedRealtime();
                return timeLeft > 0 ? BoundedCommand.run(Math.min(TIMEOUT_MS, timeLeft), command) : null;
            }

            @Override public Runner recovery() { return boundedRunner(); }
        };
    }

    static Boolean fanAvailability() {
        String value = read(boundedRunner(), GLOBAL, InairSettings.FAN_AVAILABLE);
        return value == null ? null : "1".equals(value);
    }

    static FocusedFanAutomation.Driver fanDriver() {
        return new FocusedFanAutomation.Driver() {
            @Override public int savedMode() {
                if (!"1".equals(read(boundedRunner(), GLOBAL, InairSettings.FAN_AVAILABLE))) return -1;
                String mode = read(boundedRunner(), GLOBAL, InairSettings.FAN);
                if ("null".equals(mode)) return 0;
                if (mode == null) return -1;
                int value = Integer.parseInt(mode);
                return InairSettings.valid(InairSettings.FAN_MODE, value) ? value : -1;
            }

            @Override public int journal() {
                String token = read(boundedRunner(), GLOBAL, FocusedFanAutomation.JOURNAL);
                return "null".equals(token) ? 0 : token == null ? -1 : Integer.parseInt(token);
            }

            @Override public boolean journal(int token) {
                return write(boundedRunner(), GLOBAL, FocusedFanAutomation.JOURNAL,
                        token == 0 ? "null" : Integer.toString(token));
            }

            @Override public boolean apply(int mode) {
                return InairSettingsCommand.apply(InairSettings.FAN_MODE, mode, 0) == FAN_MODE_SAVED;
            }
        };
    }

    static int apply(int setting, int value, int expectedDof, boolean root, Runner runner) {
        return apply(setting, value, expectedDof, root, runner, null);
    }

    static int apply(int setting, int value, int expectedDof, boolean root, Runner runner,
            java.util.function.BooleanSupplier wanted) {
        if (!InairSettings.valid(setting, value)) return UNAVAILABLE;
        String requested = Integer.toString(value);
        if (setting == InairSettings.AR_BACKGROUND && value == 0)
            return InairArBackground.setPreference(runner, false, false) ? APPLIED : UNCONFIRMED;
        if (setting == InairSettings.RESTORE_IMMERSION)
            return InairArBackground.restore(runner) ? APPLIED : UNCONFIRMED;
        if (setting == InairSettings.FAN_MODE) {
            if (!"1".equals(read(runner, GLOBAL, InairSettings.FAN_AVAILABLE))) return UNAVAILABLE;
            String before = read(runner, GLOBAL, InairSettings.FAN);
            Write fan = new Write(GLOBAL, InairSettings.FAN, requested);
            if (before == null) return UNCONFIRMED;
            if (wanted != null && !wanted.getAsBoolean()) return CANCELLED;
            List<Change> attempted = before.equals(requested) ? List.of() : List.of(new Change(fan, before));
            if (!attempted.isEmpty() && !write(runner, GLOBAL, InairSettings.FAN, requested)) {
                restore(runner, attempted);
                return UNCONFIRMED;
            }
            String reply = runner.run("/system/bin/am", "broadcast", "--user", "0", "-p", "android",
                    "-a", FANS + "ACTION_SET_FANS_PARAMS", "--es", FANS + "EXTRA_TYPE", "mode",
                    "--eia", FANS + "EXTRA_PARAMS", requested);
            // An ordered broadcast result acknowledges submission, not a running fan or a particular speed.
            if (reply != null && reply.contains("Broadcast completed: result=0")) return FAN_MODE_SAVED;
            restore(runner, attempted);
            return UNCONFIRMED;
        }

        if (!InairSettings.trackingMode(expectedDof)) return UNAVAILABLE;
        String dof = read(runner, GLOBAL, InairSettings.DOF);
        if (dof == null) return UNAVAILABLE;
        if (!dof.equals(Integer.toString(expectedDof))) return CHANGED;
        boolean sixDof = expectedDof == 6;
        String arTable = sixDof ? SYSTEM : GLOBAL;
        String arKey = sixDof ? InairSettings.AR_6DOF : InairSettings.AR;
        if (setting == InairSettings.AR_BACKGROUND) {
            return InairArBackground.setPreference(runner, true, "1".equals(read(runner, arTable, arKey)))
                    ? APPLIED : UNCONFIRMED;
        }
        if (setting == InairSettings.AR_SPACE) {
            int result = applyWrites(runner, List.of(new Write(arTable, arKey, requested),
                    new Write(SYSTEM, InairSettings.AR_ACTIVE, requested)), dof, false);
            if (result != APPLIED) return result;
            return InairArBackground.arSpaceChanged(runner, value == 1) ? APPLIED : BACKGROUND_UNCONFIRMED;
        }
        Write preference = new Write(SYSTEM, sixDof ? InairSettings.EDGE_6DOF : InairSettings.EDGE, requested);
        Write active = new Write(GLOBAL, InairSettings.EDGE_ACTIVE, requested);
        Write mask = new Write(PROPERTY, EDGE_MASK, value == 1 ? "1" : "2");
        // With shell, verify the legacy mask first. If firmware blocks it, the preferences are untouched.
        return applyWrites(runner, root ? List.of(preference, active, mask) : List.of(mask, preference, active),
                dof, !root);
    }

    private static int applyWrites(Runner runner, List<Write> writes, String expectedDof, boolean maskFallback) {
        List<Change> changes = new ArrayList<>();
        for (Write write : writes) {
            String before = read(runner, write.table, write.key);
            if (before == null) return maskFallback && PROPERTY.equals(write.table) ? OPEN_EDGE_FADE_SETTINGS : UNCONFIRMED;
            if (!before.equals(write.value)) changes.add(new Change(write, before));
        }
        List<Change> attempted = new ArrayList<>();
        for (Change change : changes) {
            Write write = change.write;
            if (PROPERTY.equals(write.table)) {
                int tracking = verifyTracking(runner, expectedDof);
                if (tracking != APPLIED) {
                    restore(runner, attempted);
                    return tracking;
                }
            }
            String current = read(runner, write.table, write.key);
            if (write.value.equals(current)) continue;
            if (!change.before.equals(current)) {
                restore(runner, attempted);
                return maskFallback && PROPERTY.equals(write.table) ? OPEN_EDGE_FADE_SETTINGS : UNCONFIRMED;
            }
            attempted.add(change);
            if (!write(runner, write.table, write.key, write.value)) {
                restore(runner, attempted);
                return maskFallback && PROPERTY.equals(write.table) ? OPEN_EDGE_FADE_SETTINGS : UNCONFIRMED;
            }
        }
        int result = verifyTracking(runner, expectedDof);
        if (result == APPLIED && maskFallback && !writes.get(0).value.equals(read(runner, PROPERTY, EDGE_MASK)))
            result = UNCONFIRMED;
        if (result != APPLIED) restore(runner, attempted);
        return result;
    }

    private static int verifyTracking(Runner runner, String expected) {
        String current = read(runner, GLOBAL, InairSettings.DOF);
        if (current == null) return UNCONFIRMED;
        return current.equals(expected) ? APPLIED : CHANGED;
    }

    private static void restore(Runner runner, List<Change> changes) {
        Runner recovery = runner.recovery();
        for (int i = changes.size() - 1; i >= 0; i--) {
            Change change = changes.get(i);
            Write write = change.write;
            if (write.value.equals(read(recovery, write.table, write.key))) {
                write(recovery, write.table, write.key, change.before);
            }
        }
    }

    private static String read(Runner runner, String table, String key) {
        if (PROPERTY.equals(table)) {
            String reply = runner.run("/system/bin/getprop", EDGE_MASK);
            if (reply == null) return null;
            String value = reply.trim();
            return "1".equals(value) || "2".equals(value) ? value : null;
        }
        String reply = runner.run("/system/bin/settings", "--user", "0", "get", table, key);
        if (reply == null) return null;
        String value = reply.trim();
        return value.matches("-?[0-9]{1,9}|null") ? value : null;
    }

    private static boolean write(Runner runner, String table, String key, String value) {
        String reply;
        if (PROPERTY.equals(table)) {
            reply = runner.run("/system/bin/setprop", EDGE_MASK, value);
        } else if ("null".equals(value)) {
            reply = runner.run("/system/bin/settings", "--user", "0", "delete", table, key);
        } else {
            reply = runner.run("/system/bin/settings", "--user", "0", "put", table, key, value);
        }
        return reply != null && value.equals(read(runner, table, key));
    }

    private InairSettingsCommand() {}
}
