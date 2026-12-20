package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;

/** Emulator fixtures only: no real sessions, network discovery or media commands. */
public final class PodMediaInstrumentation extends Instrumentation {
    private static final long ALL=PlaybackState.ACTION_PLAY_PAUSE|PlaybackState.ACTION_STOP
            |PlaybackState.ACTION_PLAY|PlaybackState.ACTION_PAUSE|PlaybackState.ACTION_SKIP_TO_PREVIOUS
            |PlaybackState.ACTION_SKIP_TO_NEXT|PlaybackState.ACTION_REWIND
            |PlaybackState.ACTION_FAST_FORWARD|PlaybackState.ACTION_SEEK_TO;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try {
            Throwable[] failure={null};
            runOnMainSync(()->{try{touchTests();artworkTests();physicalFeedbackTests();}
                catch(Throwable error){failure[0]=error;}});
            if(failure[0]!=null)throw failure[0];
            cleanupTests();
            result.putString("result","PASS: media normal/helper-safe fonts, 2-line titles, circular insets, four window shapes, all five actions, source chip, disabled controls, physical feedback/slider/one-buffer reuse/cleanup");
            finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+failure);finish(0,result);}
    }
    /** Media Controls, as Remote Controls opens it. */
    static void open(PodWidgetDeckWindowView view){
        view.setEnabledPages(new int[]{0,WidgetPages.REMOTE_CONTROLS});view.showPage(WidgetPages.REMOTE_CONTROLS);view.openRemotePage(1);
    }
    private static void open(PodWidgetDeckActivity.PodDeckView view){
        try{Method turn=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("setPageInternal",int.class);turn.setAccessible(true);turn.invoke(view,1);}
        catch(ReflectiveOperationException missing){throw new AssertionError(missing);}
    }
    private static String[] fixture(){
        return new String[]{"cast:Example display","A longer episode title for a clean two-line layout",
                "Example player · Example display","3",String.valueOf(ALL),"300000","1200000","test-session","fixture-command","manual"};
    }
    private PodWidgetDeckWindowView window(ArrayList<Integer> keys,ArrayList<Integer> widget,int[] redraws){
        return new PodWidgetDeckWindowView(getTargetContext(),new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int action){keys.add(action);}
            public void onVolume(int direction){}public void onWidgetAction(int action){widget.add(action);}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){redraws[0]++;}
            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
        });
    }
    private void touchTests(){
        check(ALL==895,"Pure geometry action bits match Android");
        for(int[] shape:new int[][]{{416,416},{320,560},{960,540},{1000,280}}){
            ArrayList<Integer> keys=new ArrayList<>(),widget=new ArrayList<>();
            PodWidgetDeckWindowView view=window(keys,widget,new int[1]);
            try {
                view.layout(0,0,shape[0],shape[1]);PodMediaInstrumentation.open(view);
                view.setMediaTimeline(fixture());
                for(int action=1;action<=5;action++){
                    tap(view,MediaWidgetLayout.x(action,0),MediaWidgetLayout.y(action,0));
                    check(keys.size()==action&&keys.get(action-1)==action,"Helper button routing in each window shape");
                }
                tap(view,208,135);check(widget.isEmpty(),"Title no longer opens source picker");
                tap(view,208,87);check(widget.equals(java.util.List.of(80)),"Source chip opens picker");
            }finally{view.release();}

            keys.clear();
            PodWidgetDeckActivity.PodDeckView normal=new PodWidgetDeckActivity.PodDeckView(getTargetContext(),
                    new PodWidgetDeckActivity.PodDeckView.Host(){
                        public void onExit(){}public void onMediaAction(String token,int action){keys.add(action);}
                        public void onVolume(int direction){}public String privilegeStatus(){return "Test";}
                        public String controllerStatus(){return "Stopped";}
                        public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);}
                        public int volumePercent(){return 50;}
                    });
            normal.layout(0,0,shape[0],shape[1]);open(normal);
            normal.setMediaState(PodWidgetDeckActivity.MediaState.parse(fixture()));
            try {
                for(int action=1;action<=5;action++){
                    tap(normal,MediaWidgetLayout.x(action,0),MediaWidgetLayout.y(action,0));
                    check(keys.size()==action&&keys.get(action-1)==action,"Normal button routing in each window shape: "+action+" of "+keys+" at "+shape[0]+"x"+shape[1]);
                }
                normal.setMediaState(PodWidgetDeckActivity.MediaState.empty());
                tap(normal,208,238);check(keys.size()==5,"Empty normal widget cannot dispatch playback");
            }finally{normal.onDetachedFromWindow();}
        }
        ArrayList<Integer> keys=new ArrayList<>(),widget=new ArrayList<>();
        PodWidgetDeckWindowView view=window(keys,widget,new int[1]);
        try{
            view.layout(0,0,416,416);PodMediaInstrumentation.open(view);view.setMediaTimeline(fixture());
            view.handleRawPointer(0,208,238);view.handleRawPointer(1,208,238);
            check(keys.isEmpty(),"Visual pointer stream never dispatches media commands");
            view.handleRawGesture(208,238,208,238,70);
            check(keys.equals(java.util.List.of(1)),"Raw completed tap dispatches once");
            String[] disabled=fixture();disabled[4]="0";view.setMediaTimeline(disabled);
            tap(view,208,238);tap(view,110,205);tap(view,306,267);
            check(keys.size()==1,"Disabled helper buttons cannot dispatch media commands");
        }finally{view.release();}
    }
    private void artworkTests(){
        try {
            for(int action=2;action<=5;action++)for(boolean pressed:new boolean[]{false,true}) {
                Bitmap control=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                try {
                    MediaWidgetArtwork.controls(new Canvas(control),ALL,true,pressed?action:0);
                    int x=Math.round(MediaWidgetLayout.x(action,0)),y=Math.round(MediaWidgetLayout.y(action,0));
                    check(android.graphics.Color.alpha(control.getPixel(x+18,y))==255&&android.graphics.Color.alpha(control.getPixel(x+30,y))<64,
                            "Control "+action+" is a round key, not "+android.graphics.Color.alpha(control.getPixel(x+18,y))+" "+android.graphics.Color.alpha(control.getPixel(x+30,y)));
                    check(control.getPixel(x,y-18)!=control.getPixel(x,y+18),"The key face is shaded");
                }finally{control.recycle();}
            }
            Context normal=getTargetContext();
            Context helper=new ContextWrapper(normal){
                @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                    var info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                    info.uid=android.os.Process.myUid()==0?2000:0;return info;
                }
            };
            Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",Context.class,
                    String[].class,String.class,PodWidgetDeckActivity.DeckState.class);create.setAccessible(true);
            Method draw=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("drawMedia",Canvas.class);draw.setAccessible(true);
            Method measure=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",String.class,float.class,boolean.class);measure.setAccessible(true);
            ArrayList<String[]> cases=new ArrayList<>();
            cases.add(fixture());
            String[] shortTitle=fixture();shortTitle[1]="Example episode";cases.add(shortTitle);
            String[] readOnly=fixture();readOnly[4]=String.valueOf(PlaybackState.ACTION_PLAY_PAUSE);cases.add(readOnly);
            cases.add(new String[]{"cast:TV remote","Example TV","Connected · Remote buttons","0",String.valueOf(ALL&~PlaybackState.ACTION_SEEK_TO),"0","0"});
            cases.add(new String[]{"cast:disconnected","Source disconnected","Tap above to choose another","0","0","0","0"});
            cases.add(new String[0]);
            String[] veryLong=fixture();veryLong[1]="A title with 😀 characters and an extremelylongunbrokenwordthatdoesnotfit for title wrapping";cases.add(veryLong);
            RemoteCastNotificationService.pickerOpen=false;
            for(Context context:new Context[]{normal,helper})for(int i=0;i<cases.size();i++) {
                String[] sample=cases.get(i);
                Object view=create.invoke(null,context,sample,"",PodWidgetDeckActivity.DeckState.empty());
                Bitmap ink=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                try {
                    Canvas canvas=context==helper?new NoNativeTextCanvas(ink):new Canvas(ink);
                    draw.invoke(view,canvas);
                    int pixels=0;
                    for(int y=0;y<416;y++)for(int x=0;x<416;x++){
                        if(android.graphics.Color.alpha(ink.getPixel(x,y))==0)continue;
                        pixels++;
                        check(Math.hypot(x-208,y-208)<200,"Media artwork stays safely inside circular edge");
                        check(y>=76&&y<=357,"Media clears status and footer");
                    }
                    check(pixels>1000,"Visible media artwork");
                    if(sample.length>1){
                        String[] lines=MediaWidgetLayout.titleLines(sample[1],MediaWidgetLayout.TITLE_WIDTH,
                                value->{try{return (float)measure.invoke(view,value,MediaWidgetLayout.TITLE_SIZE,true);}
                                catch(Exception failure){throw new IllegalStateException(failure);}});
                        for(String line:lines)check((float)measure.invoke(view,line,MediaWidgetLayout.TITLE_SIZE,true)
                                <=MediaWidgetLayout.TITLE_WIDTH+.1f,"Measured title fits both font backends");
                    }
                }finally{ink.recycle();}
                Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(context,sample,"",PodWidgetDeckActivity.DeckState.empty(),1);
                try(FileOutputStream out=new FileOutputStream(new File(normal.getExternalCacheDir(),"media-"+i
                        +(context==helper?"-helper":"")+BuildConfig.VERSION_CODE+".png"))){frame.compress(Bitmap.CompressFormat.PNG,100,out);}
                finally{frame.recycle();}
            }
        }catch(Exception failure){throw new IllegalStateException("Media artwork",failure);}
    }
    private void physicalFeedbackTests(){
        ArrayList<Integer> keys=new ArrayList<>(),widget=new ArrayList<>();
        int[] redraws={0};PodWidgetDeckWindowView view=window(keys,widget,redraws);
        Bitmap base=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),fixture(),"",PodWidgetDeckActivity.DeckState.empty(),1);
        Bitmap sheet=Bitmap.createBitmap(416,WidgetPages.SHEET_HEIGHT,Bitmap.Config.ARGB_8888);
        new Canvas(sheet).drawColor(android.graphics.Color.MAGENTA);
        Canvas sheetCanvas=new Canvas(sheet);
        sheetCanvas.save();sheetCanvas.clipRect(0,416,416,832);
        sheetCanvas.drawColor(android.graphics.Color.TRANSPARENT,android.graphics.PorterDuff.Mode.CLEAR);
        sheetCanvas.drawBitmap(base,0,416,null);sheetCanvas.restore();
        try {
            view.layout(0,0,416,416);PodMediaInstrumentation.open(view);
            view.setSheet(sheet);view.setMediaTimeline(fixture());
            view.handleRawPointer(0,208,238);
            Bitmap borrowed=view.borrowPhysicalFrame(null);
            check(borrowed!=null&&!borrowed.sameAs(base),"Physical media layer shows pressed feedback");
            check(borrowed.getPixel(208,100)==base.getPixel(208,100),"Composite copies media sheet row, not clock row");
            double farthestChange=0;
            for(int y=0;y<416;y++)for(int x=0;x<416;x++)
                if(borrowed.getPixel(x,y)!=base.getPixel(x,y))farthestChange=Math.max(farthestChange,
                        Math.hypot(x-MediaWidgetLayout.CENTER_X,y-MediaWidgetLayout.CENTER_Y));
            check(farthestChange<=48,"Press feedback stays within button and antialiased edge: "+farthestChange);
            view.handleRawPointer(3,208,238);check(view.borrowPhysicalFrame(base)==base,"Cancel restores unmodified frame");
            view.handleRawPointer(0,110,205);Bitmap reused=view.borrowPhysicalFrame(base);
            check(reused==borrowed,"Only one feedback buffer is allocated/reused");
            view.handleRawPointer(3,110,205);
            view.handleRawPointer(0,108,319);view.handleRawPointer(2,258,319);
            Bitmap dragged=view.borrowPhysicalFrame(base);
            check(dragged==borrowed&&!dragged.sameAs(base),"Physical slider drag reuses buffer and moves thumb");
            view.handleRawPointer(3,258,319);
            view.showPage(0);view.showPage(1);check(view.borrowPhysicalFrame(base)==base,"Page changes clear media feedback");
            view.handleRawPointer(0,208,238);view.borrowPhysicalFrame(base);
            String[] changed=fixture();changed[7]="another-session";view.setMediaTimeline(changed);
            check(view.borrowPhysicalFrame(base)==base,"Source changes clear pressed feedback");
            view.release();check(borrowed.isRecycled(),"Closing deck recycles feedback frame");
            check(keys.isEmpty(),"Feedback/cancel/drag never injected playback commands");
        }finally{view.release();sheet.recycle();base.recycle();}
    }
    private void cleanupTests(){
        int[] redraws={0},atClose={0};
        runOnMainSync(()->{
            PodWidgetDeckWindowView view=window(new ArrayList<>(),new ArrayList<>(),redraws);
            view.layout(0,0,416,416);PodMediaInstrumentation.open(view);view.setMediaTimeline(fixture());
            view.handleRawPointer(0,208,238);view.handleRawPointer(1,208,238);
            view.release();atClose[0]=redraws[0];
        });
        android.os.SystemClock.sleep(300);
        runOnMainSync(()->check(redraws[0]==atClose[0],"No delayed feedback redraw after closing deck"));
    }
    private static void tap(android.view.View view,float x,float y){
        float size=Math.min(view.getWidth(),view.getHeight());
        float px=(view.getWidth()-size)/2f+x*size/416f,py=(view.getHeight()-size)/2f+y*size/416f;
        long now=android.os.SystemClock.uptimeMillis();
        for(int action:new int[]{0,1}){
            MotionEvent event=MotionEvent.obtain(now,now,action,px,py,0);
            try{view.onTouchEvent(event);}finally{event.recycle();}
        }
    }
    private static final class NoNativeTextCanvas extends Canvas{
        NoNativeTextCanvas(Bitmap bitmap){super(bitmap);}
        @Override public void drawText(String text,float x,float y,Paint paint){throw new AssertionError("Helper attempted native text");}
    }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
