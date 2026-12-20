package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.ParcelFileDescriptor;
import android.view.View;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Start asks in the background first and opens Shizuku only when it isn't starting (at once when INAIR
 * force-stopped it), and returns to Toolkit as soon as Shizuku runs; the ⋮ highlight is drawn whole; a waiting
 * connect automation skips once app windows change; the search/filter/reset audit's additions.
 */
final class ShizukuStart935Fixture {
    private final Instrumentation inst;
    private int checks;

    private ShizukuStart935Fixture(Instrumentation inst) { this.inst = inst; }

    static int run(Instrumentation inst) throws Exception {
        ShizukuStart935Fixture fixture = new ShizukuStart935Fixture(inst);
        fixture.backgroundFirst();
        fixture.forceStoppedOpensFirst();
        fixture.earlyReturn();
        fixture.forceStoppedState();
        fixture.moreHighlightDrawn();
        fixture.windowWatch();
        fixture.searchAudit();
        fixture.filterOption();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static ShizukuOpenRetrySession.Decision step(ShizukuOpenRetrySession s, int id, long at) {
        return s.next(id, at, false, true);
    }

    private void backgroundFirst() {
        ShizukuOpenRetrySession start = new ShizukuOpenRetrySession();
        int id = start.begin(0L, true, false);
        check(!start.opensFirst(), "Toolkit in front, Shizuku not stopped: background request first");
        check(step(start, id, 0L) == ShizukuOpenRetrySession.Decision.SEND_START,
                "The background request goes at once, without opening Shizuku");
        check(step(start, id, 4_999L) == ShizukuOpenRetrySession.Decision.WAIT, "Shizuku stays closed for 5 s");
        check(step(start, id, 5_000L) == ShizukuOpenRetrySession.Decision.OPEN_MANAGER,
                "No server after 5 s: Shizuku opens (was 30 s)");
        check(step(start, id, 14_999L) == ShizukuOpenRetrySession.Decision.WAIT, "No second request, no early hint");
        check(step(start, id, 15_000L) == ShizukuOpenRetrySession.Decision.TAP_HINT,
                "10 s after opening: suggest tapping Start in Shizuku");
        check(step(start, id, 30_000L) == ShizukuOpenRetrySession.Decision.WAIT, "Shizuku opens once, hint once");
        check(step(start, id, 65_000L) == ShizukuOpenRetrySession.Decision.TIMED_OUT, "Toolkit stops waiting at 65 s");

        id = start.begin(0L, true, false);
        step(start, id, 0L);
        check(start.next(id, 1_500L, true, true) == ShizukuOpenRetrySession.Decision.CONNECTED,
                "A server up within 5 s: Shizuku never opens");
        id = start.begin(0L, false, false);
        check(step(start, id, 0L) == ShizukuOpenRetrySession.Decision.SEND_START
                        && step(start, id, 5_000L) == ShizukuOpenRetrySession.Decision.OPEN_MANAGER,
                "Toolkit not in front: same order (Toolkit only opens Shizuku if it's in front by then)");
        id = start.begin(0L);
        check(!start.opensFirst() && step(start, id, 0L) == ShizukuOpenRetrySession.Decision.SEND_START,
                "The one-argument begin asks in the background first");
        id = start.begin(0L, true, false);
        check(start.next(id, 0L, true, true) == ShizukuOpenRetrySession.Decision.CONNECTED,
                "An already running server opens nothing");
        id = start.begin(0L, true, true);
        start.cancel();
        check(step(start, id, 0L) == ShizukuOpenRetrySession.Decision.STALE && !start.opensFirst(),
                "A cancelled Start does nothing");
        id = start.begin(0L, true, false);
        check(start.next(id, 0L, false, false) == ShizukuOpenRetrySession.Decision.MISSING_KEY,
                "No automation set up: nothing is sent or opened");
        check(ShizukuControlStatus.START_OPENED_TOAST.contains("didn't start in the background")
                        && ShizukuControlStatus.START_OPENED_TOAST.contains("Keep its window open"),
                "The toast says why Shizuku opened and to keep it open");
    }

    private void forceStoppedOpensFirst() {
        ShizukuOpenRetrySession start = new ShizukuOpenRetrySession();
        int id = start.begin(0L, true, true);
        check(start.opensFirst(), "INAIR force-stopped Shizuku and Toolkit is in front: Shizuku opens first");
        check(step(start, id, 0L) == ShizukuOpenRetrySession.Decision.OPEN_MANAGER, "Opens at once");
        check(step(start, id, 1_499L) == ShizukuOpenRetrySession.Decision.WAIT, "The request waits for its window");
        check(step(start, id, 1_500L) == ShizukuOpenRetrySession.Decision.SEND_START,
                "The request goes 1.5 s after opening, to a running Shizuku");
        check(step(start, id, 10_000L) == ShizukuOpenRetrySession.Decision.TAP_HINT, "Hint 10 s after opening");
        id = start.begin(0L, false, true);
        check(!start.opensFirst() && step(start, id, 0L) == ShizukuOpenRetrySession.Decision.SEND_START,
                "Force-stopped but Toolkit not in front: nothing opens first");
    }

    private void earlyReturn() {
        ShizukuReturnSession session = new ShizukuReturnSession();
        session.begin(7);
        check(session.takeEarlyReturn() == -1, "Shizuku wasn't opened by this Start: no return");
        session.begin(7);
        session.openedForAction();
        check(session.takeEarlyReturn() == 7, "Toolkit opened Shizuku: return to its task as soon as Shizuku runs");
        check(session.complete(true) == -1, "The return happens once (the Start finishing doesn't return again)");
        session.begin(7);
        session.openedForAction();
        check(session.complete(true) == 7, "Without the early return the Start still returns when it finishes");
    }

    private void forceStoppedState() throws Exception {
        Context context = inst.getTargetContext();
        check(!ShizukuOpenRetrySession.forceStopped(context, context.getPackageName()),
                "Toolkit itself (running) isn't force-stopped");
        check(!ShizukuOpenRetrySession.forceStopped(context, "no.such.package.inair"), "Unknown package: false");
        boolean installed;
        try {
            context.getPackageManager().getApplicationInfo(ShizukuOpenRetrySession.SHIZUKU_PACKAGE, 0);
            installed = true;
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) {
            installed = false;
        }
        if (installed) {
            shell("am force-stop " + ShizukuOpenRetrySession.SHIZUKU_PACKAGE);
            check(ShizukuOpenRetrySession.forceStopped(context, ShizukuOpenRetrySession.SHIZUKU_PACKAGE),
                    "Android reports Shizuku's force-stopped state to Toolkit");
        }
    }

    private void shell(String command) throws Exception {
        try (ParcelFileDescriptor out = inst.getUiAutomation().executeShellCommand(command);
             java.io.InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(out)) {
            while (in.read() != -1) { /* drain */ }
        }
    }

    /**
     * Draws a compact app card with its ⋮ hovered and checks the highlight's right edge, top and bottom
     * actually appear (934 checked where the highlight should be, and the card cut its right side off).
     */
    private void moreHighlightDrawn() {
        Context context = inst.getTargetContext();
        boolean[] ok = new boolean[3];
        String[] detail = new String[1];
        inst.runOnMainSync(() -> {
            PerAppAutomationsView.SavedRuleRow row = new PerAppAutomationsView.SavedRuleRow(context);
            int width = PodUi.dp(context, 640);
            row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            row.layout(0, 0, width, row.getMeasuredHeight());
            row.more.setHovered(true);
            row.more.setPressed(true);
            Bitmap alone = Bitmap.createBitmap(row.more.getWidth(), row.more.getHeight(), Bitmap.Config.ARGB_8888);
            row.more.draw(new Canvas(alone));
            Bitmap card = Bitmap.createBitmap(row.getWidth(), row.getHeight(), Bitmap.Config.ARGB_8888);
            row.draw(new Canvas(card));
            int mid = alone.getHeight() / 2, right = -1, top = -1, bottom = -1;
            for (int x = alone.getWidth() - 1; x >= 0 && right < 0; x--)
                if ((alone.getPixel(x, mid) >>> 24) != 0) right = x;
            int cx = alone.getWidth() / 2 + PodUi.dp(context, 8);
            for (int y = 0; y < alone.getHeight() && top < 0; y++) if ((alone.getPixel(cx, y) >>> 24) != 0) top = y;
            for (int y = alone.getHeight() - 1; y >= 0 && bottom < 0; y--)
                if ((alone.getPixel(cx, y) >>> 24) != 0) bottom = y;
            if (right < 0 || top < 0 || bottom < 0) {
                detail[0] = "the hovered ⋮ drew no highlight";
                return;
            }
            int left = row.more.getLeft(), up = row.more.getTop();
            ok[0] = (card.getPixel(left + right, up + mid) >>> 24) != 0;
            ok[1] = (card.getPixel(left + cx, up + top) >>> 24) != 0;
            ok[2] = (card.getPixel(left + cx, up + bottom) >>> 24) != 0;
            detail[0] = "right x=" + (left + right) + " top y=" + (up + top) + " bottom y=" + (up + bottom)
                    + " card " + row.getWidth() + "x" + row.getHeight();
        });
        check(ok[0], "The card draws the ⋮ highlight's right edge (" + detail[0] + ")");
        check(ok[1] && ok[2], "The card draws the ⋮ highlight's top and bottom (" + detail[0] + ")");
    }

    private void windowWatch() {
        Set<Integer> before = new HashSet<>(Arrays.asList(11298, 11299, 11300));
        Set<Integer> closed = new HashSet<>(Arrays.asList(11299, 11300));
        check(TriggerWindowWatch.changed(before, true, closed), "Closing a window while it waited: skip");
        check(TriggerWindowWatch.changed(before, true, new HashSet<>(Arrays.asList(11298, 11299, 11300, 11301))),
                "Opening a window while it waited: skip");
        check(!TriggerWindowWatch.changed(before, true, new HashSet<>(before)), "Same windows: it runs");
        check(!TriggerWindowWatch.changed(null, true, closed), "It never had to wait (no baseline): it runs");
        check(!TriggerWindowWatch.changed(before, false, closed), "A baseline from an earlier connection is ignored");
        check(!TriggerWindowWatch.changed(before, true, new HashSet<>()), "An empty (unreadable) list doesn't skip");
        check(!TriggerWindowWatch.changed(before, true, null), "No list doesn't skip");
        check("you started using apps while it waited".equals(
                AutomationResults.reason(AutomationResults.WINDOWS_CHANGED)), "Recent runs says why it skipped");
        check(AutomationResults.valid("toolkit.glasses.connect", 0, new AutomationResults.Result(1L,
                AutomationResults.SKIPPED, AutomationResults.WINDOWS_CHANGED, 0)), "The new reason is a valid result");
    }

    private void searchAudit() {
        String[] added = {"Turn an automation on or off", "Filter automations", "Remove all automations",
                "Shizuku stop time"};
        for (String title : added) {
            boolean found = false;
            for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= title.equals(entry.title());
            check(found, "Search finds '" + title + "'");
            check(!AllSettingsCatalog.DESCRIPTIONS.getOrDefault(title, "").isEmpty(),
                    "All settings describes '" + title + "'");
        }
        check(Arrays.asList(PerAppAutomationsActivity.MANAGE_FINDS).contains("Remove all automations"),
                "Searching Remove all automations opens Manage defaults with it outlined");
        check(AllSettingsCatalog.isReset("Remove all automations"), "Remove all automations is listed under Resets");
        check(!AllSettingsCatalog.isReset("Remove root access"), "Other Remove rows aren't resets");
        check("Manage Shizuku".equals(AllSettingsCatalog.PART_OF.get("Shizuku stop time")),
                "The stop time is listed inside the Shizuku controls row");
    }

    /** 935 audit: the Automations filter offers 932's recenter and fullscreen rules. */
    private void filterOption() throws Exception {
        Context context = inst.getTargetContext();
        android.app.Activity activity = inst.startActivitySync(new android.content.Intent(context,
                PerAppAutomationsActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            String[][] labels = new String[1][];
            inst.runOnMainSync(() -> {
                PodUi.Selector filter = find(activity.getWindow().getDecorView());
                if (filter == null) return;
                try {
                    java.lang.reflect.Field field = PodUi.Selector.class.getDeclaredField("labels");
                    field.setAccessible(true);
                    labels[0] = (String[]) field.get(filter);
                } catch (ReflectiveOperationException unreadable) { /* null fails below */ }
            });
            check(labels[0] != null && Arrays.asList(labels[0]).contains("Recenter or fullscreen"),
                    "The filter offers Recenter or fullscreen (" + Arrays.toString(labels[0]) + ")");
            int at = Arrays.asList(labels[0]).indexOf("Recenter or fullscreen");
            check(at > Arrays.asList(labels[0]).indexOf("Gesture mode"), "It follows Gesture mode");
        } finally {
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
        }
    }

    private static PodUi.Selector find(View view) {
        if (view instanceof PodUi.Selector selector) {
            try {
                java.lang.reflect.Field subject = PodUi.Selector.class.getDeclaredField("subject");
                subject.setAccessible(true);
                if ("Filter automation rules".equals(subject.get(selector))) return selector;
            } catch (ReflectiveOperationException unreadable) { /* keep looking */ }
        }
        if (view instanceof android.view.ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) {
                PodUi.Selector found = find(group.getChildAt(i));
                if (found != null) return found;
            }
        return null;
    }
}
