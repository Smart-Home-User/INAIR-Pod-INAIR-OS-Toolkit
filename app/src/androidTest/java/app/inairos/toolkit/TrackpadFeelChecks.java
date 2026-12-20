package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.view.MotionEvent;
import android.view.Window;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 746, emulator only (SettingsDesignInstrumentation -e trackpadFeel 1): the real chain. A shell
 * probe (TrackpadFeelProbe) plays simulated finger strokes through TrackpadMotion into Toolkit's
 * own virtual mouse; Android's input reader applies its mouse acceleration; this page records
 * where the cursor actually goes. Compares Classic and PC-style and checks the host model.
 */
final class TrackpadFeelChecks {
    private static final List<long[]> hover = new ArrayList<>();
    private static int checks, failures;
    private static final StringBuilder failed = new StringBuilder();

    private TrackpadFeelChecks() {}

    static String run(Instrumentation in) throws Exception {
        // The strokes need room: on a narrower screen the cursor reaches the edge and stops.
        int screen = in.getTargetContext().getResources().getDisplayMetrics().widthPixels;
        if (screen < 1900) return "SKIPPED: needs the 1920-wide emulator screen (width " + screen + ")";
        Activity page = in.startActivitySync(new Intent(in.getTargetContext(), SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        in.waitForIdleSync();
        in.runOnMainSync(() -> {
            Window window = page.getWindow();
            Window.Callback original = window.getCallback();
            window.setCallback((Window.Callback) Proxy.newProxyInstance(Window.Callback.class.getClassLoader(),
                    new Class<?>[]{Window.Callback.class}, (proxy, method, args) -> {
                        if ("dispatchGenericMotionEvent".equals(method.getName())) record((MotionEvent) args[0]);
                        try { return method.invoke(original, args); }
                        catch (InvocationTargetException e) { throw e.getCause(); }
                    }));
        });
        String main = in.getTargetContext().getApplicationInfo().sourceDir;
        String test = in.getContext().getApplicationInfo().sourceDir;
        String lib = in.getTargetContext().getApplicationInfo().nativeLibraryDir;
        List<String> lines = new ArrayList<>();
        try (ParcelFileDescriptor out = in.getUiAutomation().executeShellCommand("/system/bin/app_process -Djava.class.path="
                + main + ":" + test + " /system/bin app.inairos.toolkit.TrackpadFeelProbe " + lib);
             BufferedReader reader = new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(out)))) {
            for (String line; (line = reader.readLine()) != null; ) lines.add(line);
        }
        Thread.sleep(200);
        in.waitForIdleSync();
        page.finish();
        boolean ready = false, done = false;
        for (String line : lines) { ready |= line.startsWith("READY"); done |= line.startsWith("DONE"); }
        check(ready && done, "Probe ran to the end: " + (lines.isEmpty() ? "no output" : lines.get(lines.size() - 1)));
        List<long[]> events;
        synchronized (hover) { events = new ArrayList<>(hover); }
        check(events.size() > 100, "The cursor's hover events reached the page (" + events.size() + ")");
        int width = page.getResources().getDisplayMetrics().widthPixels;
        StringBuilder table = new StringBuilder();
        float[] tapNudge = new float[2]; int[] tapWithin = new int[2], taps = new int[2];
        float classicSlow = 0, smoothSlow = 0, classicFast = 0, smoothFast = 0;
        int modelOk = 0, modelChecked = 0;
        // Whole-stroke travel per scenario: steadier than mid-stroke samples on the emulator.
        java.util.Map<String, List<Float>> travel = new java.util.HashMap<>();
        // Mouse counts Toolkit itself sent: what PC-style controls, before Android's curve.
        java.util.Map<String, List<Float>> counts = new java.util.HashMap<>();
        boolean clamped = false;
        for (String line : lines) {
            if (!line.startsWith("SCENARIO")) continue;
            String[] f = line.split(" ");
            String name = f[1].split("#")[0]; // repeats share their scenario name
            long start = Long.parseLong(f[2]), end = Long.parseLong(f[3]);
            float modelX = Float.parseFloat(f[6]), modelY = Float.parseFloat(f[7]);
            long[] a = at(events, start - 5), b = at(events, end + 80);
            if (a == null || b == null) { check(false, name + ": no cursor events"); continue; }
            float dx = b[1] - a[1], dy = b[2] - a[2];
            float moved = (float) Math.hypot(dx, dy);
            for (long[] e : events) if (e[0] >= start && e[0] <= end + 80 && (e[1] <= 1 || e[1] >= width - 2)) clamped = true;
            int m = name.startsWith("smooth") ? 1 : 0;
            travel.computeIfAbsent(name, k -> new ArrayList<>()).add(moved);
            counts.computeIfAbsent(name, k -> new ArrayList<>()).add((float) Math.hypot(
                    Integer.parseInt(f[4]), Integer.parseInt(f[5])));
            if (name.contains("_tap")) {
                tapNudge[m] += moved; taps[m]++;
                if (moved <= 2f) tapWithin[m]++;
            } else {
                float model = (float) Math.hypot(modelX, modelY);
                if (model > 40f) {
                    modelChecked++;
                    float ratio = moved / model;
                    if (ratio > .8f && ratio < 1.25f) modelOk++;
                }
                if (name.contains("steady")) {
                    float speed = Float.parseFloat(name.substring(name.indexOf("steady") + 6));
                    long span = end - start;
                    long[] p = at(events, start + (long) (span * .4f)), q = at(events, start + (long) (span * .9f));
                    float gain = p == null || q == null ? 0 : Math.abs(q[1] - p[1]) / (speed * span * .5f / 1000f);
                    if (speed == 20) { if (m == 1) smoothSlow = gain; else classicSlow = gain; }
                    if (speed == 500) { if (m == 1) smoothFast = gain; else classicFast = gain; }
                    table.append(String.format(Locale.ROOT, "%s %.1f px/unit (moved %.0f, model %.0f); ", name, gain, moved, model));
                } else {
                    table.append(String.format(Locale.ROOT, "%s moved %.0f px (model %.0f); ", name, moved, model));
                }
            }
        }
        check(!clamped, "The cursor never hit the screen edge during a scenario");
        check(taps[0] == 12 && taps[1] == 12, "12 taps per mode");
        check(tapWithin[1] >= 11, "PC-style: taps leave the cursor in place (" + tapWithin[1] + "/12 within 2 px)");
        check(tapNudge[0] / Math.max(1, taps[0]) > 2f, "Classic taps do nudge the cursor (the problem being fixed)");
        check(ratio(travel, "steady20") < .75f, "PC-style: slow moves are finer (whole-stroke travel "
                + String.format(Locale.ROOT, "%.2f", ratio(travel, "steady20")) + "x Classic)");
        // Fast moves: Toolkit must send about the same motion. The cursor travel that Android makes
        // of it is reported, not checked: this emulator is Android 15, whose mouse curve differs
        // from the Pod's Android 14 one (the host model, tools/tests/TrackpadFeelTest, checks that).
        StringBuilder fastTravel = new StringBuilder();
        for (String fast : new String[]{"steady500", "reach150"}) {
            check(ratio(counts, fast) > .85f && ratio(counts, fast) <= 1.02f, "PC-style: fast moves send the same motion ("
                    + fast + " " + String.format(Locale.ROOT, "%.2f", ratio(counts, fast)) + "x Classic counts)");
            fastTravel.append(String.format(Locale.ROOT, "%s cursor %.2fx Classic; ", fast, ratio(travel, fast)));
        }
        // Not a check: the emulator is Android 15, whose mouse curve differs from the Pod's
        // Android 14 one that the host model copies. Reported so the difference stays visible.
        String summary = String.format(Locale.ROOT, "Android 14 model within 20%% for %d/%d moves; ", modelOk, modelChecked)
                + "Android 15 fast moves: " + fastTravel
                + String.format(Locale.ROOT,
                "taps: Classic nudge mean %.1f px, PC-style %.1f px; slow 20 u/s %.1f vs %.1f px/unit; fast 500 u/s %.1f vs %.1f; %s",
                tapNudge[0] / Math.max(1, taps[0]), tapNudge[1] / Math.max(1, taps[1]),
                classicSlow, smoothSlow, classicFast, smoothFast, table);
        if (failures > 0) throw new AssertionError(failures + " failed: " + failed + " | " + summary);
        return checks + " checks; " + summary;
    }

