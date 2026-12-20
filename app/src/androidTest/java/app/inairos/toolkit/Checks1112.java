package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1112: Shizuku's kind (no root, root, Sui) in the status lines, the root features for any root helper, the setup
 * guide's root path (Install · Start, Start with root first) and Sui path (one Allow), the Runs as and Use rows in
 * Shizuku controls, the root dock refresh, and the searches.
 */
final class Checks1112 {
    private Checks1112() {}

    static String run(Instrumentation test) throws Exception {
        // First, so exact 1111 fails here: it has no Shizuku kinds.
        try {
            Class.forName("app.inairos.toolkit.ShizukuKind");
        } catch (ClassNotFoundException older) {
            throw new AssertionError("No Shizuku kind (no root, root, Sui)");
        }
        int pure = pure();
        int search = search();
        Context app = test.getTargetContext();
        File folder = new File(app.getExternalFilesDir(null), "audit/checks1112");
        require(folder.isDirectory() || folder.mkdirs(), "Preview directory");
        int ui = ui(test, folder);
        return pure + " kind and policy checks, " + search + " search checks, " + ui + " guide and controls checks";
    }

    // ----- Labels and policies -----

    private static int pure() {
        int n = 0;
        require(ShizukuKind.of(2000, false) == ShizukuKind.NO_ROOT && ShizukuKind.of(2000, true) == ShizukuKind.NO_ROOT,
                "A shell helper is Shizuku without root");
        require(ShizukuKind.of(0, false) == ShizukuKind.ROOT && ShizukuKind.of(0, true) == ShizukuKind.SUI,
                "A root helper is Shizuku with root, or Sui when Sui gave the interface");
        n += 2;
        require("no root".equals(ShizukuKind.NO_ROOT.label) && "root".equals(ShizukuKind.ROOT.label)
                && "Sui".equals(ShizukuKind.SUI.label), "Main page labels: Connected · no root / root / Sui");
        require("Runs without root".equals(ShizukuKind.NO_ROOT.podLine) && "Runs as root".equals(ShizukuKind.ROOT.podLine)
                && "Through Sui".equals(ShizukuKind.SUI.podLine), "Pod page grey lines as in the mockup");
        require("Shizuku".equals(ShizukuKind.ROOT.name) && "Sui".equals(ShizukuKind.SUI.name), "Who Toolkit connects through");
        n += 3;
        require(!ShizukuKind.NO_ROOT.root() && ShizukuKind.ROOT.root() && ShizukuKind.SUI.root(), "Root kinds");
        require(ShizukuKind.ROOT.rootFeatures(false, true).equals(ShizukuKind.ROOT_FEATURES)
                && ShizukuKind.SUI.rootFeatures(true, false).equals(ShizukuKind.ROOT_FEATURES),
                "Root kinds list the root features; Sui always starts on boot");
        require(ShizukuKind.ROOT.rootFeatures(true, false).equals(ShizukuKind.ROOT_FEATURES_NO_BOOT)
                && !ShizukuKind.ROOT_FEATURES_NO_BOOT.contains("start on boot"),
                "Shizuku with root and its Start on boot off: no start-on-boot promise");
        require(ShizukuKind.NO_ROOT.rootFeatures(true, true).equals(ShizukuKind.NO_ROOT_HINT)
                && ShizukuKind.NO_ROOT.rootFeatures(false, true).isEmpty(),
                "Without root: a hint only on a rooted Pod, nothing otherwise");
        n += 4;

        PodAccessState state = new PodAccessState();
        state.root = false;
        state.ready = true;
        state.shizukuKindLine = ShizukuKind.ROOT.podLine;
        require("Runs as root".equals(state.toolkitLine()), "Pod page: the kind replaces Toolkit · Connected");
        state.ready = false;
        require(state.toolkitLine().startsWith("Toolkit · "), "Not connected: Toolkit's line as before");
        state.root = true;
        state.ready = true;
        require(state.toolkitLine().equals("Toolkit · Connected"), "The Root side keeps its line");
        n += 3;

        require(ShizukuSetupSteps.neighbour(0, 1, true) == 2 && ShizukuSetupSteps.neighbour(2, -1, true) == 0,
                "The root path skips Pair both ways");
        require(ShizukuSetupSteps.neighbour(0, 1, false) == 1 && ShizukuSetupSteps.neighbour(2, -1, false) == 1,
                "Wireless debugging keeps Pair");
        require("Step 1 of 2".equals(ShizukuSetupSteps.stepCount(0, true))
                && "Step 2 of 2".equals(ShizukuSetupSteps.stepCount(2, true))
                && "Step 3 of 3".equals(ShizukuSetupSteps.stepCount(2, false)), "Step counts on each path");
        n += 3;

        require(DockRefreshIdentityPolicy.accepts(2000, false) && DockRefreshIdentityPolicy.accepts(0, false)
                && DockRefreshIdentityPolicy.accepts(0, true), "Dock refresh takes Shizuku with root and Sui too");
        require(!DockRefreshIdentityPolicy.accepts(2000, true) && !DockRefreshIdentityPolicy.accepts(10_253, false)
                && !DockRefreshIdentityPolicy.accepts(1000, false), "Any other helper identity is still refused");
        n += 2;

        require(ShizukuRootStart.safePath("/data/app/~~Ab12_-=/moe.shizuku.privileged.api-Xy+9==/lib/arm64/libshizuku.so"),
                "The Pod's own starter path is accepted");
        require(!ShizukuRootStart.safePath("/data/local/tmp/libshizuku.so")
                && !ShizukuRootStart.safePath("/data/app/x/lib/arm64/libshizuku.so'; reboot; '")
                && !ShizukuRootStart.safePath("/data/app/x/../../local/tmp/lib/libshizuku.so")
                && !ShizukuRootStart.safePath("/data/app/x/lib/arm64/libother.so") && !ShizukuRootStart.safePath(null),
                "Only a starter inside an app folder, nothing that could leave its quotes");
        require(ShizukuRootStart.safeApk("/data/app/~~Ab12_-=/moe.shizuku.privileged.api-Xy+9==/base.apk")
                && !ShizukuRootStart.safeApk("/data/local/tmp/base.apk")
                && !ShizukuRootStart.safeApk("/data/app/x//base.apk")
                && !ShizukuRootStart.safeApk("/data/app/x/split_config.apk"), "The starter gets only its own install's APK");
        ShizukuRootStart.Install install = new ShizukuRootStart.Install(null,
                "/data/app/~~A=/moe.shizuku.privileged.api-B==/base.apk",
                "/data/app/~~A=/moe.shizuku.privileged.api-B==/lib/arm64/libshizuku.so", 1L, 2L, 10271);
        require(ShizukuRootStart.command(install).equals("/system/bin/timeout -s KILL 30 "
                        + "'/data/app/~~A=/moe.shizuku.privileged.api-B==/lib/arm64/libshizuku.so' "
                        + "'--apk=/data/app/~~A=/moe.shizuku.privileged.api-B==/base.apk'"),
                "The starter is killed after 30 s and handed the verified APK: " + ShizukuRootStart.command(install));
        n += 4;

        require(!ShizukuSource.pending(false, true, true) && !ShizukuSource.pending(false, false, false)
                && !ShizukuSource.pending(true, false, true), "No restart needed when the choice is in use");
        require(ShizukuSource.pending(true, true, true) && ShizukuSource.pending(false, false, true),
                "A changed Sui or app choice waits for Toolkit's restart");
        n += 2;
        return n;
    }

