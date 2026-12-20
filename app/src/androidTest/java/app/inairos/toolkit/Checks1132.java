package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Offline display checks only. No manager calls, grants, keys, root shell or service starts. */
final class Checks1132 {
    private static final class Host implements ShizukuSetupGuide.Host {
        Consumer<String> reply;
        boolean sui;
        @Override public void openShizukuControls() { }
        @Override public boolean shizukuInstalled() { return true; }
        @Override public boolean shizukuRunning() { return false; }
        @Override public ShizukuBuildChooser newBuildChooser() { return null; }
        @Override public void openPage(String url) { }
        @Override public boolean podRooted() { return true; }
        @Override public boolean suiFound() { return sui; }
        @Override public void startWithRoot(Consumer<String> result) { reply = result; }
        @Override public void allowSui() { }
        @Override public void useShizukuApp() { }
    }

    private final Activity activity;
    private int checks;
    private final int width;
    private final File folder;

    private Checks1132(Activity a) {
        activity = a;
        width = a.getResources().getDisplayMetrics().widthPixels;
        folder = a.getExternalFilesDir(null);
    }

    static String run(Instrumentation inst) throws Exception {
        Context app = inst.getTargetContext();
        var prefs = app.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        boolean hadChoice = prefs.contains("wireless_chosen"), chosen = ShizukuSetupGuide.wirelessChosen(app);
        Activity a = inst.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> error = new AtomicReference<>();
        Checks1132 test = new Checks1132(a);
        inst.runOnMainSync(() -> {
            try {
                test.staleMessage();
                test.transitions();
                test.setup();
                test.controls();
                test.search();
            } catch (Throwable failure) {
                error.set(failure);
            } finally {
                if (hadChoice) ShizukuSetupGuide.setWirelessChosen(app, chosen);
                else prefs.edit().remove("wireless_chosen").apply();
                a.finish();
            }
        });
        inst.waitForIdleSync();
        if (error.get() != null) throw new AssertionError(error.get());
        return test.checks + " Shizuku status, restart, switching, setup layouts and search checks";
    }

    private void check(boolean ok, String reason) {
        checks++;
        if (!ok) throw new AssertionError(reason);
    }

    private static String plain(TextView text) {
        return text.getText().toString().replace('\u00a0', ' ');
    }

    private static String runsNote(ShizukuControlsView panel) {
        ViewGroup group = panel.findViewWithTag("shizuku-runs-as");
        return plain((TextView) group.getChildAt(2));
    }

    private void staleMessage() {
        ShizukuControlsView panel = new ShizukuControlsView(activity, true);
        panel.setKind(ShizukuKind.ROOT);
        panel.setRunsAs(true, true, ShizukuKind.ROOT, false, ShizukuRootStart.STARTED);
        panel.render(true, true, true, true, true, true, false, false, false,
                new ShizukuControlStatus.Status("", ShizukuControlStatus.Tone.SUCCESS));
        check("Toolkit connected".equals(plain(panel.toolkitValue)) && runsNote(panel).equals(ShizukuControlsView.runsAsNote()),
                "Connected root still shows startup message");
    }

