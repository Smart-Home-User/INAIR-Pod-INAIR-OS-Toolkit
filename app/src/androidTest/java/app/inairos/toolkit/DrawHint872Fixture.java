package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Uses synthetic drawings only. Does not open physical displays or invoke a gesture action. */
final class DrawHint872Fixture {
    private final Instrumentation inst;
    private final Context context;
    private int checks;
    private DrawHint872Fixture(Instrumentation inst) { this.inst=inst;context=inst.getTargetContext(); }
    static int run(Instrumentation inst) throws Exception {
        DrawHint872Fixture fixture=new DrawHint872Fixture(inst);
        fixture.run();
        return fixture.checks;
    }
    private void check(boolean ok,String label) { if (!ok) throw new AssertionError(label);checks++; }

    /** A stroke that turns ambiguous keeps the last hint for about half a second, then clears it. */
    static int run933(Instrumentation inst) {
        DrawHint872Fixture fixture=new DrawHint872Fixture(inst);
        fixture.ambiguityGrace();
        return fixture.checks;
    }

    private void ambiguityGrace() {
        float[] saved=DrawGestureMatcher.resample(new float[]{60,100,240,100,240,250},30);
        var gesture=new DrawGestureStore.Gesture(1,"Toggle AI 3D",true,1,new int[]{1,1},new String[]{"",""},
                new float[][]{DrawGestureMatcher.normalize(saved)},0);
        DrawHintCatalog catalog=DrawHintCatalog.decode(DrawHintCatalog.encode(List.of(gesture)));
        Sink sink=new Sink();
        DrawHintPlayer player=new DrawHintPlayer(new Handler(Looper.getMainLooper()),sink);
        DrawStrokeCapture capture=new DrawStrokeCapture();
        long[] diverged=new long[1];
        try {
            inst.runOnMainSync(()->player.configure(catalog));
            start(capture,player,true);
            stableMotion(capture,player,()->{
                check(sink.visible,"A matching prefix shows its hint");
                for (int x=185;x>=45;x-=20) frame(capture,x);
                diverged[0]=SystemClock.uptimeMillis();
                player.progress(capture,true);
            });
            SystemClock.sleep(300);
            inst.waitForIdleSync();
            check(sink.visible && sink.hides==0 && capture.active(),
                    "A stroke that turns ambiguous keeps the last hint while the finger is down (not after 128 ms)");
            waitFor(() -> !sink.visible,"Continued ambiguity clears the hint after the grace period");
            long shownFor=SystemClock.uptimeMillis()-diverged[0];
            check(shownFor>=DrawHintPlayer.CLEAR_GRACE_MS-60,
                    "The hint stayed about half a second after the stroke turned ambiguous ("+shownFor+" ms)");
        } finally {inst.runOnMainSync(player::finish);}
    }

