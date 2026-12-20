package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1121: the fan's live reading (FanLive: the panel pinned under the Custom fan speed popup's title, the "Now:" line on
 * the INAIR settings card, the words for a fan that's starting or off without a display, the lighter helper read with
 * no setting reads), INAIR's load levels under the load note, and the IR hub kept connected with its status on the
 * remotes (IrHub's reconnect and keep-alive timing, the status line and dot). The emulator has no fan or hub: the fan
 * service is simulated and the hub's states are drawn from a made-up page.
 */
final class Checks1121 {
    private Checks1121() {}

    private static final int[] CODE = Checks1116.frame(9000, 4500, 1, 2, 3, 4);

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1120 fails here: it has no live fan reading.
        try {
            Class.forName("app.inairos.toolkit.FanLive");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No live fan reading");
        }
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1121");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        try {
            int states = states();
            int helper = helper();
            int words = words();
            int lines = lines();
            int searches = searches();
            int pages = pages(test, app, folder);
            int hub = hub();
            int hubPages = hubPages(test, app, folder);
            return states + " fan state checks, " + helper + " helper read checks, " + words + " wording checks, "
                    + lines + " line balance checks, " + searches + " search checks, " + pages + " page checks, " + hub + " hub timing checks, " + hubPages
                    + " hub page checks";
        } catch (Throwable failure) {
            Throwable cause = failure;
            while (cause instanceof java.lang.reflect.InvocationTargetException && cause.getCause() != null)
                cause = cause.getCause();
            if (cause instanceof AssertionError assertion) throw assertion;
            String trace = android.util.Log.getStackTraceString(cause).replace('\n', ' ');
            throw new AssertionError(cause + " / " + trace.substring(0, Math.min(900, trace.length())), failure);
        }
    }

    // ----- What the fan is doing -----

    private static int states() {
        int n = 0;
        require(FanLive.state(30, 21000, true, 0) == FanLive.RUNNING && FanLive.state(0, 21000, false, 0) == FanLive.RUNNING,
                "Turning: running (also while it slows after a display goes)");
        require(FanLive.state(30, 0, false, 0) == FanLive.OFF_NO_DISPLAY && FanLive.state(-1, 0, false, 0) == FanLive.OFF_NO_DISPLAY,
                "0 rpm without a display: INAIR stopped it (it keeps the last gear)");
        require(FanLive.state(30, 0, true, 0) == FanLive.STARTING && FanLive.state(30, 0, true, FanLive.STARTING_MS - 1) == FanLive.STARTING
                && FanLive.state(30, 0, true, FanLive.STARTING_MS) == FanLive.NOT_SPINNING, "A gear but 0 rpm: starting, then not spinning");
        require(FanLive.state(0, 0, true, 0) == FanLive.OFF, "No gear with a display: off");
        require(FanLive.state(-1, -1, true, 0) == FanLive.UNKNOWN && FanLive.state(-1, 0, true, 0) == FanLive.UNKNOWN
                && FanLive.state(30, -1, false, 0) == FanLive.UNKNOWN, "Unknown readings");
        n += 5;
        FanLive.Tracker t = new FanLive.Tracker();
        require(t.state(30, 0, true, 1000) == FanLive.STARTING && t.state(30, 0, true, 1000 + FanLive.STARTING_MS - 1) == FanLive.STARTING
                && t.state(30, 0, true, 1000 + FanLive.STARTING_MS) == FanLive.NOT_SPINNING, "Tracker: starting for 10 s");
        require(t.state(30, 21000, true, 20_000) == FanLive.RUNNING && t.state(30, 0, true, 21_000) == FanLive.STARTING,
                "Turning again starts the clock over");
        require(t.state(30, 0, false, 40_000) == FanLive.OFF_NO_DISPLAY && t.state(30, 0, true, 41_000) == FanLive.STARTING,
                "A display coming back starts the clock over");
        n += 3;
        require("30% · 21,000 rpm".equals(FanLive.fanWords(FanLive.RUNNING, 30, 21000))
                && "21,000 rpm".equals(FanLive.fanWords(FanLive.RUNNING, 0, 21000))
                && "Fan starting…".equals(FanLive.fanWords(FanLive.STARTING, 30, 0))
                && "Fan not spinning".equals(FanLive.fanWords(FanLive.NOT_SPINNING, 30, 0))
                && "Fan off".equals(FanLive.fanWords(FanLive.OFF, 0, 0))
                && "Fan off · runs only with a display".equals(FanLive.fanWords(FanLive.OFF_NO_DISPLAY, 30, 0)),
                "The fan's words");
        require(FanLive.fanColor(FanLive.RUNNING) == PodUi.TEXT && FanLive.fanColor(FanLive.STARTING) == PodUi.WARNING
                && FanLive.fanColor(FanLive.NOT_SPINNING) == PodUi.WARNING && FanLive.fanColor(FanLive.OFF_NO_DISPLAY) == PodUi.SECONDARY,
                "Amber only while it should turn and doesn't");
        boolean f = FanHeatRule.fahrenheit();
        String temp = FanLive.temperature(520, f);
        require(temp.equals(FanHeatRule.reading(520, f)) && FanLive.temperature(Integer.MIN_VALUE, f).isEmpty(), "Temperature words");
        require(("Now: " + temp + " · Fan 30% · 21,000 rpm").equals(FanLive.cardLine(temp, FanLive.RUNNING, 30, 21000))
                && ("Now: " + temp + " · Fan off · runs only with a display").equals(FanLive.cardLine(temp, FanLive.OFF_NO_DISPLAY, 30, 0))
                && ("Now: " + temp + " · Fan starting…").equals(FanLive.cardLine(temp, FanLive.STARTING, 30, 0))
                && "Now: Fan 30% · 21,000 rpm".equals(FanLive.cardLine("", FanLive.RUNNING, 30, 21000))
                && ("Now: " + temp).equals(FanLive.cardLine(temp, FanLive.UNKNOWN, -1, -1))
                && "Now: unknown".equals(FanLive.cardLine("", FanLive.UNKNOWN, -1, -1)), "The card's line");
        require((temp + " · 30% · 21,000 rpm").equals(FanLive.line(temp, FanLive.RUNNING, 30, 21000))
                && "Fan off".equals(FanLive.line("", FanLive.OFF, 0, 0)), "The panel's words");
        n += 5;
        return n;
    }

    // ----- The helper's reads, against a simulated INAIR fan service -----

    /** Global settings and INAIR's fan service getters; counts the setting reads. */
    private static final class FakePod implements InairSettingsCommand.Runner {
        final Map<String, String> global = new HashMap<>();
        final List<String> calls = new ArrayList<>();

        FakePod() {
            global.put(InairSettings.FAN_AVAILABLE, "1");
            global.put(FanSpeed.FAN_TYPE_KEY, "1");
        }

        @Override public String run(String... c) {
            calls.add(c[0]);
            if (c[0].endsWith("/settings") && c.length >= 6 && "global".equals(c[4]) && "get".equals(c[3]))
                return global.getOrDefault(c[5], "null") + "\n";
            if (c[0].endsWith("/service") && c.length == 4) {
                int value = "3".equals(c[3]) ? 21000 : "6".equals(c[3]) ? 30 : -1;
                return value < 0 ? null : "Result: Parcel(00000000 " + String.format("%08x", value) + "   '....')\n";
            }
            return null;
        }

        long settingReads() {
            return calls.stream().filter(s -> s.endsWith("/settings")).count();
        }
    }

    private static int helper() {
        int n = 0;
        FakePod pod = new FakePod();
        int[] live = FanSpeedCommand.live(pod);
        require(live.length == 3 && live[0] == 30 && live[1] == 21000, "Live: gear and rpm: " + Arrays.toString(live));
        require(pod.settingReads() == 0 && pod.calls.size() == 2, "Live: two fan service questions, no setting reads: " + pod.calls);
        n += 2;
        // The status now carries the Pod's own load points: INAIR's built-in ones while it has none saved.
        int[] details = FanSpeedCommand.details(pod);
        int[][] loads = FanCurve.loadsIn(details);
        require(details.length == FanCurve.LOADS_LENGTH && loads != null && Arrays.equals(loads[0], new int[]{44, 56, 69})
                && Arrays.equals(loads[1], new int[]{35, 45, 55}), "Built-in load points: " + Arrays.toString(details));
        require(Arrays.equals(Arrays.copyOfRange(details, FanCurve.AT_OWN_TEMPS, FanCurve.AT_OWN_TEMPS + 3), new int[]{40, 50, 55})
                && details[2] == 30 && details[3] == 21000, "The 1120 part stays where it was");
        // Saved points of its own.
        FakePod saved = new FakePod();
        saved.global.put("fans-gpu-up", "30,40,50");
        int[][] own = FanCurve.loadsIn(FanSpeedCommand.details(saved));
        require(own != null && Arrays.equals(own[1], new int[]{30, 40, 50}) && Arrays.equals(own[0], new int[]{44, 56, 69}),
                "The Pod's saved GPU points");
        // While Toolkit's curve holds INAIR's tables, the remembered ones.
        FakePod held = new FakePod();
        held.global.put(FanCurve.STOCK_KEY, "uxux50,60,70xuxuxu");
        held.global.put("fans-cpu-up", "100,100,100");
        int[][] remembered = FanCurve.loadsIn(FanSpeedCommand.details(held));
        require(remembered != null && Arrays.equals(remembered[0], new int[]{50, 60, 70}) && Arrays.equals(remembered[1], new int[]{35, 45, 55}),
                "Remembered points, not the curve's 100s");
        n += 4;
        FakePod none = new FakePod();
        none.global.put(InairSettings.FAN_AVAILABLE, "0");
        require(FanCurve.loadsIn(FanSpeedCommand.details(none)) == null, "No fan: no load points");
        int[] older = new int[FanCurve.STATUS_LENGTH];
        require(FanCurve.loadsIn(older) == null && FanCurve.loadsIn(null) == null, "A 1120 helper's status has none");
        n += 2;
        return n;
    }

    // ----- Words -----

    private static int words() {
        int n = 0;
        require(FanCurve.BUSY.equals("Also speed up under heavy CPU or GPU load")
                && FanCurve.BUSY_NOTE.equals("When CPU or GPU load is high, INAIR can run the fan at one of your faster rows "
                + "above, even while the Pod is cool."), "The load checkbox and its note");
        require("INAIR's load levels: GPU over 35%, 45%, 55% · CPU over 44%, 56%, 69%".equals(
                FanCurve.levelsLine(new int[][]{{44, 56, 69}, {35, 45, 55}})), "The load levels line");
        require(FanCurve.levelsLine(null) == null && FanCurve.levelsLine(new int[][]{{100, 100, 100}, {35, 45, 55}}) == null
                && FanCurve.levelsLine(new int[][]{{44, 56}, {35, 45, 55}}) == null, "No line for unknown or unreachable levels");
        n += 3;
        return n;
    }

    // ----- Wrapped status lines: about the same width, never one word alone when the words allow -----

    private static int lines() {
        int n = 0;
        MediaWidgetLayout.Width w = s -> s.length() * 7f;
        String[] two = MediaWidgetLayout.titleLines("Turn on Bluetooth for the IR hub", 154, w);
        require(Arrays.equals(two, new String[]{"Turn on Bluetooth", "for the IR hub"}), "Two even lines: " + Arrays.toString(two));
        require(Arrays.equals(MediaWidgetLayout.titleLines("IR hub connected", 154, w), new String[]{"IR hub connected"}),
                "One line stays one line");
        String[] cut = MediaWidgetLayout.titleLines("A very long song title that keeps going well past two whole lines of text", 154, w);
        require(cut.length == 2 && cut[1].endsWith("…") && w.measure(cut[0]) <= 154 && w.measure(cut[1]) <= 154,
                "Too long for two lines: cut short as before: " + Arrays.toString(cut));
        n += 3;
        String[][] samples = {{"The IR hub didn’t answer · check it’s plugged in and nearby"}, {"Needs a compatible USB IR blaster"},
                {"Allow Nearby devices for the IR hub"}, {"Approve on your TV, then come back and tap Connect again"}};
        for (String[] sample : samples) {
            List<String> words = Arrays.asList(sample[0].split(" "));
            String[] greedy = BalancedLines.greedy(words, 154, w).toArray(new String[0]);
            String[] even = BalancedLines.balance(greedy, 154, w);
            float widest = 0, narrowest = Float.MAX_VALUE, greedyGap = 0;
            for (String line : even) { widest = Math.max(widest, w.measure(line)); narrowest = Math.min(narrowest, w.measure(line)); }
            float greedyWidest = 0, greedyNarrowest = Float.MAX_VALUE;
            for (String line : greedy) { greedyWidest = Math.max(greedyWidest, w.measure(line)); greedyNarrowest = Math.min(greedyNarrowest, w.measure(line)); }
            greedyGap = greedyWidest - greedyNarrowest;
            require(even.length == greedy.length && String.join(" ", even).equals(sample[0]) && widest <= 154,
                    "Same words, same lines: " + Arrays.toString(even));
            require(widest - narrowest <= Math.max(greedyGap, 0) + 0.01f, "Closer to even than filling each line: " + Arrays.toString(even));
            for (String line : even) require(line.contains(" ") || even.length == 1, "No word alone: " + Arrays.toString(even));
            n += 3;
        }
        require(BalancedLines.balance(new String[]{"Supercalifragilistic", "word"}, 100, w)[1].equals("word"),
                "A word wider than the line: left as it was");
        return n + 1;
    }

    private static int searches() {
        int n = 0;
        String[][] searches = {{"fan rpm", FanSpeed.TITLE}, {"fan starting", FanSpeed.TITLE},
                {"load levels", FanCurve.SEARCH_TITLE}, {"ir hub connected", "IR hub"}};
        for (String[] search : searches) {
            List<SettingsSearch.Entry> found = SettingsSearch.search(search[0]);
            require(found.stream().anyMatch(e -> e.title().startsWith(search[1])),
                    "Search \"" + search[0] + "\" finds " + search[1] + ": " + found.stream().map(SettingsSearch.Entry::title).toList());
            n++;
        }
        AllSettingsCatalog.Row row = AllSettingsCatalog.rows().stream()
                .filter(r -> FanSpeed.TITLE.equals(r.name())).findFirst().orElse(null);
        require(row != null && row.description() != null && row.description().contains("one steady speed"),
                "All settings describes " + FanSpeed.TITLE);
        return n + 1;
    }

    // ----- The popup's panel and the card's line -----

    private static int[] status(boolean loads) {
        int[] s = new int[loads ? FanCurve.LOADS_LENGTH : FanCurve.STATUS_LENGTH];
        Arrays.fill(s, -1);
        System.arraycopy(new int[]{1, 0, 30, 21000, 1}, 0, s, 0, 5);
        s[FanCurve.AT_TEMP] = 520;
        System.arraycopy(new int[]{45, 55, 65, 10, 30, 50, 65, 1}, 0, s, FanCurve.AT_CURVE, 8);
        System.arraycopy(new int[]{0, 30, 50, 75}, 0, s, FanCurve.AT_OWN_SPEEDS, 4);
        System.arraycopy(new int[]{40, 50, 55}, 0, s, FanCurve.AT_OWN_TEMPS, 3);
        if (loads) System.arraycopy(new int[]{44, 56, 69, 35, 45, 55}, 0, s, FanCurve.AT_OWN_LOADS, 6);
        return s;
    }

    private static int pages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        Activity settings = test.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<AlertDialog> dialog = new AtomicReference<>();
        boolean f = FanHeatRule.fahrenheit();
        String temp = FanHeatRule.reading(520, f);
        try {
            test.waitForIdleSync();
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanStatus", status(true));
                    set(settings, "fanLive", null);
                    dialog.set(((SettingsHubActivity) settings).showFanSpeed(null));
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            test.waitForIdleSync();
            View root = dialog.get().getWindow().getDecorView();
            test.runOnMainSync(() -> {
                try {
                    View panel = root.findViewWithTag("fan-speed-live"), body = root.findViewWithTag("fan-speed-body");
                    View tabs = root.findViewWithTag("fan-speed-tabs");
                    require(panel instanceof FanLive.Panel && body != null && tabs != null, "The live panel");
                    require(!inside(body, panel), "Pinned: outside the part that scrolls");
                    int[] a = new int[2], b = new int[2];
                    panel.getLocationOnScreen(a);
                    tabs.getLocationOnScreen(b);
                    require(a[1] + panel.getHeight() <= b[1] && panel.getHeight() >= PodUi.dp(root.getContext(), 30),
                            "Above Same speed | By temperature");
                    require((temp + " · 30% · 21,000 rpm").equals(flat(((FanLive.Panel) panel).line())),
                            "Its words: " + ((FanLive.Panel) panel).line());
                    require(!allText(body).contains("Now:"), "The old Now line is gone");
                    require(("INAIR's load levels: GPU over 35%, 45%, 55% · CPU over 44%, 56%, 69%").equals(text(root, "fan-curve-busy-levels"))
                            && shown(root, "fan-curve-busy-levels"), "The load levels under the note");
                    root.findViewWithTag("fan-speed-tab-same").performClick();
                    require(panel.getVisibility() == View.VISIBLE && panel.isShown(), "On Same speed too");
                    root.findViewWithTag("fan-speed-tab-temperature").performClick();
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            n += 7;
            test.waitForIdleSync();
            saveView(test, root.findViewById(android.R.id.content), folder, "fan-popup-window");
            saveBody(test, root, folder, "fan-popup-body");
            test.runOnMainSync(() -> dialog.get().dismiss());
            // A 1120 helper's status: no load levels line.
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanStatus", status(false));
                    AlertDialog older = ((SettingsHubActivity) settings).showFanSpeed(null);
                    View r = older.getWindow().getDecorView();
                    require(!shown(r, "fan-curve-busy-levels"), "No levels without them");
                    older.dismiss();
                } catch (Throwable t) { failure.set(t); }
            });
            check(failure);
            n++;
            // The panel in its states.
            String[] names = {"running", "starting", "off-no-display", "not-spinning"};
            int[] states = {FanLive.RUNNING, FanLive.STARTING, FanLive.OFF_NO_DISPLAY, FanLive.NOT_SPINNING};
            for (int i = 0; i < states.length; i++) {
                int state = states[i];
                AtomicReference<FanLive.Panel> panel = new AtomicReference<>();
                test.runOnMainSync(() -> {
                    FanLive.Panel p = new FanLive.Panel(settings);
                    p.set(temp, state, 30, state == FanLive.RUNNING ? 21000 : 0);
                    p.measure(View.MeasureSpec.makeMeasureSpec(PodUi.dp(settings, 440), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    p.layout(0, 0, p.getMeasuredWidth(), p.getMeasuredHeight());
                    panel.set(p);
                });
                saveView(test, panel.get(), folder, "fan-panel-" + names[i]);
                n++;
            }
            // The card: its Now line from the status, then a reading without a display.
            AtomicReference<View> card = new AtomicReference<>();
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanStatus", status(true));
                    set(settings, "fanLive", null);
                    set(settings, "fanController", null);
                    java.lang.reflect.Method build = SettingsHubActivity.class.getDeclaredMethod("inairSettingsCard",
                            InairSettings.Snapshot.class, boolean.class);
                    build.setAccessible(true);
                    View view = (View) build.invoke(settings, new InairSettings.Snapshot(0, false, false, false, true, 0), true);
                    View row = view.findViewWithTag("inair-fan-mode");
                    TextView line = view.findViewWithTag("inair-fan-live");
                    require(row != null && line != null && inside(row, line), "The Now line sits under Fan mode");
                    require(("Now: " + temp + " · Fan 30% · 21,000 rpm").equals(flat(line.getText().toString())),
                            "Card: " + line.getText());
                    card.set(view);
                } catch (Throwable t) { failure.set(t instanceof java.lang.reflect.InvocationTargetException e ? e.getCause() : t); }
            });
            check(failure);
            n += 2;
            saveView(test, card.get(), folder, "inair-card-running");
            test.runOnMainSync(() -> {
                try {
                    set(settings, "fanLive", new int[]{30, 0, 520});
                    set(settings, "fanLiveDisplay", false);
                    java.lang.reflect.Method show = SettingsHubActivity.class.getDeclaredMethod("showFanLiveLine");
                    show.setAccessible(true);
                    show.invoke(settings);
                    TextView line = card.get().findViewWithTag("inair-fan-live");
                    require(("Now: " + temp + " · Fan off · runs only with a display").equals(flat(line.getText().toString())),
                            "Card without a display: " + line.getText());
                } catch (Throwable t) { failure.set(t instanceof java.lang.reflect.InvocationTargetException e ? e.getCause() : t); }
            });
            check(failure);
            n++;
            saveView(test, card.get(), folder, "inair-card-no-display");
        } finally {
            test.runOnMainSync(() -> {
                if (dialog.get() != null && dialog.get().isShowing()) dialog.get().dismiss();
                settings.finish();
            });
        }
        return n;
    }

    // ----- The IR hub -----

    private static int hub() {
        int n = 0;
        require(IrHub.retryDelay(1) == 2_000 && IrHub.retryDelay(2) == 4_000 && IrHub.retryDelay(4) == 16_000
                && IrHub.retryDelay(5) == IrHub.KEEP_RETRY_MAX_MS && IrHub.retryDelay(40) == IrHub.KEEP_RETRY_MAX_MS
                && IrHub.retryDelay(0) == 2_000, "Reconnect: 2, 4, 8, 16 s, then every 30 s");
        require(IrHub.keepAliveDelay(0, 0) == IrHub.KEEP_ALIVE_MS && IrHub.keepAliveDelay(0, 30_000) == 10_000
                && IrHub.keepAliveDelay(0, 39_500) == 1_000 && IrHub.keepAliveDelay(0, 90_000) == 1_000
                && IrHub.keepAliveDelay(10_000, 0) == IrHub.KEEP_ALIVE_MS, "Keep-alive: 40 s after the last use, at least 1 s away");
        require(IrHub.KEEP_ALIVE_MS < 60_000 && IrHub.KEEP_RECONNECT_MS == 1_000, "Sooner than the hub's own 60 s");
        n += 3;
        require("IR hub connected".equals(IrFace.hubLine(IrFace.HUB_CONNECTED))
                && "IR hub connecting…".equals(IrFace.hubLine(IrFace.HUB_CONNECTING))
                && "IR hub not connected".equals(IrFace.hubLine(IrFace.HUB_DISCONNECTED))
                && IrFace.hubLine(IrFace.HUB_NONE).isEmpty(), "The hub's line");
        require(IrFace.hubDot(IrFace.HUB_CONNECTED) == PodUi.SUCCESS && IrFace.hubDot(IrFace.HUB_CONNECTING) == PodUi.WARNING
                && IrFace.hubDot(IrFace.HUB_DISCONNECTED) != PodUi.SUCCESS, "Green, amber, grey");
        n += 2;
        return n;
    }

    /** The hub's line drawn on a TV face and a fan page: each state looks different, and none without the hub. */
    private static int hubPages(Instrumentation test, Context app, File folder) throws Exception {
        int n = 0;
        SharedPreferences ir = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE);
        SharedPreferences last = app.getSharedPreferences(IrRemotes.LAST_STORE, Context.MODE_PRIVATE);
        Map<String, ?> irBefore = ir.getAll(), lastBefore = last.getAll();
        boolean remoteControls = AppPreferences.areRemoteCastControlsEnabled(app);
        AtomicReference<LgRemoteController> remote = new AtomicReference<>();
        try {
            ir.edit().clear().commit();
            last.edit().clear().commit();
            AppPreferences.setRemoteCastControlsEnabled(app, true);
            IrRemotes.Remote tv = IrRemotes.add(app, "Bedroom TV", IrRemotes.Kind.TV);
            IrRemotes.Remote fan = IrRemotes.add(app, "Ceiling fan", IrRemotes.Kind.FAN);
            for (String key : new String[]{IrRemotes.POWER})
                IrRemotes.setCode(app, tv.id, key, CODE);
            IrRemotes.update(app, fan.id, x -> x.fanButtons = IrRemotes.FAN_CEILING);
            for (String key : new String[]{IrRemotes.POWER, IrRemotes.LOW, IrRemotes.MED, IrRemotes.HIGH})
                IrRemotes.setCode(app, fan.id, key, CODE);
            for (String name : new String[]{"Bedroom TV", "Ceiling fan"}) {
                open(test, app, remote);
                test.runOnMainSync(() -> remote.get().act(rowToken(remote.get(), name)));
                LgRemotePanel.Frame page = remote.get().frame();
                require(page.ir() != null, name + " opens its page");
                int[] hubs = {IrFace.HUB_NONE, IrFace.HUB_DISCONNECTED, IrFace.HUB_CONNECTING, IrFace.HUB_CONNECTED};
                String[] labels = {"none", "not-connected", "connecting", "connected"};
                Bitmap[] shots = new Bitmap[hubs.length];
                for (int i = 0; i < hubs.length; i++) {
                    IrFace.View v = page.ir();
                    IrFace.View shown = new IrFace.View(v.remote(), false, "", v.line1(), v.line2(), v.color1(), v.color2(),
                            v.link(), v.acMode(), v.acTemp(), "", v.caption(), v.ac(), v.acNote(), v.acNoteColor(), v.last(), hubs[i]);
                    LgRemotePanel.Frame frame = page.withIr(shown);
                    int at = i;
                    test.runOnMainSync(() -> {
                        PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
                        state.tvRemote = frame;
                        shots[at] = PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", state, WidgetPages.TV_REMOTE);
                    });
                    save(shots[at], folder, (name.startsWith("Bedroom") ? "tv-hub-" : "fan-hub-") + labels[at]);
                }
                for (int i = 0; i < shots.length; i++)
                    for (int j = i + 1; j < shots.length; j++)
                        require(!shots[i].sameAs(shots[j]), name + ": " + labels[i] + " and " + labels[j] + " look the same");
                n += 2;
                if (name.startsWith("Bedroom")) {
                    // Something to fix shows amber on the TV page too.
                    IrFace.View v = page.ir();
                    String note = "Turn on Bluetooth for the IR hub";
                    IrFace.View noted = new IrFace.View(v.remote(), false, "", v.line1(), v.line2(), v.color1(), v.color2(),
                            v.link(), v.acMode(), v.acTemp(), note, v.caption(), v.ac(), v.acNote(), v.acNoteColor(), v.last(), IrFace.HUB_NONE);
                    LgRemotePanel.Frame frame = page.withHint(note).withIr(noted);
                    AtomicReference<Bitmap> shot = new AtomicReference<>();
                    test.runOnMainSync(() -> {
                        PodWidgetDeckActivity.DeckState state = PodWidgetDeckActivity.DeckState.empty();
                        state.tvRemote = frame;
                        shot.set(PodWidgetDeckActivity.renderPageBitmap(app, new String[0], "", state, WidgetPages.TV_REMOTE));
                    });
                    save(shot.get(), folder, "tv-note-amber");
                    int amber = 0;
                    for (int x = 130; x < 286; x++)
                        for (int y = 168; y < 200; y++) {
                            int px = shot.get().getPixel(x, y);
                            if (android.graphics.Color.red(px) > 200 && android.graphics.Color.green(px) > 150
                                    && android.graphics.Color.green(px) < 230 && android.graphics.Color.blue(px) < 150) amber++;
                        }
                    require(amber > 20, "The TV page's note is amber: " + amber + " amber pixels");
                    n++;
                }
                test.runOnMainSync(() -> remote.get().visible(false));
            }
        } finally {
            if (remote.get() != null) test.runOnMainSync(() -> remote.get().visible(false));
            SharedPreferences.Editor e = ir.edit().clear();
            putAll(e, irBefore);
            e.commit();
            SharedPreferences.Editor l = last.edit().clear();
            putAll(l, lastBefore);
            l.commit();
            AppPreferences.setRemoteCastControlsEnabled(app, remoteControls);
        }
        return n;
    }

    // ----- Helpers -----

    private static void open(Instrumentation test, Context app, AtomicReference<LgRemoteController> remote) {
        test.runOnMainSync(() -> {
            LgRemoteController c = new LgRemoteController(app, () -> {}, (wire, ctx, host, pin) -> { throw new java.io.IOException(); });
            c.visible(true);
            remote.set(c);
        });
        if (remote.get().frame().keys()[0] != LgRemotePanel.PAIRED) act(test, remote.get(), LgRemotePanel.DEVICE);
        if (remote.get().frame().keys()[LgRemotePanel.IR_TAB] != 0) act(test, remote.get(), LgRemotePanel.IR_TAB);
    }

    private static void act(Instrumentation test, LgRemoteController remote, int slot) {
        test.runOnMainSync(() -> {
            int token = remote.frame().keys()[slot];
            if (token == 0) throw new AssertionError("Nothing at slot " + slot + " on " + remote.frame().title());
            remote.act(token);
        });
    }

    /** A list row's tap: the first row starting with {@code label}, scrolled into view as a finger would. */
    private static int rowToken(LgRemoteController remote, String label) {
        LgRemotePanel.Frame f = remote.frame();
        String[] rows = f.rows();
        int row = -1;
        for (int i = 0; rows != null && i < rows.length; i++) if (rows[i].startsWith(label)) { row = i; break; }
        if (row < 0) throw new AssertionError("No row " + label + " in " + Arrays.toString(rows) + " on " + f.title());
        if (f.keys()[0] == LgRemotePanel.LIST) {
            int token = f.keys()[LgRemotePanel.FIRST + row];
            if (token == 0) throw new AssertionError("Row " + label + " has no button");
            return token;
        }
        int[] keys = f.keys();
        if (DeviceListScroll.enabled(keys)) {
            int limit = DeviceListScroll.limit(DeviceListScroll.geometry(keys), rows.length);
            int position = Math.min(limit, DeviceListScroll.rowTop(row));
            if (keys[DeviceListScroll.POS] - keys[DeviceListScroll.BASE] != position) {
                remote.act(keys[DeviceListScroll.BASE] + position);
                keys = remote.frame().keys();
            }
        }
        int slot = DeviceListScroll.slot(row);
        if (keys[slot] == 0) throw new AssertionError("Row " + label + " has no button");
        return keys[slot];
    }

    @SuppressWarnings("unchecked")
    private static void putAll(SharedPreferences.Editor e, Map<String, ?> values) {
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            Object v = entry.getValue();
            if (v instanceof String s) e.putString(entry.getKey(), s);
            else if (v instanceof Boolean b) e.putBoolean(entry.getKey(), b);
            else if (v instanceof Integer i) e.putInt(entry.getKey(), i);
            else if (v instanceof Long l) e.putLong(entry.getKey(), l);
            else if (v instanceof Float fl) e.putFloat(entry.getKey(), fl);
            else if (v instanceof java.util.Set<?> set) e.putStringSet(entry.getKey(), (java.util.Set<String>) set);
        }
    }

    private static boolean inside(View parent, View child) {
        for (View v = child; v != null; v = v.getParent() instanceof View p ? p : null) if (v == parent) return true;
        return false;
    }

    private static void check(AtomicReference<Throwable> failure) {
        if (failure.get() != null) throw new AssertionError(failure.get().getMessage(), failure.get());
    }

    private static void set(Object target, String field, Object value) throws Exception {
        java.lang.reflect.Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static boolean shown(View root, String tag) {
        View view = root.findViewWithTag(tag);
        return view != null && view.getVisibility() == View.VISIBLE;
    }

    private static String flat(String s) {
        return s.replace(' ', ' ').replace(' ', ' ');
    }

    private static String text(View root, String tag) {
        View view = root.findViewWithTag(tag);
        return view instanceof TextView t ? flat(t.getText().toString()) : "";
    }

    private static String allText(View view) {
        if (view instanceof TextView t) return flat(t.getText().toString());
        StringBuilder out = new StringBuilder();
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) out.append(allText(group.getChildAt(i))).append(' ');
        return out.toString();
    }

    /** The dialog's scrolling part, drawn in full with the pinned panel above it. */
    private static void saveBody(Instrumentation test, View root, File folder, String name) {
        AtomicReference<View> body = new AtomicReference<>();
        test.runOnMainSync(() -> body.set(root.findViewWithTag("fan-speed-body")));
        saveView(test, body.get(), folder, name);
    }

    private static void saveView(Instrumentation test, View view, File folder, String name) {
        test.runOnMainSync(() -> {
            if (view.getWidth() == 0) {
                view.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
            }
            Bitmap image = Bitmap.createBitmap(Math.max(1, view.getWidth()), Math.max(1, view.getHeight()), Bitmap.Config.ARGB_8888);
            image.eraseColor(android.graphics.Color.rgb(28, 29, 33));
            view.draw(new android.graphics.Canvas(image));
            save(image, folder, name);
        });
    }

    private static void save(Bitmap image, File folder, String name) {
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            image.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (java.io.IOException failed) {
            throw new AssertionError("Couldn't save " + name, failed);
        }
    }

    private static void require(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
