package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;

/** Touch, physical-frame selection, and artwork tests using fictitious networks. */
public final class PodClockInstrumentation extends Instrumentation {
    private boolean wifiHeader;
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        wifiHeader=arguments!=null && "wifiHeader1069".equals(arguments.getString("fixture"));
        start();
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&(android.os.Build.MODEL.contains("sdk")||android.os.Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
            if(wifiHeader){
                PodWifiBrowser.State wifi=fixture();
                int refreshHit=PodWifiPanel.tapAction(wifi.shape(),341,107,341,107);
                check(PodWifiPanel.isAction(refreshHit) && PodWifiPanel.operation(refreshHit)==PodWifiPanel.REFRESH
                        && PodWifiPanel.tapAction(wifi.shape(),240,95,240,95)==0,"compact Wi-Fi refresh retains full touch area at its header");
                wifi.busy=true;
                check(PodWifiPanel.tapAction(wifi.shape(),308,89,308,89)==0,"busy scan cannot start twice");
                wifi.busy=false;
                refreshArtworkTests();
                scanAnimationTests();
                runOnMainSync(()->save("wifi-list307.png",PodWidgetDeckActivity.DeckState.empty().withWifiBrowser(wifi)));
                result.putString("result","PASS: compact Wi-Fi Refresh artwork, hit area, busy state and preview");
                finish(-1,result);return;
            }
            runOnMainSync(() -> {
                ArrayList<Integer> actions = new ArrayList<>();
                int[] exits = {0};
                PodWidgetDeckWindowView view = new PodWidgetDeckWindowView(getTargetContext(),
                        new PodWidgetDeckWindowView.Host() {
                            public void onExit() { exits[0]++; }
                            public void onMediaAction(String token,int action) {}
                            public void onVolume(int direction) {}
                            public void onWidgetAction(int action) { actions.add(action); }
                            public void onHaptic() {}
                            public void onPageChanged() {}
                            public void onVisualChanged() {}
                            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f) {}
                        });
                view.setEnabledPages(new int[]{0});
                view.layout(0,0,416,416);
                shortcutFeedbackTests(view,actions);
                tap(view,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
                check(actions.get(actions.size()-1) == ClockShortcuts.WIFI,"Wi-Fi opens panel");
                tap(view,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
                check(actions.get(actions.size()-1) == ClockShortcuts.WIFI,
                        "Visible Clock targets remain active before browser presentation");
                physicalFrameTests(view);
                PodWifiBrowser.State wifi=fixture();
                view.setWifiBrowser(wifi.shape(),null);
                tap(view,208,180);
                check(PodWifiPanel.operation(actions.get(actions.size()-1))==PodWifiPanel.ROW,"Network row selection");
                int rawCount=actions.size();
                view.handleRawPointer(MotionEvent.ACTION_DOWN,208,180);
                view.handleRawPointer(MotionEvent.ACTION_UP,208,180);
                view.handleRawGesture(208,180,208,180,60);
                check(actions.size()==rawCount+1,"Raw pointer and completed gesture dispatch exactly once");
                int downRevision=wifi.revision;
                view.handleRawPointer(MotionEvent.ACTION_DOWN,208,180);
                wifi.newLayout();view.setWifiBrowser(wifi.shape(),null);
                view.handleRawPointer(MotionEvent.ACTION_UP,208,180);
                view.handleRawGesture(208,180,208,180,60);
                check(PodWifiPanel.revision(actions.get(actions.size()-1))==downRevision,
                        "Network selection preserves finger-down revision for stale-action rejection");
                wifi.busy=true;view.setWifiBrowser(wifi.shape(),null);
                int count=actions.size();tap(view,208,180);
                check(actions.size()==count,"No selections during refresh");
                wifi.busy=false;wifi.screen=PodWifiPanel.PASSWORD;
                view.setWifiBrowser(wifi.shape(),null);tap(view,292,359);
                check(PodWifiPanel.operation(actions.get(actions.size()-1))==PodWifiPanel.CONNECT,"Password footer remains a Wi-Fi action");
                tap(view,96,54);
                check(PodWifiPanel.operation(actions.get(actions.size()-1)) == PodWifiPanel.BACK,"Wi-Fi Back");
                view.setSheet(null);
                tap(view,ClockShortcuts.CAST_X,ClockShortcuts.Y);
                check(exits[0] == 0 && actions.get(actions.size()-1) == ClockShortcuts.CAST,
                        "Cast dispatches native navigation instead of only dismissing the deck");
                view.release();
                check(PodCastNavigator.CANCELLED.equals(PodCastNavigator.open(() -> false)),
                        "Cancelled Cast request never opens an automation session or touches another display");
                controllerTests();
                forgetControllerTests();
                refreshArtworkTests();
                wifiStatusArtworkTests();
                clockFaceArtworkTests();
                clockDateYearTests();
                save("clock322.png",PodWidgetDeckActivity.DeckState.empty()
                        .withWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3)));
                save("clock320.png",PodWidgetDeckActivity.DeckState.empty()
                        .withWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3)));
                save("clock-neutral309.png",PodWidgetDeckActivity.DeckState.empty()
                        .withWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3)));
                save("clock-offline309.png",PodWidgetDeckActivity.DeckState.empty()
                        .withWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1)));
                save("clock304.png",PodWidgetDeckActivity.DeckState.empty());
                save("wifi-list307.png",PodWidgetDeckActivity.DeckState.empty().withWifiBrowser(fixture()));
                PodWifiBrowser.State notice=fixture();notice.message="Showing last scan · tap refresh";
                save("wifi-notice307.png",PodWidgetDeckActivity.DeckState.empty().withWifiBrowser(notice));
                PodWifiBrowser.State saved=fixture();saved.selected=saved.networks.get(0);saved.screen=PodWifiPanel.DETAIL;
                save("wifi-saved307.png",PodWidgetDeckActivity.DeckState.empty().withWifiBrowser(saved));
                saved.screen=PodWifiPanel.CONFIRM_FORGET;
                save("wifi-forget307.png",PodWidgetDeckActivity.DeckState.empty().withWifiBrowser(saved));
                PodWifiBrowser.State password=fixture();password.screen=PodWifiPanel.PASSWORD;
                password.password="test-fixture-only";
                save("wifi-password304.png",PodWidgetDeckActivity.DeckState.empty().withWifiBrowser(password));
                password.screen=PodWifiPanel.CONFIRM;password.clearSecret();
                save("wifi-confirm304.png",PodWidgetDeckActivity.DeckState.empty().withWifiBrowser(password));
            });
            shortcutCleanupTests();
            scanAnimationTests();
            wifiStatusMonitorTests();
            result.putString("result","PASS: locale-aware dynamic date year/future-year readings/one-line native-helper fitting, clock 12/24-hour layout, matched shortcut artwork/physical tap feedback/cleanup, widget headers, Wi-Fi status/events/cleanup, touch/keyboard/Back/Cast/Forget, scan animation/timeout; no network changes");
            finish(-1,result);
        } catch (Throwable failure) {
            result.putString("result","FAIL: "+failure); finish(0,result);
        }
    }
    private void shortcutCleanupTests() {
        int[] redraws={0},closedRedraws={0};
        runOnMainSync(()->{
            PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(getTargetContext(),
                    new PodWidgetDeckWindowView.Host() {
                        public void onExit() {} public void onMediaAction(String token,int action) {}
                        public void onVolume(int direction) {} public void onWidgetAction(int action) {}
                        public void onHaptic() {} public void onPageChanged() {}
                        public void onVisualChanged() {redraws[0]++;}
                        public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f) {}
                    });
            view.setEnabledPages(new int[]{0});view.layout(0,0,416,416);
            Bitmap base=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
            try {
                view.handleRawPointer(MotionEvent.ACTION_DOWN,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
                Bitmap borrowed=view.borrowPhysicalFrame(base);
                view.handleRawPointer(MotionEvent.ACTION_UP,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
                view.release();
                check(borrowed.isRecycled(),"Closing deck releases its bounded highlight buffer");
                closedRedraws[0]=redraws[0];
            } finally {base.recycle();}
        });
        android.os.SystemClock.sleep(300);
        runOnMainSync(()->check(redraws[0]==closedRedraws[0],"No delayed highlight redraw after close"));
    }

    private void shortcutFeedbackTests(PodWidgetDeckWindowView view,ArrayList<Integer> actions) {
        Bitmap divider=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        try {
            ClockShortcutArtwork.drawDivider(new android.graphics.Canvas(divider),
                    new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG));
            check(android.graphics.Color.alpha(divider.getPixel(208,323))>0,
                    "Divider extends through the shortcut labels");
            for(int y=0;y<416;y++)for(int x=0;x<416;x++) {
                if(android.graphics.Color.alpha(divider.getPixel(x,y))==0)continue;
                check(x>=207 && x<=209 && y>=ClockShortcuts.DIVIDER_TOP-1
                        && y<=ClockShortcuts.DIVIDER_BOTTOM+1,"Divider is a thin, bounded line");
            }
        } finally {divider.recycle();}
        Bitmap base=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),null,"",
                PodWidgetDeckActivity.DeckState.empty(),0);
        try {
            int originalCount=actions.size();
            view.handleRawPointer(MotionEvent.ACTION_DOWN,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
            Bitmap highlighted=view.borrowPhysicalFrame(base);
            check(highlighted!=base && !highlighted.sameAs(base),"Physical layer shows icon highlight");
            check(actions.size()==originalCount,"Visual pointer feedback never dispatches a shortcut");
            for(int y=0;y<416;y++)for(int x=0;x<416;x++) {
                if(x>=143&&x<=184&&y>=273&&y<=315)continue;
                check(base.getPixel(x,y)==highlighted.getPixel(x,y),"Highlight only changes icon pixels, never a button background");
            }
            view.handleRawPointer(MotionEvent.ACTION_UP,ClockShortcuts.WIFI_X,ClockShortcuts.Y);
            view.handleRawGesture(ClockShortcuts.WIFI_X,ClockShortcuts.Y,ClockShortcuts.WIFI_X,ClockShortcuts.Y,60);
            check(actions.size()==originalCount+1,"Raw tap dispatches exactly once despite visual feedback");
            view.handleRawPointer(MotionEvent.ACTION_CANCEL,0,0);
            check(view.borrowPhysicalFrame(base)==base,"Cancellation restores borrowed original frame");
            view.handleRawPointer(MotionEvent.ACTION_DOWN,ClockShortcuts.CAST_X,ClockShortcuts.Y);
            Bitmap reused=view.borrowPhysicalFrame(base);
            check(reused==highlighted,"Highlight reuses one bounded frame");
            for(int y=273;y<=315;y++)for(int x=143;x<=184;x++)
                check(base.getPixel(x,y)==reused.getPixel(x,y),"Previous Wi-Fi highlight does not survive into Cast");
            view.setEnabledPages(new int[]{0,1});view.showPage(1);view.showPage(0);
            check(view.borrowPhysicalFrame(base)==base,"Changing page clears highlight");
            view.setEnabledPages(new int[]{0});
            // Matching visual bounds and same baseline for both unboxed icons.
            for(int action:new int[]{ClockShortcuts.WIFI,ClockShortcuts.CAST}) {
                Bitmap icon=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                try {
                    ClockShortcutArtwork.drawIcon(new android.graphics.Canvas(icon),
                            new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),action,false);
                    float center=action==ClockShortcuts.WIFI?ClockShortcuts.WIFI_X:ClockShortcuts.CAST_X;
                    for(int y=0;y<416;y++)for(int x=0;x<416;x++) {
                        if(android.graphics.Color.alpha(icon.getPixel(x,y))==0)continue;
                        check(Math.abs(x-center)<19 && Math.abs(y-ClockShortcuts.Y)<19,
                                "Icons share a compact footprint and optical baseline");
                        check(Math.hypot(x-208,y-208)<188,"Shortcut artwork stays inside Pod edge");
                    }
                } finally {icon.recycle();}
            }
        } finally {base.recycle();}
    }

    private void clockFaceArtworkTests() {
        try {
            android.content.Context normal=getTargetContext();
            android.content.Context isolated=new android.content.ContextWrapper(normal) {
                @Override public android.content.pm.ApplicationInfo getApplicationInfo() {
                    android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                    info.uid=android.os.Process.myUid()==0?2000:0;return info;
                }
            };
            java.lang.reflect.Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",
                    android.content.Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);
            create.setAccessible(true);
            java.lang.reflect.Method draw=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("drawClockFace",
                    android.graphics.Canvas.class,java.util.Date.class,boolean.class);
            draw.setAccessible(true);
            java.lang.reflect.Method measure=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",
                    String.class,float.class,boolean.class);
            measure.setAccessible(true);
            java.util.Calendar calendar=java.util.Calendar.getInstance();
            calendar.clear();calendar.set(2026,java.util.Calendar.JUNE,18,23,59);
            for(android.content.Context context:new android.content.Context[]{normal,isolated}) {
                Object view=create.invoke(null,context,null,"",PodWidgetDeckActivity.DeckState.empty());
                for(boolean format24:new boolean[]{false,true}) {
                    for(String sample:new String[]{"1:01","11:59","12:59","00:00","23:59"}) {
                        float width=(float)measure.invoke(view,sample,ClockFaceLayout.TIME_SIZE,true);
                        float size=ClockFaceLayout.fitSize(ClockFaceLayout.TIME_SIZE,width,ClockFaceLayout.TIME_MAX_WIDTH);
                        check((float)measure.invoke(view,sample,size,true)<=ClockFaceLayout.TIME_MAX_WIDTH+.1f,
                                "Time fits with native and helper fonts");
                    }
                    Bitmap image=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                    try {
                        draw.invoke(view,new android.graphics.Canvas(image),calendar.getTime(),format24);
                        int ink=0;
                        for(int y=0;y<416;y++)for(int x=0;x<416;x++) {
                            if(android.graphics.Color.alpha(image.getPixel(x,y))==0)continue;
                            ink++;
                            check(Math.hypot(x-208,y-208)<188,"Clock face has safe circular insets");
                            check(y>79 && y<255,"Clock artwork clears status and shortcuts");
                            check(x>43 && x<373,"Clock artwork has side clearance");
                        }
                        check(ink>1500,"Clock face has visible time and date");
                    } finally {image.recycle();}
                }
                if(context==isolated) save("clock-helper322.png",context,
                        PodWidgetDeckActivity.DeckState.empty().withWifiStatus(
                                new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3)));
            }
        } catch(ReflectiveOperationException failure) {
            throw new IllegalStateException("Clock artwork test failed",failure);
        }
    }
    private void clockDateYearTests(){
        java.util.Locale previous=java.util.Locale.getDefault();
        try{
            android.content.Context normal=getTargetContext();
            android.content.Context helper=new android.content.ContextWrapper(normal){
                @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                    android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                    info.uid=android.os.Process.myUid()==0?2000:0;return info;
                }
            };
            java.lang.reflect.Method create=PodWidgetDeckActivity.class.getDeclaredMethod("createRenderView",
                    android.content.Context.class,String[].class,String.class,PodWidgetDeckActivity.DeckState.class);create.setAccessible(true);
            java.lang.reflect.Method draw=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("drawClockFace",
                    android.graphics.Canvas.class,java.util.Date.class,boolean.class);draw.setAccessible(true);
            java.lang.reflect.Method measure=PodWidgetDeckActivity.PodDeckView.class.getDeclaredMethod("textWidth",
                    String.class,float.class,boolean.class);measure.setAccessible(true);
            java.lang.reflect.Field date=PodWidgetDeckActivity.PodDeckView.class.getDeclaredField("date");date.setAccessible(true);
            for(java.util.Locale locale:new java.util.Locale[]{java.util.Locale.US,java.util.Locale.UK,java.util.Locale.FRANCE,java.util.Locale.GERMANY}){
                // Guarded emulator process only; always restore the locale after these synthetic frames.
                java.util.Locale.setDefault(locale);
                for(android.content.Context context:new android.content.Context[]{normal,helper}){
                    Object view=create.invoke(null,context,null,"",PodWidgetDeckActivity.DeckState.empty());
                    java.text.SimpleDateFormat formatter=(java.text.SimpleDateFormat)date.get(view);
                    for(int year:new int[]{2026,2031}){
                        java.util.Calendar sample=java.util.Calendar.getInstance();sample.clear();sample.set(year,java.util.Calendar.OCTOBER,11,23,59);
                        String value=formatter.format(sample.getTime());
                        check(value.contains(Integer.toString(year)),"Clock date uses the actual year, never a fixed example: "+locale+" "+value);
                        if(locale.equals(java.util.Locale.US))check(value.equals("Oct 11, "+year),"US date has abbreviated month/day/comma/year");
                        float width=(float)measure.invoke(view,value,20f,false);
                        float size=ClockFaceLayout.fitSize(20f,width,ClockFaceLayout.ROW_MAX_WIDTH);
                        check((float)measure.invoke(view,value,size,false)<=ClockFaceLayout.ROW_MAX_WIDTH+.1f,"Date with year stays on one line in both fonts");
                        for(boolean format24:new boolean[]{false,true}){
                            Bitmap frame=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                            try{
                                draw.invoke(view,new android.graphics.Canvas(frame),sample.getTime(),format24);
                                for(int y=225;y<255;y++)for(int x=0;x<416;x++)if(android.graphics.Color.alpha(frame.getPixel(x,y))>0){
                                    check(Math.abs(x-208)<ClockFaceLayout.ROW_MAX_WIDTH/2f+1f,"Date ink clears the dial/side edges");
                                    check(y<ClockShortcuts.Y-24f,"Year row clears the Wi-Fi/Cast shortcuts");
                                }
                                for(int side:new int[]{208,300,416,624,832}){
                                    Bitmap scaled=Bitmap.createScaledBitmap(frame,side,side,true);if(scaled!=frame)scaled.recycle();
                                }
                            }finally{frame.recycle();}
                        }
                    }
                    if(locale.equals(java.util.Locale.US))save(context==helper?"clock-year374-helper.png":"clock-year374-native.png",context,
                            PodWidgetDeckActivity.DeckState.empty().withWifiStatus(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3,6,5975)));
                }
            }
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("Clock year test failed",failure);}
        finally{java.util.Locale.setDefault(previous);}
    }
    private void wifiStatusArtworkTests(){
        check(!PodWifiStatus.validRssi(-127) && !PodWifiStatus.validRssi(0)
                && PodWifiStatus.validRssi(-65),"Invalid signal is never shown as strong Wi-Fi");
        check(new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,3).level()==-1,
                "Disconnected link cannot retain old signal bars");
        check(new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,9).level()==3,"Signal level is bounded");
        Bitmap strong=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        Bitmap weak=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        Bitmap offline=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        Bitmap unknown=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        try {
            android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            PodWifiStatus.draw(new android.graphics.Canvas(strong),p,32,32,new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3));
            PodWifiStatus.draw(new android.graphics.Canvas(weak),p,32,32,new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,0));
            PodWifiStatus.draw(new android.graphics.Canvas(offline),p,32,32,new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1));
            PodWifiStatus.draw(new android.graphics.Canvas(unknown),p,32,32,new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,-1));
            check(!strong.sameAs(weak) && !strong.sameAs(unknown) && !weak.sameAs(offline),
                    "Actual signal and disconnected status have distinct artwork; unknown is not full strength");
        } finally {strong.recycle();weak.recycle();offline.recycle();unknown.recycle();}
        PodWifiStatus.Snapshot status=new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,2);
        Bitmap reference=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),null,"",
                PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status),0);
        try {
            for(int page:new int[]{1,2,3,4,6,7}){
                Bitmap next=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),null,"",
                        PodWidgetDeckActivity.DeckState.empty().withWifiStatus(status),page);
                try {
                    for(int y=28;y<49;y++)for(int x=230;x<275;x++)
                        check(reference.getPixel(x,y)==next.getPixel(x,y),"Consistent status header on widget page "+page);
                } finally {next.recycle();}
            }
            for(int y=245;y<318;y++)for(int x=110;x<298;x++)
                check(reference.getPixel(x,y)!=PodUi.CYAN,"Clock shortcuts no longer use bright cyan");
        } finally {reference.recycle();}
    }
    private void wifiStatusMonitorTests(){
        PodWifiStatus.Monitor[] monitor={null};int[] changes={0},reads={0},stoppedReads={0};
        PodWifiStatus.Snapshot[] source={new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,3)};
        runOnMainSync(()->{
            monitor[0]=new PodWifiStatus.Monitor(getTargetContext(),()->changes[0]++,()->{reads[0]++;return source[0];});
            monitor[0].start();monitor[0].start();
            check(monitor[0].isActive() && monitor[0].snapshot().level()==3,"Visible monitor starts with current status");
            source[0]=new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,1);
            for(int i=0;i<8;i++)monitor[0].signal();
        });
        android.os.SystemClock.sleep(400);
        runOnMainSync(()->{
            check(changes[0]==1 && monitor[0].snapshot().level()==1,"Signal events coalesce into one redraw");
            monitor[0].signal();
        });
        android.os.SystemClock.sleep(350);
        runOnMainSync(()->{
            check(changes[0]==1,"Unchanged status does not redraw");
            monitor[0].signal();monitor[0].stop();monitor[0].stop();
            source[0]=new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);
            stoppedReads[0]=reads[0];monitor[0].signal();
        });
        android.os.SystemClock.sleep(350);
        runOnMainSync(()->{
            check(!monitor[0].isActive() && changes[0]==1 && reads[0]==stoppedReads[0],
                    "Hidden monitor removes pending reads and redraws");
            monitor[0].start();check(monitor[0].snapshot().link()==PodWifiStatus.DISCONNECTED,"Reopening reads new link state");
            source[0]=new PodWifiStatus.Snapshot(PodWifiStatus.CONNECTED,2);monitor[0].signal();
        });
        android.os.SystemClock.sleep(350);
        runOnMainSync(()->{
            check(changes[0]==2 && monitor[0].snapshot().link()==PodWifiStatus.CONNECTED,"Reconnection updates icon");
            monitor[0].stop();
        });
    }
    private static void refreshArtworkTests(){
        Bitmap first=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        Bitmap rotated=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        try {
            android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            PodWifiBrowser.drawRefresh(new android.graphics.Canvas(first),paint,32,32,false,0);
            PodWifiBrowser.drawRefresh(new android.graphics.Canvas(rotated),paint,32,32,false,90);
            check(android.graphics.Color.alpha(first.getPixel(44,30))==0,"Reload gap separates arrow tip from the other end");
            check(android.graphics.Color.alpha(first.getPixel(44,35))>0,"Reload circle remains visible beside its gap");
            check(!first.sameAs(rotated),"Scan rotation changes icon pixels");
        } finally {first.recycle();rotated.recycle();}
    }
    private void scanAnimationTests(){
        PodWifiController[] controller={null};int[] changes={0},scans={0},revision={0},stoppedCount={0};
        java.util.function.Consumer<String>[] pending=new java.util.function.Consumer[1];
        String data="{\"enabled\":true,\"networks\":[]}";
        runOnMainSync(()->{
            controller[0]=new PodWifiController(getTargetContext(),new PodWifiController.Access(){
                public void enable(java.util.function.Consumer<String> cb){throw new AssertionError("Scan never toggles Wi-Fi");}
                public void connect(String token,String password,java.util.function.Consumer<String> cb){throw new AssertionError("Scan never joins");}
                public void forget(String token,java.util.function.Consumer<String> cb){throw new AssertionError("Scan never forgets");}
                public void networks(boolean scan,java.util.function.Consumer<String> cb){
                    if(scan){scans[0]++;pending[0]=cb;}else cb.accept(data);
                }
            },()->changes[0]++);
            controller[0].open();check(!controller[0].snapshot().scanning,"Reading cached networks does not spin");
            action(controller[0],PodWifiPanel.REFRESH);revision[0]=controller[0].snapshot().revision;
            check(controller[0].snapshot().scanning && controller[0].snapshot().busy,"Requested scan starts animation");
            stoppedCount[0]=changes[0];
        });
        android.os.SystemClock.sleep(350);
        runOnMainSync(()->{
            check(changes[0]==stoppedCount[0] && scans[0]==1,"Scanning label needs no periodic redraws");
            check(controller[0].snapshot().revision==revision[0],"Waiting for scan keeps touch revision");
            pending[0].accept(data);check(!controller[0].snapshot().scanning,"Results stop animation");
            stoppedCount[0]=changes[0];
        });
        android.os.SystemClock.sleep(250);
        runOnMainSync(()->{
            check(changes[0]==stoppedCount[0],"Completed scan leaves no animation callbacks");
            action(controller[0],PodWifiPanel.REFRESH);controller[0].close();stoppedCount[0]=changes[0];
        });
        android.os.SystemClock.sleep(250);
        runOnMainSync(()->{
            check(changes[0]==stoppedCount[0] && !controller[0].snapshot().scanning,"Close stops animation callbacks");
            controller[0].open();action(controller[0],PodWifiPanel.REFRESH);
        });
        android.os.SystemClock.sleep(7400);
        runOnMainSync(()->{
            check(!controller[0].snapshot().busy && !controller[0].snapshot().scanning
                    && controller[0].snapshot().message.contains("timed out"),"Missing scan response cannot spin indefinitely");
            pending[0].accept(data);check(controller[0].snapshot().message.contains("timed out"),"Timed-out response cannot replace current status");
            controller[0].close();
        });
    }
    private static void physicalFrameTests(PodWidgetDeckWindowView view) {
        view.handleRawPointer(MotionEvent.ACTION_CANCEL,0,0);
        Bitmap override=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        Bitmap first=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        Bitmap second=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        PodWifiBrowser.State wifi=fixture();
        check(view.borrowPhysicalFrame(override)==override,"Clock uses its existing physical override");
        view.setWifiBrowser(wifi.shape(),first);
        check(view.borrowPhysicalFrame(override)==first,"Physical layer uses Wi-Fi pixels, not stale Clock override");
        check(!first.isRecycled(),"Borrowed browser frame remains alive for repeated redraws");
        view.setWifiBrowser(wifi.shape(),second);
        check(first.isRecycled() && view.borrowPhysicalFrame(override)==second,
                "Replacement releases old browser frame and presents current frame");
        view.setSheet(null);
        check(second.isRecycled() && view.borrowPhysicalFrame(override)==override,
                "Returning to Clock releases browser frame and restores physical source");
        Bitmap leaving=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        view.setWifiBrowser(wifi.shape(),leaving);view.setEnabledPages(new int[]{0,1});
        view.handleRawGesture(315,210,100,210,160);
        check(view.getPage()==1 && leaving.isRecycled() && view.borrowPhysicalFrame(override)==override,
                "Leaving Wi-Fi cannot reuse its image on another widget");
        view.setEnabledPages(new int[]{0});
        override.recycle();
    }
    private void save(String name, PodWidgetDeckActivity.DeckState state) {
        save(name,getTargetContext(),state);
    }
    private void save(String name,android.content.Context renderContext,PodWidgetDeckActivity.DeckState state) {
        Bitmap image=PodWidgetDeckActivity.renderPageBitmap(renderContext,null,"",state,0);
        try(FileOutputStream stream=new FileOutputStream(new File(getTargetContext().getExternalCacheDir(),name))) {
            check(image.getWidth()==416 && image.getHeight()==416,"Pod-sized artwork");
            check(image.compress(Bitmap.CompressFormat.PNG,100,stream),"Artwork export");
        } catch(java.io.IOException failure) { throw new IllegalStateException(failure); }
        finally { image.recycle(); }
    }
    private static PodWifiBrowser.State fixture(){
        PodWifiBrowser.State s=new PodWifiBrowser.State();s.open=s.enabled=true;
        s.networks=java.util.List.of(
            new PodWifiBrowser.Network("fixture-1","Example connected network",1,-45,true,true,true,0),
            new PodWifiBrowser.Network("fixture-2","Example personal network",2,-63,false,false,true,0),
            new PodWifiBrowser.Network("fixture-3","Example enterprise network",4,-74,false,false,true,0));
        s.selected=s.networks.get(1);return s;
    }
    private void controllerTests(){
        int[] joins={0},enabled={0};
        java.util.function.Consumer<String>[] pending=new java.util.function.Consumer[1];
        String data="{\"enabled\":true,\"networks\":[{\"token\":\"fixture\",\"name\":\"Example personal network\",\"security\":1,\"level\":-55,\"nearby\":true}]}";
        PodWifiController controller=new PodWifiController(getTargetContext(),new PodWifiController.Access(){
            public void enable(java.util.function.Consumer<String> cb){enabled[0]++;cb.accept("requested");}
            public void networks(boolean scan,java.util.function.Consumer<String> cb){if(scan)pending[0]=cb;else cb.accept(data);}
            public void connect(String token,String password,java.util.function.Consumer<String> cb){
                check(token.equals("fixture"),"Opaque selection token");
                check(password.equals("abcdefgh"),"Exact typed credential passed only at confirmation");
                joins[0]++;cb.accept("requested");
            }
            public void forget(String token,java.util.function.Consumer<String> cb){throw new AssertionError("Unsaved network cannot be forgotten");}
        },()->{});
        controller.open();
        action(controller,PodWifiPanel.ROW);
        check(controller.snapshot().screen==PodWifiPanel.DETAIL,"Network detail");
        action(controller,PodWifiPanel.FORGET);
        check(controller.snapshot().screen==PodWifiPanel.DETAIL,"Unsaved network has no Forget action");
        action(controller,PodWifiPanel.CONNECT);
        check(controller.snapshot().screen==PodWifiPanel.PASSWORD,"Personal network password entry");
        int stale=PodWifiPanel.encode(controller.snapshot().revision-1,PodWifiPanel.KEY);
        controller.action(stale);check(controller.snapshot().password.isEmpty(),"Stale keyboard action ignored");
        for(int i=0;i<8;i++)action(controller,PodWifiPanel.KEY+i);
        check(!controller.snapshot().showPassword,"Masked by default");
        action(controller,PodWifiPanel.SHOW);check(controller.snapshot().showPassword,"Eye reveals on demand");
        action(controller,PodWifiPanel.CONNECT);
        check(controller.snapshot().screen==PodWifiPanel.CONFIRM && joins[0]==0,"No join before confirmation");
        action(controller,PodWifiPanel.CONNECT);
        check(joins[0]==1 && controller.snapshot().password.isEmpty(),"Credential reference cleared after dispatch");
        check(controller.snapshot().busy,"Requested is not yet connected");
        action(controller,PodWifiPanel.BACK);
        check(!controller.snapshot().busy && controller.snapshot().selected==null,"Back cancels connection UI polling");
        action(controller,PodWifiPanel.REFRESH);controller.close();
        pending[0].accept(data);
        check(!controller.isOpen() && controller.snapshot().networks.isEmpty(),"Late refresh cannot reopen browser");
        int previousRevision=controller.snapshot().revision;
        controller.open();
        controller.action(PodWifiPanel.encode(previousRevision,PodWifiPanel.ROW));
        check(controller.snapshot().screen==PodWifiPanel.LIST,"Previous browser actions cannot select after reopening");
        controller.close();
        check(enabled[0]==0,"No Wi-Fi enable/disable side effects from browsing");
    }
    private static void action(PodWifiController controller,int op){
        controller.action(PodWifiPanel.encode(controller.snapshot().revision,op));
    }
    private void forgetControllerTests(){
        int[] calls={0};boolean[] removed={false};
        java.util.function.Consumer<String>[] pending=new java.util.function.Consumer[1];
        PodWifiController controller=new PodWifiController(getTargetContext(),new PodWifiController.Access(){
            public void enable(java.util.function.Consumer<String> cb){throw new AssertionError("Forget never toggles Wi-Fi");}
            public void connect(String token,String password,java.util.function.Consumer<String> cb){throw new AssertionError("Forget never joins a network");}
            public void networks(boolean scan,java.util.function.Consumer<String> cb){
                check(!scan,"Forget refreshes saved state without an extra radio scan");
                cb.accept("{\"enabled\":true,\"networks\":[{\"token\":\"saved-fixture\",\"name\":\"Example saved network\",\"security\":1,\"saved\":"+!removed[0]+",\"connected\":"+!removed[0]+",\"nearby\":true}]}");
            }
            public void forget(String token,java.util.function.Consumer<String> cb){
                check(token.equals("saved-fixture"),"Forget passes only the selected opaque token");
                calls[0]++;pending[0]=cb;
            }
        },()->{});
        controller.open();action(controller,PodWifiPanel.ROW);
        int oldRevision=controller.snapshot().revision;
        action(controller,PodWifiPanel.FORGET);
        check(controller.snapshot().screen==PodWifiPanel.CONFIRM_FORGET && calls[0]==0,"No deletion before confirmation");
        controller.action(PodWifiPanel.encode(oldRevision,PodWifiPanel.FORGET));
        check(calls[0]==0,"Old detail tap cannot become a confirmation");
        action(controller,PodWifiPanel.CONNECT);
        check(calls[0]==0 && controller.snapshot().screen==PodWifiPanel.CONFIRM_FORGET,"Connect cannot bypass Forget confirmation");
        action(controller,PodWifiPanel.BACK);check(calls[0]==0,"Back cancels before deletion");
        action(controller,PodWifiPanel.ROW);action(controller,PodWifiPanel.FORGET);action(controller,PodWifiPanel.FORGET);
        action(controller,PodWifiPanel.FORGET);check(calls[0]==1 && controller.snapshot().busy,"Busy guard prevents duplicate deletion");
        pending[0].accept("Forget request rejected");
        check(controller.snapshot().screen==PodWifiPanel.DETAIL && !controller.snapshot().busy,"Rejection is shown without pretending success");
        action(controller,PodWifiPanel.FORGET);action(controller,PodWifiPanel.FORGET);
        removed[0]=true;pending[0].accept("forgotten");
        check(controller.snapshot().screen==PodWifiPanel.LIST && !controller.snapshot().networks.get(0).saved
                && controller.snapshot().enabled && controller.snapshot().message.equals("Network forgotten"),
                "Confirmed removal refreshes saved state and leaves Wi-Fi enabled");
        action(controller,PodWifiPanel.ROW);action(controller,PodWifiPanel.FORGET);
        check(calls[0]==2,"No further deletion for an unsaved nearby network");
        removed[0]=false;controller.close();controller.open();action(controller,PodWifiPanel.ROW);
        action(controller,PodWifiPanel.FORGET);action(controller,PodWifiPanel.FORGET);controller.close();
        pending[0].accept("forgotten");
        check(!controller.isOpen() && controller.snapshot().networks.isEmpty(),"Late Forget result cannot reopen a closed browser");
    }
    private static void tap(PodWidgetDeckWindowView view,float x,float y) {
        long now=android.os.SystemClock.uptimeMillis();
        MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,x,y,0);
        MotionEvent up=MotionEvent.obtain(now,now+60,MotionEvent.ACTION_UP,x,y,0);
        try {view.onTouchEvent(down);view.onTouchEvent(up);} finally {down.recycle();up.recycle();}
    }
    private static void check(boolean value,String label) { if(!value)throw new AssertionError(label); }
}
