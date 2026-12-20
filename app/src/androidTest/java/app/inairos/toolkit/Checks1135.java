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
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicReference;

/** Offline display checks only. No manager calls, grants, keys, root shell or service starts. */
final class Checks1135 {
    private final Activity activity;
    private int checks;
    private final int width;
    private final File folder;

    private Checks1135(Activity a) {
        activity = a;
        width = a.getResources().getDisplayMetrics().widthPixels;
        folder = a.getExternalFilesDir(null);
    }

    static String run(Instrumentation inst) throws Exception {
        Context app = inst.getTargetContext();
        Activity a = inst.startActivitySync(new Intent(app, SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> error = new AtomicReference<>();
        Checks1135 test = new Checks1135(a);
        inst.runOnMainSync(() -> {
            try {
                test.controls();
                test.search();
            } catch (Throwable failure) {
                error.set(failure);
            } finally {
                a.finish();
            }
        });
        inst.waitForIdleSync();
        if (error.get() != null) throw new AssertionError(error.get());
        return test.checks + " live access, explicit startup, Sui, disclosure, layout and search checks";
    }

    static String draw(Instrumentation inst) {
        var app=inst.getTargetContext();
        class Display implements DrawGlassesPreview.Output {
            boolean ready, waiting, changed;
            int opens, shown;
            public boolean open() { opens++; return ready && !changed; }
            public boolean waitingForFormat() { return waiting; }
            public boolean formatReady() { return ready; }
            public boolean current() { return !changed; }
            public Bitmap artwork() { return DrawGlassesPreview.loadArtwork(app); }
            public void show(Bitmap image) { shown++; }
            public void close() {}
        }
        var output=new Display();
        var trail=new DrawGlassesPreview(new android.os.Handler(android.os.Looper.getMainLooper()),output);
        var stroke=new DrawStrokeCapture();
        var sink=new DrawStrokeCapture.Sink(){
            public void stroke(float[] xy,int fingers,long duration,int tap,int flags) {}
            public void hold(boolean on) {}
        };
        Runnable begin=()->{
            stroke.cancel(sink);
            stroke.frame(1,new float[]{100},new float[]{120},100,false,sink);
            stroke.frame(1,new float[]{140},new float[]{180},140,false,sink);
            output.ready=false;
            output.waiting=true;
            output.changed=false;
            output.opens=output.shown=0;
            trail.progress(stroke);
        };
        AtomicReference<Throwable> issue=new AtomicReference<>();
        Consumer<Runnable> onMain=step->{
            inst.runOnMainSync(()->{
                try { step.run(); } catch(Throwable failure) { issue.set(failure); }
            });
            if(issue.get()!=null)throw new AssertionError(issue.get());
        };
        try {
            onMain.accept(()->{
                begin.run();
                for(int i=0;i<80;i++)trail.progress(stroke);
                if(output.opens!=1 || output.shown!=0)throw new AssertionError("No repeated destination lookups");
                output.ready=true;
                trail.progress(stroke);
                if(output.opens!=2 || output.shown!=1)throw new AssertionError("Live drawing lost when display check completes");
                begin.run();
                output.ready=true;
                trail.formatChanged();
                if(output.shown!=1)throw new AssertionError("Stationary finger after settings reply");
                begin.run();
                output.changed=output.ready=true;
                trail.formatChanged();
                output.changed=false;
                trail.progress(stroke);
                if(output.shown!=0 || output.opens!=2)throw new AssertionError("New display cannot inherit stroke");
                begin.run();
                trail.lift(stroke.pointsFrom(0),null,1);
                output.ready=true;
                trail.formatChanged();
                trail.progress(stroke);
                if(output.shown!=0 || output.opens!=1)throw new AssertionError("Late result after lift");
                begin.run();
                trail.skip(stroke);
                output.ready=true;
                trail.formatChanged();
                if(output.shown!=0 || output.opens!=1)throw new AssertionError("Cancelled preview");
                begin.run();
                stroke.cancel(sink);
                output.ready=true;
                trail.formatChanged();
                if(output.shown!=0 || output.opens!=1)throw new AssertionError("Cancelled capture");
                begin.run();
                trail.clear();
                output.waiting=false;
                stroke.cancel(sink);
                stroke.frame(1,new float[]{100},new float[]{120},300,false,sink);
                trail.progress(stroke);
                output.ready=true;
                trail.progress(stroke);
                if(output.shown!=0)throw new AssertionError("Refused destination must stay refused");
                var out=new PhysicalFeedbackSession.Output(2,"physical",2,1920,1080,3,true);
                for(int mask=0;mask<8;mask++){
                    var snap=new PhysicalFeedbackSession.Snapshot(out,null,(mask&1)!=0,(mask&2)!=0,(mask&4)!=0);
                    if(PhysicalFeedbackSession.canAwaitLayout(snap)!=(mask==7) || PhysicalFeedbackSession.canOpen(snap))
                        throw new AssertionError("Unknown layout cannot authorize rendering");
                }
                begin.run();
            });
            android.os.SystemClock.sleep(1010L);
            onMain.accept(()->{
                output.ready=true;
                trail.formatChanged();
                trail.progress(stroke);
                if(output.shown!=0 || output.opens!=1)throw new AssertionError("Deadline");
            });
        } finally { inst.runOnMainSync(trail::dispose); }
        return "Draw pending display, first frame, cancel, owner change, denied output, timeout and lift";
    }

    private void check(boolean ok, String reason) {
        checks++;
        if (!ok) throw new AssertionError(reason);
    }

    private static String plain(TextView text) {
        return text.getText().toString().replace('\u00a0', ' ');
    }

    private void controls() throws Exception {
        var panel = new ShizukuControlsView(activity, true);
        try {
            panel.scroll.setMaximumHeight(dp(4000));
            panel.keySaved(true);
            var ok = new ShizukuControlStatus.Status("", ShizukuControlStatus.Tone.SUCCESS);
            var on = new ShizukuBootStart.State(ShizukuBuildCatalog.THEDJCHI, ShizukuSetupSteps.BOOT_ON);
            var shell = ShizukuKind.NO_ROOT;
            var root = ShizukuKind.ROOT;
            var sui = ShizukuKind.SUI;
            View manual = panel.findViewWithTag("shizuku-runs-as");
            panel.setKind(shell);
            panel.setRunsAs(true, true, shell, false, null);
            check(manual.getVisibility() == View.GONE, "Manual mode choices compete with current access");
            View advanced = panel.findViewWithTag("shizuku-advanced");
            ViewGroup card = panel.findViewWithTag("shizuku-status-card");
            ViewGroup lines = (ViewGroup) card.getChildAt(1);
            TextView result = panel.findViewWithTag("shizuku-manual-result");
            int[] actions = {0};
            for (View v : List.of(panel.runsAsRoot, panel.runsAsNoRoot, panel.useApp, panel.useSui,
                    panel.start, panel.stop, panel.restart, panel.authorize, panel.reconnect))
                v.setOnClickListener(ignored -> actions[0]++);
            check(advanced.isClickable() && advanced.isFocusable() && !panel.runsAsRoot.isEnabled(), "Collapsed actions");
            panel.setStartup(true, on, shell);
            panel.setRootFeatures(shell.rootFeatures(true, true));
            panel.render(true, true, true, true, true, true, false, false, false, ok);
            check(plain(panel.serviceValue).equals("Running without root") && panel.connectionHelp("").contains("automatically")
                    && !panel.connectionHelp("").contains("Magisk"), "Follow shell automatically");
            shot(panel, "shell");
            check(advanced.getHeight() >= dp(48) && advanced.getPaddingStart() >= dp(8)
                    && advanced.getPaddingEnd() >= dp(8), "Padded full row");
            check(advanced.performClick() && manual.getVisibility() == View.VISIBLE
                    && advanced.getContentDescription().toString().contains("expanded"), "Explicit disclosure");
            check(panel.runsAsNoRoot.isSelected() && panel.runsAsRoot.isEnabled()
                    && !panel.expanded(), "Independent of auth key");
            panel.setRunsAs(true, true, shell, true, ShizukuRootStart.STARTING);
            check(manual.getVisibility() == View.VISIBLE && !panel.runsAsRoot.isEnabled()
                    && !panel.runsAsNoRoot.isEnabled(), "Refresh and busy");
            advanced.performClick();
            panel.setRunsAs(true, true, shell, false, "Root start denied");
            check(manual.getVisibility() == View.GONE && result.getVisibility() == View.VISIBLE
                    && plain(result).equals("Root start denied"), "Error visible while folded");
            panel.setKind(root);
            panel.setRunsAs(true, true, root, false, null);
            panel.setStartup(true, on, root);
            panel.setRootFeatures(root.rootFeatures(true, true));
            panel.render(true, true, true, true, true, true, false, false, false, ok);
            check(result.getVisibility() == View.GONE && manual.getVisibility() == View.GONE
                    && panel.runsAsRoot.isSelected() && plain(panel.serviceValue).equals("Running as root")
                    && panel.connectionHelp("").contains("Magisk") && panel.connectionHelp("").contains("Stop Shizuku"), "Session versus grant");
            check(lines.getChildCount()==3 && lines.getChildAt(2).getVisibility()==View.GONE
                    && lines.getChildAt(0)==panel.serviceValue && lines.getChildAt(1)==panel.toolkitValue,
                    "Healthy card shows only service and connection");
            check(panel.connectionHelp("Guidance").startsWith("Guidance") && panel.connectionHelp("").contains("2D/3D")
                    && panel.connectionHelp("").contains("Start on boot"), "Session details available in Help");
            shot(panel, "root");
            advanced.performClick();
            panel.setRunsAs(true, true, root, false, null);
            shot(panel, "advanced");
            check(panel.runsAsRoot.getHeight() >= dp(48) && panel.runsAsNoRoot.getWidth() >= dp(48)
                    && panel.runsAsNoRoot.isEnabled() && !panel.runsAsNoRoot.isSelected(), "Manual actions");
            panel.setKind(null);
            panel.setRunsAs(true, true, null, false, null);
            panel.setStartup(true, on, null);
            panel.setRootFeatures("");
            panel.render(true, true, false, false, true, true, false, false, false, ok);
            check(!panel.runsAsRoot.isSelected() && !panel.runsAsNoRoot.isSelected()
                    && panel.authorize.getVisibility() == View.VISIBLE && !panel.connectionHelp("").contains("automatically") && !panel.connectionHelp("").contains("provides root")
                    && plain(panel.serviceValue).equals("Running"), "Lost permission clears old access");
            panel.setKind(sui);
            panel.setUse(true, false, true);
            panel.setRunsAs(true, true, sui, false, "Stale manual result");
            panel.setStartup(true, on, sui);
            panel.render(true, true, true, false, true, true, false, false, false, ok);
            check(advanced.getVisibility() == View.GONE && manual.getVisibility() == View.GONE
                    && !panel.runsAsRoot.isEnabled() && plain(result).isEmpty() && !panel.connectionHelp("").contains("automatically") && !panel.connectionHelp("").contains("provides root")
                    && panel.reconnect.getVisibility() == View.VISIBLE, "Sui route alone gives no access");
            panel.setRootFeatures(sui.rootFeatures(true, true));
            panel.render(true, true, true, true, true, true, false, false, false, ok);
            check(panel.connectionHelp("").contains("module") && panel.useApp.isSelected()
                    && plain(panel.toolkitValue).contains("Sui"), "Pending switch independent from Sui session");
            shot(panel, "sui");
            panel.setUse(false, false, false);
            panel.setKind(null);
            panel.setRunsAs(false, true, null, false, null);
            panel.setRootFeatures("");
            panel.render(true, false, false, false, false, false, false, false, true, ok);
            check(advanced.getVisibility() == View.GONE && !panel.connectionHelp("").contains("automatically") && !panel.connectionHelp("").contains("provides root")
                    && plain(panel.toolkitValue).equals("Root selected"), "Separate direct Root");
            panel.setRunsAs(true, false, null, false, null);
            check(advanced.getVisibility() == View.GONE, "No manager");
            panel.setRunsAs(true, true, null, false, null);
            check(advanced.getVisibility() == View.VISIBLE && manual.getVisibility() == View.GONE, "Reappears folded");
            check(actions[0] == 0, "No automatic changes");
        } finally { panel.dispose(); }
    }

    private void search() {
        for (String query : List.of("shizuku advanced", "shizuku manual startup", "shizuku live session", "magisk revoked", "shizuku automatic")) {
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
        layout(v, Math.min(dp(720), width - dp(48)));
        visibleText(v.findViewWithTag("shizuku-status-card"));
        visibleText(v.findViewWithTag("shizuku-advanced"));
        visibleText(v.findViewWithTag("shizuku-runs-as"));
        visibleText(v.findViewWithTag("shizuku-use"));
        Bitmap image = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(0xff050506);
        v.draw(canvas);
        try (var out = new FileOutputStream(new File(folder, "access-" + name + "-" + width + ".png"))) {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Screenshot");
        } finally { image.recycle(); }
    }
}