    private void transitions() {
        ShizukuRunNotice note = new ShizukuRunNotice();
        int first = note.startRoot();
        check(note.text(null, false, false, false, 100).equals(ShizukuRootStart.STARTING), "Root pending");
        note.finishRoot(first, null, 120);
        check(note.text(null, true, false, false, 130).isEmpty(), "Server reply does not imply permission");
        check(note.text(ShizukuKind.ROOT, true, false, false, 140).isEmpty(), "No stale success after readiness");
        int next = note.startRoot();
        note.finishRoot(first, ShizukuRootStart.DENIED, 150);
        check(note.text(null, false, false, false, 160).equals(ShizukuRootStart.STARTING), "Old callback ignored");
        note.finishRoot(next, ShizukuRootStart.SHIZUKU_DENIED, 200);
        check(note.text(ShizukuKind.NO_ROOT, true, false, false, 210).equals(ShizukuRootStart.SHIZUKU_DENIED),
                "Keep denial while shell is connected");
        check(note.text(null, false, false, false, 200 + ShizukuRunNotice.RESULT_MS).isEmpty(), "Result expires");
        int abandoned = note.startRoot();
        note.clear();
        note.finishRoot(abandoned, ShizukuRootStart.DENIED, 300);
        check(note.text(null, false, false, false, 310).isEmpty(), "No stale reply after source change");
        note.noRoot(true, true, 400);
        check(note.text(ShizukuKind.ROOT, true, true, false, 410).equals(MainActivity.runsAsStopping()), "Waiting for stop");
        check(note.text(ShizukuKind.ROOT, true, false, true, 420).isEmpty(), "Unconfirmed stop stays unconfirmed");
        note.noRoot(true, true, 500);
        check(note.text(null, false, false, false, 530).equals(MainActivity.runsAsStartWireless()), "Stopped");
        check(note.text(null, true, false, false, 540).isEmpty(), "Server up, no stale stop");
        check(note.text(null, false, false, false, 550).isEmpty(), "Message does not return");
        note.noRoot(true, false, 600);
        check(note.text(ShizukuKind.ROOT, true, false, false, 601).equals(MainActivity.runsAsNeedsKey()), "Manual stop");
        check(note.text(ShizukuKind.NO_ROOT, true, false, false, 602).isEmpty(), "Shell clears manual instructions");
        note.noRoot(false, false, 700);
        check(note.text(ShizukuKind.SUI, true, false, false, 710).isEmpty(), "Sui supersedes wireless");
        for (var build : List.of(ShizukuBuildCatalog.NEXT, ShizukuBuildCatalog.THEDJCHI, ShizukuBuildCatalog.RIKKA)) {
            var on = new ShizukuBootStart.State(build, ShizukuSetupSteps.BOOT_ON);
            var off = new ShizukuBootStart.State(build, ShizukuSetupSteps.BOOT_OFF);
            var unknown = new ShizukuBootStart.State(build, ShizukuSetupSteps.BOOT_UNKNOWN);
            boolean fork = build != ShizukuBuildCatalog.RIKKA;
            check(on.wirelessLine().contains("Wi-Fi") == fork && (off.hint() != null) == fork, "Wireless " + build.id());
            check(on.rootLine().contains("root approval") && off.rootLine().contains("is off"), "Root " + build.id());
            check(!unknown.wirelessLine().contains("is on") && unknown.hint() == null, "Unknown " + build.id());
        }
        check(!ShizukuBootStart.State.UNKNOWN.wirelessLine().contains("is on"), "Unrecognized build");
    }

    private void setup() throws Exception {
        ShizukuSetupGuide.setWirelessChosen(activity, false);
        Host host = new Host();
        ShizukuSetupGuide guide = new ShizukuSetupGuide(activity, host);
        int w = Math.min(dp(1200), width - dp(48));
        layout(guide, w);
        SplitColumns columns = guide.findViewWithTag("main-shizuku-guide-root-choices");
        check(columns.getVisibility() == View.VISIBLE && columns.wide() == (width >= 1440), "Responsive choices " + width);
        check(columns.wide() ? columns.left.getRight() < columns.right.getLeft()
                : columns.left.getBottom() < columns.right.getTop(), "No overlap");
        View root = guide.findViewWithTag("main-shizuku-guide-root-start");
        View wireless = guide.findViewWithTag("main-shizuku-guide-wireless-start");
        check(root.getHeight() >= dp(48) && wireless.getHeight() >= dp(48), "Touch targets");
        check(!ShizukuSetupGuide.ROOT_BODY.contains("once") && !ShizukuSetupGuide.WIRELESS_BODY.contains("start it again"),
                "No blanket approval or restart promise");
        if (columns.wide()) check(root.getBottom() == wireless.getBottom(), "Bottom-aligned actions");
        visibleText(columns);
        shot(guide, "setup");
        root.performClick();
        TextView status = guide.findViewWithTag("main-shizuku-guide-root-status");
        check(!root.isEnabled() && host.reply != null, "Only mock start");
        wireless.performClick();
        host.reply.accept(ShizukuRootStart.DENIED);
        guide.findViewWithTag("main-shizuku-guide-root-instead-pair").performClick();
        check(status.getVisibility() == View.GONE && root.isEnabled(), "Late root reply stays hidden on return");
        host.sui = true;
        guide.render();
        check(guide.findViewWithTag("main-shizuku-guide-sui").getVisibility() == View.VISIBLE
                && guide.findViewWithTag("main-shizuku-guide-steps").getVisibility() == View.GONE, "Sui skips pairing");
    }

