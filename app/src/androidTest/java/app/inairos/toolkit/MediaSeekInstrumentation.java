package app.inairos.toolkit;

import android.view.MotionEvent;

/** Isolated renderer/gesture tests. No playback or global input is injected. */
public final class MediaSeekInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args){super.onCreate(args);start();}
    public void onStart(){
        android.os.Bundle out=new android.os.Bundle();final Throwable[] failure={null};
        runOnMainSync(()->{try{
            String[] state={"cast:Example display","Example episode","Example player", "3",
                    String.valueOf(android.media.session.PlaybackState.ACTION_SEEK_TO
                            |android.media.session.PlaybackState.ACTION_PLAY_PAUSE
                            |android.media.session.PlaybackState.ACTION_STOP),"300000","1200000","session-one","fixture-command","manual"};
            if(!MediaSeek.supported(state)||MediaSeek.target(1200000,500)!=600000
                    ||MediaSeek.target(1200000,1001)!=-1)throw new AssertionError("Seek bounds");
            for(int index:new int[]{4,5,6,7}){
                String[] bad=state.clone();bad[index]=index==4?"0":index==5?"-1":index==6?"0":"";
                if(MediaSeek.supported(bad))throw new AssertionError("Invalid timeline allowed");
            }
            for(int action=1;action<=5;action++)
                if(MediaSeek.hit(state,MediaWidgetLayout.x(action,0),MediaWidgetLayout.y(action,0)))
                    throw new AssertionError("Slider overlaps player buttons");
            org.json.JSONObject media=new org.json.JSONObject().put("duration",1200).put("streamType","BUFFERED").put("contentId","test");
            org.json.JSONObject status=new org.json.JSONObject().put("currentTime",300).put("supportedMediaCommands",2)
                    .put("mediaSessionId",7).put("playerState","PLAYING").put("media",media);
            NetworkCastMedia.Entry entry=new NetworkCastMedia.Entry("net:test|transport|7","Test","Player","transport",7,status);
            String identity=MediaSeek.identity(entry.state());
            org.json.JSONObject command=NetworkCastMedia.seekMessage(entry,identity,500);
            if(command==null||command.getDouble("currentTime")!=600||command.getLong("mediaSessionId")!=7)
                throw new AssertionError("Cast seek encoding");
            media.put("contentId","changed");
            if(NetworkCastMedia.seekMessage(entry,identity,500)!=null)throw new AssertionError("Changed Cast item accepted seek");
            media.put("streamType","LIVE");if(MediaSeek.supported(entry.state()))throw new AssertionError("Live Cast offered slider");
            final int[] calls={0},value={-1};
            MediaSeek.Commit sink=(capturedCommand,capturedIdentity,f)->{if(!"fixture-command".equals(capturedCommand)||!MediaSeek.identity(state).equals(capturedIdentity))throw new AssertionError("Wrong identity");calls[0]++;value[0]=f;};
            MediaSeek.Drag drag=new MediaSeek.Drag();
            drag.event(0,108,319,state,sink);drag.event(2,208,319,state,sink);
            if(calls[0]!=0)throw new AssertionError("Seek sent before release");
            drag.event(1,208,319,state,sink);
            if(calls[0]!=1||value[0]!=500)throw new AssertionError("Release seek");
            drag.event(0,108,319,state,sink);drag.event(3,208,319,state,sink);drag.event(1,208,319,state,sink);
            if(calls[0]!=1)throw new AssertionError("Cancel sent seek");
            drag.event(0,108,319,state,sink);String[] changed=state.clone();changed[7]="session-two";
            drag.event(1,208,319,changed,sink);if(calls[0]!=1)throw new AssertionError("Changed session accepted seek");
            java.util.List<Integer> keys=new java.util.ArrayList<>();
            PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(getTargetContext(),new PodWidgetDeckWindowView.Host(){
                public void onExit(){} public void onMediaAction(String token,int a){keys.add(a);}
                public void onMediaSeek(String token,String identity,int f){sink.seek(token,identity,f);}
                public void onVolume(int d){} public void onWidgetAction(int a){} public void onHaptic(){}
                public void onPageChanged(){} public void onVisualChanged(){}
                public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser){}
            });
            try{
                view.layout(0,0,416,416);PodMediaInstrumentation.open(view);view.setMediaTimeline(state);
                view.handleRawPointer(0,108,319);view.handleRawPointer(2,208,319);view.handleRawHold(208,319,900);
                view.handleRawPointer(1,208,319);view.handleRawGesture(108,319,208,319,1000);
                if(calls[0]!=2||view.getPage()!=1)throw new AssertionError("Raw drag duplicated seek or changed page");
                long now=android.os.SystemClock.uptimeMillis();
                for(int action:new int[]{0,2,1}){MotionEvent event=MotionEvent.obtain(now,now,action,action==0?108:308,319,0);
                    view.onTouchEvent(event);event.recycle();}
                if(calls[0]!=3||value[0]!=1000||view.getPage()!=1)throw new AssertionError("View drag duplicated seek or changed page");
                view.handleRawPointer(0,108,319);view.setMediaTimeline(changed);view.handleRawPointer(1,208,319);
                view.handleRawGesture(108,319,208,319,400);
                if(calls[0]!=3)throw new AssertionError("Helper changed-source guard");
                if(!keys.isEmpty())throw new AssertionError("Slider invoked media key");
                view.handleRawPointer(0,208,231);
                view.handleRawHold(208,231,700);view.handleRawHold(208,231,1100);
                view.handleRawPointer(1,208,231);
                view.handleRawGesture(208,231,208,231,1400);
                if(!keys.equals(java.util.List.of(6)))throw new AssertionError("Raw hold must send Stop once without release Play");
                MotionEvent down=MotionEvent.obtain(now,now,0,208,231,0);view.onTouchEvent(down);down.recycle();
                java.lang.reflect.Field hold=PodWidgetDeckWindowView.class.getDeclaredField("mediaHoldAction");hold.setAccessible(true);
                ((Runnable)hold.get(view)).run();
                MotionEvent up=MotionEvent.obtain(now,now+700,1,208,231,0);view.onTouchEvent(up);up.recycle();
                if(!keys.equals(java.util.List.of(6,6)))throw new AssertionError("View hold must send Stop once without release Play");
            }finally{view.release();}
            android.graphics.Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),state,"",PodWidgetDeckActivity.DeckState.empty(),1);
            java.io.File file=new java.io.File(getTargetContext().getExternalFilesDir(null),"media-slider-test.png");
            try(java.io.FileOutputStream stream=new java.io.FileOutputStream(file)){frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream);}frame.recycle();
        }catch(Throwable e){failure[0]=e;}});
        out.putString("result",failure[0]==null?"PASS: slider validation, release-only seek, cancel, source change, both touch paths, and renderer":"FAIL: "+failure[0]);
        finish(failure[0]==null?-1:0,out);
    }
}
