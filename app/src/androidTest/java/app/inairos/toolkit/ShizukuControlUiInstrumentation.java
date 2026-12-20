package app.inairos.toolkit;

import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Binder;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/** Emulator-only visual regression; never touches a real key or sends automation. */
public final class ShizukuControlUiInstrumentation extends Instrumentation {
    private MainActivity activity;
    private boolean stopFailure;
    private boolean interruptedFailure;
    private boolean authModeFixture;
    private boolean untrustedAuthFixture;
    private Throwable uiFailure;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        stopFailure = args != null && "stop".equals(args.getString("failure"));
        interruptedFailure = args != null && "interrupted".equals(args.getString("failure"));
        authModeFixture = args != null && "auth893".equals(args.getString("fixture"));
        untrustedAuthFixture = args != null && "untrustedAuth892".equals(args.getString("fixture"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        int code = 0;
        try {
            String fingerprint = Build.FINGERPRINT.toLowerCase(Locale.ROOT);
            check(fingerprint.contains("generic") || fingerprint.contains("sdk_gphone"),
                    "Isolated emulator required");
            check(!ControlOverlayService.isRunning(), "Controller must be stopped");
            if (authModeFixture) {
                onUi(() -> ShizukuControlsViewFixture.authMode(this));
                checkAuthCommands();
                checkLifecycleWaits();
                result.putString("result", "PASS: compact Shizuku auth row, build-specific help and retained auth behavior");
                finish(android.app.Activity.RESULT_OK, result);
                return;
            }
            if (untrustedAuthFixture) {
                checkUntrustedManagerCommands();
                result.putString("result", "PASS: untrusted manager cannot receive stored auth");
                finish(android.app.Activity.RESULT_OK, result);
                return;
            }
            checkEncryptedKeyStorage();
            onUi(this::checkScrollRail);
            onUi(this::checkPopupHeightCap);
            onUi(()->ShizukuControlsViewFixture.run(this));
            checkProviderReferences();
            activity = (MainActivity) startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            onUi(this::checkLayoutSentinels);
            ShizukuControlsViewFixture.reflowTapGuard(this,activity);
            checkLiveRailUpdates();
            onUi(() -> {
                    Field failure = MainActivity.class.getDeclaredField("shizukuLifecycleFailure");
                    failure.setAccessible(true);
                    failure.set(activity, failureText());
                    Method show = MainActivity.class.getDeclaredMethod("showShizukuControls");
                    show.setAccessible(true);
                    show.invoke(activity);
            });
            waitForIdleSync();
            awaitDialogLayout();
            onUi(() -> {
                    Field field = MainActivity.class.getDeclaredField("shizukuControlDialog");
                    field.setAccessible(true);
                    AlertDialog dialog = (AlertDialog) field.get(activity);
                    View root = dialog.getWindow().getDecorView();
                    ShizukuControlsView panel=panel(root);
                    check(panel.addKey.getVisibility()==View.GONE,"Always-visible editor must replace the redundant Add key action");
                    fit(panel.detail);check(panel.detail.getText().toString().equals(failureText()),"Failure detail changed");
                    fit(panel.addKey);fit(panel.stop);fit(panel.restart);fit(panel.keyToggle);
                    fit(panel.serviceValue);fit(panel.toolkitValue);
                    android.graphics.drawable.Drawable chevron=panel.keyToggle.getCompoundDrawablesRelative()[2];
                    check(chevron==null&&!panel.keyToggle.isClickable(),"Always-visible key section must not advertise an accordion");
                    check(panel.expanded()==panel.keyField.isShown()&&!panel.keyField.hasFocus(),"The key row shows its editor only when open, without opening the keyboard");
                    TextView privacyNote = text(root,
                            "Encrypted and saved locally on this Pod. Not uploaded.");
                    fit(privacyNote);
                    check(privacyNote.getCurrentTextColor() == android.graphics.Color.rgb(184, 193, 202),
                            "Privacy note must use brighter neutral gray, not a warning color");
                    ViewGroup privacyRow = (ViewGroup) privacyNote.getParent();
                    check(privacyRow.getChildAt(0) instanceof android.widget.ImageView,
                            "Privacy note needs a lock icon");
                    android.widget.ImageView lock = (android.widget.ImageView) privacyRow.getChildAt(0);
                    check(lock.getDrawable() != null && lock.getWidth() == PodUi.dp(activity, 14)
                                    && lock.getHeight() == PodUi.dp(activity, 14),
                            "Lock icon must stay small and scale with the note");
                    check(lock.getImageTintList() != null
                                    && lock.getImageTintList().getDefaultColor() == PodUi.SECONDARY,
                            "Lock icon must stay muted gray");
                    check(text(root, "Open Shizuku").isShown(),
                            "Open action must stay available");
                    ToolkitScrollView scroll = scrollView(root);
                    check(scroll != null, "Popup must use the themed scroll rail");
                    check(!scroll.canScrollVertically(1) && !scroll.canScrollVertically(-1),
                            "Main controls should fit without scrolling in this window");
                    check(scroll.getPaddingRight() == 0,
                            "Fitting controls retained an empty scrollbar gutter");
                    View content = scroll.getChildAt(0);
                    check(content.getPaddingLeft() == content.getPaddingRight(),
                            "Fitting controls need equal side spacing");
                    check(panel.restart.getParent()==panel.stop.getParent(),"Secondary actions must share a row");
            });
            Bitmap screenshot = getUiAutomation().takeScreenshot();
            check(screenshot != null, "Screenshot unavailable");
            File image = new File(getTargetContext().getExternalFilesDir(null), "shizuku-control.png");
            try (FileOutputStream output = new FileOutputStream(image)) {
                screenshot.compress(Bitmap.CompressFormat.PNG, 100, output);
            } finally { screenshot.recycle(); }
            checkHelpFlow();
            result.putString("result", "PASS: " + (stopFailure ? "stop" : interruptedFailure ? "interrupted startup" : "startup")
                    + " controls fit without scrolling; Help preserves controls and action state; "
                    + "capped popup wraps content; themed rail renders, drags and hides");
            code = -1;
        } catch (Throwable failure) {
            result.putString("result", "FAIL: " + failure.getClass().getSimpleName()
                    + (failure instanceof AssertionError ? " " + failure.getMessage() : ""));
            Bitmap screenshot = getUiAutomation().takeScreenshot();
            if (screenshot != null) {
                File image = new File(getTargetContext().getExternalFilesDir(null), "shizuku-control-failure.png");
                try (FileOutputStream output = new FileOutputStream(image)) {
                    screenshot.compress(Bitmap.CompressFormat.PNG, 100, output);
                } catch (java.io.IOException ignored) {
                    // Keep the original fit assertion if a diagnostic image cannot be saved.
                } finally { screenshot.recycle(); }
            }
        } finally {
            if (activity != null) {
                runOnMainSync(() -> activity.finish());
                long deadline = SystemClock.uptimeMillis() + 5_000L;
                while (!activity.isDestroyed() && SystemClock.uptimeMillis() < deadline)
                    SystemClock.sleep(50L);
            }
        }
        finish(code, result);
    }

    private String failureText() {
        return stopFailure ? ShizukuControlStatus.STOP_NOT_CONFIRMED : interruptedFailure
                ? ShizukuControlStatus.START_INTERRUPTED_NOT_CONFIRMED : ShizukuControlStatus.START_NOT_CONFIRMED;
    }

    private void checkAuthCommands() throws Exception {
        var context = new android.content.ContextWrapper(getTargetContext()) {
            @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
                return super.getSharedPreferences("shizuku892_fixture_" + name, mode);
            }
        };
        check(!rikka.shizuku.Shizuku.pingBinder(), "Use a stopped Shizuku in the isolated emulator");
        check(ShizukuAutomationAuth.compatibleInstall(context) > 0L, "Signed compatible Next fixture missing");
        check(ShizukuAutomationAuth.supportsKeylessVersion("14.0.9-next")
                        && !ShizukuAutomationAuth.supportsKeylessVersion("14.0.8-next")
                        && !ShizukuAutomationAuth.supportsKeylessVersion("14.0.36"),
                "Keyless version gate differs from the published support");
        check(AppPreferences.getShizukuKeylessInstall(context) == 0L,
                "Use an emulator without a saved auth mode");
        var prefs = context.getSharedPreferences("inair_os_toolkit", android.content.Context.MODE_PRIVATE);
        check(!prefs.contains(AutomationKeyStorage.LEGACY) && !prefs.contains(AutomationKeyStorage.ENCRYPTED),
                "Use an emulator without a saved token");
        String token = "synthetic-layout-auth-only";
        try {
            AppPreferences.setControllerRequested(context, false);
            AppPreferences.setControllerState(context, AppPreferences.ControllerState.STOPPED);
            check(ShizukuAutomationAuth.command(context, true) == null,
                    "Missing token triggered automatic keyless mode");
            check(AppPreferences.setShizukuAutomationAuthKey(context, token), "Synthetic token was not saved");
            check(token.equals(ShizukuAutomationAuth.command(context, true).getStringExtra("auth")),
                    "Existing keyed automation changed");
            check(ShizukuAutomationAuth.select(context, true), "Opt-in to keyless mode failed");
            long installation = AppPreferences.getShizukuKeylessInstall(context);
            for (boolean start : new boolean[]{true, false}) {
                Intent command = ShizukuAutomationAuth.command(context, start);
                check(command != null && ShizukuIntents.PACKAGE.equals(command.getPackage())
                                && (start ? ShizukuIntents.START : ShizukuIntents.STOP).equals(command.getAction())
                                && !command.hasExtra("auth"), "Wrong keyless lifecycle intent");
            }
            try {
                byte[] portable = SettingsBackup.encode(SettingsBackup.capture(context));
                check(!new String(portable, java.nio.charset.StandardCharsets.UTF_8)
                                .contains(AutomationKeyStorage.KEYLESS_INSTALL),
                        "Portable backup contains local auth consent");
                SettingsBackup.resetPortable(context);
                SettingsBackup.restore(context, SettingsBackup.decode(portable));
            } catch (SettingsBackup.Invalid rejected) {
                throw new AssertionError("Synthetic portable settings check: " + rejected.getMessage());
            }
            check(AppPreferences.getShizukuKeylessInstall(context) == installation
                            && token.equals(AppPreferences.getShizukuAutomationAuthKey(context)),
                    "Portable reset changed local Shizuku automation access");
            check(AppPreferences.setShizukuKeylessInstall(context, installation + 1L)
                            && !ShizukuAutomationAuth.ready(context),
                    "Stale install was allowed to dispatch with a saved key");
            check(ShizukuAutomationAuth.select(context, false)
                            && token.equals(ShizukuAutomationAuth.command(context, false).getStringExtra("auth")),
                    "Explicit return to key mode lost the previous token");
            check(ShizukuAutomationAuth.select(context, true)
                            && AppPreferences.setShizukuAutomationAuthKey(context, "")
                            && AppPreferences.getShizukuKeylessInstall(context) == 0L
                            && !ShizukuAutomationAuth.ready(context),
                    "Clearing the token did not also return to keyed mode");
        } finally {
            ShizukuAutomationAuth.select(context, false);
            AppPreferences.setShizukuAutomationAuthKey(context, "");
        }
    }

