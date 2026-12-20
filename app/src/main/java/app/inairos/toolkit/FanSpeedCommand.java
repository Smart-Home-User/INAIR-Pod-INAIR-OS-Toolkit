package app.inairos.toolkit;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The helper's side of {@link FanSpeed} and {@link FanCurve}: reads INAIR's speed and point tables and Toolkit's keys,
 * follows {@link FanSpeed#plan} and {@link FanCurve#plan}, and reads the fan's live duty and rpm from INAIR's fan service. Shell commands only, each
 * bounded; callers hold the helper's INAIR settings lock.
 */
final class FanSpeedCommand {
    private FanSpeedCommand() {}

    static final int APPLIED = 0, UNCHANGED = 1, NOT_OURS = 2, UNAVAILABLE = 3, UNCONFIRMED = 4;

    private static final String FANS = "com.duoping.system.fans.";
    private static final String FAN_SERVICE = "android.duoping.fan.IFan/default";
    /** INAIR's fan service calls: getSpeed (rpm) and getGears (duty). */
    private static final int GET_SPEED = 3, GET_GEARS = 6;
    private static final long TIMEOUT_MS = 1800, SERVICE_TIMEOUT_MS = 2600;
    private static final Pattern REPLY = Pattern.compile("Parcel\\(\\s*([0-9a-f]{8})\\s+([0-9a-f]{8})");

    static InairSettingsCommand.Runner runner() {
        long deadline = android.os.SystemClock.elapsedRealtime() + 9000;
        return command -> {
            long left = deadline - android.os.SystemClock.elapsedRealtime();
            // INAIR's fan service measures the rpm for about 1.5 s before it answers.
            long limit = command.length > 0 && command[0].endsWith("/service") ? SERVICE_TIMEOUT_MS : TIMEOUT_MS;
            return left > 0 ? BoundedCommand.run(Math.min(limit, left), command) : null;
        };
    }

    /**
     * Makes INAIR's table match what Toolkit wants. {@code chosen}: a new speed the user picked (0 = INAIR's speeds),
     * or -1 to keep the saved choice.
     */
    static int reconcile(InairSettingsCommand.Runner runner, boolean hotFull, int chosen) {
        return reconcile(runner, hotFull, chosen, null);
    }

    /**
     * The same, where {@code curve} (when not null) is a curve the user picked: it replaces a steady speed, and
     * {@code chosen} is then ignored. A steady speed or INAIR's speeds ({@code chosen} 0 or more) end a curve.
     */
    static int reconcile(InairSettingsCommand.Runner runner, boolean hotFull, int chosen, FanCurve.Curve curve) {
        if (!"1".equals(get(runner, InairSettings.FAN_AVAILABLE))) return UNAVAILABLE;
        boolean userAction = curve != null || chosen >= 0;
        if (curve != null) {
            if (!curve.valid()) return UNAVAILABLE;
            if (!put(runner, FanCurve.KEY, curve.encode()) || !put(runner, FanSpeed.CUSTOM_KEY, null)) return UNCONFIRMED;
        } else if (chosen >= 0) {
            if (chosen != 0 && !FanSpeed.valid(chosen)) return UNAVAILABLE;
            if (!put(runner, FanSpeed.CUSTOM_KEY, chosen == 0 ? null : Integer.toString(chosen))) return UNCONFIRMED;
            if (!put(runner, FanCurve.KEY, null)) return UNCONFIRMED;
        }
        FanCurve.Curve saved = curve(runner);
        int points = points(runner, saved, userAction);
        if (points == UNCONFIRMED || points == UNAVAILABLE) return points;
        int custom = custom(runner);
        FanSpeed.Plan plan = FanSpeed.plan(get(runner, FanSpeed.TABLE_KEY), get(runner, FanSpeed.STOCK_KEY), custom,
                saved == null ? null : saved.speeds(), hotFull, userAction);
        if (plan.action() == FanSpeed.NOT_OURS) return NOT_OURS;
        if (plan.action() != FanSpeed.WRITE) {
            if (plan.action() != FanSpeed.NONE) return UNAVAILABLE;
            return points == APPLIED ? APPLIED : points == NOT_OURS ? NOT_OURS : UNCHANGED;
        }
        if (plan.stock() != null && !put(runner, FanSpeed.STOCK_KEY, plan.stock())) return UNCONFIRMED;
        if (plan.write() != null && !send(runner, "speed", FanSpeed.encode(plan.write()), FanSpeed.TABLE_KEY)) {
            return UNCONFIRMED;
        }
        if (plan.deleteTable() && !put(runner, FanSpeed.TABLE_KEY, null)) return UNCONFIRMED;
        if (plan.clearStock() && !put(runner, FanSpeed.STOCK_KEY, null)) return UNCONFIRMED;
        return points == NOT_OURS ? NOT_OURS : APPLIED;
    }

    /** Brings INAIR's six point tables in line with the curve (or the Pod's own once there is none). A result. */
    private static int points(InairSettingsCommand.Runner runner, FanCurve.Curve curve, boolean userAction) {
        String stock = get(runner, FanCurve.STOCK_KEY);
        // Nothing held and no curve: nothing of Toolkit's is in the tables (the usual case: six reads saved).
        if (curve == null && "null".equals(stock)) return UNCHANGED;
        String[] current = new String[6];
        for (int i = 0; i < 6; i++) current[i] = get(runner, FanCurve.TABLE_KEYS[i]);
        FanCurve.Plan plan = FanCurve.plan(current, stock, curve, userAction);
        if (plan.action() == FanCurve.NOT_OURS) return NOT_OURS;
        if (plan.action() == FanCurve.NONE) return UNCHANGED;
        if (plan.action() != FanCurve.WRITE) return UNAVAILABLE;
        if (plan.stock() != null && !put(runner, FanCurve.STOCK_KEY, plan.stock())) return UNCONFIRMED;
        for (int i = 0; i < 6; i++) {
            if (plan.write()[i] == null) continue;
            if (!send(runner, FanCurve.TYPES[i], FanCurve.encode3(plan.write()[i]), FanCurve.TABLE_KEYS[i])) return UNCONFIRMED;
            if (plan.delete()[i] && !put(runner, FanCurve.TABLE_KEYS[i], null)) return UNCONFIRMED;
        }
        if (plan.clearStock() && !put(runner, FanCurve.STOCK_KEY, null)) return UNCONFIRMED;
        return APPLIED;
    }

    /** One of INAIR's fan tables through its own broadcast, confirmed by the setting it saves. */
    private static boolean send(InairSettingsCommand.Runner runner, String type, String values, String key) {
        String reply = runner.run("/system/bin/am", "broadcast", "--user", "0", "-p", "android",
                "-a", FANS + "ACTION_SET_FANS_PARAMS", "--es", FANS + "EXTRA_TYPE", type,
                "--eia", FANS + "EXTRA_PARAMS", values);
        return reply != null && reply.contains("Broadcast completed: result=0") && values.equals(get(runner, key));
    }

    /** The saved curve, or null. */
    static FanCurve.Curve curve(InairSettingsCommand.Runner runner) {
        return FanCurve.parse(get(runner, FanCurve.KEY));
    }

    /** The chosen speed (0 = INAIR's speeds). */
    static int custom(InairSettingsCommand.Runner runner) {
        String value = get(runner, FanSpeed.CUSTOM_KEY);
        if (value == null || !value.matches("\\d{1,3}")) return 0;
        int percent = Integer.parseInt(value);
        return FanSpeed.valid(percent) ? percent : 0;
    }

    /** {has a fan (0/1), chosen speed, duty %, rpm, fan type}; -1 where unknown. */
    static int[] status(InairSettingsCommand.Runner runner) {
        boolean fan = "1".equals(get(runner, InairSettings.FAN_AVAILABLE));
        if (!fan) return new int[]{0, 0, -1, -1, -1};
        String type = get(runner, FanSpeed.FAN_TYPE_KEY);
        return new int[]{1, custom(runner), service(runner, GET_GEARS), service(runner, GET_SPEED),
                type != null && type.matches("\\d") ? Integer.parseInt(type) : -1};
    }

    /** The live reading for the popup and the card: {duty %, rpm, INAIR's fan temperature}, with no setting reads. */
    static int[] live(InairSettingsCommand.Runner runner) {
        return new int[]{service(runner, GET_GEARS), service(runner, GET_SPEED), FanCurve.inairTemperature()};
    }

    /**
     * {@link #status} and then (FanCurve.LOADS_LENGTH in all) INAIR's fan temperature, the saved curve (or -1s), and
     * the Pod's own speed table and up points, and its CPU and GPU load points (the remembered ones while Toolkit's are
     * in; -1s when unknown).
     */
    static int[] details(InairSettingsCommand.Runner runner) {
        int[] base = status(runner);
        int[] all = new int[FanCurve.LOADS_LENGTH];
        Arrays.fill(all, -1);
        System.arraycopy(base, 0, all, 0, base.length);
        all[FanCurve.AT_TEMP] = Integer.MIN_VALUE;
        if (base[0] != 1) return all;
        all[FanCurve.AT_TEMP] = FanCurve.inairTemperature();
        FanCurve.Curve curve = curve(runner);
        if (curve != null) {
            int[] t = curve.temps(), s = curve.speeds();
            System.arraycopy(t, 0, all, FanCurve.AT_CURVE, 3);
            System.arraycopy(s, 0, all, FanCurve.AT_CURVE + 3, 4);
            all[FanCurve.AT_CURVE + 7] = curve.temperatureOnly() ? 1 : 0;
        }
        String stock = get(runner, FanSpeed.STOCK_KEY);
        String table = stock == null || "null".equals(stock) ? get(runner, FanSpeed.TABLE_KEY) : stock;
        int[] speeds = table == null ? null : "null".equals(table) || FanSpeed.UNSET.equals(table)
                ? FanSpeed.BUILT_IN : FanSpeed.parse(table);
        if (speeds != null) System.arraycopy(speeds, 0, all, FanCurve.AT_OWN_SPEEDS, 4);
        String points = get(runner, FanCurve.STOCK_KEY);
        int[] kinds = {FanCurve.TEMP_UP, FanCurve.CPU_UP, FanCurve.GPU_UP};
        int[] at = {FanCurve.AT_OWN_TEMPS, FanCurve.AT_OWN_LOADS, FanCurve.AT_OWN_LOADS + 3};
        int[][] own = points != null && !"null".equals(points) ? FanCurve.parseStock(points) : null;
        for (int i = 0; i < kinds.length; i++) {
            int kind = kinds[i];
            int[] values = null;
            if (own != null) {
                values = own[kind] == null ? FanCurve.BUILT_IN[kind] : own[kind];
            } else if (points != null && "null".equals(points)) {
                String saved = get(runner, FanCurve.TABLE_KEYS[kind]);
                values = saved == null ? null : "null".equals(saved) ? FanCurve.BUILT_IN[kind] : FanCurve.parse3(saved);
            }
            if (values != null) System.arraycopy(values, 0, all, at[i], 3);
        }
        return all;
    }

    /** One of INAIR's fan service getters: the int it returns, or -1. */
    static int service(InairSettingsCommand.Runner runner, int code) {
        return parseReply(runner.run("/system/bin/service", "call", FAN_SERVICE, Integer.toString(code)));
    }

    /** "Result: Parcel(00000000 00008034 ...)" → 32820; -1 for an error or anything else. Pure. */
    static int parseReply(String reply) {
        if (reply == null) return -1;
        Matcher m = REPLY.matcher(reply);
        if (!m.find() || !"00000000".equals(m.group(1))) return -1;
        long value = Long.parseLong(m.group(2), 16);
        return value <= 200_000 ? (int) value : -1;
    }

    /** A global setting's raw text ("null" when unset), or null when it couldn't be read. */
    private static String get(InairSettingsCommand.Runner runner, String key) {
        String reply = runner.run("/system/bin/settings", "--user", "0", "get", "global", key);
        if (reply == null) return null;
        String value = reply.trim();
        return value.length() <= 96 && value.matches("[0-9a-z,]+") ? value : null;
    }

    /** Writes (or, for null, deletes) a global setting and reads it back. */
    private static boolean put(InairSettingsCommand.Runner runner, String key, String value) {
        String reply = value == null
                ? runner.run("/system/bin/settings", "--user", "0", "delete", "global", key)
                : runner.run("/system/bin/settings", "--user", "0", "put", "global", key, value);
        return reply != null && (value == null ? "null" : value).equals(get(runner, key));
    }
}
