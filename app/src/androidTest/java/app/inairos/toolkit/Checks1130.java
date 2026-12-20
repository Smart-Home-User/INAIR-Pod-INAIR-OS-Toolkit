package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Uses fake fan readings, synthetic outcomes and an unsaved draft. No privileged actions. */
final class Checks1130 {
    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    static String run(Instrumentation inst) throws Exception {
        Context app = inst.getTargetContext();
        int[] margins = new int[3];
        inst.runOnMainSync(() -> {
            var data = new ShortcutActionMenu.ModeList(new String[]{"Default", "No action"}, 0);
            View card = ShortcutActionMenu.externalContent(app, "Action", 1, data, data, (a,b,c,d,m)->{}, ()->{});
            View caption = card.findViewWithTag("external-mode-tabs-caption");
            View scroll = card.findViewWithTag("shortcut-menu-scroll");
            margins[0] = ((ViewGroup.MarginLayoutParams) caption.getLayoutParams()).topMargin;
            margins[1] = ((ViewGroup.MarginLayoutParams) scroll.getLayoutParams()).topMargin;
            var screen = app.getResources().getDisplayMetrics();
            card.measure(View.MeasureSpec.makeMeasureSpec(screen.widthPixels, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(screen.heightPixels, View.MeasureSpec.AT_MOST));
            card.layout(0,0,card.getMeasuredWidth(),card.getMeasuredHeight());
            margins[2] = caption.getHeight();
        });
        check(margins[0]+margins[1] <= PodUi.dp(app,2), "Extra space around action caption");
        check(margins[2] >= PodUi.dp(app,48), "Keep the caption touch target");
        int reads = 0;
        for (int page = 0; page < WidgetPages.COUNT; page++) {
            check(!PodWidgetDeckActivity.needsMediaRead(false, page), "No paused page read");
            boolean wants = PodWidgetDeckActivity.needsMediaRead(true, page);
            check(wants == (page == 1), "Only the media page requests periodic media state");
            if (wants) reads++;
        }
        check(reads == 1, "Media still refreshes");
        fan(inst);
        var history = journal();
        check(AllSettingsCatalog.DESCRIPTIONS.containsKey("Preview automation") &&
                SettingsSearch.ENTRIES.stream().anyMatch(x -> "Preview automation".equals(x.title())),
                "Both search surfaces");
        editor(inst, app, history);
        return "caption target, all widget pages, fan pause/resume, history bounds and identity, preview and history UI";
    }

    private static void fan(Instrumentation inst) throws Exception {
        AtomicInteger reads = new AtomicInteger(), paints = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1), ready = new CountDownLatch(1);
        var refresh = new FanPanelRefresh(new Handler(Looper.getMainLooper()), () -> {
            int read = reads.incrementAndGet();
            started.countDown();
            try { release.await(3, TimeUnit.SECONDS); } catch (InterruptedException e) { throw new AssertionError(e); }
            return () -> { paints.set(read); ready.countDown(); };
        });
        try {
            inst.runOnMainSync(() -> refresh.visible(true));
            check(started.await(2, TimeUnit.SECONDS), "No first reading");
            inst.runOnMainSync(() -> refresh.visible(false));
            release.countDown();
            Thread.sleep(FanLive.POLL_MS + 300);
            check(reads.get()==1 && paints.get()==0, "Hidden popup read or drew stale data");
            inst.runOnMainSync(() -> { refresh.visible(true); refresh.visible(true); });
            check(ready.await(2,TimeUnit.SECONDS) && paints.get()==2 && reads.get()==2, "Resume must refresh once");
        } finally {
            release.countDown();
            inst.runOnMainSync(refresh::close);
        }
    }

    private static List<AutomationHistory.Run> journal() {
        var log = new AutomationHistory();
        String key = ConnectAutomation.RESULT_KEY;
        long now = System.currentTimeMillis();
        long first = log.begin(), second = log.begin();
        var ok = new AutomationResults.Result(now-60000, AutomationResults.APPLIED, AutomationResults.NONE, 0);
        var skip = new AutomationResults.Result(now, AutomationResults.SKIPPED, AutomationResults.STILL_RUNNING, 0);
        log.add(first, key, ConnectAutomation.RESULT_APP, ok);
        log.add(second, key, AutomationResults.RUN, skip);
        log.add(first, key, AutomationResults.IR, new AutomationResults.Result(now, AutomationResults.APPLIED,
                AutomationResults.IR_WRITTEN, 0));
        var runs = AutomationHistory.decode(log.snapshot());
        check(runs.size()==2 && runs.get(0).id()==first && runs.get(0).steps().size()==2
                && runs.get(1).id()==second, "Late completion grouped with wrong start");
        check(AutomationHistory.decode(new String[]{"bad"})==null && AutomationHistory.decode(new String[129])==null,
                "Bad history accepted");
        for (int i=0; i<400; i++) {
            long id = log.begin();
            for (int k=0;k<6;k++) log.add(id,key,k,ok);
        }
        var full = AutomationHistory.decode(log.snapshot());
        check(full.size()==21 && log.snapshot().length==126, "Evict whole runs at step limit");
        for (int i=0;i<100;i++) log.add(0,key,AutomationResults.RUN,skip);
        check(AutomationHistory.decode(log.snapshot()).size()==40, "Run cap");
        return runs;
    }