    private void checkUntrustedManagerCommands() {
        var context = getTargetContext();
        var packages = context.getPackageManager();
        check(!rikka.shizuku.Shizuku.pingBinder() && ShizukuSigners.installed(packages) != null
                        && ShizukuSigners.buildOf(ShizukuSigners.installed(packages)) == null
                        && ShizukuIntents.declares(packages, ShizukuIntents.START),
                "An isolated untrusted manager fixture is required");
        var prefs = context.getSharedPreferences("inair_os_toolkit", android.content.Context.MODE_PRIVATE);
        check(!prefs.contains(AutomationKeyStorage.LEGACY) && !prefs.contains(AutomationKeyStorage.ENCRYPTED),
                "Use an emulator without a saved token");
        try {
            check(AppPreferences.setShizukuAutomationAuthKey(context, "synthetic-untrusted-manager-check")
                            && !ShizukuAutomationAuth.select(context, true)
                            && ShizukuAutomationAuth.command(context, true) == null
                            && ShizukuAutomationAuth.command(context, false) == null,
                    "Untrusted manager was allowed to receive a lifecycle command");
        } finally {
            AppPreferences.setShizukuAutomationAuthKey(context, "");
        }
    }

    private static void checkLifecycleWaits() {
        var start = new ShizukuOpenRetrySession();
        int startId = start.begin(0);
        // The background request gets 5 s before Shizuku is opened.
        check(start.next(startId, 0, false, true) == ShizukuOpenRetrySession.Decision.SEND_START
                        && start.next(startId, 4_999, false, true) == ShizukuOpenRetrySession.Decision.WAIT
                        && start.next(startId, 5_000, false, true) == ShizukuOpenRetrySession.Decision.OPEN_MANAGER
                        && start.next(startId, 7_000, false, true) == ShizukuOpenRetrySession.Decision.WAIT
                        && start.next(startId, 65_000, false, true) == ShizukuOpenRetrySession.Decision.TIMED_OUT,
                "Start must open once after 5 seconds and never resend");
        var stop = new ShizukuStopSession();
        int stopId = stop.begin(0, true);
        check(stop.next(stopId, 0, true, true) == ShizukuStopSession.Decision.SEND_STOP
                        && stop.next(stopId, 29_999, true, true) == ShizukuStopSession.Decision.WAIT
                        && stop.next(stopId, 30_000, true, true) == ShizukuStopSession.Decision.OPEN_MANAGER
                        && stop.next(stopId, 32_000, true, true) == ShizukuStopSession.Decision.WAIT
                        && stop.next(stopId, 45_000, true, true) == ShizukuStopSession.Decision.TIMED_OUT,
                "Stop must open once after 30 seconds and never resend");
        startId = start.begin(0);
        start.next(startId, 0, false, true);
        check(start.next(startId, 15_000, true, true) == ShizukuOpenRetrySession.Decision.CONNECTED,
                "A live server during the background wait opened the manager");
        stopId = stop.begin(0, true);
        stop.next(stopId, 0, true, true);
        check(stop.next(stopId, 15_000, false, true) == ShizukuStopSession.Decision.STOPPED,
                "A confirmed Stop during the background wait opened the manager");
    }

