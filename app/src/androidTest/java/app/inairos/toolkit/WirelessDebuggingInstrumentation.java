package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Guarded fake controls and synthetic codes only. Never toggles real debugging/pairing. */
public final class WirelessDebuggingInstrumentation extends Instrumentation {
    private static final String ACTIVE="{\"listSession\":\"10000000-0000-0000-0000-000000000001\",\"completeList\":true,\"available\":true,\"enabled\":1,\"ip\":\"198.51.100.42\",\"port\":45678,\"clients\":[{\"id\":\"00000000-0000-0000-0000-000000000011\",\"name\":\"Test workstation\",\"connected\":true,\"connectionKnown\":true},{\"id\":\"00000000-0000-0000-0000-000000000012\",\"name\":\"Test laptop\",\"connected\":false,\"connectionKnown\":true}]}";
    static final class FakeDiscovery implements PodDebuggingController.Discovery {
        PodDebuggingController.PairEvents events;String service="",idleIssue="";int starts,stops;
        boolean delayIdle;java.util.function.Consumer<String> idleCallback;
        public void checkIdle(String ip,java.util.function.Consumer<String> result){idleCallback=result;if(!delayIdle)result.accept(idleIssue);}
        public void start(String name,String ip,PodDebuggingController.PairEvents target){starts++;service=name;events=target;}
        public void stop(){stops++;service="";}
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{verify();}catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
        result.putString("result","PASS: quiet periodic reads/manual feedback, deferred user taps/stale lifecycle guards, balanced shared header, reset/device/pairing/raw touch and scaled circular rendering");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}}
    private void verify()throws Exception {
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("wireless_debugging_fixture",mode);}
        };
        SharedPreferences prefs=fixture.getSharedPreferences("",0);prefs.edit().clear().commit();
        check(Arrays.equals(AppPreferences.getEnabledWidgetPageIds(fixture),WidgetPages.defaultOrder())
                &&WidgetPages.deckPage(WidgetPages.DEBUGGING)==WidgetPages.POD_SETTINGS,
                "Wireless debugging belongs to Pod Settings in the default deck");
        prefs.edit().putString("widget_page_order","6,5,4,3,2,1,7,8,0").putString("synthetic_content","unchanged").commit();
        AppPreferences.setWidgetPageEnabled(fixture,AppPreferences.WidgetPage.MEDIA,false);
        AppPreferences.setPreferredHomeWidget(fixture,AppPreferences.WidgetPage.SKETCHPAD);
        int[] previous=AppPreferences.getEnabledWidgetPageIds(fixture);
        check(Arrays.equals(previous,new int[]{6,5,4,3,WidgetPages.CAMERA,2,7,WidgetPages.SHORTCUTS,0,WidgetPages.WALLPAPER,WidgetPages.POD_SETTINGS}),
                "Upgrade keeps the old relative order, hides the remote group and adds Pod Settings once");
        check(AppPreferences.resetWidgetPageOrder(fixture,previous),"Reset accepts current snapshot");
        check(!AppPreferences.resetWidgetPageOrder(fixture,previous),"Stale reset rejected");
        check(!AppPreferences.isWidgetPageEnabled(fixture,AppPreferences.WidgetPage.MEDIA)&&AppPreferences.getPreferredHomeWidget(fixture).id==5
                &&"unchanged".equals(prefs.getString("synthetic_content","")),"Reset changes only order");
        int[] full=AppPreferences.getWidgetPageOrder(fixture).stream().mapToInt(p->p.id).toArray();
        check(Arrays.equals(full,WidgetPages.defaultOrder()),"Full default order restored");
        ArrayList<Integer> calls=new ArrayList<>();int[] changes={0};
        FakeDiscovery discovery=new FakeDiscovery();String[] pairingOwner={""};
        PodDebuggingController controller=new PodDebuggingController(fixture,(action,owner,reply)->{
            calls.add(action);try{
                if(action==WirelessDebuggingBackend.PAIR)pairingOwner[0]=owner;
                if(action==WirelessDebuggingBackend.CANCEL||action==WirelessDebuggingBackend.RELEASE)pairingOwner[0]="";
                org.json.JSONObject response=new org.json.JSONObject(ACTIVE);
                if(!owner.isEmpty()&&owner.equals(pairingOwner[0]))response.put("pairingCode","123456").put("pairingService",WirelessDebuggingBackend.serviceName(owner));
                reply.accept(response.toString());
            }catch(Exception error){throw new AssertionError(error);}
        },()->changes[0]++,()->"198.51.100.42",discovery);
        try{
            controller.visible(true);check(controller.state.available&&controller.state.port==45678&&controller.state.clients.size()==2,"Visible query shows actual connection status");
            check(controller.state.clients.get(0).connected&&!controller.state.clients.get(1).connected,"Paired is not connected");
            controller.action(PodDebuggingWidget.TOGGLE);check(controller.state.mode==PodDebuggingWidget.CONFIRM_OFF&&!calls.contains(WirelessDebuggingBackend.DISABLE),"Disable requires confirmation");
            controller.action(PodDebuggingWidget.BACK);controller.action(PodDebuggingWidget.START_PAIR);
            check(controller.state.mode==PodDebuggingWidget.PAIRING&&calls.contains(WirelessDebuggingBackend.PAIR),"Explicit pair starts temporary session");
            check(controller.state.code.equals("123456")&&discovery.starts==1,"Pair response shows a code without a privileged broadcast");
            discovery.events.port(34567);
            check(controller.state.code.length()==6&&controller.state.pairPort==34567&&controller.state.port==45678,"Pairing port distinct from connection port");
            save(fixture,controller.state,"pairing-synthetic.png");
            discovery.events.lost();
            check(controller.state.code.isEmpty()&&controller.state.pairPort==0&&controller.state.mode==0&&calls.contains(WirelessDebuggingBackend.RELEASE),"Native session end clears private state without cancelling a replacement");
            controller.action(PodDebuggingWidget.START_PAIR);PodDebuggingController.PairEvents stale=discovery.events;
            controller.visible(false);int count=calls.size();
            check(controller.state.code.isEmpty()&&controller.state.pairPort==0,"Leaving clears code");
            stale.port(33333);stale.lost();stale.failure();
            controller.query();check(controller.state.code.isEmpty()&&calls.size()==count,"Hidden page ignores late events/queries");
            controller.visible(true);controller.action(PodDebuggingWidget.TOGGLE);save(fixture,controller.state,"disable-confirmation.png");
            controller.action(PodDebuggingWidget.DISABLE);check(calls.contains(WirelessDebuggingBackend.DISABLE),"Only confirmed disable dispatches");
            controller.action(PodDebuggingWidget.DEVICES);save(fixture,controller.state,"paired-devices.png");
            check(PodDebuggingWidget.at(controller.state.shape(),PodDebuggingWidget.RELOAD_X,PodDebuggingWidget.RELOAD_Y)==PodDebuggingWidget.REFRESH,"Reload has its own toolbar target");
            check(PodDebuggingWidget.at(controller.state.shape(),300,84)==0,"Old overlapping title position is not reload");
            controller.action(PodDebuggingWidget.CLIENT_BASE);controller.action(PodDebuggingWidget.ASK_FORGET);
            check(controller.state.mode==PodDebuggingWidget.CONFIRM_FORGET&&!calls.contains(WirelessDebuggingBackend.FORGET),"Forget is confirmed before a mutation");
            save(fixture,controller.state,"forget-confirmation.png");controller.action(PodDebuggingWidget.BACK);
            check(controller.state.mode==PodDebuggingWidget.DETAIL&&!calls.contains(WirelessDebuggingBackend.FORGET),"Cancel forget keeps device and returns to details");
            controller.action(PodDebuggingWidget.ASK_FORGET);controller.action(PodDebuggingWidget.FORGET);
            check(calls.contains(WirelessDebuggingBackend.FORGET)&&controller.state.mode==PodDebuggingWidget.CLIENTS,"Confirmed fake forget dispatches once");
            controller.action(PodDebuggingWidget.BACK);save(fixture,controller.state,"debugging-main.png");
            // The long-list layout case starts a new visit, independent of the pending fake save.
            controller.visible(false);controller.visible(true);
            controller.action(PodDebuggingWidget.DEVICES);
            controller.state.clients.get(0).name="The very long workstation device name that must fit one line without crowding status";
            for(int i=2;i<6;i++){PodDebuggingWidget.Client client=new PodDebuggingWidget.Client();client.name="Test device "+(i+1);client.known=true;controller.state.clients.add(client);}
            save(fixture,controller.state,"long-device-list.png");
            controller.action(PodDebuggingWidget.CLIENT_BASE);check(controller.state.mode==PodDebuggingWidget.DETAIL&&controller.state.detailName.length()>40,"Tap reveals the long name separately");
            save(fixture,controller.state,"long-device-detail.png");
            controller.action(PodDebuggingWidget.BACK);check(controller.state.mode==PodDebuggingWidget.CLIENTS,"Detail returns to same list");
            int[] listShape=controller.state.shape();
            for(int i=0;i<PodDebuggingWidget.CLIENT_ROWS;i++){
                float y=PodDebuggingWidget.CLIENT_TOP+i*PodDebuggingWidget.CLIENT_STEP;
                check(PodDebuggingWidget.at(listShape,208,y+24)==PodDebuggingWidget.CLIENT_BASE+i,"All four compact row targets map correctly");
                check(PodDebuggingWidget.at(listShape,208,y+50)==0,"Row gaps do not open a device");
            }
            controller.action(PodDebuggingWidget.CLIENT_BASE+3);check("Test device 4".equals(controller.state.detailName),"Fourth row reaches device details");
            controller.action(PodDebuggingWidget.BACK);controller.action(PodDebuggingWidget.NEXT);
            check(controller.state.first==2,"Compact pagination reaches last device without overscroll");
            controller.action(PodDebuggingWidget.CLIENT_BASE+3);check("Test device 6".equals(controller.state.detailName),"Last compact page reaches last device");
            controller.action(PodDebuggingWidget.BACK);controller.action(PodDebuggingWidget.PREVIOUS);check(controller.state.first==0,"Compact previous returns to first page");
            check(PodDebuggingWidget.at(controller.state.shape(),274,PodDebuggingWidget.CLIENT_FOOTER_Y)==PodDebuggingWidget.NEXT,"Pagination does not overlap compact rows");
            controller.action(PodDebuggingWidget.BACK);
            PodDebuggingWidget.Press press=new PodDebuggingWidget.Press();int[] actions={0};int[] shape=controller.state.shape();
            press.event(MotionEvent.ACTION_DOWN,150,265,shape,a->actions[0]++);press.event(MotionEvent.ACTION_POINTER_DOWN,150,265,shape,a->actions[0]++);
            press.event(MotionEvent.ACTION_UP,150,265,shape,a->actions[0]++);check(actions[0]==0,"Multiple fingers cannot pair");
            press.event(MotionEvent.ACTION_DOWN,150,265,shape,a->actions[0]++);press.event(MotionEvent.ACTION_MOVE,250,265,shape,a->actions[0]++);
            press.event(MotionEvent.ACTION_UP,150,265,shape,a->actions[0]++);check(actions[0]==0,"Returning drag is not pair tap");
            press.event(MotionEvent.ACTION_DOWN,150,265,shape,a->actions[0]++);press.event(MotionEvent.ACTION_UP,150,265,shape,a->actions[0]++);check(actions[0]==1,"Pair is one owned tap");
            for(int mode=0;mode<=PodDebuggingWidget.CONFIRM_FORGET;mode++)for(int[] size:new int[][]{{416,416},{320,480},{840,480},{1280,480},{960,1080},{1920,2160},{3840,1080}}){
                controller.state.mode=mode;Bitmap frame=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(frame);
                float scale=Math.min(size[0],size[1])/416f;canvas.translate((size[0]-416*scale)/2,(size[1]-416*scale)/2);canvas.scale(scale,scale);
                PodDebuggingWidget.draw(fixture,canvas,controller.state);frame.recycle();
            }
            SafeBitmapText font=SafeBitmapText.get(fixture);check(font.width("Wireless debugging",15,false)<=145,"Navigation label fits before star");
            String longName="The very long workstation device name that must fit one line without crowding status";
            String shown=PodDebuggingWidget.ellipsize(font,longName,13,193);
            check(shown.endsWith("…")&&font.width(shown,13,false)<=193&&!shown.contains("\n"),"Long names stay one measured line with ellipsis");
            check("Test laptop".equals(PodDebuggingWidget.ellipsize(font,"Test laptop",13,193)),"Short names stay intact");
            check(font.width("Devices · 32",12,false)<=88&&font.width("Pair code",13,false)<=78,"Compact action labels leave icon and edge space");
            check(PodDebuggingWidget.CLIENT_HEIGHT>=48,"Compact rows retain usable touch height");
            quietRefreshTests(fixture);
            headerTests(fixture);
            reloadArtworkTests(fixture);
            statusArtworkTests(fixture);
            pairingAndForgetGuards(fixture);
            touchTests(fixture,controller.state);
        }finally{controller.close();prefs.edit().clear().commit();}
    }
    private void quietRefreshTests(Context context)throws Exception{
        ArrayList<Integer> calls=new ArrayList<>();ArrayList<java.util.function.Consumer<String>> replies=new ArrayList<>();int[] changes={0};
        PodDebuggingController controller=new PodDebuggingController(context,(action,owner,reply)->{calls.add(action);replies.add(reply);},()->changes[0]++,()->"198.51.100.42",new FakeDiscovery());
        try{
            controller.visible(true);check(controller.state.busy,"Initial load has visible feedback");replies.get(0).accept(ACTIVE);
            int[] before=controller.state.shape();int drawCount=changes[0];controller.query();
            check(!controller.state.busy&&Arrays.equals(before,controller.state.shape())&&changes[0]==drawCount,"Routine READ is visually quiet and leaves contact shape stable");
            int count=calls.size();controller.action(PodDebuggingWidget.REFRESH);
            check(controller.state.busy&&calls.size()==count,"Manual refresh promotes an existing read without a duplicate request");replies.get(1).accept(ACTIVE);
            controller.query();controller.action(PodDebuggingWidget.TOGGLE);controller.action(PodDebuggingWidget.TOGGLE);
            check(controller.state.busy&&controller.state.mode==0,"One deliberate toggle waits safely behind quiet READ");
            replies.get(2).accept(ACTIVE);check(controller.state.mode==PodDebuggingWidget.CONFIRM_OFF,"Queued toggle is delivered once after fresh status");
            controller.action(PodDebuggingWidget.BACK);controller.query();controller.action(PodDebuggingWidget.TOGGLE);
            org.json.JSONObject changed=new org.json.JSONObject(ACTIVE).put("enabled",0).put("port",0);
            replies.get(3).accept(changed.toString());
            check(controller.state.mode==0&&controller.state.message.startsWith("Status changed")&&!calls.contains(WirelessDebuggingBackend.DISABLE),"Changed switch cannot reverse a queued user's intent");
            controller.query();replies.get(4).accept(ACTIVE);controller.action(PodDebuggingWidget.DEVICES);replies.get(5).accept(ACTIVE);
            controller.action(PodDebuggingWidget.CLIENT_BASE);controller.action(PodDebuggingWidget.ASK_FORGET);
            controller.query();controller.action(PodDebuggingWidget.FORGET);controller.action(PodDebuggingWidget.BACK);replies.get(6).accept(ACTIVE);
            check(!calls.contains(WirelessDebuggingBackend.FORGET)&&controller.state.mode==PodDebuggingWidget.DETAIL,"Back cancels a deferred destructive intent");
            controller.action(PodDebuggingWidget.BACK);controller.action(PodDebuggingWidget.BACK);controller.query();
            controller.action(PodDebuggingWidget.START_PAIR);controller.visible(false);replies.get(7).accept(ACTIVE);
            check(!calls.contains(WirelessDebuggingBackend.PAIR)&&controller.state.code.isEmpty(),"Hide rejects an old queued pair and late READ");
            controller.visible(true);check(controller.state.busy,"Reopening has a new initial load");replies.get(7).accept(ACTIVE);
            check(controller.state.busy,"Old completion cannot clear the new initial load");replies.get(replies.size()-1).accept(ACTIVE);
        }finally{controller.close();}
    }
    private void headerTests(Context context){
        SafeBitmapText font=SafeBitmapText.get(context);android.graphics.RectF ink=font.bounds("Wireless debugging",WidgetPages.TITLE_SIZE,true);
        ink.offset(0,PodDebuggingWidget.titleBaseline(font));
        check(Math.abs((ink.top-PodDebuggingWidget.HEADER_BOTTOM)-(PodDebuggingWidget.MAIN_CONTENT_TOP-ink.bottom))<.01f,"Shared title has equal visible-ink gaps above/below");
        check(ink.top>78&&ink.bottom<PodDebuggingWidget.MAIN_CONTENT_TOP-10,"Title lowered while leaving clear space before controls");
        int[] expected=null;PodDebuggingWidget.State state=new PodDebuggingWidget.State();state.parse(ACTIVE);
        for(int mode=0;mode<=PodDebuggingWidget.CONFIRM_FORGET;mode++){
            state.mode=mode;Bitmap frame=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);PodDebuggingWidget.draw(context,new Canvas(frame),state);
            int[] pixels=new int[196*30];frame.getPixels(pixels,0,196,110,76,196,30);frame.recycle();
            if(expected==null)expected=pixels;else check(Arrays.equals(expected,pixels),"Every Wireless debugging subpage shares identical title position");
        }
        float lastBottom=PodDebuggingWidget.CLIENT_TOP+(PodDebuggingWidget.CLIENT_ROWS-1)*PodDebuggingWidget.CLIENT_STEP+PodDebuggingWidget.CLIENT_HEIGHT;
        check(PodDebuggingWidget.RELOAD_Y+14<PodDebuggingWidget.CLIENT_TOP&&PodDebuggingWidget.CLIENT_FOOTER_Y-6-lastBottom>=14,"Toolbar, four rows and footer keep their own gaps");
    }
    private void reloadArtworkTests(Context context)throws Exception{
        Bitmap normal=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888),busy=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888);
        try{
            PodDebuggingWidget.reload(new Canvas(normal),new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),24,24,false);
            PodDebuggingWidget.reload(new Canvas(busy),new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),24,24,true);
            check(android.graphics.Color.alpha(normal.getPixel(24,24))==0,"Reload has no button background");
            check(android.graphics.Color.alpha(normal.getPixel(20,15))<32&&android.graphics.Color.alpha(normal.getPixel(21,15))<32,
                    "Reload ends retain a wider visible gap near the arrowhead");
            check(android.graphics.Color.alpha(normal.getPixel(26,13))>100&&android.graphics.Color.alpha(normal.getPixel(25,17))>100,"Outlined arrowhead has both open-chevron legs");
            check(android.graphics.Color.alpha(normal.getPixel(15,24))>100&&android.graphics.Color.alpha(normal.getPixel(24,33))>100,"Reload circle runs around the left/bottom");
            for(int y=0;y<48;y++)for(int x=0;x<48;x++){
                int alpha=android.graphics.Color.alpha(normal.getPixel(x,y));
                check(alpha==android.graphics.Color.alpha(busy.getPixel(x,y)),"Busy recolors the same artwork without changing shape");
                if(alpha>0)check(Math.hypot(x+.5f-24,y+.5f-24)<14,"Smaller reload leaves padding inside its unchanged touch target");
            }
            PodDebuggingWidget.State target=new PodDebuggingWidget.State();target.mode=PodDebuggingWidget.CLIENTS;
            check(PodDebuggingWidget.at(target.shape(),PodDebuggingWidget.RELOAD_X+17,PodDebuggingWidget.RELOAD_Y)==PodDebuggingWidget.REFRESH,
                    "Shrinking the artwork preserves the original invisible tap area");
            File directory=new File(getTargetContext().getExternalFilesDir(null),"wireless-debugging-test");
            Bitmap large=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(large);canvas.drawColor(0xff0a0f14);canvas.scale(4,4);
            PodDebuggingWidget.reload(canvas,new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG),24,24,false);
            try(FileOutputStream output=new FileOutputStream(new File(directory,"reload-artwork.png"))){large.compress(Bitmap.CompressFormat.PNG,100,output);}finally{large.recycle();}
        }finally{normal.recycle();busy.recycle();}
    }
    private void statusArtworkTests(Context context)throws Exception{
        SafeBitmapText font=SafeBitmapText.get(context);
        String message="Another pairing is open · close it first";
        check(PodDebuggingWidget.STATUS_TEXT_SIZE==13,"Bottom status text is larger without changing the page scale");
        String shown=font.ellipsize(message,PodDebuggingWidget.STATUS_TEXT_WIDTH,PodDebuggingWidget.STATUS_TEXT_SIZE,false);
        check(shown.equals(message),"Common pairing warning remains fully readable on one line");
        android.graphics.RectF ink=font.bounds(shown,PodDebuggingWidget.STATUS_TEXT_SIZE,false);
        float top=PodDebuggingWidget.STATUS_TEXT_Y+ink.top,bottom=PodDebuggingWidget.STATUS_TEXT_Y+ink.bottom;
        check(top-289>=18&&bottom<350,"Larger status keeps clear gaps from buttons and page navigation");
        for(String value:new String[]{message,"Pairing check incomplete · try again","Pairing port unavailable · try again","Debugging status unavailable"}){
            String label=font.ellipsize(value,PodDebuggingWidget.STATUS_TEXT_WIDTH,PodDebuggingWidget.STATUS_TEXT_SIZE,false);
            check(font.width(label,PodDebuggingWidget.STATUS_TEXT_SIZE,false)<=PodDebuggingWidget.STATUS_TEXT_WIDTH,"Long status respects the circular inset");
        }
        PodDebuggingWidget.State state=new PodDebuggingWidget.State();state.parse(ACTIVE);state.message=message;
        save(context,state,"pairing-warning.png");
    }
    private void pairingAndForgetGuards(Context context)throws Exception{
        ArrayList<Integer> actions=new ArrayList<>();FakeDiscovery discovery=new FakeDiscovery();
        String[] response={ACTIVE};
        PodDebuggingController controller=new PodDebuggingController(context,(action,owner,reply)->{actions.add(action);reply.accept(response[0]);},()->{},()->"198.51.100.42",discovery);
        try{
            controller.visible(true);discovery.idleIssue="Another pairing is open · close it first";
            controller.action(PodDebuggingWidget.START_PAIR);
            check(!actions.contains(WirelessDebuggingBackend.PAIR)&&controller.state.mode==0&&controller.state.code.isEmpty(),"Existing native pairing blocks a second server");
            discovery.delayIdle=true;controller.action(PodDebuggingWidget.START_PAIR);
            check(controller.state.mode==PodDebuggingWidget.PAIRING&&controller.state.busy,"Preflight owns a busy modal");
            java.util.function.Consumer<String> late=discovery.idleCallback;controller.action(PodDebuggingWidget.BACK);late.accept("");
            check(!controller.state.busy&&controller.state.mode==0&&!actions.contains(WirelessDebuggingBackend.PAIR),"Cancel then late preflight cannot start a native server or freeze status");
            controller.action(PodDebuggingWidget.DEVICES);controller.action(PodDebuggingWidget.CLIENT_BASE);
            String selected=controller.state.detailId;
            org.json.JSONObject swapped=new org.json.JSONObject(ACTIVE);org.json.JSONArray list=swapped.getJSONArray("clients");
            list.getJSONObject(0).put("name","Same name");list.getJSONObject(1).put("name","Same name");
            org.json.JSONArray reordered=new org.json.JSONArray().put(list.getJSONObject(1)).put(list.getJSONObject(0));swapped.put("clients",reordered);response[0]=swapped.toString();controller.query();
            check(controller.state.detailId.equals(selected)&&controller.state.detailConnected&&controller.state.canForget(),"Rename, reorder, duplicate names retain selected identity");
            controller.action(PodDebuggingWidget.ASK_FORGET);swapped.put("clients",new org.json.JSONArray().put(list.getJSONObject(1)));response[0]=swapped.toString();controller.query();controller.action(PodDebuggingWidget.FORGET);
            check(!actions.contains(WirelessDebuggingBackend.FORGET)&&!controller.state.canForget(),"Device removed while confirming cannot target its replacement");
            controller.state.mode=0;controller.state.parse(ACTIVE);controller.state.detailId="";
            check(!controller.state.canForget(),"Unknown identity is never deletable");
        }finally{controller.close();}
    }
    private void touchTests(Context context,PodDebuggingWidget.State state)throws Exception{
        state.mode=0;state.busy=false;state.available=true;state.enabled=1;
        ArrayList<Integer> actions=new ArrayList<>();int[] resets={0};
        PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(context,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
            public void onWidgetAction(int action){actions.add(action);}public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser){}
            public boolean onWidgetOrderReset(int[] expected){resets[0]++;return false;}
        });
        byte[] png=PodWidgetDeckActivity.renderDeck(context,null,"",PodWidgetDeckActivity.DeckState.empty());
        Bitmap sheet=android.graphics.BitmapFactory.decodeByteArray(png,0,png.length);
        try{
            view.setShakeClearEnabled(false);view.setSheet(sheet);view.layout(0,0,416,416);
            view.setEnabledPages(new int[]{0,WidgetPages.POD_SETTINGS,WidgetPages.SHORTCUTS});
            view.showPage(WidgetPages.POD_SETTINGS);
            rawTap(view,129,(PodSettingsLayout.CARD_TOP+PodSettingsLayout.CARD_BOTTOM)/2);
            check(view.getPage()==WidgetPages.DEBUGGING,"Pod Settings opens Wireless debugging");
            actions.clear();view.setDebuggingShape(state.shape());
            rawTap(view,140,265);check(actions.size()==1&&actions.get(0)==PodDebuggingWidget.START_PAIR,"Raw pairing tap occurs once, no completed-contact replay");
            state.mode=PodDebuggingWidget.PAIRING;view.setDebuggingShape(state.shape());
            rawTap(view,242,400);check(view.getPage()==WidgetPages.DEBUGGING&&actions.size()==1,"Pairing modal protects footer navigation");
            rawTap(view,208,330);check(actions.size()==2&&actions.get(1)==PodDebuggingWidget.BACK,"Owned cancel button dispatches once");
            state.mode=PodDebuggingWidget.CLIENTS;view.setDebuggingShape(state.shape());
            rawTap(view,208,304);check(actions.size()==3&&actions.get(2)==PodDebuggingWidget.CLIENT_BASE+3,"Raw fourth row dispatches once without gesture replay");
            state.mode=PodDebuggingWidget.CONFIRM_FORGET;state.available=true;state.busy=false;view.setDebuggingShape(state.shape());
            rawTap(view,242,400);check(view.getPage()==WidgetPages.DEBUGGING&&actions.size()==3,"Forget confirmation protects footer navigation");
            rawTap(view,276,294);check(actions.size()==4&&actions.get(3)==PodDebuggingWidget.FORGET,"Confirmed raw forget dispatches once without contact replay");
            state.mode=0;view.setDebuggingShape(state.shape());rawTap(view,242,400);
            check(view.getPage()==WidgetPages.SHORTCUTS,"Normal debugging footer still navigates");
            Field uiField=PodWidgetDeckWindowView.class.getDeclaredField("shortcutUi");uiField.setAccessible(true);WidgetShortcutUi ui=(WidgetShortcutUi)uiField.get(view);
            view.handleRawPointer(MotionEvent.ACTION_DOWN,180,143);check(ui.holdNow(),"Raw reset edit fixture");
            view.handleRawPointer(MotionEvent.ACTION_UP,180,143);view.handleRawGesture(180,143,180,143,700);
            rawTap(view,158,367);check(ui.list.resetConfirm()&&resets[0]==0,"Reset opens confirmation without changing order");
            rawTap(view,139,285);check(!ui.list.resetConfirm()&&resets[0]==0,"Reset Cancel never dispatches");
            rawTap(view,158,367);rawTap(view,277,285);check(resets[0]==1&&!ui.list.pending(),"Confirmed reset dispatches once and failed transport reconciles");
            ui.list.askReset();Bitmap confirmation=view.borrowPhysicalFrame(null).copy(Bitmap.Config.ARGB_8888,false);
            File dir=new File(getTargetContext().getExternalFilesDir(null),"wireless-debugging-test");
            try(FileOutputStream out=new FileOutputStream(new File(dir,"reset-confirmation.png"))){confirmation.compress(Bitmap.CompressFormat.PNG,100,out);}confirmation.recycle();
        }finally{view.release();sheet.recycle();}
    }
    private static void rawTap(PodWidgetDeckWindowView view,float x,float y){view.handleRawPointer(MotionEvent.ACTION_DOWN,x,y);view.handleRawPointer(MotionEvent.ACTION_UP,x,y);view.handleRawGesture(x,y,x,y,100);}
    private void save(Context context,PodDebuggingWidget.State state,String name)throws Exception{
        PodWidgetDeckActivity.DeckState deck=PodWidgetDeckActivity.DeckState.empty();deck.debugging=state;
        byte[] png=PodWidgetDeckActivity.renderPage(context,new String[0],"",deck,WidgetPages.DEBUGGING);
        File directory=new File(getTargetContext().getExternalFilesDir(null),"wireless-debugging-test");if(!directory.isDirectory()&&!directory.mkdirs())throw new Exception("Fixture directory");
        try(FileOutputStream output=new FileOutputStream(new File(directory,name))){output.write(png);}
    }
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