    private static void editor(Instrumentation inst, Context app, List<AutomationHistory.Run> runs) throws Exception {
        var page = (PerAppAutomationsActivity) inst.startActivitySync(new Intent(app, PerAppAutomationsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            View decor = page.getWindow().getDecorView();
            inst.runOnMainSync(() -> decor.findViewWithTag("automation-connect-card").performClick());
            inst.waitForIdleSync();
            var before = ConnectAutomation.modes(app, ConnectAutomation.Trigger.CONNECT);
            var draft = ConnectAutomation.DEFAULT.withOpen(ConnectAutomation.WINDOW_CONTROLS)
                    .withApp("com.android.settings").withWait(5).withWaitAfterApp(3).withOn(true);
            var field = PerAppAutomationsActivity.class.getDeclaredField("connectDraft");
            field.setAccessible(true);
            inst.runOnMainSync(() -> {
                try { field.set(page, new ConnectAutomation.Modes(draft, draft)); }
                catch (IllegalAccessException e) { throw new AssertionError(e); }
                decor.findViewWithTag("automation-gear").performClick();
            });
            inst.waitForIdleSync();
            int[] pads = new int[3];
            inst.runOnMainSync(() -> {
                View preview = find("automation-gear-preview");
                pads[0] = preview.getHeight();
                pads[1] = preview.getPaddingStart();
                pads[2] = preview.getPaddingEnd();
                preview.performClick();
            });
            check(pads[0] >= PodUi.dp(app,48) && Math.min(pads[1],pads[2]) >= PodUi.dp(app,12), "Gear spacing");
            inst.waitForIdleSync();
            Thread.sleep(400);
            String[] text = new String[1];
            inst.runOnMainSync(() -> text[0] = words(find("automation-preview")));
            check(text[0].contains("unsaved changes") && text[0].contains("Wait ") && text[0].contains("Window Controls"),
                    "Preview must show this draft and its waits: " + text[0]);
            check(before.equals(ConnectAutomation.modes(app, ConnectAutomation.Trigger.CONNECT)), "Preview changed saved rule");
            shot(inst, app, "automation-preview");
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            inst.waitForIdleSync();
            inst.runOnMainSync(() -> page.showRunHistory(Set.of(ConnectAutomation.RESULT_KEY), null, runs));
            inst.waitForIdleSync();
            Thread.sleep(400);
            inst.runOnMainSync(() -> text[0] = words(find("automation-recent-list")));
            check(text[0].contains("2 results") && text[0].contains("1 result") && text[0].contains("Skipped")
                    && text[0].contains("Sent to IR device"), "History grouping or receipt: " + text[0]);
            shot(inst, app, "automation-history");
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            inst.waitForIdleSync();
        } finally { inst.runOnMainSync(page::finish); }
    }

    private static String words(View v) {
        StringBuilder words = new StringBuilder();
        if (v instanceof TextView text) words.append(text.getText()).append(' ');
        if (v instanceof ViewGroup group) for (int i=0;i<group.getChildCount();i++) words.append(words(group.getChildAt(i)));
        return words.toString().replace(LastWords.NO_BREAK, ' ');
    }

    private static View find(String tag) {
        for (View root : WindowInspector.getGlobalWindowViews()) {
            View match = root.findViewWithTag(tag);
            if (match != null && match.isShown()) return match;
        }
        throw new AssertionError("Missing " + tag);
    }

    private static void shot(Instrumentation inst, Context app, String name) throws Exception {
        Bitmap bmp = inst.getUiAutomation().takeScreenshot();
        try (var out = new FileOutputStream(new File(app.getExternalFilesDir(null),name+"-"+bmp.getWidth()+".png"))) {
            check(bmp.compress(Bitmap.CompressFormat.PNG,100,out), "Screenshot");
        } finally { bmp.recycle(); }
    }
}