    /** Separate, synthetic-only preferences; never reads or replaces the saved auth key. */
    private void checkEncryptedKeyStorage() {
        android.content.SharedPreferences prefs = getTargetContext().getSharedPreferences(
                "shizuku_ui_encryption_fixture", android.content.Context.MODE_PRIVATE);
        String synthetic = "SYNTHETIC_LAYOUT_TEST_KEY_NOT_A_CREDENTIAL";
        try {
            check(prefs.edit().clear().commit(), "Could not prepare encryption fixture");
            check(AutomationKeyStorage.write(prefs, synthetic), "Encrypted key save failed");
            String first = prefs.getString(AutomationKeyStorage.ENCRYPTED, "");
            check(first != null && first.contains(".") && !first.contains(synthetic),
                    "Saved fixture key was not encrypted");
            check(!prefs.contains(AutomationKeyStorage.LEGACY), "Save left a plaintext key");
            check(synthetic.equals(AutomationKeyStorage.read(prefs)), "Encrypted key round trip failed");
            check(AutomationKeyStorage.write(prefs, synthetic), "Second encrypted save failed");
            check(!first.equals(prefs.getString(AutomationKeyStorage.ENCRYPTED, "")),
                    "Repeated save reused its encrypted payload");
            check(prefs.edit().remove(AutomationKeyStorage.ENCRYPTED)
                            .putString(AutomationKeyStorage.LEGACY, synthetic).commit(),
                    "Could not prepare legacy fixture");
            check(synthetic.equals(AutomationKeyStorage.read(prefs))
                            && !prefs.contains(AutomationKeyStorage.LEGACY)
                            && prefs.contains(AutomationKeyStorage.ENCRYPTED),
                    "Legacy key did not migrate into encrypted storage");
            check(AutomationKeyStorage.write(prefs, "")
                            && !prefs.contains(AutomationKeyStorage.LEGACY)
                            && !prefs.contains(AutomationKeyStorage.ENCRYPTED),
                    "Clear retained fixture credentials");
        } finally {
            prefs.edit().clear().commit();
        }
    }

