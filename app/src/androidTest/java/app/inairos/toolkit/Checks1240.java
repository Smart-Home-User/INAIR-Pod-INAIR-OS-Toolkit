package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Whether Shizuku accepts the saved auth key: {@code real} presses Manage Shizuku's own buttons with a real Shizuku
 * running (made-up keys), {@code look} covers the page's lines and the rules without one.
 */
final class Checks1240 {
    private static final String SHIZUKU = "moe.shizuku.privileged.api", FLAG = "shizuku_automation_auth_rejected";
    private static final String RIGHT = "made-up-right-key-0001", WRONG = "made-up-wrong-key-0002";
    private final Instrumentation inst;
    private final Context app;
    private final List<String> problems = new ArrayList<>(), notes = new ArrayList<>();
    private Activity page;
    private int checked;

    private Checks1240(Instrumentation inst) { this.inst = inst; app = inst.getTargetContext(); }

    static String run(Instrumentation inst, String part) throws Exception {
        Checks1240 checks = new Checks1240(inst);
        if ("real".equals(part)) checks.real(); else checks.look();
        if (!checks.problems.isEmpty()) throw new AssertionError(checks.problems.size() + " of " + checks.checked + ": "
                + String.join(" | ", checks.problems) + " || " + checks.notes);
        return checks.checked + " checks" + (checks.notes.isEmpty() ? "" : " " + checks.notes);
    }

    private boolean check(boolean ok, String problem) {
        checked++;
        if (!ok) problems.add(problem);
        return ok;
    }

    // ---- a real Shizuku --------------------------------------------------------------------------------------------

