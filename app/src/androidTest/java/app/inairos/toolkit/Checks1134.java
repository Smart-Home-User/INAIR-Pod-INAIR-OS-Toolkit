package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Debug;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Exercise page search on the QA emulator without starting a voice test or executing a command. */
final class Checks1134 {
    private final Instrumentation inst;
    private final Activity page;
    private final View root;
    private final EditText search;
    private final ViewGroup groups;
    private static final String[] TABS = {"all", "display", "pod"};

    private Checks1134(Instrumentation inst) {
        this.inst = inst;
        page = inst.startActivitySync(new Intent(inst.getTargetContext(), VoiceCommandsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        root = page.getWindow().getDecorView();
        search = root.findViewWithTag("voice-search");
        groups = root.findViewWithTag("voice-groups");
    }

    static String run(Instrumentation inst, boolean profile) throws Exception {
        Context context = inst.getTargetContext();
        var prefs = context.getSharedPreferences(VoiceCommandSettings.FILE, Context.MODE_PRIVATE);
        String saved = prefs.getString(VoiceCommandSettings.KEY_PHRASES, null);
        try {
            check(prefs.edit().remove(VoiceCommandSettings.KEY_PHRASES).commit(), "Clear fixture phrases");
            long start = SystemClock.elapsedRealtimeNanos();
            Checks1134 test = new Checks1134(inst);
            try {
                long open = (SystemClock.elapsedRealtimeNanos() - start) / 1000;
                return profile ? test.measure(open) : test.verify();
            } finally {
                inst.runOnMainSync(test.page::finish);
                inst.waitForIdleSync();
            }
        } finally {
            check(prefs.edit().putString(VoiceCommandSettings.KEY_PHRASES, saved).commit(), "Restore phrases");
        }
    }

    private static final class SetupHost implements ShizukuSetupGuide.Host {
        boolean installed;
        @Override public boolean podRooted() { return true; }
        @Override public boolean shizukuInstalled() { return installed; }
        @Override public boolean shizukuRunning() { return false; }
        @Override public void openShizukuControls() {}
        @Override public void openPage(String url) {}
        @Override public ShizukuBuildChooser newBuildChooser() { return null; }
    }

    static String steps(Instrumentation inst) throws Exception {
        Context app = inst.getTargetContext();
        var prefs = app.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        boolean had = prefs.contains("wireless_chosen"), initial = ShizukuSetupGuide.wirelessChosen(app);
        Activity a = inst.startActivitySync(new Intent(app, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        FutureTask<String> task = new FutureTask<>(() -> {
            int width = a.getResources().getDisplayMetrics().widthPixels;
            for (boolean wireless : new boolean[]{false, true}) {
                ShizukuSetupGuide.setWirelessChosen(a, wireless);
                SetupHost host = new SetupHost();
                ShizukuSetupGuide guide = new ShizukuSetupGuide(a, host);
                ViewGroup strip = guide.findViewWithTag("main-shizuku-guide-steps");
                ViewGroup install = guide.findViewWithTag("main-shizuku-guide-step:0");
                ViewGroup pair = guide.findViewWithTag("main-shizuku-guide-step:1");
                ViewGroup start = guide.findViewWithTag("main-shizuku-guide-step:2");
                check((pair.getVisibility() == View.VISIBLE) == wireless, "Pair path");
                check(install.isEnabled() && !start.isEnabled(), "Install comes first");
                strip.measure(View.MeasureSpec.makeMeasureSpec(width - PodUi.dp(a, 48), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                strip.layout(0, 0, strip.getMeasuredWidth(), strip.getMeasuredHeight());
                install.setHovered(true);
                start.setHovered(true);
                checkStrip(strip, a, width, wireless ? "wireless" : "install", wireless ? pair : start);
                check(!start.isClickable() && !start.isFocusable() && start.getBackground() == null,
                        "Disabled Start looks interactive");
                if (wireless) check(!pair.isEnabled() && pair.getBackground() == null, "Pair has no disabled fill");
                else {
                    host.installed = true;
                    guide.render();
                    check(start.isEnabled() && start.isFocusable() && start.isClickable()
                            && start.getBackground() != null, "Start becomes interactive after installation");
                    install.setHovered(false);
                    strip.measure(View.MeasureSpec.makeMeasureSpec(width - PodUi.dp(a, 48), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    strip.layout(0, 0, strip.getMeasuredWidth(), strip.getMeasuredHeight());
                    start.setHovered(true);
                    checkStrip(strip, a, width, "start", start);
                    host.installed = false;
                    guide.render();
                    check(!start.isEnabled() && start.getBackground() == null, "Reset on uninstall");
                }
            }
            return "Install, Pair and Start availability, hover and connector spacing";
        });
        try {
            inst.runOnMainSync(task);
            return task.get();
        } finally {
            inst.runOnMainSync(() -> {
                if (had) ShizukuSetupGuide.setWirelessChosen(a, initial);
                else prefs.edit().remove("wireless_chosen").apply();
                a.finish();
            });
        }
    }

    private static void checkStrip(ViewGroup strip, Activity a, int width, String name,
            ViewGroup next) throws Exception {
        ViewGroup first = (ViewGroup) strip.getChildAt(0);
        int y = first.getTop() + first.getChildAt(0).getTop() + first.getChildAt(0).getHeight() / 2;
        int end = first.getLeft() + (first.getWidth() + Math.max(first.getChildAt(0).getWidth(),
                first.getChildAt(1).getWidth())) / 2 + PodUi.dp(a, ShizukuSetupGuide.STEP_BOX_PAD_DP);
        int begin = next.getLeft() + (next.getWidth() - Math.max(next.getChildAt(0).getWidth(),
                next.getChildAt(1).getWidth())) / 2 - PodUi.dp(a, ShizukuSetupGuide.STEP_BOX_PAD_DP);
        android.graphics.Bitmap image = android.graphics.Bitmap.createBitmap(strip.getWidth(), strip.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        try {
            image.eraseColor(PodUi.BG);
            strip.draw(new android.graphics.Canvas(image));
            File file = new File(a.getExternalFilesDir(null), "steps-" + name + "-" + width + ".png");
            try (FileOutputStream out = new FileOutputStream(file)) {
                check(image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out), "Step preview");
            }
            int gap = PodUi.dp(a, 3);
            check(image.getPixel((end + begin) / 2, y) != PodUi.BG, "Connector should remain visible");
            check(image.getPixel(end + gap, y) == PodUi.BG && image.getPixel(begin - gap, y) == PodUi.BG,
                    "Connector crosses the step highlight");
        } finally {
            image.recycle();
        }
    }

    private String measure(long open) throws Exception {
        SystemClock.sleep(500);
        long pss = Debug.getPss();
        long first = edit("w"), typed = 0;
        for (String q : new String[]{"wi", "win", "wind", "windo", "window"}) typed += edit(q);
        long clear = edit("");
        long tabs = 0;
        for (int tab : new int[]{2, 1, 0}) tabs += timed(() -> select(tab));
        long again = 0;
        for (String q : new String[]{"v", "vo", "vol", "volu", "volum", "volume"}) again += edit(q);
        long reset = edit("");
        SystemClock.sleep(500);
        check(ui(() -> groups.getChildCount()) == VoiceCommands.GROUPS.size(), "All groups restored");
        return "Voice timings " + open + " " + first + " " + typed + " " + clear + " " + tabs
                + " " + again + " " + reset + " " + pss + " " + Debug.getPss();
    }

    private long edit(String query) throws Exception {
        return timed(() -> search.setText(query));
    }

    private long timed(Runnable change) throws Exception {
        long us = ui(() -> {
            long start = SystemClock.elapsedRealtimeNanos();
            change.run();
            return (SystemClock.elapsedRealtimeNanos() - start) / 1000;
        });
        inst.waitForIdleSync();
        return us;
    }

    private void select(int tab) {
        check(root.findViewWithTag("voice-tab-" + TABS[tab]).performClick(), "Select tab " + tab);
    }

    private String verify() throws Exception {
        ui(() -> {
            verifyList(0, "");
            View row = root.findViewWithTag("voice-command:window_controls");
            check(row != null, "Window controls present");
            search.setText("win");
            check(row == root.findViewWithTag("voice-command:window_controls"),
                    "Rebuilt unchanged voice command row while typing");
            verifyList(0, "win");
            return null;
        });
        for (int tab : new int[]{0, 2, 1, 0}) {
            ui(() -> {
                select(tab);
                for (String text : new String[]{"", "v", "VÓLUME", "w", "wi", "window", "3-D", "1:30",
                        "zz-no-match-1134", "  ", "open", ""}) {
                    search.setText(text);
                    verifyList(tab, text);
                }
                return null;
            });
            inst.waitForIdleSync();
        }
        snapshot("all");
        List<VoiceCommands.Own> phrases = List.of(
                new VoiceCommands.Own("my settings", "open_app", "com.android.settings"),
                new VoiceCommands.Own("missing app", "open_app", "com.example.gone"));
        ui(() -> {
            VoiceCommandSettings.setOwnPhrases(page, phrases);
            search.setText("open");
            View settings = root.findViewWithTag("voice-own:my settings");
            check(has(settings, "Open Settings") && has(root.findViewWithTag("voice-own:missing app"),
                    "no longer installed"), "Resolve current app and missing app");
            verifyList(0, "open");
            return null;
        });
        inst.waitForIdleSync();
        snapshot("search");
        ui(() -> {
            VoiceCommandSettings.setOwnPhrases(page, List.of(phrases.get(1)));
            search.setText("ope");
            check(root.findViewWithTag("voice-own:my settings") == null, "No stale phrase");
            ViewGroup line = root.findViewWithTag("voice-own:missing app");
            check(line != null && line.getChildAt(1).performClick(), "Remove phrase");
            check(root.findViewWithTag("voice-own:missing app") == null
                    && VoiceCommandSettings.ownPhrases(page).isEmpty(), "Removed phrase stays gone");
            search.setText("");
            verifyList(0, "");
            return null;
        });
        Activity other = inst.startActivitySync(new Intent(inst.getTargetContext(), SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        VoiceCommandSettings.setOwnPhrases(page, phrases);
        inst.runOnMainSync(other::finish);
        inst.waitForIdleSync();
        for (int i = 0; i < 60 && !ui(() -> page.hasWindowFocus()); i++) SystemClock.sleep(100);
        check(ui(() -> page.hasWindowFocus() && has(root.findViewWithTag("voice-own:my settings"),
                "Open Settings")), "Refresh names and phrases on return");
        return "Voice rows reused. Counts, order, tab badges, empty state, searches, phrases and return passed";
    }

    private void verifyList(int tab, String q) {
        check(VoiceCommandsActivity.TAB_NOTES[tab].contentEquals(
                textOf((TextView) root.findViewWithTag("voice-tab-note"))), "Tab note");
        List<VoiceCommands.Command> expected = VoiceCommands.listed(tab == 0 ? null : tab == 2, q);
        if (expected.isEmpty()) {
            check(groups.getChildCount() == 1 && has(groups, "No commands match"), "Empty state");
            return;
        }
        int at = 0;
        for (String group : VoiceCommands.GROUPS) {
            List<VoiceCommands.Command> matches = new ArrayList<>();
            for (var cmd : expected) if (cmd.group().equals(group)) matches.add(cmd);
            if (matches.isEmpty()) continue;
            ViewGroup card = (ViewGroup) groups.getChildAt(at++);
            check(("voice-group:" + group).equals(card.getTag()), "Group order");
            ViewGroup grid = (ViewGroup) card.getChildAt(1);
            check(grid.getChildCount() == matches.size(), "Grid count");
            String count = matches.size() == 1 ? "1 command" : matches.size() + " commands";
            check(has(card.getChildAt(0), count), "Header count");
            for (int i = 0; i < matches.size(); i++) {
                var cmd = matches.get(i);
                View row = grid.getChildAt(i);
                check(("voice-command:" + cmd.id()).equals(row.getTag()), "Command order " + cmd.id());
                boolean podTag = false;
                ViewGroup item = (ViewGroup) row;
                if (item.getChildCount() > 2 && item.getChildAt(2) instanceof TextView text) {
                    podTag = textOf(text).startsWith("Pod screen");
                }
                check(podTag == (tab == 0 && cmd.podScreen()), "Pod badge " + cmd.id());
            }
        }
        check(groups.getChildCount() == at, "Visible groups only");
    }

    // ReadingText keeps the last two words together when the available width allows.
    private static String textOf(TextView view) {
        return view.getText().toString().replace('\u00a0', ' ');
    }

    private static boolean has(View view, String label) {
        if (view instanceof TextView text) return textOf(text).contains(label);
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++)
                if (has(group.getChildAt(i), label)) return true;
        return false;
    }

    private void snapshot(String name) throws Exception {
        int width = page.getResources().getDisplayMetrics().widthPixels;
        File out = new File(page.getExternalFilesDir(null), "voice-" + name + "-" + width + ".png");
        var bitmap = android.graphics.Bitmap.createBitmap(groups.getWidth(), Math.min(groups.getHeight(),
                page.getResources().getDisplayMetrics().heightPixels), android.graphics.Bitmap.Config.ARGB_8888);
        try (FileOutputStream stream = new FileOutputStream(out)) {
            ui(() -> { bitmap.eraseColor(PodUi.BG); groups.draw(new android.graphics.Canvas(bitmap)); return null; });
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream), "Write preview");
        } finally {
            bitmap.recycle();
        }
    }

    private <T> T ui(Callable<T> action) throws Exception {
        FutureTask<T> call = new FutureTask<>(action);
        inst.runOnMainSync(call);
        return call.get();
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