    private void checkHelpFlow() throws Exception {
        int[] generation = {0};
        onUi(() -> {
            generation[0] = (int) activityField("shizukuLifecycleGeneration");
            AlertDialog controls = (AlertDialog) activityField("shizukuControlDialog");
            panel(controls.getWindow().getDecorView()).help.performClick();
            check(controls.isShowing(), "Help dismissed the controls");
        });
        waitForIdleSync();
        SystemClock.sleep(250L);
        onUi(() -> {
            AlertDialog help = (AlertDialog) activityField("shizukuControlHelpDialog");
            check(help != null && help.isShowing(), "Help did not open");
            View root = help.getWindow().getDecorView();
            fit(text(root, stopFailure ? ShizukuControlStatus.stopHelp()
                    : interruptedFailure ? ShizukuControlStatus.START_INTERRUPTED_HELP
                    : ShizukuControlStatus.startHelp()));
            TextView setupHeading = text(root, "Set up the auth key");
            fit(setupHeading);
            ViewGroup helpSections = (ViewGroup) setupHeading.getParent();
            TextView setupBody = (TextView) helpSections.getChildAt(
                    helpSections.indexOfChild(setupHeading) + 1);
            fit(setupBody);
            String setupInstructions = setupBody.getText().toString();
            check(setupInstructions.contains("Open Shizuku-Next")
                            && setupInstructions.contains("bottom toolbar")
                            && setupInstructions.contains("Settings")
                            && setupInstructions.contains("gear icon at the far right")
                            && setupInstructions.contains("Tools → Intents")
                            && setupInstructions.contains("Under Auth token, tap Copy")
                            && setupInstructions.contains("Paste only that token")
                            && setupInstructions.contains("tap Save key")
                            && setupInstructions.contains("regenerate the token"),
                    "Help must describe Shizuku-Next’s bottom-toolbar path and current-token copying accurately");
            fit(text(root, "Root access"));
            TextView rootWarning = text(root,
                    "Root access can bypass this protection. Apps granted root may be able "
                            + "to read the key. This also applies when using Shizuku on a rooted Pod.");
            fit(rootWarning);
            check(rootWarning.getCurrentTextColor() == PodUi.WARNING,
                    "Root-access warning must be separate from the neutral privacy note");
            check(!(boolean) activityField("shizukuLifecycleInFlight"),
                    "Help started a service action");
            check(generation[0] == (int) activityField("shizukuLifecycleGeneration"),
                    "Help cancelled or replaced an action");
            help.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });
        waitForIdleSync();
        AlertDialog[] closingHelp = {null};
        onUi(() -> {
            check(activityField("shizukuControlHelpDialog") == null, "Dismissed Help retained its window");
            AlertDialog controls = (AlertDialog) activityField("shizukuControlDialog");
            check(controls.isShowing() && !scrollView(controls.getWindow().getDecorView()).canScrollVertically(1),
                    "Returning from Help moved or overflowed the controls");
            panel(controls.getWindow().getDecorView()).help.performClick();
            closingHelp[0] = (AlertDialog) activityField("shizukuControlHelpDialog");
            controls.dismiss();
        });
        waitForIdleSync();
        onUi(() -> {
            check(!closingHelp[0].isShowing() && activityField("shizukuControlHelpDialog") == null,
                    "Closing controls left Help open");
        });
    }