    private void real() throws Exception {
        openManage();
        if (until(() -> shown("Authorize Toolkit"), 8)) {
            press("Authorize Toolkit");
            check(until(this::allow, 20), "Shizuku never asked for permission");
        }
        if (!check(until(() -> { openManage(); return shown("Toolkit connected"); }, 45), "Toolkit never connected: " + texts())) return;
        String server = server();
        check(!server.isEmpty(), "Shizuku isn't running");

        // Another app's wrong key is not Toolkit's.
        sh("am broadcast -a " + SHIZUKU + ".START -p " + SHIZUKU + " --es auth made-up-other-app-0003");
        check(until(() -> sh("cmd notification list").contains("|1450|"), 10), "Shizuku posted no error for the other app's key");
        SystemClock.sleep(500L);
        check(!flagged(), "Another app's wrong key is blamed on Toolkit's");

        long from = save(RIGHT);
        boolean known = until(() -> shown("The key looks right"), 20);
        notes.add("right key after " + (SystemClock.uptimeMillis() - from) + " ms");
        boolean newer = exists("ShizukuKeyCheck");
        if (newer) {
            check(known, "A right key isn't confirmed: " + texts());
            shot("real-right");
            check(server.equals(server()), "Checking a right key restarted Shizuku");
            check(log().contains("Start ignored: the service is already running"), "Shizuku didn't get the check, or didn't ignore the Start");
            check(!flagged(), "A right key is marked as rejected");
            // Shizuku's own app closed, the case the quiet wake is for.
            sh("su 0 kill -9 " + sh("pidof " + SHIZUKU).trim());
            check(until(() -> sh("pidof " + SHIZUKU).trim().isEmpty(), 5), "Shizuku's app couldn't be closed for the test");
            int before = log().split("Start ignored", -1).length;
            press("Check saved key");
            check(until(() -> shown("Checking the key with Shizuku"), 3), "The check doesn't say it's running");
            check(until(() -> shown("The key looks right"), 20), "No answer with Shizuku's app closed: " + texts());
            check(server.equals(server()), "A check with Shizuku's app closed restarted Shizuku");
            check(log().split("Start ignored", -1).length == before + 1, "With its app closed, Shizuku didn't ignore the Start");
        }

        from = save(WRONG);
        boolean told = until(() -> shown("Shizuku rejected this key"), newer ? 20 : 10);
        check(told, "A wrong key isn't reported. The page says: " + (shown("Toolkit can start and stop Shizuku") ? "Auth key saved: Toolkit can start and stop Shizuku" : texts()));
        if (told) {
            notes.add("wrong key after " + (SystemClock.uptimeMillis() - from) + " ms");
            SystemClock.sleep(300L);
            shot("real-rejected");
            check(flagged() && shown("Rejected"), "The rejection isn't kept, or the key row doesn't say so");
            check(!shown("Auth key saved"), "It still says the key is saved and used");
            check(server.equals(server()), "Checking a wrong key restarted Shizuku");
        }

        if (newer) {
            // Replaced again while the first check still wakes Shizuku: the last key is the one that counts.
            save(RIGHT);
            SystemClock.sleep(200L);
            save(WRONG);
            check(until(() -> shown("Shizuku rejected this key"), 20) && flagged(), "A key replaced during a check isn't checked: " + texts());
            PodShizukuAction[] restart = new PodShizukuAction[1];
            inst.runOnMainSync(() -> { restart[0] = new PodShizukuAction(app, PrivilegeBridge.get(app), () -> { }); restart[0].begin(PodShizukuPolicy.RESTART); });
            check(until(() -> !restart[0].busy(), 8) && PodAccessState.keyNote(app).startsWith("Auth key rejected"), "The Pod's Restart says: " + restart[0].message);
            check(server.equals(server()), "The Pod's Restart with a wrong key stopped Shizuku");
            inst.runOnMainSync(restart[0]::close);
        }
        from = SystemClock.uptimeMillis();
        press("Stop Shizuku");
        check(until(() -> shown("Not stopped") && shown("Shizuku rejected the saved auth key"), 8), "Stop with a wrong key doesn't say why: " + status());
        check(server.equals(server()), "A wrong key stopped Shizuku");
        if (!newer) return;
        notes.add("Stop told after " + (SystemClock.uptimeMillis() - from) + " ms");
        shot("real-stop");

        save(RIGHT);
        check(until(() -> shown("The key looks right"), 20) && !flagged(), "The right key doesn't clear the rejection");
        check(until(() -> !shown("Not stopped"), 3), "The failed Stop stays after the key was replaced");
        press("Stop Shizuku");
        check(until(() -> server().isEmpty(), 20), "Stop with the right key didn't stop Shizuku");
        check(until(() -> offered("Start Shizuku"), 10), "No Start after the stop: " + texts());

        save(WRONG);
        SystemClock.sleep(800L);
        check(!shown("Checking the key") && !shown("rejected"), "A key is checked while Shizuku is off");
        press("Check saved key");
        check(until(() -> shown("Start Shizuku to check the key"), 4), "It doesn't say what a check needs: " + texts());
        from = SystemClock.uptimeMillis();
        press("Start Shizuku");
        check(until(() -> shown("Not started") && shown("Shizuku rejected the saved auth key"), 8), "Start with a wrong key doesn't say why: " + status());
        notes.add("Start told after " + (SystemClock.uptimeMillis() - from) + " ms");
        check(server().isEmpty(), "A wrong key started Shizuku");
        check(!sh("dumpsys activity activities").contains("topResumedActivity=ActivityRecord{") || !top().contains(SHIZUKU), "Shizuku opened after it rejected the key");
        shot("real-start");

        // The Pod's own Start.
        PodShizukuAction[] pod = new PodShizukuAction[1];
        inst.runOnMainSync(() -> { pod[0] = new PodShizukuAction(app, PrivilegeBridge.get(app), () -> { }); pod[0].begin(PodShizukuPolicy.START); });
        check(until(() -> !pod[0].busy(), 8) && PodAccessState.keyNote(app).startsWith("Auth key rejected"), "The Pod's Start says: " + pod[0].message);
        check(server().isEmpty(), "A wrong key started Shizuku from the Pod");
        inst.runOnMainSync(pod[0]::close);

        // Told that no key is needed, while Shizuku still asks for one.
        ui(() -> ((View) find(v -> "shizuku-auth-mode-none".equals(v.getTag()))).performClick());
        check(until(() -> shown("Not needed"), 4) && !flagged(), "Choosing No Auth Key keeps the old rejection");
        press("Start Shizuku");
        check(until(() -> shown("Not started") && shown("Shizuku asks for an auth key"), 8), "Start without a key doesn't say why: " + status());
        shot("real-keyless");
        ui(() -> ((View) find(v -> "shizuku-auth-mode-key".equals(v.getTag()))).performClick());
        save(RIGHT);
        check(!flagged(), "A new key keeps the old rejection");

        sh("cmd notification disallow_listener " + app.getPackageName() + "/" + RemoteCastNotificationService.class.getName());
        check(until(() -> shown("Allow Notification access") && shown("Toolkit needs it to see whether Shizuku rejects the key"), 6), "Without Notification access the link doesn't offer it");
        shot("real-no-access");
        check(!log().contains("made-up"), "A key is in the log");
    }

