package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/**
 * Trust on first download for the custom Shizuku GitHub source, and a lone action in its row in the
 * middle. The downloaded APK is held until trusted or declined; trusting saves its certificate's fingerprint and keeps
 * the same bytes for the usual checked install; declining or a source change saves nothing.
 */
final class Trust961Fixture {
    static final String FIXTURE = "/data/local/tmp/toolkit-shizuku-next-fixture.apk";
    private final Instrumentation inst;
    private final Context context;
    private final ShizukuBuildInstaller installer;
    private int checks;

    private Trust961Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
        this.installer = ShizukuBuildInstaller.get(context);
    }

    static int run(Instrumentation inst) throws Exception {
        Trust961Fixture fixture = new Trust961Fixture(inst);
        fixture.pure();
        ShizukuBuildCatalog.Build previous = CustomShizukuSource.load(fixture.context);
        try {
            fixture.fixtureApk();
            fixture.decline();
            fixture.accept();
            fixture.sourceChanged();
            fixture.dialog();
        } finally {
            fixture.reset();
            CustomShizukuSource.save(fixture.context, previous);
        }
        fixture.alignedActions();
        fixture.runButtons();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    // ---- Pure ----

    private void pure() {
        String hex = "0123456789abcdef".repeat(4);
        String formatted = ShizukuBuildChooser.formatFingerprint(hex);
        String[] lines = formatted.split("\n");
        check(lines.length == 4 && lines[0].equals("01:23:45:67:89:AB:CD:EF"), "Fingerprint in four lines of eight pairs");
        String next = ShizukuBuildCatalog.NEXT.signerSha256();
        check(ShizukuBuildChooser.trustNotes(next, null).contains(ShizukuBuildCatalog.NEXT.fullName()),
                "A built-in build's certificate is named");
        check(ShizukuBuildChooser.trustNotes(hex, hex).contains("Your installed Shizuku has this certificate"),
                "Same certificate as the installed Shizuku");
        check(ShizukuBuildChooser.trustNotes(hex, next).contains("different certificate")
                        && ShizukuBuildChooser.trustNotes(hex, next).contains("removes it first"),
                "A different installed certificate is removed first, after its own question");
        check(ShizukuBuildChooser.trustNotes(hex, null).isEmpty(), "Nothing extra for an unknown publisher");
        check(ShizukuBuildInstaller.trustRefusal(null) != null, "An unreadable download is refused");
        PackageInfo toolkit = ShizukuSigners.archive(context.getPackageManager(), context.getApplicationInfo().sourceDir);
        check(toolkit != null && ShizukuBuildInstaller.trustRefusal(toolkit).contains("isn't Shizuku"),
                "Another app is refused");
        check(AppRowGrid.rowStart(true, 2, 1, 700, 300) == 200 && AppRowGrid.rowStart(true, 3, 1, 920, 300) == 310,
                "A lone tile sits in the middle");
        check(AppRowGrid.rowStart(true, 3, 2, 920, 300) == 0 && AppRowGrid.rowStart(false, 2, 1, 700, 300) == 0
                        && AppRowGrid.rowStart(true, 1, 1, 300, 300) == 0,
                "Rows of two, other grids and one column keep the left edge");
        String plain = ShizukuBuildChooser.plainFingerprintNote(hex.toUpperCase(java.util.Locale.ROOT));
        check(plain.contains("lowercase without colons (01234567…)") && plain.contains("same number"),
                "The question says a lowercase fingerprint without colons is the same number: " + plain);
        // Run now follows INAIR's window mode (an automation with only Single-window actions).
        PerAppAutomationSettings.Rule single = PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.LANDSCAPE);
        check(PerAppAutomationsActivity.runsInMode(S, single) && !PerAppAutomationsActivity.runsInMode(M, single),
                "Only Single-window actions: Run now in Single-window, greyed out in Multi-window");
        check(PerAppAutomationsActivity.runsInMode(0, single), "With the mode unknown it stays on");
        PerAppAutomationSettings.Rule fan = PerAppAutomationSettings.DEFAULT.withFan(1);
        check(PerAppAutomationsActivity.runsInMode(S, fan) && PerAppAutomationsActivity.runsInMode(M, fan),
                "Fan mode is the same in both modes");
        PerAppAutomationSettings.Rule position = PerAppAutomationSettings.DEFAULT.withPosition(WindowPositionRules.CENTER);
        check(!PerAppAutomationsActivity.runsInMode(S, position) && PerAppAutomationsActivity.runsInMode(M, position),
                "Window position is Multi-window only");
        ConnectAutomation.Modes trigger = new ConnectAutomation.Modes(
                ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS), ConnectAutomation.DEFAULT);
        check(PerAppAutomationsActivity.runsInMode(S, trigger) && !PerAppAutomationsActivity.runsInMode(M, trigger)
                        && PerAppAutomationsActivity.runsInMode(0, trigger),
                "A display automation set only for Single-window");
        check("Nothing set for Multi-window".equals(AutomationPicker.modeNote(ExternalShortcutPolicy.MULTI)),
                "The note says which mode has nothing set");
    }

    private static final String CHROME = "com.android.chrome";
    private static final int S = PerAppAutomationSettings.SINGLE, M = PerAppAutomationSettings.MULTI;

    // ---- The held download ----

    private PackageInfo fixtureInfo;
    private String fixtureSigner, fixtureSha;
    private long fixtureSize;

    private void fixtureApk() throws Exception {
        File apk = new File(FIXTURE);
        check(apk.isFile(), "The Shizuku fixture APK is present");
        fixtureInfo = ShizukuSigners.archive(context.getPackageManager(), FIXTURE);
        check(ShizukuBuildInstaller.trustRefusal(fixtureInfo) == null, "A Shizuku APK with one certificate can be trusted");
        fixtureSigner = ShizukuSigners.signer(fixtureInfo);
        check(ShizukuBuildCatalog.NEXT.signerSha256().equals(fixtureSigner), "Its certificate is read from the APK");
        fixtureSha = ShizukuSigners.hex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(apk.toPath())));
        fixtureSize = apk.length();
    }

    private File staged() throws Exception {
        return ((ShizukuApkStore) field(installer, "apkStore")).stagedFile();
    }

    /** The installer as after a first download of {@code build}: the APK staged and held for the trust question. */
    private ShizukuBuildInstaller.TrustCandidate hold(ShizukuBuildCatalog.Build build) throws Exception {
        Files.copy(new File(FIXTURE).toPath(), staged().toPath(), StandardCopyOption.REPLACE_EXISTING);
        ShizukuReleaseClient.Release release = new ShizukuReleaseClient.Release(build.id(), "v14.0.36", "v14.0.36",
                "2026-11-25T00:00:00Z", build.releasesUrl() + "/tag/v14.0.36", "", "", "manager.apk",
                build.releasesUrl() + "/download/v14.0.36/manager.apk", fixtureSize, 1L, fixtureSha,
                System.currentTimeMillis());
        ShizukuBuildInstaller.TrustCandidate candidate = new ShizukuBuildInstaller.TrustCandidate(build, release,
                fixtureSha, fixtureSigner, fixtureInfo.versionName, fixtureInfo.getLongVersionCode());
        inst.runOnMainSync(() -> {
            try {
                set(installer, "trust", candidate);
                set(installer, "jobBuild", build);
                set(installer, "phase", ShizukuBuildInstaller.Phase.TRUST);
            } catch (ReflectiveOperationException failed) {
                throw new RuntimeException(failed);
            }
        });
        return candidate;
    }

    private void decline() throws Exception {
        ShizukuBuildCatalog.Build unsigned = CustomShizukuSource.parse("https://github.com/example/trustcheck", "");
        CustomShizukuSource.save(context, unsigned);
        ShizukuBuildInstaller.TrustCandidate candidate = hold(unsigned);
        boolean[] state = new boolean[3];
        inst.runOnMainSync(() -> {
            state[0] = installer.trustCandidate() == candidate && installer.busy() && installer.canCancel();
            installer.declineTrust();
            state[1] = installer.trustCandidate() == null && installer.phase() == ShizukuBuildInstaller.Phase.IDLE;
        });
        check(state[0], "The held download is waiting for the question and blocks other installs");
        check(state[1], "Declining ends it");
        check(await(() -> !staged().exists()), "Declining deletes the download");
        check(unsigned.equals(CustomShizukuSource.load(context)), "Declining saves nothing");
    }

    private void accept() throws Exception {
        ShizukuBuildCatalog.Build unsigned = CustomShizukuSource.parse("https://github.com/example/trustcheck", "");
        CustomShizukuSource.save(context, unsigned);
        ShizukuBuildInstaller.TrustCandidate candidate = hold(unsigned);
        ShizukuBuildCatalog.Build[] result = new ShizukuBuildCatalog.Build[1];
        boolean[] called = new boolean[1];
        inst.runOnMainSync(() -> installer.acceptTrust(candidate, trusted -> { result[0] = trusted; called[0] = true; }));
        check(await(() -> called[0]), "Trusting finishes");
        ShizukuBuildCatalog.Build trusted = result[0];
        check(trusted != null && fixtureSigner.equals(trusted.signerSha256()), "Trusting saves the APK's fingerprint");
        check(trusted.equals(CustomShizukuSource.load(context)) && trusted.pageUrl().equals(unsigned.pageUrl()),
                "...for the same repository");
        ShizukuReleaseClient.Release[] kept = new ShizukuReleaseClient.Release[1];
        inst.runOnMainSync(() -> kept[0] = installer.release(trusted));
        check(kept[0] != null && kept[0].buildId().equals(trusted.id()), "The release carries over to the trusted source");
        ShizukuApkStore.Saved saved = ((ShizukuApkStore) field(installer, "apkStore")).find(kept[0]);
        check(saved != null && saved.sha256().equals(fixtureSha), "The same downloaded bytes are kept for the install");
        check(!staged().exists() && installer.phase() == ShizukuBuildInstaller.Phase.IDLE, "Nothing is left held");
    }

    private void sourceChanged() throws Exception {
        ShizukuBuildCatalog.Build unsigned = CustomShizukuSource.parse("https://github.com/example/trustcheck", "");
        CustomShizukuSource.save(context, unsigned);
        ShizukuBuildInstaller.TrustCandidate candidate = hold(unsigned);
        ShizukuBuildCatalog.Build other = CustomShizukuSource.parse("https://github.com/example/othersource", "");
        CustomShizukuSource.save(context, other);
        ShizukuBuildCatalog.Build[] result = new ShizukuBuildCatalog.Build[1];
        boolean[] called = new boolean[1];
        inst.runOnMainSync(() -> installer.acceptTrust(candidate, trusted -> { result[0] = trusted; called[0] = true; }));
        check(await(() -> called[0]) && result[0] == null, "A source changed meanwhile can't be trusted");
        check(other.equals(CustomShizukuSource.load(context)) && installer.phase() == ShizukuBuildInstaller.Phase.FAILED,
                "...and nothing is saved for it");
        check(await(() -> !staged().exists()), "...and the download is deleted");
    }

    // ---- The question ----

    private void dialog() throws Exception {
        ShizukuBuildCatalog.Build unsigned = CustomShizukuSource.parse("https://github.com/example/trustcheck", "");
        CustomShizukuSource.save(context, unsigned);
        Activity activity = inst.startActivitySync(new Intent(context, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            hold(unsigned);
            Throwable[] failure = new Throwable[1];
            inst.runOnMainSync(() -> {
                try {
                    ShizukuBuildChooser.Host host = new ShizukuBuildChooser.Host() {
                        @Override public boolean helperReady() { return false; }
                        @Override public boolean rootHelperReady() { return false; }
                        @Override public boolean shizukuSelected() { return true; }
                        @Override public PrivilegeBridge bridge() { return null; }
                        @Override public Activity activity() { return activity; }
                        @Override public void openPage(String url) { throw new AssertionError("Unexpected browser launch"); }
                        @Override public int maxDialogHeight() { return 600; }
                    };
                    ShizukuBuildChooser chooser = new ShizukuBuildChooser(activity, host);
                    Field selected = ShizukuBuildChooser.class.getDeclaredField("selected");
                    selected.setAccessible(true);
                    selected.setInt(chooser, ShizukuBuildCatalog.BUILDS.size());
                    Field userChose = ShizukuBuildChooser.class.getDeclaredField("userChose");
                    userChose.setAccessible(true);
                    userChose.setBoolean(chooser, true);
                    ((ViewGroup) activity.findViewById(android.R.id.content)).addView(chooser,
                            new FrameLayout.LayoutParams(-1, -2));
                    chooser.refresh();
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            check(await(() -> hasText(ShizukuBuildChooser.TRUST_TITLE)), "The trust question opens");
            String firstLine = ShizukuBuildChooser.formatFingerprint(fixtureSigner).split("\n")[0];
            boolean[] shown = new boolean[2];
            inst.runOnMainSync(() -> {
                shown[0] = containsText("Signing certificate (SHA-256):") && containsText(firstLine);
                shown[1] = containsText(ShizukuBuildCatalog.NEXT.fullName());
            });
            check(shown[0], "It shows the downloaded APK's fingerprint");
            check(shown[1], "...and that it's the same certificate as a built-in build");
            boolean[] plain = new boolean[1];
            inst.runOnMainSync(() -> plain[0] = containsText("lowercase without colons ("
                    + fixtureSigner.substring(0, 8).toLowerCase(java.util.Locale.ROOT) + "…)"));
            check(plain[0], "...and that it may be written in lowercase without colons");
            capture("trust-961-dialog");
            inst.runOnMainSync(() -> {
                View cancel = button("Cancel");
                if (cancel != null) cancel.performClick();
            });
            check(await(() -> installer.phase() == ShizukuBuildInstaller.Phase.IDLE), "Cancel declines");
            check(unsigned.equals(CustomShizukuSource.load(context)), "...and saves nothing");
        } finally {
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- A lone shortcut in the first column ----

    private void alignedActions() throws Exception {
        Method show = ButtonRemappingActivity.class.getDeclaredMethod("showActionChoices", boolean.class, int.class);
        show.setAccessible(true);
        Activity page = inst.startActivitySync(new Intent(context, ButtonRemappingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        try {
            Exception[] failure = new Exception[1];
            inst.runOnMainSync(() -> {
                try { show.invoke(page, true, 1); } catch (Exception e) { failure[0] = e; }
            });
            if (failure[0] != null) throw failure[0];
            check(await(() -> global("shortcut-menu-choice-0") != null), "The action list opens");
            int width = context.getResources().getDisplayMetrics().widthPixels;
            int[] edges = new int[4];
            inst.runOnMainSync(() -> {
                View tile = global("shortcut-menu-choice-0");
                View grid = (View) tile.getParent();
                edges[0] = tile.getLeft();
                edges[1] = grid.getWidth() - tile.getRight();
                edges[2] = tile.getWidth();
                edges[3] = grid.getWidth();
            });
            if (width <= 900) check(edges[2] == edges[3] || global("shortcut-menu-grid-0") == null,
                    "Portrait keeps the one list");
            else check(edges[0] == 0 && edges[1] > 0 && edges[2] < edges[3],
                    "INAIR default starts at the first column (" + edges[0] + " / " + edges[1] + ")");
            // The caption under the window-mode tabs is centered under them.
            float[] caption = new float[3];
            inst.runOnMainSync(() -> {
                View found = global("external-mode-tabs-caption");
                if (!(found instanceof TextView text) || text.getLayout() == null) return;
                android.text.Layout layout = text.getLayout();
                int inner = text.getWidth() - text.getTotalPaddingLeft() - text.getTotalPaddingRight();
                caption[0] = layout.getLineLeft(0);
                caption[1] = inner - layout.getLineRight(0);
                caption[2] = text.getTextAlignment() == View.TEXT_ALIGNMENT_CENTER ? 1 : 0;
            });
            check(caption[2] == 1 && Math.abs(caption[0] - caption[1]) <= 2 && caption[0] > 4,
                    "The tabs' caption is centered (" + caption[0] + " / " + caption[1] + ")");
            capture("center-961-actions");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
        }
    }

    // ---- Run now follows INAIR's window mode ----

    /** The editor's Run now and the card menu's Run row, with INAIR's window mode set as the page would read it. */
    private void runButtons() throws Exception {
        PerAppAutomationSettings.Rule original =
                PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT);
        PerAppAutomationSettings.Rule single = PerAppAutomationSettings.DEFAULT.withLayout(S, AppPreferences.WindowLayout.LANDSCAPE);
        check(PerAppAutomationSettings.save(context, CHROME, original, single), "A Single-window-only Chrome rule");
        Activity page = inst.startActivitySync(new Intent(context, PerAppAutomationsActivity.class)
                .putExtra(PerAppAutomationsActivity.EXTRA_PACKAGE, CHROME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(800L);  // the page's own window-mode read finishes first
        Method refresh = PerAppAutomationsActivity.class.getDeclaredMethod("refreshFooter");
        refresh.setAccessible(true);
        Method menu = PerAppAutomationsActivity.class.getDeclaredMethod("showRuleMenu", View.class, String.class);
        menu.setAccessible(true);
        try {
            Object[] seen = new Object[8];
            Throwable[] failure = new Throwable[1];
            inst.runOnMainSync(() -> {
                try {
                    View button = (View) field(page, "testButton");
                    TextView hint = (TextView) field(page, "runHint");
                    set(page, "windowMode", ExternalShortcutPolicy.MULTI);
                    refresh.invoke(page);
                    seen[0] = button != null && !button.isEnabled();
                    android.graphics.drawable.Drawable glyph = button == null ? null
                            : ((TextView) button).getCompoundDrawablesRelative()[0];
                    boolean glyphEnabled = false;
                    if (glyph != null) for (int item : glyph.getState())
                        glyphEnabled |= item == android.R.attr.state_enabled;
                    seen[0] = Boolean.TRUE.equals(seen[0]) && glyph != null && glyph.isStateful() && !glyphEnabled;
                    seen[1] = hint != null && hint.getVisibility() == View.VISIBLE
                            && "Nothing set for Multi-window".equals(
                                    String.valueOf(hint.getText()).replace(' ', ' '));
                    set(page, "windowMode", ExternalShortcutPolicy.SINGLE);
                    refresh.invoke(page);
                    seen[2] = button != null && button.isEnabled() && hint.getVisibility() == View.GONE;
                    set(page, "windowMode", ExternalShortcutPolicy.UNKNOWN);
                    refresh.invoke(page);
                    seen[3] = button != null && button.isEnabled();
                    set(page, "windowMode", ExternalShortcutPolicy.MULTI);
                    refresh.invoke(page);
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            check(Boolean.TRUE.equals(seen[0]),
                    "Run now (and its play icon) is greyed out in Multi-window for a Single-window-only automation");
            check(Boolean.TRUE.equals(seen[1]), "...and says Nothing set for Multi-window under it");
            check(Boolean.TRUE.equals(seen[2]), "In Single-window it's on, without the note");
            check(Boolean.TRUE.equals(seen[3]), "With the mode unknown it's on");
            capture("run-961-editor");
            inst.runOnMainSync(() -> {
                try {
                    set(page, "windowMode", ExternalShortcutPolicy.MULTI);
                    menu.invoke(page, page.getWindow().getDecorView(), CHROME);
                    android.widget.PopupWindow popup = (android.widget.PopupWindow) field(page, "cardMenu");
                    TextView row = popup == null ? null
                            : (TextView) popup.getContentView().findViewWithTag("automation-menu-run");
                    seen[4] = row != null && !row.isEnabled();
                    seen[5] = row != null && String.valueOf(row.getText()).replace(' ', ' ')
                            .endsWith("\nNothing set for Multi-window");
                    seen[6] = row != null && row.getLayout() != null && row.getLayout().getLineCount() == 2
                            && row.getLayout().getEllipsisCount(1) == 0;
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            check(Boolean.TRUE.equals(seen[4]), "The card menu's Run row is greyed out too");
            check(Boolean.TRUE.equals(seen[5]), "...with the note as its second line");
            check(Boolean.TRUE.equals(seen[6]), "...which fits the menu");
            capture("run-961-menu");
            inst.runOnMainSync(() -> {
                try {
                    android.widget.PopupWindow popup = (android.widget.PopupWindow) field(page, "cardMenu");
                    if (popup != null) popup.dismiss();
                    set(page, "windowMode", ExternalShortcutPolicy.SINGLE);
                    menu.invoke(page, page.getWindow().getDecorView(), CHROME);
                    popup = (android.widget.PopupWindow) field(page, "cardMenu");
                    TextView row = popup == null ? null
                            : (TextView) popup.getContentView().findViewWithTag("automation-menu-run");
                    seen[7] = row != null && row.isEnabled() && !String.valueOf(row.getText()).contains("\n");
                    if (popup != null) popup.dismiss();
                } catch (Throwable error) { failure[0] = error; }
            });
            if (failure[0] != null) throw new AssertionError(failure[0]);
            check(Boolean.TRUE.equals(seen[7]), "In Single-window the card menu's Run row is on, one line");
        } finally {
            inst.runOnMainSync(page::finish);
            inst.waitForIdleSync();
            PerAppAutomationSettings.save(context, CHROME,
                    PerAppAutomationSettings.load(context).getOrDefault(CHROME, PerAppAutomationSettings.DEFAULT), original);
        }
    }

    // ---- Helpers ----

    private void reset() throws Exception {
        inst.runOnMainSync(() -> {
            try {
                set(installer, "trust", null);
                set(installer, "phase", ShizukuBuildInstaller.Phase.IDLE);
                set(installer, "jobBuild", null);
            } catch (ReflectiveOperationException failed) {
                throw new RuntimeException(failed);
            }
        });
        File staged = staged();
        //noinspection ResultOfMethodCallIgnored
        staged.delete();
        File[] kept = new File(context.getFilesDir(), "shizuku-builds").listFiles((dir, name) -> name.startsWith("custom-"));
        if (kept != null) for (File file : kept) //noinspection ResultOfMethodCallIgnored
            file.delete();
        @SuppressWarnings("unchecked")
        Map<String, ShizukuReleaseClient.Release> releases = (Map<String, ShizukuReleaseClient.Release>) field(installer, "releases");
        inst.runOnMainSync(() -> releases.keySet().removeIf(id -> id.startsWith("custom-")));
    }

    private interface Condition { boolean holds() throws Exception; }

    private boolean await(Condition condition) throws Exception {
        long until = android.os.SystemClock.uptimeMillis() + 6000;
        while (android.os.SystemClock.uptimeMillis() < until) {
            boolean[] ok = new boolean[1];
            Exception[] failure = new Exception[1];
            inst.runOnMainSync(() -> {
                try { ok[0] = condition.holds(); } catch (Exception e) { failure[0] = e; }
            });
            if (failure[0] != null) throw failure[0];
            if (ok[0]) return true;
            android.os.SystemClock.sleep(100);
        }
        return false;
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void set(Object owner, String name, Object value) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static boolean hasText(String text) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
            if (window.isShown() && find(window, text, true)) return true;
        return false;
    }

    private static boolean containsText(String text) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
            if (window.isShown() && find(window, text, false)) return true;
        return false;
    }

    private static boolean find(View view, String text, boolean exact) {
        if (view instanceof TextView label && view.isShown()) {
            String shown = String.valueOf(label.getText()).replace(' ', ' ');
            if (exact ? shown.equals(text) : shown.contains(text)) return true;
        }
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (find(group.getChildAt(i), text, exact)) return true;
        return false;
    }

    private static View button(String text) {
        java.util.List<View> windows = android.view.inspector.WindowInspector.getGlobalWindowViews();
        for (int i = windows.size() - 1; i >= 0; i--) {
            java.util.ArrayList<View> found = new java.util.ArrayList<>();
            windows.get(i).findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
            for (View view : found) if (view instanceof android.widget.Button && view.isShown()) return view;
        }
        return null;
    }

    private static View global(String tag) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            if (!window.isShown()) continue;
            View found = window.findViewWithTag(tag);
            if (found != null && found.isShown()) return found;
        }
        return null;
    }

    private void capture(String name) throws java.io.IOException {
        inst.waitForIdleSync();
        android.os.SystemClock.sleep(360L);
        android.graphics.Bitmap image = inst.getUiAutomation().takeScreenshot();
        if (image == null) return;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                new java.io.File(context.getExternalFilesDir(null), name + "-" + width + ".png"))) {
            image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            image.recycle();
        }
    }
}
