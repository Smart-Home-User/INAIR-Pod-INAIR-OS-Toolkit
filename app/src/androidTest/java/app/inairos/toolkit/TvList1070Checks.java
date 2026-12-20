package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import static app.inairos.toolkit.LgRemotePanel.*;

/** TV Remote's paired lists by kind, and Window Controls' tab states. Uses saved records without TV traffic. */
final class TvList1070Checks {
    private final Instrumentation test;
    private final Context app;
    private LgRemoteController remote;
    private final Press press=new Press();
    private int[] shown;

    TvList1070Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

    /** The same touches on two synthetic lists. Earlier builds have no tabs or Pair link at these points. */
    static void targets(){
        int[] keys=new int[LENGTH];keys[0]=PAIRED;
        keys[ADD]=MIN_TOKEN+1;keys[STREAMING]=MIN_TOKEN+2;keys[NAVIGATE]=MIN_TOKEN+3;
        check(slot(keys,280,114)==STREAMING,"Streaming devices tab");
        check(slot(keys,136,114)==TVS && slot(keys,158,114)==TVS,"TVs tab");
        check(slot(keys,94,114)==ALL,"All tab");
        check(slot(keys,208,297)==ADD && slot(keys,208,68)==0,"an empty list pairs from its button");
        keys[PICK_FIRST]=MIN_TOKEN+4;
        check(slot(keys,208,68)==ADD && slot(keys,208,300)!=ADD,"a list with devices pairs from the top");
        check(slot(keys,150,228)==PICK_FIRST,"first device row");
    }

