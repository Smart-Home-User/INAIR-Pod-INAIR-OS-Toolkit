package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Bundle;
import java.util.concurrent.atomic.AtomicReference;

/** Synthetic local renderer only; no real credentials, root/Shizuku, input reader or device boot. */
public final class WidgetRenderTimingInstrumentation extends Instrumentation {
    private int checks;
    private boolean podHandles, previewGeometry, resizeEvents, widgetFrame, previewFrames, metadata, trim, expanded, filters, icons, editors, layouts, controls, cameraStatus, profile, compare, navigation, star, transfer, updates, geometry;
    private final StringBuilder pixels=new StringBuilder();
    private String summary;
    private final StringBuilder samples = new StringBuilder();
    private String historyCase;
    private final StringBuilder pageSamples = new StringBuilder();
    @Override public void onCreate(Bundle args){super.onCreate(args);profile=args!=null&&"profile".equals(args.getString("fixture"));
        compare=args!=null&&"compare".equals(args.getString("fixture"));
        navigation=args!=null&&"navigation".equals(args.getString("fixture"));
        historyCase = args == null ? "" : args.getString("fixture", "");
        cameraStatus = "cameraStatus".equals(historyCase) || historyCase.startsWith("scopeHistory");
        podHandles=args!=null&&"podHandles".equals(args.getString("fixture"));
        previewGeometry=args!=null&&"previewGeometry".equals(args.getString("fixture"));
        resizeEvents=args!=null&&"resizeEvents".equals(args.getString("fixture"));
        widgetFrame=args!=null&&"widgetFrame".equals(args.getString("fixture"));
        previewFrames=args!=null&&"previewFrames".equals(args.getString("fixture"));
        metadata=args!=null&&"metadata".equals(args.getString("fixture"));
        trim=args!=null&&"trim".equals(args.getString("fixture"));
        expanded=args!=null&&"expanded".equals(args.getString("fixture"));
        filters=args!=null&&"filters".equals(args.getString("fixture"));
        icons=args!=null&&"icons".equals(args.getString("fixture"));
        editors=args!=null&&"editors".equals(args.getString("fixture"));
        layouts=args!=null&&"layouts".equals(args.getString("fixture"));
        controls=args!=null&&"controls".equals(args.getString("fixture"));
        geometry=args!=null&&"geometry".equals(args.getString("fixture"));
        updates=args!=null&&"updates".equals(args.getString("fixture"));
        transfer=args!=null&&"transfer".equals(args.getString("fixture"));
        star=args!=null&&"star".equals(args.getString("fixture"));start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        check("1".equals(Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu"))
                &&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"owned emulator required");
        if(previewFrames){
            new WidgetPreviewFrameChecks().run(this,result);
            result.putString("result","PASS: one preview per frame, filter, collapse, cancellation, selection and release");
            finish(-1,result);
            return;
        }
        if(metadata){
            new WidgetMetadataChecks().run(getTargetContext(),result);
            result.putString("result","PASS: registered widget metadata, isolation, cancellation and reload");
            finish(-1,result);
            return;
        }
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{try{
            if(podHandles){
                AndroidWidgetMenuChecks.helper(getTargetContext(),result);
                summary="Pod handles, overlay pixels, outline reuse, raw and ordinary drags, cancel and release";
            }else if(previewGeometry){
                new WidgetFrameChecks(getTargetContext()).previewGeometry(result);
                summary="preview geometry, clip, handles, rotation, mid-draw scale and fresh touch";
            }else if(resizeEvents){
                new WidgetFrameChecks(getTargetContext()).resizeEvents();
                summary="resize input, live Clock, current trim, cancelled release and replacement";
            }else if(widgetFrame){
                new WidgetFrameChecks(getTargetContext()).run(result);
                summary="widget page pixels, resize limits, replacement and missing provider";
            }else if(trim){
                new WidgetTrimChecks().run(result);
                summary="widget preview crop pixels, density, alpha threshold and bitmap ownership";
            }else if(expanded){
                new ExpandedGridChecks().run(getTargetContext(),result);
                summary="expanded widget packing, focus, spacing, preview bounds and release";
            }else if(filters){
                new PickerFilterChecks().run(getTargetContext(),result);
                summary="picker prefix search, reuse, focus and stale selections";
            }else if(icons){
                new IconRedrawChecks().run(getTargetContext(),result);
                summary="password eye and restore bubble redraws";
            }else if(editors){
                new EditorLayoutChecks().run(getTargetContext(),result);
                summary="widget editor and deck resizing";
            }else if(layouts){
                new LayoutReuseChecks().run(getTargetContext(),result);
                summary="responsive settings and retained layout objects";
            }else if(controls){
                new ControlRenderChecks().run(getTargetContext(),result);
                summary="control redraws, sizing and stable widget picker headings";
            }else if(cameraStatus){
                if ("cameraStatus".equals(historyCase)) SupercameraChecks.run(getTargetContext());
                else SupercameraChecks.historyProcess(getTargetContext(), historyCase);
                summary="DEPSTECH status, negative USB matches, UVC history, generated 07 and 0A JPEGs, partial and combined frames, reset confirmation, on-Pod tap and result states";
            }else if(geometry){
                new DrawGeometryChecks(samples).run(new NavigationProbe(getTargetContext()));
                new GridMeasureChecks().run(getTargetContext(),result);
                summary="draw geometry, resize, replacement, progress, release and grid layout";
            }else if(updates)updates();else if(transfer)transfer();else if(star)starAndFooter();else if(navigation)navigationReads();else test();}catch(Throwable e){failure.set(e);}});
        if(geometry)result.putString("geometry",samples.toString());
        if(updates)result.putString("updates",samples.toString());
        if(transfer)result.putString("transfer",samples.toString());
        if(navigation||star)result.putString("pixels",pixels.toString());
        if(failure.get()!=null)throw new AssertionError(failure.get());
        if(geometry)new CardDrawChecks().run(this,result);
        if(navigation||star||transfer||updates||geometry||cameraStatus||controls||layouts||editors||icons||filters||expanded||trim||widgetFrame||resizeEvents||previewGeometry||podHandles){result.putString("result","PASS: "+summary);finish(-1,result);return;}
        if(profile){
            result.putString("samples",samples.toString());
            result.putString("pages",pageSamples.toString());
        }
        result.putString("result","PASS: "+checks+" optional phase timing and complete PNG atlas compatibility checks; emulator timings are not Pod startup proof");finish(-1,result);
    }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}}
    private static final class NavigationProbe extends ContextWrapper {
        int stores,footerOrders,appStores;
        Runnable duringSnapshot;
        boolean countFooters;
        NavigationProbe(Context base){super(base);}
        @Override public Context getApplicationContext(){return this;}
        @Override public SharedPreferences getSharedPreferences(String name,int mode){
            if("widget_navigation".equals(name)){
                stores++;
                Runnable edit=duringSnapshot;
                duringSnapshot=null;
                if(edit!=null)edit.run();
            }
            if("inair_os_toolkit".equals(name))appStores++;
            if(countFooters&&"inair_os_toolkit".equals(name)){
                // Count only the direct order lookup, excluding migration and individual visibility checks.
                StackTraceElement[] trace=Thread.currentThread().getStackTrace();
                boolean order=false;
                for(int i=1;i<trace.length;i++){
                    if(trace[i].getMethodName().equals("getWidgetPageOrder")
                            &&trace[i-1].getMethodName().equals("preferences"))order=true;
                    if(order&&trace[i].getMethodName().equals("drawPageNavigation")){footerOrders++;break;}
                }
            }
            return getBaseContext().getSharedPreferences("navigation_render_fixture_"+name,mode);
        }
    }
    private int pixelHash(Bitmap image,int y,int height){
        int[] pixels=new int[416*height];
        image.getPixels(pixels,0,416,0,y,416,height);
        return java.util.Arrays.hashCode(pixels);
    }
    private int differentPixels(Bitmap page, Bitmap sheet){
        int[] local=new int[416*312], full=new int[416*312];
        page.getPixels(local,0,416,0,56,416,312);
        sheet.getPixels(full,0,416,0,416*WidgetPages.SHORTCUTS+56,416,312);
        int count=0;
        for(int i=0;i<local.length;i++)if(local[i]!=full[i])count++;
        return count;
    }
    private Bitmap sheet(NavigationProbe probe){
        byte[] bytes=PodWidgetDeckActivity.renderDeck(probe,new String[0],"Synthetic",PodWidgetDeckActivity.DeckState.empty());
        return BitmapFactory.decodeByteArray(bytes,0,bytes.length);
    }
    private Bitmap page(NavigationProbe probe,int id){
        Bitmap image=PodWidgetDeckActivity.renderPageBitmap(probe,new String[0],"Synthetic",
                PodWidgetDeckActivity.DeckState.empty(),id);
        check(image.getWidth()==416&&image.getHeight()==416,"Page size");
        return image;
    }
    private int starCenter(Bitmap frame){
        int left=416,right=0;
        for(int y=134;y<153;y++)for(int x=250;x<312;x++){
            if(frame.getPixel(x,y)==PodUi.CYAN){left=Math.min(left,x);right=Math.max(right,x);}
        }
        check(right-left>=7&&right-left<=14,"One complete preferred star "+left+".."+right);
        return (left+right+1)/2;
    }
    private int saveStar(NavigationProbe probe,boolean independent,String name) throws Exception{
        WidgetNavigationState state=WidgetNavigationSettings.snapshot(probe);
        check(state.independent==independent,"Expected shortcut ordering mode");
        Bitmap image=page(probe,WidgetPages.SHORTCUTS);
        int x=starCenter(image);
        java.io.File dir=new java.io.File(probe.getExternalFilesDir(null),"audit/1147");
        if(!dir.isDirectory())check(dir.mkdirs(),"Create fixture folder");
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,name+".png"))){
            check(image.compress(Bitmap.CompressFormat.PNG,100,out),"Write preview");
        }
        int[] rows=new int[416*224];
        image.getPixels(rows,0,416,0,118,416,224);
        if(independent){
            // The two star footprints are the only intentional differences in these rows.
            for(int y=17;y<33;y++)for(int center:new int[]{267,296})
                java.util.Arrays.fill(rows,y*416+center-7,y*416+center+7,0);
        }
        pixels.append(java.util.Arrays.hashCode(rows)).append(',');
        image.recycle();
        WidgetShortcutList list=new WidgetShortcutList();
        list.showPageNumbers=!independent;
        list.setPages(state.buttons());
        list.arrange(AppPreferences.WidgetPage.CLOCK.id);
        check(list.arranging(),"Arrange active");
        Bitmap arranging=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        WidgetShortcutArtwork.draw(probe,new android.graphics.Canvas(arranging),list,AppPreferences.WidgetPage.CLOCK.id);
        check(starCenter(arranging)==x,"Reorder star alignment");
        arranging.recycle();
        return x;
    }
    // Use one test APK for the installed baseline and the candidate. Both entry points
    // pay the same reflective invocation cost, outside preference reads and drawing.
    private void updates() throws Exception {
        NavigationProbe probe=new NavigationProbe(getTargetContext());
        SharedPreferences app=probe.getSharedPreferences("inair_os_toolkit",0);
        SharedPreferences prefs=probe.getSharedPreferences("widget_navigation",0);
        app.edit().clear().commit();
        prefs.edit().clear().commit();
        PodWidgetDeckActivity.PodDeckView view=new PodWidgetDeckActivity.PodDeckView(probe,new PodWidgetDeckActivity.PodDeckView.Host(){
            public void onExit(){}
            public void onMediaAction(String token,int action){}
            public void onVolume(int direction){}
            public String privilegeStatus(){return "";}
            public String controllerStatus(){return "";}
            public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.UNKNOWN,-1);}
            public int volumePercent(){return 50;}
        });
        Bitmap image=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(image);
        long now=android.os.SystemClock.uptimeMillis();
        android.view.MotionEvent down=android.view.MotionEvent.obtain(now,now,0,145,142,0);
        android.view.MotionEvent cancel=android.view.MotionEvent.obtain(now,now,3,145,142,0);
        java.lang.reflect.Field field=view.getClass().getDeclaredField("shortcutUi");
        field.setAccessible(true);
        WidgetShortcutUi ui=(WidgetShortcutUi)field.get(view);
        try {
            view.layout(0,0,416,416);
            view.setPage(WidgetPages.SHORTCUTS);
            int worst=0;
            for(int mode=0;mode<2;mode++){
                prefs.edit().putBoolean("independent",mode==1).commit();
                view.draw(canvas);
                check(ui.list.showPageNumbers==(mode==0),"Live mode on draw");
                for(int op=0;op<3;op++){
                    int count=op==1?12:40;
                    for(int batch=-1;batch<7;batch++){
                        probe.appStores=0;
                        long bytes=allocated(),start=android.os.Debug.threadCpuTimeNanos();
                        for(int i=0;i<count;i++){
                            if(op==0)WidgetNavigationSettings.snapshot(probe);
                            else if(op==1)view.draw(canvas);
                            else {view.onTouchEvent(down);view.onTouchEvent(cancel);}
                        }
                        long nanos=android.os.Debug.threadCpuTimeNanos()-start,used=allocated()-bytes;
                        int reads=probe.appStores/count;
                        check(reads>0,"Each update must still consult preferences");
                        worst=Math.max(worst,reads);
                        if(batch>=0)samples.append(mode).append(',').append(op).append(',').append(reads)
                                .append(',').append(nanos/count).append(',').append(used/count).append(';');
                    }
                }
                check(AppPreferences.setWidgetPageEnabled(probe,AppPreferences.WidgetPage.SKETCHPAD,false),"Disable Sketchpad");
                view.onTouchEvent(down);
                check(!WidgetNavigationState.contains(ui.list.deck(),AppPreferences.WidgetPage.SKETCHPAD.id),"Live visibility on down");
                view.onTouchEvent(cancel);
                check(AppPreferences.setWidgetPageEnabled(probe,AppPreferences.WidgetPage.SKETCHPAD,true),"Show Sketchpad");
                view.draw(canvas);
                check(WidgetNavigationState.contains(ui.list.deck(),AppPreferences.WidgetPage.SKETCHPAD.id),"Live visibility on draw");
                ui.list.awaitReset();
                view.draw(canvas);
                check(!ui.list.pending(),"Equal update acknowledges pending change");
            }
            summary="live draws and touches in both modes, maximum app store requests "+worst;
            check(worst<=20,"repeated page preference reads "+worst);
            ui.menu.open=true;
            ui.list.arrange(AppPreferences.WidgetPage.CLOCK.id);
            probe.duringSnapshot=()->check(AppPreferences.setWidgetPageEnabled(probe,
                    AppPreferences.WidgetPage.SKETCHPAD,false),"Hide during navigation read");
            view.draw(canvas);
            check(probe.duringSnapshot==null&&!ui.modal()&&!ui.list.arranging(),"Concurrent edit cancels arrange");
            view.draw(canvas);
            check(!WidgetNavigationState.contains(ui.list.deck(),AppPreferences.WidgetPage.SKETCHPAD.id),"Next draw sees edit");
            java.util.HashSet<String> hidden=new java.util.HashSet<>();
            for(AppPreferences.WidgetPage page:AppPreferences.getWidgetPageOrder(probe))hidden.add(Integer.toString(page.id));
            app.edit().putStringSet("hidden_widget_pages",hidden).remove("time_tools_enabled").commit();
            check(java.util.Arrays.equals(WidgetNavigationSettings.snapshot(probe).enabled,
                    new int[]{AppPreferences.WidgetPage.CLOCK.id}),"Clock fallback and inherited Time Tools");
            app.edit().putBoolean("time_tools_enabled",true).commit();
            check(java.util.Arrays.equals(WidgetNavigationSettings.snapshot(probe).enabled,
                    new int[]{AppPreferences.WidgetPage.TIME_TOOLS.id}),"Explicit Time Tools override");
        } finally {
            ui.visible(false);down.recycle();cancel.recycle();image.recycle();
            app.edit().clear().commit();prefs.edit().clear().commit();
        }
    }
    private void transfer() throws Exception {
        NavigationProbe probe=new NavigationProbe(getTargetContext());
        SharedPreferences app=probe.getSharedPreferences("inair_os_toolkit",0);
        SharedPreferences prefs=probe.getSharedPreferences("widget_navigation",0);
        app.edit().clear().commit();
        prefs.edit().clear().commit();
        WidgetShortcutUi ui=new WidgetShortcutUi(probe,new WidgetShortcutUi.Host(){
            public void open(int page){}
            public void navigate(int direction){}
            public void reorder(int[] expected,int[] desired){}
            public void visual(boolean immediate){}
            public void haptic(){}
        });
        try {
            WidgetNavigationState base=WidgetNavigationSettings.snapshot(probe);
            WidgetNavigationState copy=WidgetNavigationState.parse(base.wire());
            java.lang.reflect.Method send;
            boolean local;
            try {
                send=WidgetShortcutUi.class.getDeclaredMethod("navigationSnapshot",WidgetNavigationState.class);
                local=true;
            } catch(NoSuchMethodException baseline) {
                send=WidgetShortcutUi.class.getDeclaredMethod("navigation",String.class);
                local=false;
            }
            send.setAccessible(true);
            java.lang.reflect.Field state=WidgetShortcutUi.class.getDeclaredField("navigation");
            state.setAccessible(true);
            send.invoke(ui,local?base:base.wire());
            boolean retained=state.get(ui)==base;
            ui.menu.open=true;
            ui.list.awaitReset();
            send.invoke(ui,local?copy:copy.wire());
            check(ui.modal()&&!ui.list.pending(),"Equal state keeps menu and acknowledges pending changes");
            int[] full=base.full.clone(),enabled=base.enabled.clone(),shortcuts=base.shortcuts.clone();
            for(int[] ids:new int[][]{full,enabled,shortcuts}){
                int first=ids[0];ids[0]=ids[1];ids[1]=first;
            }
            for(WidgetNavigationState changed:new WidgetNavigationState[]{
                    new WidgetNavigationState(true,base.full,base.enabled,base.shortcuts,base.hidden),
                    new WidgetNavigationState(false,full,base.enabled,base.shortcuts,base.hidden),
                    new WidgetNavigationState(false,base.full,enabled,base.shortcuts,base.hidden),
                    new WidgetNavigationState(false,base.full,base.enabled,shortcuts,base.hidden),
                    new WidgetNavigationState(false,base.full,base.enabled,base.shortcuts,new int[]{base.enabled[0]})}){
                send.invoke(ui,local?base:base.wire());
                ui.menu.open=true;
                send.invoke(ui,local?changed:changed.wire());
                check(!ui.modal()&&ui.list.showPageNumbers!=changed.independent,"Updated state closes menu");
                check(((WidgetNavigationState)state.get(ui)).wire().equals(changed.wire()),"Exact state accepted");
                ui.menu.open=true;
                ui.navigation(changed.wire());
                check(ui.modal(),"Equivalent helper state keeps menu");
            }
            Object last=state.get(ui);
            ui.navigation(null);ui.navigation("invalid");ui.navigation(base.wire().replace("\"v\":1","\"v\":2"));
            check(last==state.get(ui),"Malformed helper data ignored");
            check(WidgetNavigationSettings.apply(probe,base.wire(),WidgetNavigationState.SWITCH,-1,null)
                    &&!WidgetNavigationSettings.apply(probe,base.wire(),WidgetNavigationState.SWITCH,-1,null),
                    "Old action refused after changing modes");
            WidgetNavigationState independent=WidgetNavigationSettings.snapshot(probe);
            // Keep short updates above the emulator CPU clock resolution. The hard
            // cap also bounds the test if the guest stops accounting thread time.
            for(WidgetNavigationState source:new WidgetNavigationState[]{base,independent}){
                WidgetNavigationState other=WidgetNavigationState.parse(source.wire());
                for(int batch=-1;batch<7;batch++){
                    int deliveries=0;
                    long bytes=allocated(),start=android.os.Debug.threadCpuTimeNanos(),nanos;
                    do {
                        for(int i=0;i<10000;i++){
                            WidgetNavigationState next=(i&1)==0?source:other;
                            send.invoke(ui,local?next:next.wire());
                        }
                        deliveries+=10000;
                        nanos=android.os.Debug.threadCpuTimeNanos()-start;
                    } while(nanos<50000000L && deliveries<200000);
                    long used=allocated()-bytes;
                    if(batch>=0)samples.append(source.independent?1:0).append(',').append(nanos/deliveries)
                            .append(',').append(used/deliveries).append(',').append(deliveries).append(';');
                }
            }
            summary="retained local snapshot, menu, acknowledgement, stale action and input validation";
            check(local&&retained,"snapshot copied through JSON");
        } finally {
            ui.visible(false);
            app.edit().clear().commit();prefs.edit().clear().commit();
        }
    }
    private static long allocated(){
        return Long.parseLong(android.os.Debug.getRuntimeStat("art.gc.bytes-allocated"));
    }
    private void starAndFooter() throws Exception{
        NavigationProbe probe=new NavigationProbe(getTargetContext());
        SharedPreferences app=probe.getSharedPreferences("inair_os_toolkit",0);
        SharedPreferences prefs=probe.getSharedPreferences("widget_navigation",0);
        app.edit().clear().commit();prefs.edit().clear().commit();
        try{
            AppPreferences.setPreferredHomeWidget(probe,AppPreferences.WidgetPage.CLOCK);
            int numbered=saveStar(probe,false,"page-order");
            check(WidgetNavigationSettings.apply(probe,WidgetNavigationSettings.snapshot(probe).wire(),
                    WidgetNavigationState.SWITCH,-1,new int[0]),"Switch to shortcuts only");
            int only=saveStar(probe,true,"shortcuts-only");
            check(WidgetNavigationSettings.apply(probe,WidgetNavigationSettings.snapshot(probe).wire(),
                    WidgetNavigationState.SWITCH,-1,new int[0]),"Return to widget page order");
            Bitmap back=page(probe,WidgetPages.SHORTCUTS);
            check(starCenter(back)==numbered,"Star returned with page numbers");
            back.recycle();
            probe.countFooters=true;
            Bitmap before=sheet(probe);
            int reads=probe.footerOrders;
            probe.countFooters=false;
            int footer=pixelHash(before,3*416+374,42);
            before.recycle();
            check(AppPreferences.setWidgetPageEnabled(probe,AppPreferences.WidgetPage.SKETCHPAD,false),"Hide a page");
            probe.footerOrders=0;probe.countFooters=true;
            Bitmap after=sheet(probe);
            int next=probe.footerOrders;
            probe.countFooters=false;
            int changed=pixelHash(after,3*416+374,42);
            after.recycle();
            check(footer!=changed,"Hiding a page refreshes the next footer");
            Bitmap single=page(probe,3);
            int singleFooter=pixelHash(single,374,42);
            single.recycle();
            pixels.append(footer).append(',').append(changed).append(',').append(singleFooter);
            summary="numbered x="+numbered+", shortcuts x="+only+", footer order reads="+reads+"/"+next;
            check(numbered==267&&only==296&&reads==1&&next==1,summary);
        }finally{app.edit().clear().commit();prefs.edit().clear().commit();}
    }
    private void navigationReads(){
        NavigationProbe probe=new NavigationProbe(getTargetContext());
        SharedPreferences app=probe.getSharedPreferences("inair_os_toolkit",0);
        SharedPreferences prefs=probe.getSharedPreferences("widget_navigation",0);
        app.edit().clear().commit();
        prefs.edit().clear().putString("order",RemoteControlsLayout.MEDIA_PAGE+",0,3,"+WidgetPages.DEBUGGING)
                .putBoolean("independent",true).commit();
        int affected=0,frames=0;
        probe.stores=0;
        for(int id:new int[]{3,AppPreferences.WidgetPage.QR.id,AppPreferences.WidgetPage.SKETCHPAD.id,WidgetPages.REMOTE_CONTROLS}){
            for(int pass=0;pass<3;pass++){
                int before=probe.stores;
                Bitmap frame=page(probe,id);
                if(probe.stores>before)affected++;
                if(pass==0)pixels.append(pixelHash(frame,56,312)).append(',');
                frame.recycle();frames++;
            }
        }
        int otherReads=probe.stores;
        probe.stores=0;
        Bitmap first=page(probe,WidgetPages.SHORTCUTS);
        int shortcutReads=probe.stores;
        int firstHash=pixelHash(first,56,312);
        pixels.append(firstHash).append(',');
        first.recycle();
        check(prefs.getBoolean(WidgetPageGroups.MIGRATED,false)&&prefs.getBoolean(WidgetPageGroups.POD_SETTINGS_MIGRATED,false),
                "Legacy group migration on first Shortcuts draw");
        String migrated=prefs.getString("order","");
        check(!WidgetPageGroups.hasLegacyChildren(migrated,java.util.Collections.emptySet(),-1)
                &&WidgetPageGroups.order(migrated)[0]==WidgetPages.REMOTE_CONTROLS,"Migrated shortcut order");
        prefs.edit().putString("order","3,0,"+WidgetPages.REMOTE_CONTROLS).commit();
        Bitmap changed=page(probe,WidgetPages.SHORTCUTS);
        int changedHash=pixelHash(changed,56,312);
        pixels.append(changedHash).append(',');
        check(firstHash!=changedHash,"A new shortcut order appears on the very next frame");
        Bitmap beforeHide=sheet(probe);
        int beforeHideHash=pixelHash(beforeHide,416*WidgetPages.SHORTCUTS+56,312);
        beforeHide.recycle();
        prefs.edit().putStringSet("hidden",java.util.Set.of("3")).commit();
        Bitmap hidden=page(probe,WidgetPages.SHORTCUTS);
        int hiddenHash=pixelHash(hidden,56,312);
        check(hiddenHash!=changedHash,"Hidden shortcut disappears immediately");
        probe.stores=0;
        Bitmap sheet=sheet(probe);
        int sheetReads=probe.stores;
        int sheetHash=pixelHash(sheet,416*WidgetPages.SHORTCUTS+56,312);
        int same=differentPixels(hidden,sheet), previous=differentPixels(changed,sheet);
        pixels.append(hiddenHash).append(',').append(beforeHideHash).append(',').append(sheetHash)
                .append(',').append(same).append(',').append(previous);
        check(sheetHash!=beforeHideHash&&same<previous,"Full sheet follows the visibility change");
        hidden.recycle();changed.recycle();sheet.recycle();
        probe.stores=0;
        Bitmap preview=PodWidgetDeckActivity.renderAndroidPreviewChrome(probe);
        int previewReads=probe.stores;
        preview.recycle();
        probe.stores=0;
        WidgetNavigationSettings.snapshot(probe);
        int oneSnapshot=probe.stores;
        summary=frames+" other frames, "+affected+" opened shortcut settings, "+otherReads+" store requests, "
                +shortcutReads+" on Shortcuts, "+sheetReads+" on full sheet, "+previewReads+" on preview";
        app.edit().clear().commit();prefs.edit().clear().commit();
        check(affected==0&&otherReads==0&&previewReads==0&&oneSnapshot>0&&shortcutReads==oneSnapshot&&sheetReads==oneSnapshot,summary);
    }
    private void test(){
        Context fixture=new ContextWrapper(getTargetContext()){
            public Context getApplicationContext(){return this;}
            public SharedPreferences getSharedPreferences(String n,int mode){return getBaseContext().getSharedPreferences("render448_fixture_"+n,mode);}
        };
        fixture.getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
        for(int pass=0;pass<(profile?9:2);pass++){
            boolean measured=profile||pass>0;
            PodWidgetDeckActivity.RenderTiming timing=measured?new PodWidgetDeckActivity.RenderTiming():null;
            byte[] image=PodWidgetDeckActivity.renderDeck(fixture,new String[0],"Synthetic ready",PodWidgetDeckActivity.DeckState.empty(),timing);
            check(image!=null&&image.length>8,"nonempty atlas");
            if(!profile)check(image.length<900_000,"bounded actual complete atlas payload "+image.length);
            check((image[0]&255)==137&&image[1]==80&&image[2]==78&&image[3]==71,"same PNG format, no codec change");
            long stamp=android.os.SystemClock.elapsedRealtime();
            Bitmap decoded=BitmapFactory.decodeByteArray(image,0,image.length);
            if(profile)samples.append(timing.viewMs).append(',').append(timing.drawMs).append(',').append(timing.encodeMs)
                    .append(',').append(timing.totalMs).append(',').append(image.length).append(',')
                    .append(android.os.SystemClock.elapsedRealtime()-stamp).append('|');
            check(decoded!=null&&decoded.getWidth()==416&&decoded.getHeight()==WidgetPages.SHEET_HEIGHT,"same helper-required atlas dimensions");
            try{for(int page=0;page<WidgetPages.COUNT;page++){
                check(android.graphics.Color.alpha(decoded.getPixel(208,page*416+208))>0,"page background retained: "+page);
            }
                if(compare && pass==0) compareSheet(decoded);
            }finally{if(decoded!=null)decoded.recycle();}
            if(profile){
                for(int page:new int[]{0,RemoteControlsLayout.MEDIA_PAGE,3,WidgetPages.WALLPAPER}){
                    long start=android.os.SystemClock.elapsedRealtimeNanos();
                    byte[] png=PodWidgetDeckActivity.renderPage(fixture,new String[0],"Synthetic ready",
                            PodWidgetDeckActivity.DeckState.empty(),page);
                    long us=(android.os.SystemClock.elapsedRealtimeNanos()-start)/1000;
                    Bitmap single=BitmapFactory.decodeByteArray(png,0,png.length);
                    check(single!=null&&single.getHeight()==WidgetPages.SIZE&&single.getWidth()==WidgetPages.SIZE,"single page");
                    single.recycle();
                    pageSamples.append(page).append(',').append(us).append(',').append(png.length).append('|');
                }
            }
            if(measured){
                check(timing.viewMs>=0&&timing.drawMs>=0&&timing.encodeMs>=0,"monotonic phase measurements");
                check(timing.totalMs==timing.viewMs+timing.drawMs+timing.encodeMs,"phase sum equals total");
                android.util.Log.i("INAIRRenderFixture","Synthetic atlas view_ms="+timing.viewMs+" draw_ms="+timing.drawMs
                        +" encode_ms="+timing.encodeMs+" total_ms="+timing.totalMs+" bytes="+image.length);
            }
        }
        fixture.getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
    }
    private void compareSheet(Bitmap decoded) {
        Bitmap raw=decoded.copy(Bitmap.Config.ARGB_8888,true);
        try {
            verifyPixels(raw,"all 18 decoded pages");
            // Transparent camera and photo overlays, including every alpha value.
            int[] line=new int[WidgetPages.SIZE];
            for(int page:new int[]{WidgetPages.CAMERA,WidgetPages.WALLPAPER}){
                for(int y=0;y<WidgetPages.SIZE;y++){
                    for(int x=0;x<line.length;x++)line[x]=android.graphics.Color.argb(
                            y<64?0:(x+y)&255,x&255,y&255,(x*17+y*3)&255);
                    raw.setPixels(line,0,line.length,0,page*WidgetPages.SIZE+y,line.length,1);
                }
            }
            verifyPixels(raw,"camera and wallpaper alpha");
            raw.eraseColor(android.graphics.Color.TRANSPARENT);
            verifyPixels(raw,"empty transparent deck");
        } finally {raw.recycle();}
        Bitmap tiny=Bitmap.createBitmap(17,23,Bitmap.Config.ARGB_8888);
        try {verifyPixels(tiny,"off-size fallback");} finally {tiny.recycle();}
    }
    private void verifyPixels(Bitmap source,String label){
        java.io.ByteArrayOutputStream original=new java.io.ByteArrayOutputStream();
        check(source.compress(Bitmap.CompressFormat.PNG,100,original),label+" platform PNG");
        byte[] reference=original.toByteArray(), next=WidgetSheetPng.encode(source);
        Bitmap before=BitmapFactory.decodeByteArray(reference,0,reference.length);
        Bitmap after=BitmapFactory.decodeByteArray(next,0,next.length);
        try {
            check(before!=null && after!=null && before.sameAs(after),label+" exact decoded pixels");
            check(source.sameAs(after),label+" exact source pixels");
        } finally {
            if(before!=null)before.recycle();
            if(after!=null)after.recycle();
        }
    }
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
}
