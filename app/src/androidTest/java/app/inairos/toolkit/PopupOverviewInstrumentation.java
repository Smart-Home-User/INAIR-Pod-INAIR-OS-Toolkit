package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Map;

/** Actual shared renderers with synthetic state only. Never opens a native layer or dispatches input. */
public final class PopupOverviewInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();int code=0;
        try{
            if(!Build.MODEL.contains("sdk")||rikka.shizuku.Shizuku.pingBinder()||ControlOverlayService.isRunning())throw new AssertionError("Isolated emulator required");
            Throwable[] failure={null};runOnMainSync(()->{try{
                Map<String,byte[]> assets=ControllerFeedbackAssets.render(getTargetContext());
                if(androidx.core.graphics.ColorUtils.calculateContrast(0xFF6D7884,0xFF1A2028)<3)
                    throw new AssertionError("Countdown track contrast below3:1");
                atlas(assets,"gesture-popups411-updated.png",new String[]{"native","mode_trackpad","mode_dpad","mode_scroll","mode_swipe","mode_media","mode_volume","center_DPAD_again","center_MEDIA_holding","center_VOLUME_tap"});
                atlas(assets,"service-popups411-updated.png",new String[]{"hold_progress_1","hold_progress_2","service_stopped","service_start_failed","display_dpad","display_pointer","display_applied","display_unconfirmed","widgets_disabled","native_protected"});
                DisplayModePanel renderer=new DisplayModePanel(getTargetContext(),null);
                PreviousWindowPrompt prompt=new PreviousWindowPrompt(getTargetContext(),"Example app",getTargetContext().getPackageName(),()->{},()->{},renderer);
                Bitmap image=Bitmap.createBitmap(1920,1080,Bitmap.Config.ARGB_8888);
                try{Canvas c=new Canvas(image);c.drawColor(PodUi.BG);prompt.drawPopup(c,1920,1080);save(image,"previous-window411-updated.png");}
                finally{image.recycle();prompt.release();renderer.destroy();}
            }catch(Throwable e){failure[0]=e;}});if(failure[0]!=null)throw failure[0];
            result.putString("result","PASS: actual gesture/action/service/countdown renderers and synthetic previous-window prompt saved; no backend/input/native layer");code=-1;
        }catch(Throwable e){result.putString("result","FAIL: "+e.getClass().getSimpleName());}finish(code,result);
    }
    private void atlas(Map<String,byte[]> assets,String name,String[] keys)throws Exception{
        Bitmap image=Bitmap.createBitmap(2048,3000,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(image);c.drawColor(PodUi.BG);
        try{for(int i=0;i<keys.length;i++){
            byte[] bytes=assets.get(keys[i]);if(bytes==null)throw new AssertionError("Missing synthetic renderer key");
            Bitmap tile=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
            try{int x=i%2*1024,y=i/2*600;Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setColor(PodUi.TEXT);label.setTextSize(24);c.drawText(keys[i],x+18,y+30,label);
                float scale=Math.min(988f/tile.getWidth(),530f/tile.getHeight());int w=Math.round(tile.getWidth()*scale),h=Math.round(tile.getHeight()*scale);
                c.drawBitmap(tile,null,new Rect(x+(1024-w)/2,y+50,x+(1024+w)/2,y+50+h),null);
            }finally{tile.recycle();}
        }save(image,name);}finally{image.recycle();}
    }
    private void save(Bitmap image,String name)throws Exception{try(FileOutputStream stream=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){image.compress(Bitmap.CompressFormat.PNG,100,stream);}}
}