    // ----- Searches -----

    private static int search() {
        int n = 0;
        for (String[] query : new String[][]{{"sui", "Sui"}, {"start with root", "Shizuku with root"},
                {"runs as root", "Shizuku with root"}, {"magisk module", "Sui"}}) {
            var found = SettingsSearch.search(query[0]);
            require(found.stream().anyMatch(e -> e.title().equals(query[1])), "The main search: " + query[0]);
            // Parts of the Shizuku controls are listed inside its row (AllSettingsCatalog.PART_OF).
            require(AllSettingsCatalog.rows().stream().anyMatch(r -> "Manage Shizuku".equals(r.name())
                    && r.foundIn(found) && r.also().stream().anyMatch(e -> e.title().equals(query[1]))),
                    "All settings finds " + query[1] + " in Manage Shizuku");
            n += 2;
        }
        require(AllSettingsCatalog.PART_OF.get("Shizuku with root").equals("Manage Shizuku")
                && AllSettingsCatalog.PART_OF.get("Sui").equals("Manage Shizuku"), "Both rows belong to Manage Shizuku");
        n++;
        return n;
    }

    // ----- Setup guide and Shizuku controls -----

    private static final class Host implements ShizukuSetupGuide.Host {
        boolean installed, running, rooted, sui;
        int controls, rootStarts, allows, apps;
        String rootReply;
        @Override public void openShizukuControls() { controls++; }
        @Override public boolean shizukuInstalled() { return installed; }
        @Override public boolean shizukuRunning() { return running; }
        @Override public ShizukuBuildChooser newBuildChooser() { return null; }
        @Override public void openPage(String url) {}
        @Override public boolean podRooted() { return rooted; }
        @Override public boolean suiFound() { return sui; }
        @Override public void startWithRoot(java.util.function.Consumer<String> reply) { rootStarts++; reply.accept(rootReply); }
        @Override public void allowSui() { allows++; }
        @Override public void useShizukuApp() { apps++; }
    }

