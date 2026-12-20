package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;
import java.util.Objects;

/** Exercises Draw settings in the real activity and the glasses artwork with ordinary emulator input. */
final class DrawPreview871Fixture {
    private static final String PREVIEW_TAG = "draw-settings-live-preview";
    private static final String TITLE = "Show live drawing preview";
    private static final String HINT_TAG = "draw-settings-live-hint";
    private static final String[] KEYS = {DrawGestureStore.KEY_RESULT_CARD, DrawGestureStore.KEY_STRICTNESS,
            DrawGestureStore.KEY_LIVE_PREVIEW, DrawGestureStore.KEY_LIVE_HINT};
    private final Instrumentation inst;
    private final Context context;
    private DrawSettingsActivity settings;
    private int checks;

    private DrawPreview871Fixture(Instrumentation inst) {
        this.inst = inst;
        this.context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        return run(inst, false);
    }

    static int settings872(Instrumentation inst) throws Exception {
        return run(inst, true);
    }

    private static int run(Instrumentation inst, boolean includeMigration) throws Exception {
        DrawPreview871Fixture test = new DrawPreview871Fixture(inst);
        SharedPreferences prefs = test.context.getSharedPreferences(DrawGestureStore.STORE, Context.MODE_PRIVATE);
        Map<String, ?> original = prefs.getAll();
        try {
            SharedPreferences.Editor clear = prefs.edit();
            for (String key : KEYS) clear.remove(key);
            // The preserved emulator has an upgrade history. Seed the fresh-install choice for this UI fixture.
            clear.putBoolean(DrawGestureStore.KEY_LIVE_PREVIEW,true);
            test.check(clear.commit(), "Start from fresh Draw settings");
            test.settingsChecks(prefs, original.get(DrawGestureStore.KEY_GESTURES),includeMigration);
            if (includeMigration) test.migrationChecks();
            else test.glassesChecks();
        } finally {
            test.closeSettings();
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : KEYS) {
                Object value = original.get(key);
                if (value instanceof Integer n) restore.putInt(key, n);
                else if (value instanceof Boolean b) restore.putBoolean(key, b);
                else restore.remove(key);
            }
            if (!restore.commit()) throw new AssertionError("Restore original Draw settings");
        }
        return test.checks;
    }

    private void migrationChecks() {
        String store="draw_migration_fixture_"+System.nanoTime();
        SharedPreferences synthetic=context.getSharedPreferences(store,0);
        try {
            DrawGestureStore.initializeLivePreview(synthetic,100,100);
            check(synthetic.getBoolean(DrawGestureStore.KEY_LIVE_PREVIEW,false),"First install pins the preview on");
            DrawGestureStore.initializeLivePreview(synthetic,100,200);
            check(synthetic.getBoolean(DrawGestureStore.KEY_LIVE_PREVIEW,false),"A later update retains the new user's initial on choice");
            synthetic.edit().remove(DrawGestureStore.KEY_LIVE_PREVIEW).apply();
            DrawGestureStore.initializeLivePreview(synthetic,100,200);
            check(!synthetic.getBoolean(DrawGestureStore.KEY_LIVE_PREVIEW,true),"Unset 871 preview migrates to explicit off");
            DrawGestureStore.initializeLivePreview(synthetic,100,100);
            check(!synthetic.getBoolean(DrawGestureStore.KEY_LIVE_PREVIEW,true),"An explicit off remains off");
            synthetic.edit().remove(DrawGestureStore.KEY_LIVE_PREVIEW).apply();
            DrawGestureStore.initializeLivePreview(synthetic,0,0);
            check(!synthetic.getBoolean(DrawGestureStore.KEY_LIVE_PREVIEW,true),"Unknown installation age keeps preview off");
        } finally {
            if (!synthetic.edit().clear().commit() || !context.deleteSharedPreferences(store))
                throw new AssertionError("Remove isolated Draw migration fixture");
        }
    }

    private void settingsChecks(SharedPreferences prefs, Object gestures, boolean evidence872) throws Exception {
        openSettings();
        View card = tag("draw-settings-glasses");
        View preview = card == null ? null : card.findViewWithTag(PREVIEW_TAG);
        check(preview != null && titled(preview, TITLE), "Draw settings offer Show live drawing preview");
        View hint = card.findViewWithTag(HINT_TAG);
        check(hint != null && titled(hint, "Show possible match while drawing"),"Draw settings offer Show possible match while drawing");
        check(DrawGestureStore.livePreview(context) && !DrawGestureStore.liveHint(context)
                        && ((android.widget.Switch)preview).isChecked() && !((android.widget.Switch)hint).isChecked()
                        && !tag("draw-settings-reset").isEnabled(),
                "The corner preview defaults on and possible matches off");
        check(DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_ALWAYS, "Result cards still default to Always");
        click(preview);
        click(hint);
        check(!DrawGestureStore.livePreview(context) && DrawGestureStore.liveHint(context) && hint.isEnabled(),
                "Possible matches can be enabled independently with the corner preview off");
        click(preview);
        check(DrawGestureStore.livePreview(context) && tag("draw-settings-reset").isEnabled()
                        && DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_ALWAYS,
                "Turning preview on saves immediately without changing result cards");
        check(PopupPolishInstrumentation.portableBoolean(context, DrawGestureStore.STORE, DrawGestureStore.KEY_LIVE_PREVIEW, true),
                "The enabled live preview round-trips through portable settings");
        check(PopupPolishInstrumentation.portableBoolean(context, DrawGestureStore.STORE, DrawGestureStore.KEY_LIVE_HINT, true),
                "The match hint round-trips through portable settings");
        click(tag("draw-result-2"));
        check(DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_OFF && DrawGestureStore.livePreview(context),
                "Turning result cards off leaves the live preview on");
        inst.runOnMainSync(() -> preview.requestRectangleOnScreen(new Rect(0, 0, preview.getWidth(), preview.getHeight()), true));
        inst.waitForIdleSync();
        SystemClock.sleep(100);
        write(evidence872 ? "audit/872" : "audit/871", "draw-settings", inst.getUiAutomation().takeScreenshot());
        closeSettings();
        openSettings();
        check(DrawGestureStore.livePreview(context) && DrawGestureStore.liveHint(context)
                        && ((android.widget.Switch)tag(HINT_TAG)).isChecked() && DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_OFF,
                "Opening Draw settings again preserves both while-drawing switches and the result choice");
        click(tag("draw-result-1"));
        check(DrawGestureStore.livePreview(context) && DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_RUNS
                        && DrawGestureStore.showsResult(DrawGestureStore.resultCard(context), true)
                        && !DrawGestureStore.showsResult(DrawGestureStore.resultCard(context), false),
                "Only when a gesture runs still distinguishes outcomes while preview is on");
        click(tag(PREVIEW_TAG));
        check(!DrawGestureStore.livePreview(context) && DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_RUNS,
                "Turning preview off preserves the conditional results setting");
        click(tag("draw-settings-reset"));
        check(DrawGestureStore.livePreview(context) && !DrawGestureStore.liveHint(context)
                        && ((android.widget.Switch)tag(PREVIEW_TAG)).isChecked() && !((android.widget.Switch)tag(HINT_TAG)).isChecked()
                        && DrawGestureStore.resultCard(context) == DrawGestureStore.RESULT_ALWAYS
                        && !tag("draw-settings-reset").isEnabled() && Objects.equals(gestures, prefs.getAll().get(DrawGestureStore.KEY_GESTURES)),
                "Reset enables the corner preview, disables matches, restores results and retains saved drawings");
    }

    private void glassesChecks() throws Exception {
        Bitmap art=DrawGlassesPreview.loadArtwork(context);
        check(art!=null && art.getWidth()==DrawGlassesPreview.WIDTH && art.getHeight()==DrawGlassesPreview.HEIGHT,
                "Load the real On INAIR Pod artwork with its original proportions");
        Bitmap blank=Bitmap.createBitmap(art.getWidth(),art.getHeight(),Bitmap.Config.ARGB_8888);
        Bitmap trails=Bitmap.createBitmap(art.getWidth(),art.getHeight(),Bitmap.Config.ARGB_8888);
        android.graphics.Paint pen=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        float[] one={40,145,140,130,190,170,220,192}, two={375,275,305,293,280,255,250,223};
        try {
            DrawGlassesPreview.render(blank,art,pen,null,null,1);
            DrawGlassesPreview.render(trails,art,pen,one,null,1);
            int first=countChanged(blank,trails,0,trails.getWidth());
            check(first>10,"A single moving finger has a visible trail on the lit panel");
            DrawGlassesPreview.render(trails,art,pen,new float[]{208,208},new float[][]{one,two},2);
            int center=Math.round(PodScreenshotFrame.SCREEN_X/2f);
            check(countChanged(blank,trails,0,center)>10 && countChanged(blank,trails,center,trails.getWidth())>10,
                    "A stable midpoint shows the two separate finger trails on opposite sides");
            check(android.graphics.Color.alpha(trails.getPixel(0,0))==0
                            && PodScreenshotFrame.WIDTH*art.getHeight()==PodScreenshotFrame.HEIGHT*art.getWidth(),
                    "The screen artwork retains the Pod silhouette, transparency and aspect");
            placementChecks(trails);
            write("draw-preview-pod",trails.copy(Bitmap.Config.ARGB_8888,false));
        } finally { art.recycle();blank.recycle();trails.recycle(); }
        fadeAndSession();
    }

    private int countChanged(Bitmap blank,Bitmap drawn,int left,int right) {
        int changed=0;
        float x=PodScreenshotFrame.SCREEN_X/2f,y=PodScreenshotFrame.SCREEN_Y/2f,radius=PodScreenshotFrame.DISPLAY_RADIUS/2f;
        for(int py=0;py<drawn.getHeight();py++)for(int px=left;px<right;px++){
            if(blank.getPixel(px,py)==drawn.getPixel(px,py))continue;
            if(Math.hypot(px+.5f-x,py+.5f-y)>radius+1)throw new AssertionError("A trail escaped the Pod screen");
            changed++;
        }
        return changed;
    }

    private void placementChecks(Bitmap sample) throws Exception {
        Rect silhouette = inkBounds(sample, 0, sample.getWidth());
        for(int[] size:new int[][]{{810,1080},{1440,1080},{1920,1080},{3840,2160},{3840,1080}}){
            int w=size[0],h=size[1];
            for(PhysicalFeedbackPlacement.Layout layout:PhysicalFeedbackPlacement.Layout.values()){
                var places=PhysicalFeedbackPlacement.place(sample.getWidth(),sample.getHeight(),w,h,layout,true);
                int eyes=layout==PhysicalFeedbackPlacement.Layout.TWO_D?1:2;
                float eye=(float)w/eyes,compress=layout==PhysicalFeedbackPlacement.Layout.HALF_SBS?.5f:1f;
                float logical=eye/compress,inset=Math.min(logical,h)*.035f;
                check(places.size()==eyes,"Draw preview eye count for "+w+"x"+h+" "+layout);
                float wantHeight=Math.min(h*.25f,logical*.32f*sample.getHeight()/sample.getWidth());
                for(int i=0;i<eyes;i++){
                    var at=places.get(i);float dw=sample.getWidth()*at.scaleX(),dh=sample.getHeight()*at.scaleY();
                    check(Math.abs(eye*(i+1)-at.x()-dw-inset*compress)<1f && Math.abs(h-at.y()-dh-inset)<1f
                                    && at.x()>eye*(i+.5f) && at.y()>h/2f,"Lower-right safe corner for each eye "+layout);
                    check(Math.abs(dh-wantHeight)<1f && Math.abs(at.scaleX()/compress-at.scaleY())<.001f,
                            "Quarter-height unclipped Pod with correct eye proportions "+layout);
                }
                if(w==1920 && h==1080){
                    Bitmap screen=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas c=new android.graphics.Canvas(screen);
                    for(var at:places)c.drawBitmap(sample,null,new android.graphics.RectF(at.x(),at.y(),
                            at.x()+sample.getWidth()*at.scaleX(),at.y()+sample.getHeight()*at.scaleY()),null);
                    check(screen.getPixel(w/2,h/2)==0,"The preview leaves the center transparent");
                    for (int eyeIndex=0; eyeIndex<eyes; eyeIndex++) {
                        var at=places.get(eyeIndex);
                        Rect actual=inkBounds(screen, Math.round(eye*eyeIndex), Math.round(eye*(eyeIndex+1)));
                        check(!actual.isEmpty()
                                        && Math.abs(actual.left-at.x()-silhouette.left*at.scaleX())<=2
                                        && Math.abs(actual.right-at.x()-silhouette.right*at.scaleX())<=2
                                        && Math.abs(actual.top-at.y()-silhouette.top*at.scaleY())<=2
                                        && Math.abs(actual.bottom-at.y()-silhouette.bottom*at.scaleY())<=2,
                                "Projected Pod pixels occupy the expected lower-right silhouette in "+layout+" eye "+eyeIndex);
                    }
                    write("draw-placement-"+layout.name().toLowerCase(java.util.Locale.ROOT),screen);
                }
            }
        }
        check(PhysicalFeedbackPlacement.place(268,641,1920,1080,null,true).isEmpty(),"Unknown packing has no Draw target");
    }

    private static Rect inkBounds(Bitmap image, int left, int right) {
        Rect result=new Rect();
        int[] row=new int[right-left];
        for (int y=0; y<image.getHeight(); y++) {
            image.getPixels(row,0,row.length,left,y,row.length,1);
            for (int x=0; x<row.length; x++) {
                if ((row[x]>>>24)>=32) result.union(left+x,y,left+x+1,y+1);
            }
        }
        return result;
    }

    private void fadeAndSession() throws Exception {
        final class Sink implements DrawGlassesPreview.Output {
            volatile boolean ready=true,shown;
            volatile int renders;
            volatile boolean partial;
            Bitmap last;
            public boolean open(){return ready;}
            public boolean current(){return ready;}
            public Bitmap artwork(){return DrawGlassesPreview.loadArtwork(context);}
            public void show(Bitmap frame){
                last=frame;
                int alpha=android.graphics.Color.alpha(frame.getPixel(Math.round(PodScreenshotFrame.SCREEN_X/2f),
                        Math.round(PodScreenshotFrame.SCREEN_Y/2f)));
                if(alpha>0&&alpha<255)partial=true;
                shown=true;renders++;
            }
            public void close(){shown=false;}
        }
        Sink output=new Sink();
        DrawGlassesPreview player=new DrawGlassesPreview(new android.os.Handler(android.os.Looper.getMainLooper()),output);
        DrawStrokeCapture path=new DrawStrokeCapture();
        DrawStrokeCapture.Sink ignored=new DrawStrokeCapture.Sink(){
            public void stroke(float[] xy,int fingers,long duration,int tap,int flags){}
            public void hold(boolean on){}
        };
        Runnable newStroke=()->{
            path.cancel(ignored);
            path.frame(1,new float[]{100},new float[]{100},500,false,ignored);
            path.frame(1,new float[]{180},new float[]{110},550,false,ignored);
            player.progress(path);
        };
        try {
            inst.runOnMainSync(newStroke);
            check(output.shown&&output.renders>0,"An eligible output displays the active stroke");
            inst.runOnMainSync(()->{
                Bitmap before=output.last.copy(Bitmap.Config.ARGB_8888,false);
                try {
                    // The final event can arrive before the next live paint.
                    path.frame(1,new float[]{315},new float[]{300},555,false,ignored);
                    player.lift(path.pointsFrom(0),null,1);
                    check(!before.sameAs(output.last),"Lift paints the final motion even between live frames");
                } finally {before.recycle();}
            });
            SystemClock.sleep(DrawGlassesPreview.FADE_MS+180);
            inst.waitForIdleSync();
            check(!output.shown&&output.partial,"Lift fades the entire device to transparent and closes the surface");
            inst.runOnMainSync(newStroke);
            output.ready=false;
            SystemClock.sleep(250);
            inst.waitForIdleSync();
            check(!output.shown,"A lost display or changed session releases the surface while the finger is still down");
            int renders=output.renders;
            inst.runOnMainSync(newStroke);
            check(!output.shown&&output.renders==renders,"No visible destination produces no surface");
            output.ready=true;
            inst.runOnMainSync(()->player.progress(path));
            check(!output.shown,"A refused stroke is never routed to a replacement display mid-stroke");
            inst.runOnMainSync(()->{
                path.cancel(ignored);
                path.frame(1,new float[]{100},new float[]{100},600,false,ignored);
                player.skip(path);
                path.frame(1,new float[]{200},new float[]{200},605,false,ignored);
                player.progress(path);
                player.lift(path.pointsFrom(0),null,1);
            });
            check(!output.shown,"Enabling a preview mid-stroke never shows earlier points or revives it on lift");
        } finally {inst.runOnMainSync(player::dispose);}
    }

    private void openSettings() {
        settings = (DrawSettingsActivity) inst.startActivitySync(new Intent(context, DrawSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        inst.waitForIdleSync();
    }

    private void closeSettings() {
        if (settings == null) return;
        if (!settings.isFinishing()) inst.runOnMainSync(settings::finish);
        inst.waitForIdleSync();
        settings = null;
    }

    private View tag(String name) { return settings.getWindow().getDecorView().findViewWithTag(name); }

    private static boolean titled(View view, String label) {
        if (view instanceof TextView text && label.equals(text.getText().toString().replace(LastWords.NO_BREAK, ' '))) return true;
        if (view instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (titled(group.getChildAt(i), label)) return true;
        return false;
    }

    private void click(View view) {
        check(view != null && view.isShown() && view.isEnabled() && view.isClickable(), "The Draw setting is actionable");
        inst.runOnMainSync(view::performClick);
        inst.waitForIdleSync();
    }

    private void write(String name, Bitmap image) throws Exception {
        write("audit/871",name,image);
    }

    private void write(String directory, String name, Bitmap image) throws Exception {
        check(image != null && image.getWidth() > 0 && image.getHeight() > 0, "Rendered " + name);
        try {
            File dir = new File(context.getExternalFilesDir(null), directory);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new AssertionError("Create Draw evidence directory");
            try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, out), "Saved " + name);
            }
        } finally { image.recycle(); }
    }

    private void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); checks++; }
}