    private String status() throws Exception {
        return ui(() -> { List<String> all = new ArrayList<>(); walk(root(), v -> { if (v instanceof TextView t && v.isShown() && all.size() < 4) all.add(t.getText().toString()); return false; }); return all.toString(); });
    }
    private String server() { return sh("pidof shizuku_server").trim(); }
    private String top() { for (String line : sh("dumpsys activity activities").split("\n")) if (line.contains("topResumedActivity")) return line; return ""; }
    private String log() { return sh("logcat -d -s ShizukuManager:* INAIRShizukuControl:* INAIRPrivilege:* INAIRAuthStorage:*"); }
    private boolean flagged() { return app.getSharedPreferences("inair_os_toolkit", Context.MODE_PRIVATE).getBoolean(FLAG, false); }

    /** Saves a key through the page. Returns when it was tapped. */
    private long save(String key) throws Exception {
        ui(() -> {
            ShizukuControlsView panel = panel();
            if (!panel.expanded()) panel.setExpanded(true);
            panel.keyField.setText(key);
            return null;
        });
        ui(() -> panel().save.performClick());
        ui(() -> { if (!panel().expanded()) panel().setExpanded(true); return null; });  // Saving folds it
        return SystemClock.uptimeMillis();
    }

    private boolean allow() {
        AccessibilityNodeInfo root = inst.getUiAutomation().getRootInActiveWindow();
        if (root == null || !SHIZUKU.contentEquals(String.valueOf(root.getPackageName()))) return false;
        for (String label : new String[]{"Allow all the time", "Always allow", "Allow"})
            for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label))
                if (label.equalsIgnoreCase(String.valueOf(node.getText())))
                    for (AccessibilityNodeInfo at = node; at != null; at = at.getParent())
                        if (at.isClickable()) return at.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        return false;
    }

    private void openManage() throws Exception {
        if (page == null || page.isFinishing()) page = inst.startActivitySync(new Intent(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ui(() -> {
            AlertDialog open = dialog();
            if (open == null || !open.isShowing()) {
                Method show = MainActivity.class.getDeclaredMethod("showShizukuControls");
                show.setAccessible(true);
                show.invoke(page);
            }
            return null;
        });
    }

    private AlertDialog dialog() throws Exception {
        Field field = MainActivity.class.getDeclaredField("shizukuControlDialog");
        field.setAccessible(true);
        return (AlertDialog) field.get(page);
    }
    private View root() throws Exception { AlertDialog open = dialog(); return open == null || open.getWindow() == null ? null : open.getWindow().getDecorView(); }
    private ShizukuControlsView panel() throws Exception { return (ShizukuControlsView) find(v -> v instanceof ShizukuControlsView); }

    private interface Test { boolean of(View view) throws Exception; }
    private View find(Test test) throws Exception { return walk(root(), test); }
    private static View walk(View at, Test test) throws Exception {
        if (at == null) return null;
        if (test.of(at)) return at;
        if (at instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) { View found = walk(group.getChildAt(i), test); if (found != null) return found; }
        return null;
    }
    private boolean shown(String text) throws Exception {
        return ui(() -> find(v -> v instanceof TextView t && v.isShown() && t.getText().toString().replace('\u00a0', ' ').contains(text)) != null);
    }
    private String texts() throws Exception {
        return ui(() -> { StringBuilder all = new StringBuilder(); find(v -> { if (v instanceof TextView t && v.isShown() && t.length() > 0) all.append(t.getText()).append(" / "); return false; }); return all.substring(0, Math.min(420, all.length())); });
    }
    private boolean offered(String text) throws Exception {
        return ui(() -> find(v -> v instanceof TextView t && v.isShown() && v.isEnabled() && text.equals(t.getText().toString().replace('\u00a0', ' '))) != null);
    }
    private void press(String text) throws Exception {
        until(() -> offered(text), 5);
        SystemClock.sleep(550L);  // The page ignores a Stop tap right after it moved
        View at = ui(() -> find(v -> v instanceof TextView t && v.isShown() && v.isEnabled() && text.equals(t.getText().toString().replace('\u00a0', ' '))));
        if (at == null) { check(false, "No button: " + text + " in " + texts()); return; }
        ui(at::performClick);
    }

    private <T> T ui(Callable<T> what) throws Exception {
        Object[] got = new Object[2];
        inst.runOnMainSync(() -> { try { got[0] = what.call(); } catch (Exception problem) { got[1] = problem; } });
        if (got[1] != null) throw (Exception) got[1];
        @SuppressWarnings("unchecked") T result = (T) got[0];
        return result;
    }
    private boolean until(Callable<Boolean> what, int seconds) throws Exception {
        long end = SystemClock.uptimeMillis() + seconds * 1000L;
        do { if (what.call()) return true; SystemClock.sleep(100L); } while (SystemClock.uptimeMillis() < end);
        return false;
    }
    private String sh(String command) {
        UiAutomation automation = inst.getUiAutomation();
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int read; (read = in.read(buffer)) > 0; ) out.write(buffer, 0, read);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (java.io.IOException failed) { return ""; }
    }
    private void shot(String name) throws Exception {
        inst.waitForIdleSync();
        save(inst.getUiAutomation().takeScreenshot(), name);
    }
    private void save(Bitmap bitmap, String name) throws Exception {
        if (bitmap == null) return;
        try (FileOutputStream out = new FileOutputStream(new File(app.getExternalFilesDir(null), "new40-" + name + ".png"))) { bitmap.compress(Bitmap.CompressFormat.PNG, 100, out); }
    }
    private static boolean exists(String name) {
        try { Class.forName("app.inairos.toolkit." + name); return true; } catch (ClassNotFoundException missing) { return false; }
    }

    // ---- the page's lines and the rules ------------------------------------------------------------------------------

    private void look() throws Exception {
        if (!check(exists("ShizukuKeyCheck"), "Toolkit never finds out whether Shizuku accepts the saved key")) return;
        Rules.run(this);
    }

    /** Apart, so the previous build reaches the check above. */
    private static final class Rules {
        static void run(Checks1240 c) throws Exception {
            c.check(!ShizukuKeyCheck.answers(-1L, 5L) && ShizukuKeyCheck.answers(100L, 100L) && ShizukuKeyCheck.answers(100L, 5_100L)
                    && !ShizukuKeyCheck.answers(100L, 5_101L) && !ShizukuKeyCheck.answers(100L, 99L), "Which error answers Toolkit's request");
            String start = ShizukuControlStatus.NOT_STARTED + ShizukuControlStatus.KEY_REJECTED, stop = ShizukuControlStatus.NOT_STOPPED + ShizukuControlStatus.KEY_REJECTED;
            c.check(ShizukuControlStatus.isKeyProblem(start) && !ShizukuControlStatus.isKeyProblem(ShizukuControlStatus.STOP_NOT_CONFIRMED), "Which status is about the key");
            c.check(ShizukuControlStatus.resolveStartupFailure(start, true).isEmpty() && start.equals(ShizukuControlStatus.resolveStartupFailure(start, false))
                    && stop.equals(ShizukuControlStatus.resolveStartupFailure(stop, true)), "A failed start ends once Shizuku runs; a failed stop doesn't");
            c.check(stop.equals(ShizukuControlStatus.describe(true, true, true, true, false, "", false, stop, "", true).text), "A connected Toolkit hides the failed stop");
            c.check("Auth key rejected".equals(ShizukuControlStatus.compactStartup(start)), "The main page's button");
            c.check("Not stopped. Shizuku rejected the saved auth key. Replace it in Manage Shizuku.".equals(ShizukuControlStatus.keyProblemToast(stop)), "The message: " + ShizukuControlStatus.keyProblemToast(stop));
            Context context = c.app;
            String kept = AppPreferences.getShizukuAutomationAuthKey(context);
            try {
                AppPreferences.setShizukuAutomationAuthKey(context, WRONG);
                AppPreferences.setShizukuKeyRejected(context, true);
                c.check(c.flagged(), "A rejection is kept");
                c.check(!new String(SettingsBackup.encode(SettingsBackup.capture(context)), StandardCharsets.UTF_8).contains("auth_rejected"), "A rejection is in the backup");
                c.check(PodAccessState.keyNote(context).startsWith("Auth key rejected"), "The Pod screen doesn't say so");
                ShizukuStartFallback.suppress(context);
                c.check(!ShizukuStartFallback.status(context).contains("rejected"), "A start Toolkit never sent is called rejected");
                AppPreferences.setShizukuAutomationAuthKey(context, RIGHT);
                c.check(!c.flagged() && PodAccessState.keyNote(context).isEmpty(), "A new key ends the rejection");
                AppPreferences.setShizukuKeyRejected(context, true);
                AppPreferences.setShizukuAutomationAuthKey(context, "");
                c.check(!c.flagged(), "Clearing the key ends the rejection");
            } finally { AppPreferences.setShizukuAutomationAuthKey(context, kept); }
            for (String words : new String[]{"check saved key", "wrong auth key", "invalid token"}) {
                c.check(SettingsSearch.search(words).stream().anyMatch(e -> e.title().contains("auth key")), "Search doesn't find the key check for: " + words);
            }
            Activity host = c.inst.startActivitySync(new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            ShizukuStartSupport next = new ShizukuStartSupport(ShizukuStartSupport.Kind.KEY, ShizukuBuildCatalog.NEXT);
            int window = context.getResources().getDisplayMetrics().widthPixels, width = Math.min(PodUi.dp(context, 440), window - PodUi.dp(context, 32));
            Object[][] states = {{false, ShizukuKeyCheck.State.NONE, "", true, "saved"}, {false, ShizukuKeyCheck.State.CHECKING, "", true, "checking"},
                    {false, ShizukuKeyCheck.State.LOOKS_RIGHT, "", true, "right"}, {true, ShizukuKeyCheck.State.REJECTED, "", true, "rejected"},
                    {false, ShizukuKeyCheck.State.NOT_CHECKED, "Start Shizuku to check the key.", true, "not-checked"}, {false, ShizukuKeyCheck.State.NONE, "", false, "no-access"}};
            for (Object[] s : states) c.ui(() -> {
                ShizukuControlsView panel = new ShizukuControlsView(host, true);
                panel.setStartSupport(next);
                panel.setAutomationAuthMode(true, false, true);
                panel.render(true, true, true, true, true, true, false, false, false, new ShizukuControlStatus.Status("Running locally · Toolkit connected", ShizukuControlStatus.Tone.SUCCESS));
                panel.setExpanded(true);
                panel.setKeyCheck((boolean) s[0], (ShizukuKeyCheck.State) s[1], (String) s[2], (boolean) s[3]);
                FrameLayout frame = new FrameLayout(host);
                frame.addView(panel, new FrameLayout.LayoutParams(width, -2));
                frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.AT_MOST));
                frame.layout(0, 0, width, frame.getMeasuredHeight());
                TextView link = panel.keyCheck, line = (TextView) walk(panel, v -> "shizuku-key-result".equals(v.getTag())), summary = (TextView) walk(panel, v -> "shizuku-key-summary".equals(v.getTag()));
                String name = (String) s[4];
                c.check(link.getVisibility() == View.VISIBLE && link.getRight() <= ((View) link.getParent()).getWidth() && link.getLineCount() == 1, name + ": the link doesn't fit");
                c.check((link.getCompoundDrawablesRelative()[2] != null) == "no-access".equals(name), name + ": the arrow is for the link that opens a page");
                c.check(link.isEnabled() != "checking".equals(name), name + ": the link's state");
                c.check((line.getVisibility() == View.VISIBLE) == !"saved".equals(name), name + ": the line under it");
                c.check(line.getVisibility() != View.VISIBLE || line.getTop() >= link.getBottom() && line.getLayout().getEllipsisCount(line.getLineCount() - 1) == 0, name + ": the line overlaps or is cut");
                c.check(("Rejected".contentEquals(summary.getText())) == "rejected".equals(name), name + ": the key row says " + summary.getText());
                c.check(line.getVisibility() != View.VISIBLE || line.getCurrentTextColor() == ("rejected".equals(name) ? PodUi.WARNING : "right".equals(name) ? PodUi.SUCCESS : PodUi.SECONDARY), name + ": the line's colour");
                Bitmap bitmap = Bitmap.createBitmap(width, frame.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(bitmap);
                canvas.drawColor(PodUi.DIALOG_FILL);
                frame.draw(canvas);
                View section = (View) line.getParent();
                int top = Math.max(0, offset(section, frame) - PodUi.dp(host, 60)), bottom = Math.min(frame.getHeight(), offset(section, frame) + section.getHeight() + PodUi.dp(host, 8));
                c.save(Bitmap.createBitmap(bitmap, 0, top, width, Math.max(1, bottom - top)), "key-" + name + "-" + window);
                return null;
            });
            c.inst.runOnMainSync(host::finish);
        }
        private static int offset(View view, View in) { int y = 0; for (View at = view; at != in; at = (View) at.getParent()) y += at.getTop() - ((View) at.getParent()).getScrollY(); return y; }
    }
}