    private static int ui(Instrumentation test, File folder) throws Exception {
        Context app = test.getTargetContext();
        SharedPreferences store = app.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        Map<String, ?> before = new HashMap<>(store.getAll());
        store.edit().remove("wireless_chosen").commit();
        Activity activity = test.startActivitySync(new Intent(app, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        int[] count = new int[1];
        test.runOnMainSync(() -> {
            try {
                count[0] = guide(activity, folder) + controls(activity, folder);
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                activity.finish();
            }
        });
        test.waitForIdleSync();
        SharedPreferences.Editor editor = store.edit().clear();
        for (Map.Entry<String, ?> entry : before.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean flag) editor.putBoolean(entry.getKey(), flag);
            else if (value instanceof Long number) editor.putLong(entry.getKey(), number);
            else if (value instanceof Integer number) editor.putInt(entry.getKey(), number);
            else if (value instanceof String text) editor.putString(entry.getKey(), text);
        }
        editor.commit();
        if (failure.get() instanceof AssertionError assertion) throw assertion;
        if (failure.get() != null) throw new AssertionError(failure.get());
        return count[0];
    }

    private static int guide(Activity activity, File folder) throws Exception {
        int n = 0;
        Host host = new Host();
        host.rooted = true;
        ShizukuSetupGuide guide = new ShizukuSetupGuide(activity, host);
        TextView counter = guide.findViewWithTag("main-shizuku-guide-step-count");
        View pair = guide.findViewWithTag("main-shizuku-guide-step:1");
        View choices = guide.findViewWithTag("main-shizuku-guide-root-choices");
        View why = guide.findViewWithTag("main-shizuku-guide-start-why");
        View instead = guide.findViewWithTag("main-shizuku-guide-root-instead");
        require("Step 1 of 2".equals(plain(counter.getText())) && pair.getVisibility() == View.GONE,
                "Rooted Pod: Install · Start, no Pair circle: " + counter.getText());
        n++;
        host.installed = true;
        guide.render();
        int width = Math.min(dp(activity, 1200), activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 48));
        layout(guide, width);
        require("Step 2 of 2".equals(plain(counter.getText())) && choices.getVisibility() == View.VISIBLE
                && why.getVisibility() == View.GONE && instead.getVisibility() == View.GONE,
                "Installed: the Start step shows the two cards");
        save(guide, folder, "guide-root-choices");
        n++;
        View rootStart = guide.findViewWithTag("main-shizuku-guide-root-start");
        TextView rootStatus = guide.findViewWithTag("main-shizuku-guide-root-status");
        host.rootReply = ShizukuRootStart.DENIED;
        rootStart.performClick();
        require(host.rootStarts == 1 && ShizukuRootStart.DENIED.equals(plain(rootStatus.getText()))
                && rootStatus.getCurrentTextColor() == PodUi.WARNING && rootStart.isEnabled(),
                "Start with root: a refusal shows in amber and the button comes back");
        host.rootReply = null;
        rootStart.performClick();
        require(host.rootStarts == 2 && ShizukuRootStart.STARTED.equals(plain(rootStatus.getText()))
                && rootStatus.getCurrentTextColor() == PodUi.SUCCESS, "Start with root: started");
        n += 2;
        guide.findViewWithTag("main-shizuku-guide-wireless-start").performClick();
        layout(guide, width);
        View insteadPair = guide.findViewWithTag("main-shizuku-guide-root-instead-pair");
        require(ShizukuSetupGuide.wirelessChosen(activity) && pair.getVisibility() == View.VISIBLE
                && "Step 2 of 3".equals(plain(counter.getText())), "Pair and start: the Pair step comes back");
        require(insteadPair.getVisibility() == View.VISIBLE, "The Pair step has Start with root instead too");
        n += 2;
        require(instead.getVisibility() == View.VISIBLE && choices.getVisibility() == View.GONE
                && why.getVisibility() == View.VISIBLE, "Wireless path: Start step as before, with Start with root instead");
        instead.performClick();
        layout(guide, width);
        require(!ShizukuSetupGuide.wirelessChosen(activity) && pair.getVisibility() == View.GONE
                && choices.getVisibility() == View.VISIBLE, "Start with root instead: back to the two cards");
        n += 2;
        // Pair again (or Shizuku's pairing notification) on a rooted Pod goes to the Pair step on the wireless path.
        ShizukuSetupGuide.setWirelessChosen(activity, false);
        guide.showPairing();
        require(ShizukuSetupGuide.wirelessChosen(activity) && pair.getVisibility() == View.VISIBLE,
                "Every pairing entry picks wireless debugging");
        n++;
        host.rooted = false;
        guide.render();
        require(pair.getVisibility() == View.VISIBLE && choices.getVisibility() == View.GONE
                && "Step 2 of 3".equals(plain(counter.getText())), "Not rooted: today's three steps");
        n++;

        host.sui = true;
        guide.render();
        layout(guide, width);
        View sui = guide.findViewWithTag("main-shizuku-guide-sui");
        View steps = guide.findViewWithTag("main-shizuku-guide-steps");
        View appLink = guide.findViewWithTag("main-shizuku-guide-sui-app");
        require(sui.getVisibility() == View.VISIBLE && steps.getVisibility() == View.GONE
                && "Sui found".equals(plain(counter.getText())) && appLink.getVisibility() == View.VISIBLE,
                "Sui found: one card, no steps, and the Shizuku app link while the app is installed");
        for (int i = 0; i < 3; i++)
            require(guide.findViewWithTag("main-shizuku-guide-page:" + i).getVisibility() == View.GONE, "No step pages");
        save(guide, folder, "guide-sui");
        guide.findViewWithTag("main-shizuku-guide-sui-allow").performClick();
        TextView suiStatus = guide.findViewWithTag("main-shizuku-guide-sui-status");
        require(host.allows == 1 && suiStatus.getVisibility() == View.VISIBLE
                && ShizukuSetupGuide.SUI_ALLOWING.equals(plain(suiStatus.getText())), "Allow Toolkit asks Sui");
        appLink.performClick();
        require(host.apps == 1 && ShizukuSetupGuide.SUI_APP_PENDING.equals(plain(suiStatus.getText())),
                "Use the Shizuku app instead: saved for the next start");
        host.installed = false;
        guide.render();
        require(appLink.getVisibility() == View.GONE, "No app link without the Shizuku app");
        n += 4;
        return n;
    }