    /** PC-style over Classic whole-stroke travel (middle of the repeats); NaN when either is missing. */
    private static float ratio(java.util.Map<String, List<Float>> travel, String scenario) {
        float classic = median(travel.get("classic_" + scenario)), smooth = median(travel.get("smooth_" + scenario));
        return classic > 0f ? smooth / classic : Float.NaN;
    }

    private static float median(List<Float> values) {
        if (values == null || values.isEmpty()) return Float.NaN;
        List<Float> sorted = new ArrayList<>(values);
        java.util.Collections.sort(sorted);
        return sorted.get(sorted.size() / 2);
    }

    private static void record(MotionEvent event) {
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_HOVER_MOVE && action != MotionEvent.ACTION_HOVER_ENTER) return;
        synchronized (hover) { hover.add(new long[]{event.getEventTime(), (long) event.getRawX(), (long) event.getRawY()}); }
    }

    /** The last cursor position at or before {@code t} (or the first after it). */
    private static long[] at(List<long[]> events, long t) {
        long[] best = null;
        for (long[] e : events) { if (e[0] <= t) best = e; else { if (best == null) best = e; break; } }
        return best;
    }

    private static void check(boolean ok, String name) {
        checks++;
        if (!ok) { failures++; failed.append(name).append("; "); }
    }
}