    /** Selected, hovered and D-pad focused tabs drawn by the panel's own method. */
    void tabs()throws Exception{
        Throwable[] failed={null};
        test.runOnMainSync(()->{try{
            DisplayModePanel panel=panel();
            Method draw=DisplayModePanel.class.getDeclaredMethod("drawTab",Canvas.class,Paint.class,RectF.class,String.class,
                    boolean.class,boolean.class,boolean.class,boolean.class,float.class);
            draw.setAccessible(true);
            int line=color("LINK"),fill=color("TAB_SELECTED"),outline=color("TAB_FOCUS");
            int[][] states={{1,0,0},{1,0,1},{1,1,0},{0,0,1}};
            for(int[] s:states){
                Bitmap image=Bitmap.createBitmap(300,90,Bitmap.Config.ARGB_8888);
                draw.invoke(panel,new Canvas(image),new Paint(Paint.ANTI_ALIAS_FLAG),new RectF(20,15,280,75),"Display",s[0]==1,s[1]==1,s[2]==1,true,1f);
                check(count(image,line)==0,"a selected tab has no cyan line");
                check((count(image,fill)>5000)==(s[0]==1),"selected tab keeps its fill");
                check((count(image,color("TAB_TEXT"))>30)==(s[0]==1),"the open page has its own label color");
                check((count(image,outline)>300)==(s[1]+s[2]>0),"hover and D-pad focus keep their outline");
                image.recycle();
            }
            for(int page=0;page<3;page++)for(int hover=0;hover<2;hover++)panelShot(panel,page,hover==1);
        }catch(Throwable t){failed[0]=t instanceof InvocationTargetException e?e.getCause():t;}});
        if(failed[0]!=null)throw new AssertionError(failed[0]);
    }
    private static int color(String name)throws Exception{
        Field f=DisplayModePanel.class.getDeclaredField(name);f.setAccessible(true);return f.getInt(null);
    }
    private static int count(Bitmap image,int color){
        int[] px=new int[image.getWidth()*image.getHeight()];
        image.getPixels(px,0,image.getWidth(),0,0,image.getWidth(),image.getHeight());
        int n=0;for(int p:px)if(p==color)n++;return n;
    }
    private static void set(Object target,String name,Object value)throws Exception{
        Field f=DisplayModePanel.class.getDeclaredField(name);f.setAccessible(true);f.set(target,value);
    }
    private DisplayModePanel panel(){
        DisplayModePanel panel=new DisplayModePanel(app,new DisplayModePanel.Host(){
            public int[] getTargetDisplayInfo(){return new int[]{25,1920,1080};}
            public DisplayModePanel.DisplayCapabilities getDisplayCapabilities(){throw new AssertionError("Native read");}
            public List<DisplayModePanel.WindowTarget> getAppWindows(){return List.of();}
            public int getPreferredWindowLayout(DisplayModePanel.WindowTarget target){return 1;}
            public boolean applyWindowLayout(DisplayModePanel.WindowTarget target,int layout){throw new AssertionError("Apply");}
            public boolean relaunchWindow(DisplayModePanel.WindowTarget target){throw new AssertionError("Launch");}
            public float readPreferredWindowDistance(){return 7f;}
            public boolean previewWindowDistance(float value){return true;}
            public boolean isDpadNavigationEnabled(){return false;}
            public void onDpadNavigationRequested(boolean enabled){throw new AssertionError("Input mode");}
            public void onDismissRequested(DisplayModePanel.DismissReason reason){}
            public void onHaptic(int type){}
            public void onDpadSelectArmed(){}
            public void onResultReady(String title,String detail){throw new AssertionError("Apply result");}
        },new DisplayModePanel.ModeBackend(){
            public DisplayModePanel.ModeState read(){throw new AssertionError("Native read");}
            public void prepare(boolean reconnect){throw new AssertionError("Native prepare");}
            public boolean write(DisplayModePanel.ModeState state){throw new AssertionError("Native write");}
            public void transition(boolean reconnect){throw new AssertionError("Display transition");}
        });
        panel.setNativePointerView(new android.view.View(app));
        return panel;
    }
    private void panelShot(DisplayModePanel panel,int page,boolean hover)throws Exception{
        var hd=(android.view.Display.Mode)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(android.view.Display.Mode.class,1,1920,1080,60f);
        set(panel,"capabilities",new DisplayModePanel.DisplayCapabilities(42,"XR glasses",hd,new android.view.Display.Mode[]{hd},true,true));
        set(panel,"pendingCapabilities",null);set(panel,"awaitingDisplayRead",false);
        var state=new DisplayModePanel.ModeState(0,false,true,"1920x1080x60",true);
        set(panel,"actual",state);set(panel,"draft",state.copy());set(panel,"page",page);
        Field windows=DisplayModePanel.class.getDeclaredField("windows");windows.setAccessible(true);
        @SuppressWarnings("unchecked") List<DisplayModePanel.WindowTarget> list=(List<DisplayModePanel.WindowTarget>)windows.get(panel);
        if(list.isEmpty())list.add(new DisplayModePanel.WindowTarget(25,1,"app.inairos.toolkit","app.inairos.toolkit.MainActivity","INAIR OS Toolkit",1440,1080,true,false));
        set(panel,"selectedWindowIndex",0);set(panel,"draftWindowLayout",1);
        set(panel,"visible",true);set(panel,"applying",false);
        set(panel,"pointerActive",hover);set(panel,"pointerHoverTab",hover?(page+1)%3:-1);set(panel,"focus",0);
        set(panel,"panelWidth",1920);set(panel,"panelHeight",1080);
        Method draw=DisplayModePanel.class.getDeclaredMethod("drawPanel",int.class,int.class);draw.setAccessible(true);
        save((Bitmap)draw.invoke(panel,1920,1080),"window-controls-"+page+(hover?"-hover":"-focus"));
    }

