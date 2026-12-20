package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

/** Off-screen circular design samples only. No live sensors, radio, backend or media commands. */
public final class PodWidgetDesignInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        if(!"1".equals(qemu)||!Build.MODEL.contains("sdk")||Build.VERSION.SDK_INT!=35||rikka.shizuku.Shizuku.pingBinder()||ControlOverlayService.isRunning())throw new AssertionError("Isolated API35 emulator without backend required");
        Context base=getTargetContext(),fixture=new ContextWrapper(base){
            @Override public Context getApplicationContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return base.getSharedPreferences("pod_design412_"+name,mode);}
            @Override public Object getSystemService(String name){return Context.SENSOR_SERVICE.equals(name)||Context.WIFI_SERVICE.equals(name)||Context.CONNECTIVITY_SERVICE.equals(name)||Context.AUDIO_SERVICE.equals(name)?null:super.getSystemService(name);}
        };
        AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{render(fixture);}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());
        result.putString("result","PASS:18 current416px circular renderer design fixtures, all10 pages plus timer/stopwatch/utilities/wireless samples, synthetic state only; no interactions or live data");finish(-1,result);
    }catch(Throwable e){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(e));finish(0,result);}}
    private void render(Context c)throws Exception{
        for(String store:new String[]{"inair_os_toolkit","toolkit_shortcut","widget_navigation","toolkit_trackpad"})c.getSharedPreferences(store,0).edit().clear().commit();
        for(AppPreferences.WidgetPage page:AppPreferences.WidgetPage.values())AppPreferences.setWidgetPageEnabled(c,page,true);
        int[] pages={0,8,1,2,3,4,5,6,7,7,9,9,3,3,3,3,9,0};
        String[] names={"Clock","Widget Navigation","Media Controls — sample playback","Pod Media Volume —50%","Utilities","QR Card — default public guide","Sketchpad — empty canvas","Android Widget — empty slot","Timer — sample running","Stopwatch — sample running","Wireless debugging — sample On","Wireless debugging — sample clients","Compass — synthetic high accuracy","Bubble level — synthetic sample","Sound meter — synthetic estimate","Magnetometer — synthetic sample","Pairing — DUMMY code, not real","Wi-Fi — inactive browser"};
        Bitmap atlas=null;Canvas canvas=null;Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setTextSize(20);label.setColor(PodUi.TEXT);
        for(int i=0;i<pages.length;i++){
            if(i%6==0){atlas=Bitmap.createBitmap(1344,960,Bitmap.Config.ARGB_8888);canvas=new Canvas(atlas);canvas.drawColor(PodUi.BG);}
            int sensor=i==12?1:i==13?2:i==14?3:i==15?4:0;
            PodWidgetDeckActivity.DeckState state=state(i==9?2:0,i==8?312000:i==9?83720:0,sensor);
            state.debugging.available=true;state.debugging.enabled=1;state.debugging.portKnown=true;state.debugging.clientsKnown=true;state.debugging.port=5555;state.debugging.ip="192.0.2.10";state.debugging.message="";
            if(i==11){state.debugging.mode=PodDebuggingWidget.CLIENTS;for(int j=0;j<3;j++){
                PodDebuggingWidget.Client client=new PodDebuggingWidget.Client();client.name=j==0?"Example laptop with a longer device name":"Example client "+(j+1);client.id="example"+j;client.known=true;client.connected=j==0;state.debugging.clients.add(client);
            }}
            if(i==16){state.debugging.mode=PodDebuggingWidget.PAIRING;state.debugging.pairPort=37000;state.debugging.code="123456";state.debugging.seconds=45;}
            if(i==17){state.wifi.open=true;state.wifi.message="No networks scanned in this preview";}
            Bitmap image;
            if(pages[i]==5){
                PodWidgetDeckWindowView sketch=new PodWidgetDeckWindowView(c,new PodWidgetDeckWindowView.Host(){public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}public void onWidgetAction(int a){}public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}public void onSketchSettingsChanged(int a,int b,int color,int bg,int m,boolean erase){}});
                try{sketch.setEnabledPages(WidgetPages.defaultOrder());sketch.showPage(5);layout(sketch);image=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);sketch.draw(new Canvas(image));}finally{sketch.release();}
            }else{
                PodWidgetDeckActivity.PodDeckView view=new PodWidgetDeckActivity.PodDeckView(c,new PodWidgetDeckActivity.PodDeckView.Host(){
                    public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}public String privilegeStatus(){return "";}public String controllerStatus(){return "Native monitor";}public int volumePercent(){return 50;}public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,6,6000);}
                });
                if(pages[i]==6){Field f=PodWidgetDeckActivity.PodDeckView.class.getDeclaredField("previewChromeOnly");f.setAccessible(true);f.setBoolean(view,true);}
                view.setBattery(82,false,false,false);view.setPage(pages[i]);view.setDeckState(state);
                if(i==2)view.setMediaState(PodWidgetDeckActivity.MediaState.parse(new String[]{"example.player","Example episode — a long media title","Example player","3","1023","150000","600000"}));
                layout(view);image=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);view.draw(new Canvas(image));
            }
            int col=i%3,row=i%6/3,x=col*448+16,y=row*480;
            canvas.drawText(names[i],x,y+26,label);int saved=canvas.save();canvas.translate(x,y+44);Path circle=new Path();circle.addCircle(208,208,208,Path.Direction.CW);canvas.clipPath(circle);canvas.drawBitmap(image,0,0,null);canvas.restoreToCount(saved);image.recycle();
            if(i%6==5){try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),"pod-widgets412-"+(i/6+1)+".png"))){atlas.compress(Bitmap.CompressFormat.PNG,100,out);}atlas.recycle();}
        }
    }
    private static PodWidgetDeckActivity.DeckState state(int time,long value,int sensor){
        return new PodWidgetDeckActivity.DeckState(time,value,value>0,1,sensor,127f,1.2f,-.8f,3,false,false,92f,true,62f,38f,74f,0,true,false,48f,24f,32f,26f,3,44f,41f,53f)
                .withTimerTotal(600000).withCompass(new CompassReadings.Reading(127f,"Magnetic accuracy: High",3,48f));
    }
    private static void layout(View view){int spec=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);view.measure(spec,spec);view.layout(0,0,416,416);}
}
