package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import java.lang.reflect.Method;

/** Synthetic battery state in both font paths; no battery commands or real backend. */
final class BatteryArtworkFixture {
    static void run(Instrumentation test) {
        Throwable[] failure={null};
        test.runOnMainSync(()->{try{artwork(test.getTargetContext());}catch(Throwable caught){failure[0]=caught;}});
        if(failure[0]!=null)throw new AssertionError("Synthetic battery artwork",failure[0]);
    }
    private static void artwork(Context target)throws Exception {
        Context fixture=new ContextWrapper(target) {
            @Override public SharedPreferences getSharedPreferences(String name,int mode) {
                return getBaseContext().getSharedPreferences("battery_artwork_fixture",mode);
            }
        };
        Context helper=new ContextWrapper(fixture) {
            @Override public android.content.pm.ApplicationInfo getApplicationInfo() {
                var info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.uid=android.os.Process.myUid()==0?2000:0;return info;
            }
        };
        Method header=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("drawTopStatus",Canvas.class);
        Method width=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",String.class,float.class,boolean.class);
        header.setAccessible(true);width.setAccessible(true);
        Bitmap grid=Bitmap.createBitmap(416*3,80*2,Bitmap.Config.ARGB_8888);
        try {
            Canvas preview=new Canvas(grid);int cell=0;
            for(Context context:new Context[]{fixture,helper}) {
                var view=new PodWidgetDeckActivity.PodDeckView(context,new PodWidgetDeckActivity.PodDeckView.Host() {
                    public void onExit(){throw new AssertionError("Exit");}
                    public void onMediaAction(String token,int action){throw new AssertionError("Media");}
                    public void onVolume(int direction){throw new AssertionError("Volume");}
                    public String privilegeStatus(){return "";}
                    public String controllerStatus(){return "";}
                    public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.OFF,-1);}
                    public int volumePercent(){return 50;}
                });
                for(int level:new int[]{0,1,10,14,20,21,50,99,100,-1}) {
                    float textWidth=(float)width.invoke(view,level<0?"--%":level+"%",14f,true);
                    float networkGap=(float)width.invoke(view,"  ",14f,true);
                    float iconLeft=208f-(textWidth+7f+18f+networkGap+20f)/2f+textWidth+7f;
                    for(boolean charging:new boolean[]{false,true}) {
                        Bitmap frame=Bitmap.createBitmap(416,80,Bitmap.Config.ARGB_8888);
                        try {
                            frame.eraseColor(Color.rgb(10,14,18));view.setBattery(level,true,charging,false);
                            header.invoke(view,new Canvas(frame));
                            int whites=0,greens=0;
                            for(int y=33;y<=42;y++)for(int x=(int)Math.ceil(iconLeft+6);x<iconLeft+15;x++) {
                                int pixel=frame.getPixel(x,y);
                                if(Color.red(pixel)>235&&Color.green(pixel)>235&&Color.blue(pixel)>235)whites++;
                            }
                            if(charging)check(whites>=8,"Charging bolt is not visible at level "+level);
                            if(!charging&&level>=0&&level<=20)check(whites==0,"Plug alone drew white charging bolt");
                            for(int y=35;y<=40;y++)for(int x=(int)Math.floor(iconLeft+2);x<iconLeft+6;x++) {
                                int pixel=frame.getPixel(x,y);
                                if(Color.green(pixel)>Color.red(pixel)*1.5f&&Color.green(pixel)>Color.blue(pixel)*1.15f)greens++;
                            }
                            if(charging&&level>=0)check(greens>0,"Charging fill not green at level "+level);
                            if(!charging&&level>=0&&level<=20)check(greens==0,"Low paused battery has charging fill");
                            float start=iconLeft-textWidth-7f;
                            int warning=BatteryIndicatorPolicy.percentageTone(level,false)==BatteryIndicatorPolicy.Tone.CRITICAL
                                    ?PodUi.ERROR:BatteryIndicatorPolicy.percentageTone(level,false)==BatteryIndicatorPolicy.Tone.LOW
                                    ?PodUi.WARNING:PodUi.TEXT;
                            int matches=0;
                            for(int y=26;y<=47;y++)for(int x=Math.max(0,(int)start);x<iconLeft-7f;x++) {
                                int pixel=frame.getPixel(x,y);
                                if(Math.abs(Color.red(pixel)-Color.red(warning))<12
                                        &&Math.abs(Color.green(pixel)-Color.green(warning))<12
                                        &&Math.abs(Color.blue(pixel)-Color.blue(warning))<12)matches++;
                            }
                            check(matches>0,"Percentage warning tone not rendered");
                            if(charging&&(level==1||level==14||level==100)) {
                                preview.drawBitmap(frame,cell%3*416,cell/3*80,null);cell++;
                            }
                            for(int side:new int[]{208,300,624,832}) {
                                Bitmap scaled=Bitmap.createScaledBitmap(frame,side,Math.round(side*80f/416),true);
                                if(scaled!=frame)scaled.recycle();
                            }
                        }finally{frame.recycle();}
                    }
                }
            }
            try(var output=new java.io.FileOutputStream(new java.io.File(target.getCacheDir(),"battery400.png"))) {
                check(grid.compress(Bitmap.CompressFormat.PNG,100,output),"Preview capture");
            }
        }finally{grid.recycle();}
    }
    private static void check(boolean value,String detail){if(!value)throw new AssertionError(detail);}
}