    private void save(Bitmap image,String name)throws IOException{
        File dir=new File(app.getExternalFilesDir(null),"audit/list1070");
        check(dir.isDirectory()||dir.mkdirs(),"preview folder");
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){
            check(image.compress(Bitmap.CompressFormat.PNG,100,out),"PNG");
        }finally{image.recycle();}
    }
    private static Bitmap page(Context app,Frame frame){
        PodWidgetDeckActivity.DeckState state=PodWidgetDeckActivity.DeckState.empty();
        state.tvRemote=frame;
        return PodWidgetDeckActivity.renderPageBitmap(app,new String[0],"",state,WidgetPages.TV_REMOTE);
    }
    private void shot(String name){shot(name,remote.frame());}
    private void shot(String name,Frame frame){
        test.runOnMainSync(()->{try{save(page(app,frame),name);}catch(IOException e){throw new AssertionError(e);}});
    }
    private void touch(float x,float y){
        test.runOnMainSync(()->{
            check(press.event(0,x,y,remote.frame().keys(),remote::act),"nothing to touch at "+x+","+y+" on "+remote.frame().title());
            press.event(1,x,y,remote.frame().keys(),remote::act);
        });
    }
    private void expect(String title,int rows){
        check(remote.frame().title().equals(title) && remote.frame().rows().length==rows,
                title+" with "+rows+" rows, not "+remote.frame().title()+" "+Arrays.toString(remote.frame().rows()));
    }
    /** Bounds of cyan pixels within part of the page. */
    private static Rect cyan(Bitmap image,Rect area){
        Rect found=new Rect(999,999,-1,-1);
        for(int y=area.top;y<area.bottom;y++)for(int x=area.left;x<area.right;x++){
            int c=image.getPixel(x,y);
            if(Color.green(c)>150 && Color.blue(c)>170 && Color.red(c)<140)found.set(Math.min(found.left,x),Math.min(found.top,y),Math.max(found.right,x),Math.max(found.bottom,y));
        }
        return found;
    }

    void lists()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"emulator only");
        boolean before=AppPreferences.areRemoteCastControlsEnabled(app);
        TvRemoteDevices.init(app);
        check(TvRemoteDevices.keys().isEmpty() && WebOsDevices.keys(app).isEmpty() && SamsungTv.keys(app).isEmpty(),"empty test stores");
        List<String> lg=new ArrayList<>();
        String tvs=DeviceListScroll.HEADER+"TVs",boxes=DeviceListScroll.HEADER+"Streaming devices";
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            int[] attempts={0};
            test.runOnMainSync(()->{
                remote=new LgRemoteController(app,()->{},(wire,c,host,pin)->{attempts[0]++;throw new IOException();});
                remote.visible(true);
            });
            // Nothing chosen: TV Remote opens on All, and its Back goes to Remote Controls.
            expect("No paired devices",0);shot("all-empty");
            int[] first=remote.frame().keys();
            check(first[0]==PAIRED && first[ALL]==0 && first[TVS]!=0 && first[STREAMING]!=0,"opens on All");
            check(first[NAVIGATE]==0 && first[REFRESH]==0,"Back belongs to Remote Controls, and there is no Guide");
            touch(208,292);expect("Pair a device",9);
            check(Arrays.equals(remote.frame().rows(),new String[]{tvs,"LG webOS TV","Samsung TV",boxes,"Android TV / Google TV","Amazon Fire TV",UNTESTED,DeviceListScroll.HEADER+"IR remotes","IR remote"}),  // 1116: IR remotes last
                    "every kind under its label, not "+Arrays.toString(remote.frame().rows()));
            int[] kinds=remote.frame().keys();
            check(kinds[0]==PLATFORMS && DeviceListScroll.enabled(kinds) && kinds[DeviceListScroll.slot(0)]==0 && kinds[DeviceListScroll.slot(1)]!=0,
                    "the list scrolls, and its labels are not buttons");
            shot("pair-device");
            touch(190,170);check(remote.frame().title().equals("Pair a device"),"a label does nothing when tapped");
            test.runOnMainSync(()->remote.act(remote.frame().keys()[DeviceListScroll.END]));shot("pair-device-end");
            test.runOnMainSync(()->remote.act(remote.frame().keys()[NAVIGATE]));
            expect("No paired devices",0);
            touch(158,114);expect("No paired TVs",0);
            touch(208,292);expect("Pair a TV",3);
            check(Arrays.equals(remote.frame().rows(),new String[]{"LG webOS TV","Samsung TV",UNTESTED}),"TVs only, then Untested devices (Vizio)");shot("pair-tv");
            test.runOnMainSync(()->remote.act(remote.frame().keys()[NAVIGATE]));
            expect("No paired TVs",0);
            touch(271,114);expect("No paired streaming devices",0);shot("empty-streaming");
            touch(208,292);expect("Pair a streaming device",3);
            check(Arrays.asList(remote.frame().rows()).get(0).equals("Android TV / Google TV"),"Android TV pairs here");shot("pair-streaming");
            test.runOnMainSync(()->remote.act(remote.frame().keys()[NAVIGATE]));
            expect("No paired streaming devices",0);
            touch(94,114);expect("No paired devices",0);

            String[] names={"Living room TV","Bedroom TV","Kitchen TV","Office TV","Garage TV"};
            lg.add(tv(0,names[0]));test.waitForIdleSync();
            expect("Paired devices",1);
            check(remote.frame().rows()[0].equals(names[0]),"one kind needs no labels");
            lg.add(tv(1,names[1]));
            test.waitForIdleSync();
            expect("Paired devices",2);
            touch(158,114);expect("Paired TVs",2);shot("paired-tvs");
            Frame two=remote.frame();
            shot("paired-tvs-connected",new Frame(two.keys(),two.title(),two.device(),two.hint(),two.rows(),"","",true,false,1,1,0,two.powerState(),two.details()));
            check(!two.live(),"nothing is marked connected before connecting");
            test.runOnMainSync(()->{
                Bitmap image=page(app,two);
                Rect link=cyan(image,new Rect(116,46,300,91));image.recycle();
                check(Math.abs(link.centerX()-208)<=2 && Math.abs(link.centerY()-68)<=2,"Pair link centered between icons and tabs, not "+link);
                check(link.height()>=10,"readable Pair link "+link);
            });
            touch(271,114);expect("No paired streaming devices",0);
            check(remote.frame().keys()[PICK_FIRST]==0,"TVs stay out of Streaming devices");
            TvRemoteDevices.save(new TvRemoteDevices.Device("list-a","Streaming box","192.168.4.90",6466,"fixture-list-a","A".repeat(43)+"=",""));
            TvRemoteDevices.save(new TvRemoteDevices.Device("list-b","Bedroom Google TV","192.168.4.91",6470,"fixture-list-b","A".repeat(43)+"=",""));
            test.waitForIdleSync();
            touch(158,114);expect("Paired TVs",2);touch(271,114);
            expect("Paired streaming devices",2);shot("paired-streaming");
            // The address under each name; the port only when it isn't the usual one.
            Map<String,String> lines=details();
            check(lines.equals(Map.of("Streaming box","192.168.4.90","Bedroom Google TV","192.168.4.91:6470")),"addresses under the names, not "+lines);
            test.runOnMainSync(()->{
                Bitmap image=page(app,remote.frame());
                Rect link=cyan(image,new Rect(116,46,300,91));image.recycle();
                check(Math.abs(link.centerX()-208)<=2 && link.left>=127 && link.right<=288,"the longer link stays clear of Back and Close "+link);
            });
            touch(208,68);expect("Pair a streaming device",3);
            test.runOnMainSync(()->remote.act(remote.frame().keys()[NAVIGATE]));
            touch(158,114);touch(208,68);expect("Pair a TV",3);
            test.runOnMainSync(()->remote.act(remote.frame().keys()[NAVIGATE]));

            // All, with both kinds: a label above each group, and the kind with each address.
            touch(94,114);expect("Paired devices",6);
            String[] all=remote.frame().rows();
            Set<String> tvRows=new HashSet<>(List.of(all[1],all[2])),boxRows=new HashSet<>(List.of(all[4],all[5]));
            check(all[0].equals(tvs) && all[3].equals(boxes) && tvRows.equals(Set.of(names[0],names[1]))
                    && boxRows.equals(Set.of("Streaming box","Bedroom Google TV")),
                    "TVs, then streaming devices, not "+Arrays.toString(all));
            lines=details();
            check(lines.get(names[0]).equals("LG · 192.168.4.60") && lines.get(names[1]).equals("LG · 192.168.4.61")
                    && lines.get("Bedroom Google TV").equals("Android TV · 192.168.4.91:6470") && remote.frame().detail(0).isEmpty(),
                    "the kind and address under each name, none under the labels: "+lines);
            int[] grouped=remote.frame().keys();
            check(DeviceListScroll.enabled(grouped) && grouped[DeviceListScroll.slot(0)]==0 && grouped[HOLD_FIRST]==0 && grouped[DeviceListScroll.slot(1)]!=0,
                    "labels are not buttons");
            shot("paired-all");
            touch(190,228);expect("Paired devices",6);
            check(attempts[0]==0,"a label opens nothing");
            touch(208,68);expect("Pair a device",9);
            test.runOnMainSync(()->remote.act(remote.frame().keys()[NAVIGATE]));
            expect("Paired devices",6);
            test.runOnMainSync(()->remote.act(remote.frame().keys()[DeviceListScroll.END]));shot("paired-all-end");

            for(int i=2;i<5;i++)lg.add(tv(i,names[i]));
            // Saved without a name: called "LG TV", with its address only on the line below.
            String unnamed=WebOsDevices.save(app,"192.168.4.70:3005","A".repeat(43)+"=","synthetic");lg.add(unnamed);
            test.waitForIdleSync();
            touch(158,114);expect("Paired TVs",6);
            lines=details();
            check("192.168.4.70:3005".equals(lines.get("LG TV")),"an unnamed TV shows its address once: "+lines+" "+Arrays.toString(remote.frame().rows()));
            check(DeviceListScroll.enabled(remote.frame().keys()) && slot(remote.frame().keys(),208,68)==ADD,"longer lists scroll below the Pair link");
            shot("paired-scroll");
            test.runOnMainSync(()->{
                press.event(0,190,330,remote.frame().keys(),remote::act);
                for(int y=320;y>=210;y-=10)press.event(2,190,y,remote.frame().keys(),remote::act);
                press.event(1,190,210,remote.frame().keys(),remote::act);
            });
            int[] end=remote.frame().keys();
            check(end[0]==PAIRED && end[DeviceListScroll.POS]>end[DeviceListScroll.BASE],"swipe scrolls without connecting");
            test.runOnMainSync(()->remote.act(remote.frame().keys()[DeviceListScroll.END]));
            shot("paired-scroll-end");
            touch(271,114);expect("Paired streaming devices",2);
            // Holding a row opens its options and returns to the same tab.
            test.runOnMainSync(()->press.event(0,150,228,remote.frame().keys(),remote::act));
            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout()+80);
            test.runOnMainSync(()->press.event(1,150,228,remote.frame().keys(),remote::act));
            check(remote.frame().title().equals("Device options"),"hold opens options, not "+remote.frame().title());
            test.runOnMainSync(()->remote.act(remote.frame().keys()[NAVIGATE]));
            expect("Paired streaming devices",2);
            check(attempts[0]==0,"no traffic while looking through the lists");
            reopen(attempts);
            check(SettingsSearch.search("streaming devices").stream().anyMatch(found->found.title().equals("Paired devices")),"search finds the device lists");
        }finally{
            test.runOnMainSync(()->{if(remote!=null)remote.visible(false);});
            for(String id:lg)WebOsDevices.forget(app,id);
            for(String id:TvRemoteDevices.keys())TvRemoteDevices.forget(id);
            AppPreferences.setRemoteCastControlsEnabled(app,before);
        }
    }
    /** Opened again with several devices and none chosen: All, where a tap opens a remote. */
    private void reopen(int[] attempts){
        test.runOnMainSync(()->{
            remote.visible(false);
            remote=new LgRemoteController(app,()->{},(wire,c,host,pin)->{attempts[0]++;throw new IOException();});
            remote.visible(true);
        });
        int[] keys=remote.frame().keys();
        check(keys[0]==PAIRED && keys[ALL]==0 && keys[NAVIGATE]==0 && remote.frame().title().equals("Paired devices"),"reopens on All, not "+remote.frame().title());
        String[] rows=remote.frame().rows();
        touch(150,273);
        check(remote.frame().keys()[0]==STANDBY && remote.frame().device().startsWith(rows[1]),"a tap opens that remote, not "+remote.frame().title());
        test.runOnMainSync(()->remote.act(remote.frame().keys()[DEVICE]));
        check(remote.frame().keys()[0]==PAIRED && remote.frame().selectedRow()==1 && remote.frame().keys()[NAVIGATE]!=0,"its remote's device list marks it and returns to it");
    }    /** Each row's name and the smaller line under it. */
    private Map<String,String> details(){
        Map<String,String> out=new HashMap<>();
        LgRemotePanel.Frame frame=remote.frame();
        for(int i=0;i<frame.rows().length;i++)if(!frame.detail(i).isEmpty())out.put(frame.rows()[i],frame.detail(i));
        return out;
    }
    private String tv(int i,String name)throws Exception{
        String id=WebOsDevices.save(app,"192.168.4."+(60+i),"A".repeat(43)+"=","synthetic");
        var records=WebOsDevices.records(app);
        records.edit().putString(id,new org.json.JSONObject(records.getString(id,"")).put("name",name).toString()).commit();
        return id;
    }
}