    private Object activityField(String name) throws Exception {
        Field field = MainActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(activity);
    }

    private void checkPopupHeightCap() {
        ToolkitScrollView scroll = new ToolkitScrollView(getTargetContext());
        View content = new View(getTargetContext());
        content.setMinimumHeight(80);
        scroll.addView(content, new ScrollView.LayoutParams(-1, 80));
        scroll.setMaximumHeight(200);
        scroll.setAdaptiveRailGutter(true);
        int width = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY);
        scroll.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        check(scroll.getMeasuredHeight() == 80, "Compact popup must wrap short content (height="
                + scroll.getMeasuredHeight() + ", child=" + content.getMeasuredHeight() + ")");
        check(scroll.getPaddingRight() == 0, "Short popup retained its scrollbar gutter");
        content.setLayoutParams(new ScrollView.LayoutParams(-1, 400));
        content.setMinimumHeight(400);
        scroll.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        check(scroll.getMeasuredHeight() == 200, "Popup exceeded its height cap");
        check(scroll.getPaddingRight() == PodUi.dp(getTargetContext(), ScrollRailMetrics.GUTTER),
                "Overflowing popup did not reserve a scrollbar gutter");
        check(content.getMeasuredWidth() <= scroll.getMeasuredWidth() - scroll.getPaddingRight(),
                "Overflowing popup content overlaps the scrollbar");
        scroll.measure(width, View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.AT_MOST));
        check(scroll.getMeasuredHeight() == 120, "Popup exceeded a smaller parent or keyboard inset");
        content.setMinimumHeight(80);
        content.setLayoutParams(new ScrollView.LayoutParams(-1, 80));
        scroll.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        check(scroll.getMeasuredHeight() == 80 && scroll.getPaddingRight() == 0,
                "Popup failed to reclaim its gutter after content became shorter");
    }

    private void checkLayoutSentinels() throws Exception {
        Method params = MainActivity.class.getDeclaredMethod("lp", int.class, int.class, int.class);
        params.setAccessible(true);
        for (int height : new int[]{ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, 44}) {
            android.widget.LinearLayout.LayoutParams layout = (android.widget.LinearLayout.LayoutParams)
                    params.invoke(activity, -1, height, 7);
            check(layout.height == (height < 0 ? height : PodUi.dp(activity, height)),
                    "Popup layout sentinel was scaled or fixed-height sizing changed");
        }
    }

    private void awaitDialogLayout() throws Exception {
        long deadline = SystemClock.uptimeMillis() + 5_000L;
        int stableFrames = 0, previousWidth = -1, previousHeight = -1;
        while (SystemClock.uptimeMillis() < deadline) {
            int[] size = new int[2];
            boolean[] ready = {false};
            onUi(() -> {
                Field field = MainActivity.class.getDeclaredField("shizukuControlDialog");
                field.setAccessible(true);
                AlertDialog dialog = (AlertDialog) field.get(activity);
                View root = dialog.getWindow().getDecorView();
                TextView status = text(root, failureText());
                ready[0] = root.getWidth() > 0 && status.getLayout() != null
                        && !root.isLayoutRequested() && !status.isLayoutRequested();
                size[0] = root.getWidth();
                size[1] = root.getHeight();
            });
            stableFrames = ready[0] && size[0] == previousWidth && size[1] == previousHeight
                    ? stableFrames + 1 : 0;
            if (stableFrames >= 4) return;
            previousWidth = size[0];
            previousHeight = size[1];
            SystemClock.sleep(50L);
        }
        throw new AssertionError("Controls window layout did not settle");
    }

    private void checkProviderReferences() {
        for (int scenario = 0; scenario < 4; scenario++) {
            final int test = scenario;
            final int[] calls = new int[2];
            ShizukuManagerProviderProbe.Result answer = ShizukuManagerProviderProbe.check(
                    new ShizukuManagerProviderProbe.Access() {
                        @Override public android.os.IBinder acquire() {
                            calls[0]++;
                            if (test == 1) return null;
                            if (test == 3) throw new SecurityException("fixture");
                            return new Binder() {
                                @Override public boolean pingBinder() { return test != 2; }
                            };
                        }
                        @Override public void release() { calls[1]++; }
                    });
            ShizukuManagerProviderProbe.Result expected = scenario == 0
                    ? ShizukuManagerProviderProbe.Result.READY : scenario == 3
                    ? ShizukuManagerProviderProbe.Result.UNKNOWN : ShizukuManagerProviderProbe.Result.UNAVAILABLE;
            check(answer == expected, "Provider readiness classification failed");
            check(calls[0] == 1 && calls[1] == 1, "Temporary provider check must be balanced");
        }
        for (int[] size : new int[][]{{320, 480}, {840, 480}, {1280, 480}}) {
            onUi(() -> {
                TextView help = PodUi.readingText(getTargetContext(), ShizukuControlStatus.providerHelp(),
                        11, PodUi.SECONDARY);
                int width = PodUi.dp(getTargetContext(), size[0] - 92);
                help.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                help.layout(0, 0, width, help.getMeasuredHeight());
                fit(help);
            });
        }
    }

    private interface UiCheck { void run() throws Exception; }

    private void onUi(UiCheck task) {
        uiFailure = null;
        runOnMainSync(() -> {
            try { task.run(); } catch (Throwable error) { uiFailure = error; }
        });
        if (uiFailure != null) throw new AssertionError(uiFailure.getMessage(), uiFailure);
    }

    private void checkScrollRail() {
        for (int[] size : new int[][]{{320, 480}, {420, 720}, {840, 480}, {1280, 480}}) {
            int width = PodUi.dp(getTargetContext(), size[0]);
            int height = PodUi.dp(getTargetContext(), size[1]);
            FrameLayout parent = new FrameLayout(getTargetContext());
            parent.setBackgroundColor(PodUi.SURFACE);
            ToolkitScrollView scroll = new ToolkitScrollView(getTargetContext());
            scroll.setPalette(android.graphics.Color.TRANSPARENT, PodUi.BORDER, PodUi.VIOLET);
            View content = new View(getTargetContext());
            content.setMinimumHeight(height * 3);
            scroll.addView(content, new ScrollView.LayoutParams(-1, height * 3));
            parent.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
            layout(parent, width, height);
            check(scroll.canScrollVertically(1), "Fixture must overflow");
            check(content.getRight() <= width - scroll.getPaddingRight(),
                    "Scrollbar must reserve a separate content gutter");
            int x = width - PodUi.dp(getTargetContext(), ScrollRailMetrics.CENTER);
            Bitmap drawn = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            try {
                parent.draw(new Canvas(drawn));
                check(accentPixels(drawn, x, 0, height) > 5,
                        "Transparent scrollbar skipped during parent drawing at " + size[0] + "x" + size[1]);
                scroll.setWillNotDraw(true);
                parent.draw(new Canvas(drawn));
                check(accentPixels(drawn, x, 0, height) > 5,
                        "Child-only drawing optimization must not hide the rail");
                long now = SystemClock.uptimeMillis();
                int startY = PodUi.dp(getTargetContext(), 50);
                for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE,
                        MotionEvent.ACTION_UP}) {
                    MotionEvent event = MotionEvent.obtain(now, now, action, x,
                            action == MotionEvent.ACTION_DOWN ? startY : height / 2f, 0);
                    try { scroll.dispatchTouchEvent(event); } finally { event.recycle(); }
                }
                check(scroll.getScrollY() > 0, "Scrollbar thumb must drag");
                parent.draw(new Canvas(drawn));
                check(accentPixels(drawn, x, 0, height) > 5, "Rail must stay visible after scrolling");
                content.setMinimumHeight(height / 2);
                content.setLayoutParams(new ScrollView.LayoutParams(-1, height / 2));
                layout(parent, width, height);
                scroll.scrollTo(0, 0);
                check(!scroll.canScrollVertically(1), "Short fixture must fit");
                parent.draw(new Canvas(drawn));
                check(accentPixels(drawn, x, 0, height) == 0,
                        "Scrollbar must hide when content fits");
            } finally { drawn.recycle(); }
        }
    }

    private void checkLiveRailUpdates() throws Exception {
        final AlertDialog[] fixture = new AlertDialog[1];
        final ToolkitScrollView[] rail = new ToolkitScrollView[1];
        final View[] content = new View[1];
        int height = PodUi.dp(activity, 220);
        try {
            onUi(() -> {
                rail[0] = new ToolkitScrollView(activity);
                rail[0].setPalette(android.graphics.Color.TRANSPARENT, PodUi.BORDER, PodUi.VIOLET);
                content[0] = new View(activity);
                content[0].setMinimumHeight(height / 2);
                rail[0].addView(content[0], new ScrollView.LayoutParams(-1, -2));
                FrameLayout frame = new FrameLayout(activity);
                frame.addView(rail[0], new FrameLayout.LayoutParams(-1, height));
                fixture[0] = new AlertDialog.Builder(activity).setView(frame).create();
                fixture[0].show();
                fixture[0].getWindow().setLayout(PodUi.dp(activity, 300), -2);
            });
            waitForIdleSync();
            Thread.sleep(150L);
            checkLiveAccent(rail[0], false, "Fitting live popup must hide scrollbar");
            onUi(() -> {
                content[0].setMinimumHeight(height * 3);
                content[0].requestLayout();
            });
            waitForIdleSync();
            Thread.sleep(150L);
            onUi(() -> check(rail[0].canScrollVertically(1), "Live popup must now overflow"));
            checkLiveAccent(rail[0], true, "Scrollbar must appear when live popup becomes scrollable");
            onUi(() -> rail[0].scrollTo(0, height));
            waitForIdleSync();
            Thread.sleep(150L);
            checkLiveAccent(rail[0], true, "Scrollbar must stay visible when popup scrolls");
            onUi(() -> {
                content[0].setMinimumHeight(height / 2);
                content[0].requestLayout();
            });
            waitForIdleSync();
            Thread.sleep(150L);
            checkLiveAccent(rail[0], false, "Scrollbar must disappear when live content fits again");
        } finally {
            if (fixture[0] != null) onUi(() -> fixture[0].dismiss());
        }
    }

    private void checkLiveAccent(ToolkitScrollView scroll, boolean expected, String message) {
        int[] position = new int[2];
        int[] size = new int[2];
        onUi(() -> {
            scroll.getLocationOnScreen(position);
            size[0] = scroll.getWidth();
            size[1] = scroll.getHeight();
        });
        Bitmap screenshot = getUiAutomation().takeScreenshot();
        check(screenshot != null, "Live scrollbar screenshot unavailable");
        try {
            int x = position[0] + size[0] - PodUi.dp(activity, ScrollRailMetrics.CENTER);
            int pixels = accentPixels(screenshot, x, position[1], size[1]);
            if ((pixels > 5) != expected) {
                File image = new File(getTargetContext().getExternalFilesDir(null), "shizuku-rail-failure.png");
                try (FileOutputStream output = new FileOutputStream(image)) {
                    screenshot.compress(Bitmap.CompressFormat.PNG, 100, output);
                } catch (Exception ignored) { }
            }
            check((pixels > 5) == expected, message + " (x=" + x + ", top=" + position[1]
                    + ", height=" + size[1] + ", pixels=" + pixels + ")");
        } finally { screenshot.recycle(); }
    }

    private static void layout(View view, int width, int height) {
        view.requestLayout();
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static int accentPixels(Bitmap image, int x, int top, int height) {
        int count = 0;
        ScrollRailArtwork.Palette palette=ScrollRailArtwork.palette(
                android.graphics.Color.TRANSPARENT,PodUi.BORDER,PodUi.VIOLET);
        for (int y = Math.max(0, top); y < Math.min(image.getHeight(), top + height); y++) {
            int pixel=image.getPixel(x,y);
            if (pixel==palette.thumb()||pixel==palette.active()) count++;
        }
        return count;
    }

    private static ToolkitScrollView scrollView(View view) {
        if (view instanceof ToolkitScrollView scroll) return scroll;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                ToolkitScrollView found = scrollView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static ShizukuControlsView panel(View root){
        View view=root.findViewWithTag("shizuku-controls-panel");
        if(!(view instanceof ShizukuControlsView panel))throw new AssertionError("Owned controls panel missing");
        return panel;
    }

    private static TextView text(View view, String expected) {
        TextView found = find(view, expected);
        check(found != null, "Expected controls text missing: " + expected);
        return found;
    }

    private static TextView find(View view, String expected) {
        if (view instanceof TextView text && expected.contentEquals(text.getText())) return text;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = find(group.getChildAt(i), expected);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void fit(TextView text) {
        // An intentionally removed action has no layout. All visible controls are still checked.
        if (text.getVisibility() == View.GONE) return;
        String label = text instanceof android.widget.Button ? "action button" : "controls text";
        if (ShizukuControlStatus.providerHelp().contentEquals(text.getText())) label = "provider help";
        if (ShizukuControlStatus.START_INTERRUPTED_HELP.contentEquals(text.getText())) label = "interruption help";
        if (("●  " + ShizukuControlStatus.START_INTERRUPTED_NOT_CONFIRMED).contentEquals(text.getText()))
            label = "interruption status";
        check(text.getWidth() > 0 && text.getLayout() != null, "Text must be laid out");
        int last = text.getLayout().getLineCount() - 1;
        check(last >= 0 && text.getLayout().getLineEnd(last) == text.length(), "Text cut off");
        for (int line = 0; line <= last; line++) {
            check(text.getLayout().getEllipsisCount(line) == 0, "Text ellipsized");
        }
        check(text.getLayout().getHeight() <= text.getHeight()
                        - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom(),
                "Text height cut off in " + label + " (layout=" + text.getLayout().getHeight()
                        + ", view=" + text.getHeight() + ", padding="
                        + (text.getCompoundPaddingTop() + text.getCompoundPaddingBottom()) + ")");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