    private static int controls(Activity activity, File folder) throws Exception {
        int n = 0;
        int width = Math.min(dp(activity, 720), activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 48));
        ShizukuControlsView view = new ShizukuControlsView(activity, false);
        view.scroll.setMaximumHeight(dp(activity, 4000));
        View runsAs = view.findViewWithTag("shizuku-runs-as");
        View use = view.findViewWithTag("shizuku-use");
        TextView service = view.findViewWithTag("shizuku-service-state");
        TextView toolkit = view.findViewWithTag("shizuku-toolkit-state");
        ShizukuControlStatus.Status ok = new ShizukuControlStatus.Status("", ShizukuControlStatus.Tone.SUCCESS);
        require(runsAs.getVisibility() == View.GONE && use.getVisibility() == View.GONE, "Both rows start hidden");
        view.setRunsAs(false, true, ShizukuKind.NO_ROOT, false, null);
        require(runsAs.getVisibility() == View.GONE, "Not rooted: no Runs as row");
        view.setRunsAs(true, true, ShizukuKind.NO_ROOT, false, null);
        require(runsAs.getVisibility() == View.GONE && view.findViewWithTag("shizuku-advanced").performClick(),
                "Open manual startup only when requested");
        n++;
        require(runsAs.getVisibility() == View.VISIBLE && view.runsAsNoRoot.isSelected() && !view.runsAsRoot.isSelected()
                && view.runsAsRoot.isEnabled(), "Rooted Pod, no root: No root selected, Root ready to tap");
        n += 3;
        view.setKind(ShizukuKind.ROOT);
        view.setRunsAs(true, true, ShizukuKind.ROOT, false, ShizukuRootStart.STARTED);
        view.render(true, true, true, true, true, true, false, false, false, ok);
        layout(view, width);
        require(view.runsAsRoot.isSelected() && "Running as root".equals(plain(service.getText()))
                && "Toolkit connected".equals(plain(toolkit.getText())), "Root: selected and named in the status card");
        save(view, folder, "controls-runs-as-root");
        view.setRunsAs(true, true, null, true, ShizukuRootStart.STARTING);
        require(!view.runsAsRoot.isEnabled() && !view.runsAsNoRoot.isEnabled() && !view.runsAsRoot.isSelected(),
                "While starting: nothing selected, both wait");
        n += 2;
        view.setKind(ShizukuKind.SUI);
        view.setRunsAs(true, true, ShizukuKind.SUI, false, null);
        view.setUse(true, true, false);
        view.render(true, true, true, true, false, false, false, false, false, ok);
        layout(view, width);
        require(use.getVisibility() == View.VISIBLE && view.useSui.isSelected() && !view.useApp.isSelected(),
                "Sui and the app: Use row with Sui selected");
        require(!view.runsAsRoot.isEnabled() && !view.runsAsNoRoot.isEnabled(), "Sui always runs as root");
        require("Sui running".equals(plain(service.getText())) && "Toolkit connected through Sui".equals(plain(toolkit.getText())),
                "Sui named in the status card");
        View stop = (View) view.stop.getParent();
        require(stop.getVisibility() == View.GONE, "No Restart or Stop for Sui");
        save(view, folder, "controls-sui");
        n += 4;
        view.setUse(true, false, true);
        require(view.useApp.isSelected() && plain(((TextView) ((ViewGroup) use).getChildAt(2)).getText())
                .startsWith("Restart Toolkit to switch"), "A changed choice says it applies after a restart");
        view.setUse(false, false, false);
        require(use.getVisibility() == View.GONE, "Use row hidden without both");
        n += 2;
        return n;
    }

    // ----- Helpers -----

    private static void layout(View view, int width) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        view.layout(0, 0, view.getMeasuredWidth(), view.getMeasuredHeight());
    }

    private static void save(View view, File folder, String name) throws Exception {
        if (view.getWidth() <= 0 || view.getHeight() <= 0) return;
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.rgb(5, 5, 6));
        view.draw(canvas);
        try (FileOutputStream out = new FileOutputStream(new File(folder, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
        bitmap.recycle();
    }

    private static int dp(Context context, float value) { return PodUi.dp(context, value); }

    /** Reading text joins its last words with no-break spaces. */
    private static String plain(CharSequence text) {
        return text == null ? "" : text.toString().replace(LastWords.NO_BREAK, ' ');
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
