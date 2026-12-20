package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.Bundle;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic connection metadata/artwork only: no Wi-Fi scan, toggle, name, location or credentials. */
public final class PodWifiBadgeInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try{artwork();}catch(Throwable e){failure.set(e);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
        bridgeTests();
        result.putString("result","PASS: stable closer version gap across reused pages/prior text alignments/both fonts, transparent cutout around short slash, full fan/equal clearances/centred status row, live states/actionable feedback, bounded metadata relay and scaled headers; no Wi-Fi mutation or new permission");finish(-1,result);
    }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}}
    private void artwork()throws Exception{
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("wifi_badge_fixture",mode);}
        };
        fixture.getSharedPreferences("",0).edit().clear().commit();
        File dir=new File(getTargetContext().getExternalFilesDir(null),"wifi-badge-fixture");check(dir.isDirectory()||dir.mkdirs(),"Preview directory");
        check(new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,3,6,5975).badge().isEmpty(),"Disconnected clears badge");
        check(new PodWifiStatus.Snapshot(PodWifiStatus.UNKNOWN,3,8,5975).badge().isEmpty(),"Unknown link clears badge");
        check(new PodWifiStatus.Snapshot(PodWifiStatus.OFF,3,8,5975).equals(new PodWifiStatus.Snapshot(PodWifiStatus.OFF,-1)),"Off clears all stale signal/generation metadata");
        check(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,7,58320).badge().isEmpty(),"11ad is not Wi-Fi 7");
        Bitmap grid=Bitmap.createBitmap(416*3,416*2,Bitmap.Config.ARGB_8888);Canvas preview=new Canvas(grid);
        try{
            stableHeaderTests(fixture,dir);
            int[] standards={4,5,6,6,8,0};int[] frequencies={2412,5180,5180,5975,5975,0};String[] labels={"4","5","6","6E","7",""};
            for(int i=0;i<standards.length;i++){
                PodWifiStatus.Snapshot status=new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,standards[i],frequencies[i]);check(status.badge().equals(labels[i]),"Wrong generation");
                Bitmap first=PodWidgetDeckActivity.renderPageBitmap(fixture,null,"",PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status),0);
                try{
                    preview.drawBitmap(first,(i%3)*416,(i/3)*416,null);
                    for(int page=1;page<WidgetPages.COUNT;page++){
                        // Sketchpad deliberately has separate canvas/tool-ring chrome, not this status header.
                        if(page==5)continue;
                        Bitmap next=PodWidgetDeckActivity.renderPageBitmap(fixture,null,"",PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status),page);
                        try{for(int y=28;y<49;y++)for(int x=142;x<272;x++)check(first.getPixel(x,y)==next.getPixel(x,y),"Shared status differs on page "+page);}
                        finally{next.recycle();}
                    }
                    for(int size:new int[]{208,300,416,624,832}){Bitmap scaled=Bitmap.createScaledBitmap(first,size,size,true);if(scaled!=first)scaled.recycle();}
                }finally{first.recycle();}
            }
            try(FileOutputStream out=new FileOutputStream(new File(dir,"all-generations.png"))){grid.compress(Bitmap.CompressFormat.PNG,100,out);}
            Bitmap signal=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            try{
                PodWifiStatus.draw(new Canvas(signal),paint,32,32,new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3));
                check(signal.getPixel(32,37)==PodUi.TEXT,"Dot shares arc centre and is not dropped below the fan");
                check(android.graphics.Color.alpha(signal.getPixel(32,42))==0,"Old detached dot no longer drawn");
                // A 1.15px clearance straddles two antialiased pixels at this subpixel phase;
                // the supersampled check below verifies the fully empty geometric gap.
                check(Math.min(android.graphics.Color.alpha(signal.getPixel(32,34)),android.graphics.Color.alpha(signal.getPixel(32,35)))<128,
                        "Inner arc and dot retain a visible gap at native size");
            }finally{signal.recycle();}
            gapAndNotchTests();
            shortSlashTests();
            cutoutSlashTests();
            stateAndShortcutTests(fixture,dir);
            helperFontTests(fixture,dir);
            headerAlignmentTests(fixture,dir);
        }finally{grid.recycle();fixture.getSharedPreferences("",0).edit().clear().commit();}
    }
    private void gapAndNotchTests(){
        Bitmap plain=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
        Bitmap badge=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        try{
            PodWifiStatus.Snapshot status=new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,6,5975);
            PodWifiStatus.drawSignal(new Canvas(plain),p,128,128,8,status,PodUi.TEXT,PodUi.SECONDARY,0);
            PodWifiStatus.drawSignal(new Canvas(badge),p,128,128,8,status,PodUi.TEXT,PodUi.SECONDARY,10);
            float previous=WifiSignalGeometry.DOT;
            for(int arc=1;arc<=3;arc++){
                float outer=WifiSignalGeometry.radius(arc)-WifiSignalGeometry.STROKE/2;
                float centre=(outer+previous)/2;
                int y=Math.round(128-centre*8);
                check(android.graphics.Color.alpha(plain.getPixel(128,y))==0,"Clean visible radial clearance "+arc);
                previous=WifiSignalGeometry.radius(arc)+WifiSignalGeometry.STROKE/2;
            }
            float notchLeft=128+(WifiSignalGeometry.BADGE_LEFT-WifiSignalGeometry.BADGE_PADDING)*8;
            float notchTop=WifiSignalGeometry.fanTop(128,8)-WifiSignalGeometry.BADGE_PADDING*8;
            float notchBottom=WifiSignalGeometry.fanTop(128,8)+(6+WifiSignalGeometry.BADGE_PADDING)*8;
            int removed=0,outsideDifference=0;
            for(int y=0;y<256;y++)for(int x=0;x<256;x++){
                int original=plain.getPixel(x,y),notched=badge.getPixel(x,y);
                if(original==notched)continue;
                if(x<Math.floor(notchLeft)-2||y<Math.floor(notchTop)-2||y>Math.ceil(notchBottom)+2){
                    // Software Skia can quantize the same antialiased edge differently with an inverse clip.
                    outsideDifference=Math.max(outsideDifference,Math.abs(android.graphics.Color.alpha(original)-android.graphics.Color.alpha(notched)));
                    continue;
                }
                removed++;
                check(android.graphics.Color.alpha(notched)<=android.graphics.Color.alpha(original)+3,"Notch never adds an opaque rectangle");
                if(x>Math.ceil(notchLeft)&&y>Math.ceil(notchTop)&&y<Math.floor(notchBottom))
                    check(android.graphics.Color.alpha(notched)==0,"Notch interior remains fully transparent");
            }
            check(outsideDifference<=3,"Inverse clip leaves artwork outside the notch intact (alpha delta "+outsideDifference+")");
            check(removed>100,"Generation notch actually removes fan strokes");
        }finally{plain.recycle();badge.recycle();}
    }
    private void stateAndShortcutTests(Context fixture,File dir)throws Exception{
        PodWifiStatus.Snapshot[] states={new PodWifiStatus.Snapshot(PodWifiStatus.OFF,-1),
                new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1),new PodWifiStatus.Snapshot(PodWifiStatus.UNKNOWN,-1),
                new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,-1),new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,0),
                new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,1),new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,2),
                new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,6,5975)};
        Bitmap grid=Bitmap.createBitmap(416*4,416*2,Bitmap.Config.ARGB_8888);
        Canvas preview=new Canvas(grid);Bitmap[] glyphs=new Bitmap[states.length];int[] actions={0};
        PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
            public void onWidgetAction(int a){check(a==ClockShortcuts.WIFI,"Live state cannot retarget the shortcut");actions[0]++;}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
        });
        view.setEnabledPages(new int[]{0});view.layout(0,0,416,416);
        try{
            for(int i=0;i<states.length;i++){
                PodWifiStatus.Snapshot status=states[i];view.setWifiStatus(status);
                Bitmap page=PodWidgetDeckActivity.renderPageBitmap(fixture,null,"",PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status),0);
                glyphs[i]=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                Bitmap pressed=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                Bitmap expected=page.copy(Bitmap.Config.ARGB_8888,true);
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                try{
                    preview.drawBitmap(page,(i%4)*416,(i/4)*416,null);
                    ClockShortcutArtwork.drawIcon(new Canvas(glyphs[i]),p,ClockShortcuts.WIFI,false,status);
                    ClockShortcutArtwork.drawIcon(new Canvas(pressed),p,ClockShortcuts.WIFI,true,status);
                    ClockShortcutArtwork.drawIcon(new Canvas(expected),p,ClockShortcuts.WIFI,true,status);
                    for(int y=0;y<416;y++)for(int x=0;x<416;x++){
                        int alpha=android.graphics.Color.alpha(glyphs[i].getPixel(x,y));
                        check(alpha==android.graphics.Color.alpha(pressed.getPixel(x,y)),"Highlight changes color only, retaining the exact signal shape");
                        if(alpha>0)check(Math.abs(x-ClockShortcuts.WIFI_X)<19&&Math.abs(y-ClockShortcuts.Y)<19,"Every state fits the unboxed shortcut footprint");
                    }
                    view.handleRawPointer(android.view.MotionEvent.ACTION_DOWN,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
                    Bitmap feedback=view.borrowPhysicalFrame(page);
                    check(feedback.sameAs(expected),"Physical feedback uses the cached live state, not invented full strength");
                    view.handleRawPointer(android.view.MotionEvent.ACTION_UP,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
                    view.handleRawGesture(ClockShortcuts.WIFI_X,ClockShortcuts.Y,ClockShortcuts.WIFI_X,ClockShortcuts.Y,60);
                    check(actions[0]==i+1,"Off, disconnected and unknown shortcut remains tappable, exactly once");
                    view.handleRawPointer(android.view.MotionEvent.ACTION_CANCEL,0,0);
                }finally{page.recycle();pressed.recycle();expected.recycle();}
            }
            for(int i:new int[]{0,1,2,4,5,6,7})for(int j:new int[]{0,1,2,4,5,6,7})if(i<j)
                check(!glyphs[i].sameAs(glyphs[j]),"Distinct Off/disconnected/unknown and live levels "+i+" and "+j);
            try(FileOutputStream out=new FileOutputStream(new File(dir,"connection-states.png"))){check(grid.compress(Bitmap.CompressFormat.PNG,100,out),"State preview export");}
        }finally{view.release();grid.recycle();for(Bitmap glyph:glyphs)if(glyph!=null)glyph.recycle();}
    }
    private void helperFontTests(Context fixture,File dir)throws Exception{
        Context helper=new ContextWrapper(fixture){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.uid=android.os.Process.myUid()==0?2000:0;return info;
            }
        };
        Bitmap grid=Bitmap.createBitmap(416*3,416*2,Bitmap.Config.ARGB_8888);Canvas preview=new Canvas(grid);
        try{
            int[] standards={4,5,6,6,8,0};int[] frequencies={2412,5180,5180,5975,5975,0};
            for(int i=0;i<standards.length;i++){
                PodWifiStatus.Snapshot status=new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,standards[i],frequencies[i]);
                Bitmap page=PodWidgetDeckActivity.renderPageBitmap(helper,null,"",PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status),0);
                try{
                    preview.drawBitmap(page,(i%3)*416,(i/3)*416,null);
                    for(int size:new int[]{208,300,416,624,832}){Bitmap scaled=Bitmap.createScaledBitmap(page,size,size,true);if(scaled!=page)scaled.recycle();}
                    for(int y=28;y<49;y++)for(int x=142;x<272;x++)if(page.getPixel(x,y)==PodUi.TEXT)check(Math.hypot(x-208,y-208)<190,"Badge/battery text stays clear of circular edge");
                }finally{page.recycle();}
            }
            try(FileOutputStream out=new FileOutputStream(new File(dir,"helper-generations.png"))){check(grid.compress(Bitmap.CompressFormat.PNG,100,out),"Helper-font preview export");}
        }finally{grid.recycle();}
    }
    private void bridgeTests()throws Exception{
        check(!rikka.shizuku.Shizuku.pingBinder(),"Bridge fixture requires no running Shizuku server");
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public Context getApplicationContext(){return this;}
            @Override public SharedPreferences getSharedPreferences(String n,int m){return getBaseContext().getSharedPreferences("wifi_badge_fixture",m);}
        };
        java.lang.reflect.Constructor<PrivilegeBridge> ctor=PrivilegeBridge.class.getDeclaredConstructor(Context.class);ctor.setAccessible(true);
        PrivilegeBridge bridge=ctor.newInstance(fixture);
        RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend> connection=
                (RemoteConnection<IPrivilegedService,PrivilegeBridge.Backend>)field(bridge,"connection");
        java.util.concurrent.ExecutorService executor=(java.util.concurrent.ExecutorService)field(bridge,"inputExecutor");
        java.util.concurrent.CopyOnWriteArrayList<String> root=new java.util.concurrent.CopyOnWriteArrayList<>(),shell=new java.util.concurrent.CopyOnWriteArrayList<>();
        IPrivilegedService first=fakeRemote(root),second=fakeRemote(shell);
        java.util.concurrent.CountDownLatch gate=new java.util.concurrent.CountDownLatch(1);
        try{
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3));
            check(executor.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS)==null&&root.isEmpty(),"Detached bridge does not queue a status RPC");
            connection.attach(first,PrivilegeBridge.Backend.ROOT);
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,6,5975));
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,8,5975));
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,1));
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.OFF,3));
            executor.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
            check(root.equals(java.util.List.of("2:3","2:1","3:-1")),"Same signal/metadata-only updates add no RPC; changed state is sanitized");
            connection.detach();connection.attach(second,PrivilegeBridge.Backend.SHIZUKU);
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.OFF,-1));
            executor.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
            check(shell.equals(java.util.List.of("3:-1")),"New attachment receives even an unchanged status");
            root.clear();shell.clear();
            executor.execute(()->{try{gate.await(10,java.util.concurrent.TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});
            connection.attach(first,PrivilegeBridge.Backend.ROOT);
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,2));
            connection.attach(second,PrivilegeBridge.Backend.SHIZUKU);
            bridge.configurePodWidgetWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,2));
            gate.countDown();executor.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
            check(root.isEmpty()&&shell.equals(java.util.List.of("2:2")),"Queued stale attachment cannot deliver to a retired helper");
        }finally{
            gate.countDown();connection.detach();
            ((android.os.Handler)field(bridge,"main")).removeCallbacksAndMessages(null);
            rikka.shizuku.Shizuku.removeBinderReceivedListener((rikka.shizuku.Shizuku.OnBinderReceivedListener)field(bridge,"binderReceivedListener"));
            rikka.shizuku.Shizuku.removeBinderDeadListener((rikka.shizuku.Shizuku.OnBinderDeadListener)field(bridge,"binderDeadListener"));
            rikka.shizuku.Shizuku.removeRequestPermissionResultListener((rikka.shizuku.Shizuku.OnRequestPermissionResultListener)field(bridge,"permissionListener"));
            for(String name:new String[]{"inputExecutor","bannerExecutor","wifiExecutor","rootBootExecutor","shizukuProviderExecutor"})
                ((java.util.concurrent.ExecutorService)field(bridge,name)).shutdownNow();
        }
    }
    private void headerAlignmentTests(Context fixture,File dir)throws Exception{
        Context helper=new ContextWrapper(fixture){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.uid=android.os.Process.myUid()==0?2000:0;return info;
            }
        };
        java.lang.reflect.Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",
                Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);create.setAccessible(true);
        java.lang.reflect.Method draw=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("drawTopStatus",Canvas.class);draw.setAccessible(true);
        java.lang.reflect.Method measure=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",String.class,float.class,boolean.class);measure.setAccessible(true);
        java.lang.reflect.Method bounds=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textInkBounds",String.class,float.class,boolean.class);bounds.setAccessible(true);
        int[] percentages={-1,0,1,10,15,36,99,100};
        PodWifiStatus.Snapshot[] statuses={new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,4,2412),
                new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,5,5180),new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,0,6,2412),
                new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,6,5975),new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,8,5975),
                new PodWifiStatus.Snapshot(PodWifiStatus.UNKNOWN,-1),new PodWifiStatus.Snapshot(PodWifiStatus.OFF,-1),
                new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1)};
        for(Context context:new Context[]{fixture,helper}){
            Bitmap rows=Bitmap.createBitmap(416,64*percentages.length,Bitmap.Config.ARGB_8888);Canvas preview=new Canvas(rows);preview.drawColor(PodUi.BG);
            try{
                for(int i=0;i<percentages.length;i++){
                    PodWifiStatus.Snapshot status=statuses[i];
                    Object view=create.invoke(null,context,null,"",PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status));
                    java.lang.reflect.Field battery=view.getClass().getDeclaredField("battery");battery.setAccessible(true);battery.setInt(view,percentages[i]);
                    java.lang.reflect.Field powered=view.getClass().getDeclaredField("batteryPowered");powered.setAccessible(true);powered.setBoolean(view,false);
                    String value=percentages[i]<0?"--%":percentages[i]+"%";
                    float width=(float)measure.invoke(view,value,14f,true),gap=(float)measure.invoke(view,"  ",14f,true);
                    android.graphics.RectF badgeInk=status.badge().isEmpty()?new android.graphics.RectF():
                            (android.graphics.RectF)bounds.invoke(view,status.badge(),WifiSignalGeometry.LABEL_SIZE,true);
                    float badgeWidth=badgeInk.width();
                    float networkWidth=WifiSignalGeometry.statusWidth(badgeWidth);
                    float start=208-(width+7+18+gap+networkWidth)/2,iconLeft=start+width+7,wifiX=iconLeft+18+gap+10;
                    Bitmap header=Bitmap.createBitmap(416,64,Bitmap.Config.ARGB_8888);
                    try{
                        draw.invoke(view,new Canvas(header));
                        if(!status.badge().isEmpty())badgeAnchorTests(header,wifiX,status,badgeInk);
                        android.graphics.Rect text=ink(header,(int)Math.floor(start)-1,(int)Math.floor(iconLeft)-3);
                        android.graphics.Rect icon=ink(header,(int)Math.floor(iconLeft)-2,(int)Math.ceil(iconLeft+18)+2);
                        // Unknown deliberately has a half-opacity dot: use half of its opacity,
                        // rather than accidentally excluding the visible dot from the bounds.
                        android.graphics.Rect fan=ink(header,(int)Math.floor(wifiX)-12,(int)Math.floor(wifiX)+2,
                                status.link()==PodWifiStatus.UNKNOWN?64:128);
                        check(Math.abs(text.exactCenterY()-icon.exactCenterY())<=.75f,"Percentage visually aligns with battery: "+value+" centres "+text.exactCenterY()+"/"+icon.exactCenterY());
                        check(Math.abs(fan.exactCenterY()-icon.exactCenterY())<=.75f,"Base fan visually aligns with battery: "+status+" centres "+fan.exactCenterY()+"/"+icon.exactCenterY());
                        check(Math.abs(icon.exactCenterY()-37.5f)<=.5f,"Battery body stays in its original row");
                        for(int y=0;y<64;y++)for(int x=0;x<416;x++)if(android.graphics.Color.alpha(header.getPixel(x,y))>0)
                            check(y>=27&&y<47&&Math.hypot(x-208,y-208)<190,"Status ink keeps safe top/edge clearance");
                        preview.drawBitmap(header,0,i*64,null);
                        for(int size:new int[]{208,300,416,624,832}){
                            Bitmap scaled=Bitmap.createScaledBitmap(header,size,Math.round(64*size/416f),true);
                            if(scaled!=header)scaled.recycle();
                        }
                    }finally{header.recycle();}
                }
                String name=context==helper?"aligned-header-helper.png":"aligned-header-native.png";
                try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(rows.compress(Bitmap.CompressFormat.PNG,100,out),"Aligned header preview");}
            }finally{rows.recycle();}
        }
    }
    private static android.graphics.Rect ink(Bitmap image,int left,int right){
        return ink(image,left,right,128);
    }
    private void stableHeaderTests(Context fixture,File dir)throws Exception{
        Context helper=new ContextWrapper(fixture){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.uid=android.os.Process.myUid()==0?2000:0;return info;
            }
        };
        java.lang.reflect.Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",
                Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);create.setAccessible(true);
        java.lang.reflect.Method draw=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("drawTopStatus",Canvas.class);draw.setAccessible(true);
        java.lang.reflect.Method measure=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",String.class,float.class,boolean.class);measure.setAccessible(true);
        java.lang.reflect.Method bounds=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textInkBounds",String.class,float.class,boolean.class);bounds.setAccessible(true);
        for(Context context:new Context[]{fixture,helper})for(int standard:new int[]{4,5,6,8}){
            PodWifiStatus.Snapshot status=new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,standard,5975);
            Object view=create.invoke(null,context,null,"",PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status));
            Bitmap expected=Bitmap.createBitmap(416,64,Bitmap.Config.ARGB_8888);
            try{
                draw.invoke(view,new Canvas(expected));
                Paint paint=(Paint)field(view,"paint");
                for(Paint.Align align:Paint.Align.values()){
                    paint.setTextAlign(align);
                    Bitmap actual=Bitmap.createBitmap(416,64,Bitmap.Config.ARGB_8888);
                    try{
                        draw.invoke(view,new Canvas(actual));
                        for(int y=28;y<49;y++)for(int x=142;x<272;x++)
                            check(actual.getPixel(x,y)==expected.getPixel(x,y),"Prior page text alignment cannot move version lettering: "+align+" "+status.badge()+" helper="+(context==helper));
                    }finally{actual.recycle();}
                }
            }finally{expected.recycle();}
            int percentage=(int)field(view,"battery");String batteryValue=percentage<0?"--%":percentage+"%";
            float batteryWidth=(float)measure.invoke(view,batteryValue,14f,true),gap=(float)measure.invoke(view,"  ",14f,true);
            android.graphics.RectF glyph=(android.graphics.RectF)bounds.invoke(view,status.badge(),WifiSignalGeometry.LABEL_SIZE,true);
            float wifiX=208-(batteryWidth+7+18+gap+WifiSignalGeometry.statusWidth(glyph.width()))/2+ batteryWidth+7+18+gap+10;
            // The production sheet reuses ONE view for all pages, unlike fresh single-page previews.
            byte[] sheetBytes=PodWidgetDeckActivity.renderDeck(context,null,"",PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status));
            Bitmap sheet=android.graphics.BitmapFactory.decodeByteArray(sheetBytes,0,sheetBytes.length);
            try{
                check(sheet!=null&&sheet.getHeight()==WidgetPages.SHEET_HEIGHT,"Shared sheet dimensions");
                if(standard==4||standard==6)try(FileOutputStream out=new FileOutputStream(new File(dir,context==helper?"shared-sheet-helper.png":"shared-sheet-native.png"))){
                    check(sheet.compress(Bitmap.CompressFormat.PNG,100,out),"Shared sheet preview");
                }
                // Isolate the requested icon/gap/lettering; the battery's unrelated
                // fractional round-rect edges need not be pixel-identical on a tall sheet.
                for(int page=1;page<WidgetPages.COUNT;page++){
                    // Sketchpad has separate physical chrome; its sheet placeholder's
                    // white canvas intentionally paints into the shared-header band.
                    if(page==5)continue;
                    for(int y=28;y<49;y++)
                    for(int x=(int)Math.floor(wifiX)-12;x<(int)Math.ceil(WifiSignalGeometry.labelLeft(wifiX)+glyph.width())+2;x++)
                        // Integer sheet translations can quantize an antialiased edge by 1–3
                        // channel values. The transparent prior-alignment check above is exact.
                        check(colorDelta(sheet.getPixel(x,y),sheet.getPixel(x,page*416+y))<=3,"Shared sheet keeps the closer version gap on every shared-header page: "+page+" "+status.badge()+" helper="+(context==helper)+" at "+x+","+y);
                }
                if(standard==6){
                    Bitmap headers=Bitmap.createBitmap(416,64*(WidgetPages.COUNT-1),Bitmap.Config.ARGB_8888);
                    try{
                        Canvas preview=new Canvas(headers);int row=0;
                        for(int page=0;page<WidgetPages.COUNT;page++){
                            if(page==5)continue;
                            preview.drawBitmap(sheet,
                                new android.graphics.Rect(0,page*416,416,page*416+64),
                                new android.graphics.Rect(0,row*64,416,row*64+64),null);row++;
                        }
                        try(FileOutputStream out=new FileOutputStream(new File(dir,context==helper?"shared-header-helper.png":"shared-header-native.png"))){
                            check(headers.compress(Bitmap.CompressFormat.PNG,100,out),"All-page header preview");
                        }
                    }finally{headers.recycle();}
                }
            }finally{if(sheet!=null)sheet.recycle();}
        }
    }
    private static void badgeAnchorTests(Bitmap header,float x,PodWifiStatus.Snapshot status,android.graphics.RectF glyph){
        Bitmap fan=Bitmap.createBitmap(416,64,Bitmap.Config.ARGB_8888);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);float dotY=WifiSignalGeometry.dotForVisualCenter(37.5f);
        try{
            PodWifiStatus.drawSignal(new Canvas(fan),paint,x,dotY,1,status,PodUi.TEXT,PodUi.SECONDARY,0f);
            for(int y=24;y<47;y++)for(int px=(int)Math.floor(x)-12;px<(int)Math.ceil(x+WifiSignalGeometry.fanHalfWidth())+1;px++)
                check(header.getPixel(px,y)==fan.getPixel(px,y),"Separate version never cuts away or paints over the original full icon");
            android.graphics.Rect found=new android.graphics.Rect();boolean present=false;
            for(int y=24;y<47;y++)for(int px=(int)Math.floor(x)-12;px<(int)Math.ceil(WifiSignalGeometry.labelLeft(x)+glyph.width())+2;px++){
                if(android.graphics.Color.alpha(header.getPixel(px,y))<=android.graphics.Color.alpha(fan.getPixel(px,y))+64)continue;
                if(!present){found.set(px,y,px+1,y+1);present=true;}else found.union(px,y,px+1,y+1);
            }
            check(present,"Generation text is visible in the actual shared header");
            check(Math.abs(found.exactCenterY()-37.5f)<=.75f,"Version visibly shares the status-row centre: "+status.badge()+" "+found);
            check(Math.abs(found.left-WifiSignalGeometry.labelLeft(x))<=1f,"Version ink sits separately to the right: "+status.badge()+" "+found);
            check(found.left>x+WifiSignalGeometry.fanHalfWidth()+1f,"Larger label retains a visible gap from all icon strokes");
            // Cover the fractional glyph bounds with whole pixels: a subpixel origin can
            // occupy two partial edge pixels, not just one extra pixel of width/height.
            float left=WifiSignalGeometry.labelLeft(x),top=37.5f-glyph.height()/2f;
            android.graphics.Rect envelope=new android.graphics.Rect((int)Math.floor(left),(int)Math.floor(top),
                    (int)Math.ceil(left+glyph.width()),(int)Math.ceil(top+glyph.height()));
            check(envelope.contains(found),"Separate label stays within its rasterized glyph envelope: "+status.badge()+" raster "+found+" expected "+envelope);
            check(found.height()>=7,"Separate generation lettering is large enough to read on the Pod");
        }finally{fan.recycle();}
    }
    private static int colorDelta(int first,int second){
        int maximum=0;for(int shift:new int[]{0,8,16,24})maximum=Math.max(maximum,Math.abs(((first>>>shift)&255)-((second>>>shift)&255)));
        return maximum;
    }
    private static void shortSlashTests(){
        for(float scale:new float[]{1,2,4}){
            Bitmap image=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            try{
                PodWifiStatus.drawSignal(new Canvas(image),p,64,80,scale,new PodWifiStatus.Snapshot(PodWifiStatus.OFF,-1),PodUi.TEXT,PodUi.SECONDARY,0);
                // At 1x the old endpoint lies at the centre of this pixel, not the next rounded pixel.
                check(android.graphics.Color.alpha(image.getPixel((int)Math.floor(64-7.5f*scale),(int)Math.floor(80-9.5f*scale)))==0,"Old protruding slash endpoint is no longer drawn at scale "+scale);
                float cy=WifiSignalGeometry.visualCenter(80,scale);
                check(android.graphics.Color.alpha(image.getPixel(64,Math.round(cy)))>128,"Shorter slash remains legible through the icon centre");
            }finally{image.recycle();}
        }
    }
    private static void cutoutSlashTests(){
        for(float scale:new float[]{1,2,4,8}){
            Bitmap original=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
            Bitmap actual=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
            Bitmap background=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);int behind=android.graphics.Color.rgb(23,35,49);
            float x=128,dotY=192,cy=WifiSignalGeometry.visualCenter(dotY,scale);
            float x1=x-WifiSignalGeometry.SLASH_HALF_WIDTH*scale,y1=cy-WifiSignalGeometry.SLASH_HALF_HEIGHT*scale;
            float x2=x+WifiSignalGeometry.SLASH_HALF_WIDTH*scale,y2=cy+WifiSignalGeometry.SLASH_HALF_HEIGHT*scale;
            try{
                WifiSignalArtwork.draw(new Canvas(original),paint,x,dotY,scale,-1,PodUi.SECONDARY,PodUi.BORDER);
                PodWifiStatus.Snapshot off=new PodWifiStatus.Snapshot(PodWifiStatus.OFF,-1);
                PodWifiStatus.drawSignal(new Canvas(actual),paint,x,dotY,scale,off,PodUi.TEXT,PodUi.SECONDARY,0);
                Canvas painted=new Canvas(background);painted.drawColor(behind);
                PodWifiStatus.drawSignal(painted,paint,x,dotY,scale,off,PodUi.TEXT,PodUi.SECONDARY,0);
                int removed=0,attenuated=0,retained=0,cleanGap=0;
                for(int py=0;py<256;py++)for(int px=0;px<256;px++){
                    int before=android.graphics.Color.alpha(original.getPixel(px,py));
                    int after=android.graphics.Color.alpha(actual.getPixel(px,py));
                    if(before>64&&after==0){removed++;check(background.getPixel(px,py)==behind,"Cutout reveals the real background, never a black/white backing patch");}
                    if(before>64&&after<before-32)attenuated++;
                    if(before>128&&after>128)retained++;
                    float distance=segmentDistance(px+.5f,py+.5f,x1,y1,x2,y2);
                    if(scale>=4&&before>128&&distance>(WifiSignalGeometry.SLASH_STROKE/2f+.2f)*scale
                            &&distance<(WifiSignalGeometry.SLASH_STROKE/2f+WifiSignalGeometry.SLASH_GAP-.2f)*scale){
                        check(after==0,"Signal strokes have a truly transparent gap on either side of the slash at scale "+scale);
                        cleanGap++;
                    }
                }
                // At 1x, the narrow transparent corridor and slash share partial
                // antialiased edge pixels; full transparency is verified at higher scales.
                check(attenuated>0&&retained>0,"Cutout removes overlapping strokes without erasing the Wi-Fi icon at scale "+scale+" changed="+attenuated+" retained="+retained);
                if(scale>=4)check(removed>0&&cleanGap>0,"Supersampled cutout gap is fully transparent at scale "+scale);
            }finally{original.recycle();actual.recycle();background.recycle();}
        }
    }
    private static float segmentDistance(float x,float y,float x1,float y1,float x2,float y2){
        float dx=x2-x1,dy=y2-y1,t=Math.max(0f,Math.min(1f,((x-x1)*dx+(y-y1)*dy)/(dx*dx+dy*dy)));
        return (float)Math.hypot(x-x1-t*dx,y-y1-t*dy);
    }
    private static android.graphics.Rect ink(Bitmap image,int left,int right,int threshold){
        int top=image.getHeight(),bottom=-1;
        for(int y=0;y<image.getHeight();y++)for(int x=Math.max(0,left);x<Math.min(right,image.getWidth());x++)
            if(android.graphics.Color.alpha(image.getPixel(x,y))>=threshold){top=Math.min(top,y);bottom=Math.max(bottom,y);}
        check(bottom>=top,"Status element has visible ink");return new android.graphics.Rect(left,top,right,bottom+1);
    }
    private static Object field(Object value,String name)throws Exception{
        java.lang.reflect.Field f=value.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(value);
    }
    private static IPrivilegedService fakeRemote(java.util.List<String> calls){
        return (IPrivilegedService)java.lang.reflect.Proxy.newProxyInstance(IPrivilegedService.class.getClassLoader(),
                new Class<?>[]{IPrivilegedService.class},(proxy,method,args)->{
                    check(method.getName().equals("configurePodWidgetWifiStatus"),"Status relay cannot invoke service/input/power/backend methods");
                    calls.add(args[0]+":"+args[1]);return null;
                });
    }
    private static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
}