    private void run() throws Exception {
        switchesDuringStroke();
        float[] saved=DrawGestureMatcher.resample(new float[]{60,100,240,100,240,250},30);
        var gesture=new DrawGestureStore.Gesture(1,"Toggle AI 3D",true,1,new int[]{1,1},new String[]{"",""},
                new float[][]{DrawGestureMatcher.normalize(saved)},0);
        DrawHintCatalog catalog=DrawHintCatalog.decode(DrawHintCatalog.encode(List.of(gesture)));
        var design=catalog.possible(saved,null,1);
        check(design!=null && design.name().equals(gesture.name()),"A unique saved shape can suggest its name");
        Sink sink=new Sink();
        DrawHintPlayer player=new DrawHintPlayer(new Handler(Looper.getMainLooper()),sink);
        DrawStrokeCapture capture=new DrawStrokeCapture();
        try {
            inst.runOnMainSync(()->player.configure(catalog));
            start(capture,player,true);
            check(sink.shows==0,"A new or stationary stroke is silent");
            stableMotion(capture,player);
            check(sink.shows==1 && sink.last==design,"Two distinct plausible motion updates show the saved hint");
            inst.runOnMainSync(player::finish);
            check(!sink.visible,"On lift the center hint disappears immediately");
            inst.runOnMainSync(()->player.progress(capture,true));
            check(!sink.visible && sink.shows==1,"A finished stroke cannot reopen the hint");

            start(capture,player,true);
            stableMotion(capture,player);
            check(sink.visible,"A new stroke can show a new hint");
            sink.current=false;
            SystemClock.sleep(240);
            inst.waitForIdleSync();
            check(!sink.visible,"A changed session clears a stationary hint");
            sink.current=true;
            inst.runOnMainSync(()->player.progress(capture,true));
            check(!sink.visible,"The old stroke cannot reappear on a replacement display");
            start(capture,player,false);
            stableMotion(capture,player);
            check(!sink.visible,"Turning on the hint mid-stroke waits for a fresh finger-down");
            start(capture,player,true);
            stableMotion(capture,player,()->{
                check(sink.visible,"A matching prefix is visible before its final divergent motion");
                for (int x=185;x>=45;x-=20) frame(capture,x);
                player.progress(capture,true);
            });
            waitFor(() -> !sink.visible,"The final divergent frame withdraws a hint even when motion stops inside the sample interval");
            start(capture,player,true);
            stableMotion(capture,player);
            inst.runOnMainSync(()->player.configure(null));
            check(!sink.visible,"Changing the catalog or disabling the feature revokes the current suggestion");
        } finally {inst.runOnMainSync(player::finish);}
        pictures(design,saved);
    }

    private void switchesDuringStroke() {
        var sweep=new DrawGestureStore.Gesture(1,"Sweep",true,1,
                new int[]{DrawActions.NOTHING,DrawActions.NOTHING,DrawActions.TOGGLE_AI3D,DrawActions.TOGGLE_AI3D},new String[]{"","","",""},
                new float[][]{DrawGestureMatcher.normalize(new float[]{60,100,140,100})},DrawGestureStore.RUN_RELEASE);
        var corner=new DrawGestureStore.Gesture(2,"Corner",true,1,
                new int[]{DrawActions.VOICE_ASSISTANT,DrawActions.NOTHING,DrawActions.VOICE_ASSISTANT,DrawActions.TOGGLE_AI3D},new String[]{"","","",""},
                new float[][]{DrawGestureMatcher.normalize(new float[]{60,100,140,100,140,340})},DrawGestureStore.RUN_RELEASE);
        DrawHintCatalog catalog=DrawHintCatalog.decode(DrawHintCatalog.encode(List.of(sweep,corner)));
        check(catalog!=null,"A catalog of saved preview shapes is accepted");
        Sink output=new Sink();
        DrawHintPlayer player=new DrawHintPlayer(new Handler(Looper.getMainLooper()),output);
        DrawStrokeCapture capture=new DrawStrokeCapture();
        Context isolated=new ContextWrapper(context) {
            @Override public SharedPreferences getSharedPreferences(String name,int mode) {
                return super.getSharedPreferences("draw_hint_lift_fixture",mode);
            }
        };
        SharedPreferences local=isolated.getSharedPreferences(DrawGestureStore.STORE,0);
        local.edit().clear().commit();
        List<String> actions=new ArrayList<>();
        DrawModeController controller=new DrawModeController(isolated,null,
                target -> actions.add("app"),target -> actions.add("assistant"));
        try {
            check(DrawGestureStore.save(isolated,sweep)&&DrawGestureStore.save(isolated,corner),"Store both isolated test gestures");
            DrawGestureStore.setResultCard(isolated,DrawGestureStore.RESULT_OFF);
            inst.runOnMainSync(() -> player.configure(catalog));
            start(capture,player,true);
            SystemClock.sleep(75);
            inst.runOnMainSync(() -> {
                for(int x=80;x<=130;x+=10) frame(capture,x);
                player.progress(capture,true);
            });
            SystemClock.sleep(75);
            inst.runOnMainSync(() -> { frame(capture,140);player.progress(capture,true); });
            waitFor(() -> output.visible,"A distinct straight prefix shows the first possible match");
            check(output.last.name().equals(sweep.name())&&actions.isEmpty(),"The first hint is visual-only");

            SystemClock.sleep(75);
            AtomicBoolean stayedVisible=new AtomicBoolean();
            inst.runOnMainSync(() -> {
                for(int y=120;y<=340;y+=20) frame(capture,140,y);
                player.progress(capture,true);
                stayedVisible.set(output.visible&&output.last.name().equals(sweep.name()));
            });
            check(stayedVisible.get(),"Keep the current hint visible while a stronger match settles");
            waitFor(() -> output.last!=null&&output.last.name().equals(corner.name()),
                    "A stronger match replaces the card on the same stroke even if motion pauses");
            check(output.visible&&output.hides==0&&capture.active()&&actions.isEmpty(),
                    "The card switches in place while the finger is down and no action runs");
            check(output.last.label(ExternalShortcutPolicy.MULTI).equals(DrawActions.label(DrawActions.VOICE_ASSISTANT))
                            &&output.last.label(ExternalShortcutPolicy.SINGLE).equals(DrawActions.label(DrawActions.NOTHING))
                            &&output.last.label(2).equals(DrawActions.label(DrawActions.VOICE_ASSISTANT))
                            &&output.last.label(3).equals(DrawActions.label(DrawActions.TOGGLE_AI3D))
                            &&output.last.label(ExternalShortcutPolicy.UNKNOWN).equals(corner.name()),
                    "Preview text follows window mode and falls back to the saved name when the mode is unknown");

            inst.runOnMainSync(() -> {
                player.finish();
                capture.frame(0,new float[0],new float[0],SystemClock.uptimeMillis(),false,new DrawStrokeCapture.Sink() {
                    @Override public void hold(boolean holding) { }
                    @Override public void stroke(float[] xy,int fingers,long ms,int tap,int flags) {
                        controller.onStroke(xy,fingers,ms,tap,ExternalShortcutPolicy.MULTI,flags);
                    }
                });
            });
            check(!output.visible&&actions.equals(List.of("assistant")),"The finished stroke runs its action exactly once on lift");
        } finally {
            inst.runOnMainSync(player::finish);
            local.edit().clear().commit();
        }
    }