    private void controls() throws Exception {
        int w = Math.min(dp(720), width - dp(48));
        ShizukuControlsView panel = new ShizukuControlsView(activity, true);
        panel.scroll.setMaximumHeight(dp(4000));
        var on = new ShizukuBootStart.State(ShizukuBuildCatalog.THEDJCHI, ShizukuSetupSteps.BOOT_ON);
        panel.setKind(ShizukuKind.ROOT);
        panel.setRootFeatures(ShizukuKind.ROOT.rootFeatures(true, true));
        panel.setStartup(true, on, ShizukuKind.ROOT);
        panel.setRunsAs(true, true, ShizukuKind.ROOT, false, null);
        var ok = new ShizukuControlStatus.Status("", ShizukuControlStatus.Tone.SUCCESS);
        panel.render(true, true, true, true, true, true, false, false, false, ok);
        layout(panel, w);
        check(panel.restart.isEnabled() && panel.stop.isEnabled() && panel.restart != panel.stop, "Distinct actions");
        check(panel.findViewWithTag("shizuku-auth-section").getVisibility() == View.GONE, "Saved key folded");
        check("Replace key".equals(plain(panel.save)) && panel.keyField.length() == 0, "Explicit empty replacement");
        shot(panel, "root");
        panel.setKind(null);
        panel.setRootFeatures("");
        panel.setRunsAs(true, true, null, false, null);
        panel.setStartup(true, on, null);
        panel.render(true, true, false, false, true, true, false, false, false,
                ShizukuControlStatus.describe(true, true, false, false, false, "", false, "", "", true));
        layout(panel, w);
        check(panel.authorize.getVisibility() == View.VISIBLE && panel.authorize.isEnabled()
                && panel.reconnect.getVisibility() == View.GONE && plain(panel.toolkitValue).contains("permission"),
                "Permission takes priority");
        check(panel.detail.getVisibility() == View.GONE, "Permission appears once");
        shot(panel, "permission");
        panel.render(true, true, true, false, true, true, false, false, false, ok);
        check(panel.reconnect.getVisibility() == View.VISIBLE && panel.authorize.getVisibility() == View.GONE, "Reconnect");
        panel.setKind(ShizukuKind.NO_ROOT);
        panel.setStartup(true, on, ShizukuKind.NO_ROOT);
        check(panel.connectionHelp("").contains("Wi-Fi"), "Wireless startup");
        panel.setKind(ShizukuKind.SUI);
        panel.setStartup(true, on, ShizukuKind.SUI);
        panel.render(true, false, false, false, true, true, false, false, false, ok);
        check(panel.start.getVisibility() == View.GONE && !panel.connectionHelp("").contains("Wi-Fi"),
                "No app start or wireless advice for Sui");
        panel.dispose();
    }

    private void search() {
        for (String query : List.of("shizuku access level", "shizuku start on boot", "shizuku replace key", "shizuku shell")) {
            var found = SettingsSearch.search(query);
            check(!found.isEmpty() && AllSettingsCatalog.rows().stream().anyMatch(r -> r.name().equals("Manage Shizuku")
                    && r.foundIn(found)), "Both searches " + query);
        }
    }

    private int dp(int value) { return PodUi.dp(activity, value); }

    private void visibleText(View v) {
        if (v.getVisibility() != View.VISIBLE) return;
        if (v instanceof TextView tv) {
            var lines = tv.getLayout();
            check(lines != null && lines.getHeight() <= tv.getHeight(), "Height " + plain(tv));
            for (int i=0; i<lines.getLineCount(); i++)
                check(lines.getEllipsisCount(i) == 0 && lines.getLineRight(i) <= tv.getWidth()+1, "Width " + plain(tv));
        }
        if (v instanceof ViewGroup g) for (int i=0; i<g.getChildCount(); i++) visibleText(g.getChildAt(i));
    }

    private void layout(View v, int w) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
    }

    private void shot(View v, String name) throws Exception {
        Bitmap image = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(0xff050506);
        v.draw(canvas);
        try (var out = new FileOutputStream(new File(folder, "shizuku-" + name + "-" + width + ".png"))) {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Screenshot");
        } finally { image.recycle(); }
    }
}