    private void waitFor(BooleanSupplier condition,String label) {
        long deadline=SystemClock.uptimeMillis()+1200;
        while(!condition.getAsBoolean()&&SystemClock.uptimeMillis()<deadline) SystemClock.sleep(25);
        inst.waitForIdleSync();
        check(condition.getAsBoolean(),label);
    }

    private final class Sink implements DrawHintPlayer.Output {
        volatile boolean current=true,visible;
        int shows,hides;
        volatile DrawHintCatalog.Shape last;
        public boolean open(){return current;}
        public boolean current(){return current;}
        public void show(DrawHintCatalog.Shape shape){last=shape;visible=true;shows++;}
        public void hide(){visible=false;hides++;}
        public void close(){hide();}
    }
    private static final DrawStrokeCapture.Sink SILENT=new DrawStrokeCapture.Sink(){
        public void hold(boolean holding) { }
        public void stroke(float[] xy,int fingers,long ms,int tap,int flags) { }
    };
    private void start(DrawStrokeCapture capture,DrawHintPlayer player,boolean allow) {
        inst.runOnMainSync(()->{
            capture.cancel(SILENT);
            frame(capture,60);
            player.progress(capture,allow);
        });
    }
    private static void frame(DrawStrokeCapture capture,int x) {
        frame(capture,x,100);
    }
    private static void frame(DrawStrokeCapture capture,int x,int y) {
        capture.frame(1,new float[]{x},new float[]{y},SystemClock.uptimeMillis(),false,SILENT);
    }
    private void stableMotion(DrawStrokeCapture capture,DrawHintPlayer player) {
        stableMotion(capture,player,()->{});
    }
    private void stableMotion(DrawStrokeCapture capture,DrawHintPlayer player,Runnable afterShown) {
        SystemClock.sleep(75);
        inst.runOnMainSync(()->{
            for (int x=80;x<=180;x+=20) frame(capture,x);
            player.progress(capture,true);
        });
        check(capture.pointCount()>=4,"Synthetic prefix includes real motion");
        SystemClock.sleep(75);
        inst.runOnMainSync(()->{frame(capture,205);player.progress(capture,true);});
        SystemClock.sleep(240);
        inst.runOnMainSync(afterShown);
    }
    private void pictures(DrawHintCatalog.Shape shape,float[] stroke) throws Exception {
        Bitmap hint=DrawFeedbackRenderer.possibleMatch(context,shape,ExternalShortcutPolicy.MULTI);
        Bitmap art=DrawGlassesPreview.loadArtwork(context);
        check(hint!=null&&art!=null,"Both existing renderers load their packaged artwork");
        Bitmap pod=Bitmap.createBitmap(art.getWidth(),art.getHeight(),Bitmap.Config.ARGB_8888);
        try {
            check(bright(hint,10,12,60,65)>10,"Compact card has the saved thumbnail at left");
            check(bright(hint,65,12,hint.getWidth()-8,35)>10,"Possible match appears on its own secondary line");
            check(bright(hint,65,37,hint.getWidth()-8,65)>20,"Gesture name has a larger separate line");
            save("draw-hint-card",hint);
            DrawGlassesPreview.render(pod,art,new Paint(Paint.ANTI_ALIAS_FLAG),stroke,null,1);
            for (var layout:PhysicalFeedbackPlacement.Layout.values()) {
                int w=1920,h=1080,eyes=layout==PhysicalFeedbackPlacement.Layout.TWO_D?1:2;
                Bitmap output=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                try {
                    Canvas c=new Canvas(output);
                    for(var position:PhysicalFeedbackPlacement.place(hint.getWidth(),hint.getHeight(),w,h,layout)) {
                        RectF bounds=draw(c,hint,position);
                        float eyeCenter=(w/(float)eyes)*(.5f+(bounds.centerX()>w*.5f && eyes==2?1:0));
                        check(Math.abs(bounds.centerX()-eyeCenter)<1&&Math.abs(bounds.centerY()-h*.5f)<1,
                                "Possible match is centered in each "+layout+" eye");
                        check(Color.alpha(output.getPixel((int)bounds.centerX(),h/2))>100,"Center contains actual card pixels");
                    }
                    if (eyes==1) save("draw-hint-center",output);
                    for(var position:PhysicalFeedbackPlacement.place(pod.getWidth(),pod.getHeight(),w,h,layout,true)) {
                        RectF bounds=draw(c,pod,position);
                        check(bounds.top>h*.6f,"Corner Pod stays separate from center hint");
                    }
                    save("draw-hint-both-"+layout.name().toLowerCase(Locale.ROOT),output);
                } finally {output.recycle();}
            }
        } finally {pod.recycle();art.recycle();hint.recycle();}
    }
    private static RectF draw(Canvas c,Bitmap image,PhysicalFeedbackPlacement.Placement p) {
        RectF rect=new RectF(p.x(),p.y(),p.x()+image.getWidth()*p.scaleX(),p.y()+image.getHeight()*p.scaleY());
        c.drawBitmap(image,null,rect,new Paint(Paint.FILTER_BITMAP_FLAG));
        return rect;
    }
    private static int bright(Bitmap image,int left,int top,int right,int bottom) {
        int count=0;
        for(int y=top;y<bottom;y++) for(int x=left;x<right;x++) {
            int pixel=image.getPixel(x,y);
            if (Color.alpha(pixel)>160 && Color.green(pixel)>140) count++;
        }
        return count;
    }
    private void save(String name,Bitmap image) throws Exception {
        File dir=new File(context.getExternalFilesDir(null),"audit/872");
        if (!dir.isDirectory()&&!dir.mkdirs()) throw new AssertionError("Create 872 illustration directory");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))) {
            check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Saved "+name);
        }
    }
}
