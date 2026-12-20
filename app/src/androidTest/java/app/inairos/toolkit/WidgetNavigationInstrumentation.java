package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Isolated footer fixtures. No activities, personal settings, widgets or drawing are loaded. */
public final class WidgetNavigationInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        AtomicReference<Throwable> failure=new AtomicReference<>();
        runOnMainSync(()->{
            try{verify();}catch(Throwable error){failure.set(error);}
        });
        Bundle result=new Bundle();
        result.putString("result",failure.get()==null
                ?"PASS: single-widget footer hidden, multi-widget footer restored, all-page rendering, app/raw touch ownership, saved order, swipe/volume navigation and modal protection"
                :"FAIL: "+failure.get());
        finish(failure.get()==null?-1:0,result);
    }
    private void verify()throws Exception{
        String qemu=(String)Class.forName("android.os.SystemProperties")
                .getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),
                "Navigation instrumentation requires an isolated emulator");
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){
                return getBaseContext().getSharedPreferences("navigation_fixture",mode);
            }
        };
        fixture.getSharedPreferences("",0).edit().clear().commit();
        int[] order=WidgetPages.defaultVisible();
        configure(fixture,order);
        int[] changes={0};ArrayList<Integer> actions=new ArrayList<>();
        PodWidgetDeckWindowView physical=new PodWidgetDeckWindowView(fixture,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
            public void onWidgetAction(int a){actions.add(a);}public void onHaptic(){}
            public void onPageChanged(){changes[0]++;}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int b,int e,int c,int bg,int m,boolean eraser){}
        });
        PodWidgetDeckActivity.PodDeckView regular=new PodWidgetDeckActivity.PodDeckView(fixture,
                new PodWidgetDeckActivity.PodDeckView.Host(){
                    public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int d){}
                    public String privilegeStatus(){return "";}public String controllerStatus(){return "Native monitor";}
                    public PodWifiStatus.Snapshot wifiStatus(){return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1);}
                    public int volumePercent(){return 50;}
                });
        physical.layout(0,0,416,416);physical.setShakeClearEnabled(false);physical.setEnabledPages(order);
        regular.layout(0,0,416,416);
        boolean oldPicker=RemoteCastNotificationService.pickerOpen;
        AndroidWidgetStore store=AndroidWidgetStore.get(fixture);int oldEdit=store.editMode;
        RemoteCastNotificationService.pickerOpen=false;store.editMode=0;
        try{
            verifyFooterVisibility(fixture);
            for(int index=0;index<order.length;index++){
                int page=order[index],next=order[(index+1)%order.length],previous=order[(index+order.length-1)%order.length];
                physical.showPage(page);int before=changes[0];rawTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);
                check(physical.getPage()==next&&changes[0]==before+1,"Raw next moves exactly once from page "+page);
                physical.showPage(page);rawTap(physical,SketchNavigation.LEFT_X,SketchNavigation.Y);
                check(physical.getPage()==previous,"Raw previous from page "+page);
                physical.showPage(page);before=changes[0];rawTap(physical,208,SketchNavigation.Y);
                check(physical.getPage()==page&&changes[0]==before,"Raw count is read-only on page "+page);
                raw(physical,MotionEvent.ACTION_DOWN,SketchNavigation.LEFT_X,SketchNavigation.Y);
                raw(physical,MotionEvent.ACTION_MOVE,208,208);
                raw(physical,MotionEvent.ACTION_MOVE,SketchNavigation.LEFT_X,SketchNavigation.Y);
                raw(physical,MotionEvent.ACTION_UP,SketchNavigation.LEFT_X,SketchNavigation.Y);
                physical.handleRawGesture(SketchNavigation.LEFT_X,SketchNavigation.Y,SketchNavigation.LEFT_X,SketchNavigation.Y,450);
                check(physical.getPage()==page&&changes[0]==before,"Raw cancelled drag on page "+page);
                // Touch-window input must work independently of the raw callbacks.
                physical.showPage(page);touchTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);
                check(physical.getPage()==next,"Window touch next on page "+page);
                regular.setPage(page);touchTap(regular,SketchNavigation.RIGHT_X,SketchNavigation.Y);
                check(page(regular)==next,"App next follows enabled order on page "+page);
                regular.setPage(page);touchTap(regular,SketchNavigation.LEFT_X,SketchNavigation.Y);
                check(page(regular)==previous,"App previous on page "+page);
                regular.setPage(page);touchTap(regular,208,SketchNavigation.Y);
                check(page(regular)==page,"App count is read-only on page "+page);
                event(regular,MotionEvent.ACTION_DOWN,SketchNavigation.LEFT_X,SketchNavigation.Y);
                event(regular,MotionEvent.ACTION_MOVE,208,208);
                event(regular,MotionEvent.ACTION_MOVE,SketchNavigation.LEFT_X,SketchNavigation.Y);
                event(regular,MotionEvent.ACTION_UP,SketchNavigation.LEFT_X,SketchNavigation.Y);
                check(page(regular)==page,"App cancelled drag on page "+page);
            }
            for(int[] size:new int[][]{{416,416},{832,832},{640,416},{416,640}}){
                physical.layout(0,0,size[0],size[1]);regular.layout(0,0,size[0],size[1]);
                physical.showPage(5);int before=changes[0];
                touchSwipe(physical,280,400,140,400);physical.handleRawGesture(280,400,140,400,160);
                check(physical.getPage()==6&&changes[0]==before+1,"Scaled window footer swipe dispatches once");
                regular.setPage(5);touchSwipe(regular,280,400,140,400);
                check(page(regular)==6,"Scaled app footer swipe left follows saved order");
                regular.setPage(5);touchSwipe(regular,140,400,280,400);
                check(page(regular)==4,"Scaled app footer swipe right reaches QR");
                regular.setPage(5);touchSwipe(regular,208,400,238,400);
                check(page(regular)==5,"Short counter movement never becomes a chevron tap");
            }
            physical.layout(0,0,416,416);regular.layout(0,0,416,416);
            for(int page:order){
                if(page==5)continue;
                physical.showPage(page);int before=changes[0];touchSwipe(physical,280,400,140,400);
                check(physical.getPage()==page&&changes[0]==before,"Other window footer remains tap-only");
                regular.setPage(page);touchSwipe(regular,280,400,140,400);
                check(page(regular)==page,"Other app footer remains tap-only");
            }
            regular.setPage(5);event(regular,MotionEvent.ACTION_DOWN,280,400);
            event(regular,MotionEvent.ACTION_MOVE,208,208);event(regular,MotionEvent.ACTION_MOVE,140,400);
            event(regular,MotionEvent.ACTION_UP,140,400);
            check(page(regular)==5,"App footer-to-canvas contact stays cancelled");
            regular.setPage(5);event(regular,MotionEvent.ACTION_DOWN,280,400);
            event(regular,MotionEvent.ACTION_POINTER_DOWN,208,400);
            event(regular,MotionEvent.ACTION_UP,140,400);
            check(page(regular)==5,"App second finger cancels footer swipe");
            saveGrid(regular,order,"widget-navigation"+BuildConfig.VERSION_CODE+".png");
            // Leave utility detail cleanly instead of carrying its sensor page into another widget.
            physical.showPage(3);physical.setToolModes(0,2);actions.clear();rawTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            int afterUtilities=-1;for(int i=0;i+1<order.length;i++)if(order[i]==3)afterUtilities=order[i+1];
            check(physical.getPage()==afterUtilities&&actions.contains(PodWidgetDeckWindowView.ACTION_SENSOR_BACK),"Utility detail cleanup");
            physical.setEnabledPages(new int[]{6,0,4});physical.showPage(0);rawTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            check(physical.getPage()==4,"Raw reorder omits hidden widgets");
            configure(fixture,new int[]{6,0,4});regular.setPage(0);touchTap(regular,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            check(page(regular)==4,"App reorder omits hidden widgets");
            regular.setPage(0);event(regular,MotionEvent.ACTION_DOWN,300,200);event(regular,MotionEvent.ACTION_UP,100,200);
            check(page(regular)==4,"Existing horizontal swipe follows the same saved order");
            physical.showPage(0);physical.cyclePage(-1);check(physical.getPage()==6,"Volume navigation preserved");
            for(int only:order){
                if(only==WidgetPages.SHORTCUTS)continue; // The launcher cannot be the sole usable widget.
                physical.setEnabledPages(new int[]{only});physical.showPage(only);int before=changes[0];
                rawTap(physical,SketchNavigation.LEFT_X,SketchNavigation.Y);rawTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);
                check(physical.getPage()==only&&changes[0]==before,"Only raw page has no destination");
                configure(fixture,new int[]{only});regular.setPage(only);
                touchTap(regular,SketchNavigation.LEFT_X,SketchNavigation.Y);touchTap(regular,SketchNavigation.RIGHT_X,SketchNavigation.Y);
                check(page(regular)==only,"Only app page has no destination");
                Bitmap image=render(regular);
                try{
                    for(int y=393;y<=407;y++)for(int x=168;x<=248;x++){
                        check(!near(image.getPixel(x,y),PodUi.SECONDARY),
                                "Single widget has no chevrons or page counter on page "+only);
                    }
                }finally{image.recycle();}
                if(only==5){
                    Bitmap sketch=physical.renderSketchpadFrame();
                    for(int y=393;y<=407;y++)for(int x=168;x<=248;x++){
                        check(sketch.getPixel(x,y)==Color.rgb(6,9,13),
                                "Physical sketch single-widget footer stays empty");
                    }
                }
            }
            configure(fixture,order);physical.setEnabledPages(order);
            regular.setPage(5);Bitmap restored=render(regular);
            try{
                check(near(restored.getPixel((int)(SketchNavigation.LEFT_X-SketchNavigation.CHEVRON_HALF_WIDTH),(int)SketchNavigation.Y),PodUi.SECONDARY),
                        "Navigation returns automatically after another widget is enabled");
            }finally{restored.recycle();}
            physical.showPage(5);
            check(near(physical.renderSketchpadFrame().getPixel((int)(SketchNavigation.LEFT_X-SketchNavigation.CHEVRON_HALF_WIDTH),(int)SketchNavigation.Y),PodUi.SECONDARY),
                    "Physical sketch navigation also returns automatically");
            check(physical.showPage(1)&&physical.getPage()==WidgetPages.REMOTE_CONTROLS,"Media belongs to Remote Controls");
            physical.openRemotePage(RemoteControlsLayout.MEDIA_PAGE);
            check(physical.getPage()==RemoteControlsLayout.MEDIA_PAGE,"Physical Media child opened");
            set(physical,"mediaPickerOpen",true);int before=changes[0];
            rawTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            check(physical.getPage()==1&&changes[0]==before,"Media picker protects deck footer");
            regular.setPage(1);
            check(page(regular)==WidgetPages.REMOTE_CONTROLS,"App enters Remote Controls group");
            touchTap(regular,RemoteControlsLayout.MEDIA_ICON_CX,RemoteControlsLayout.ICON_CY);
            check(page(regular)==RemoteControlsLayout.MEDIA_PAGE,"App Media card opened");
            RemoteCastNotificationService.pickerOpen=true;
            touchTap(regular,SketchNavigation.RIGHT_X,SketchNavigation.Y);check(page(regular)==1,"App media picker protection");
            RemoteCastNotificationService.pickerOpen=false;
            physical.showPage(6);set(physical,"androidEditMode",2);before=changes[0];
            rawTap(physical,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            check(physical.getPage()==6&&changes[0]==before,"Remove confirmation protects deck footer");
            store.editMode=2;regular.setPage(6);touchTap(regular,SketchNavigation.RIGHT_X,SketchNavigation.Y);
            check(page(regular)==6,"App remove confirmation protection");
        }finally{
            RemoteCastNotificationService.pickerOpen=oldPicker;store.editMode=oldEdit;physical.release();
            fixture.getSharedPreferences("",0).edit().clear().commit();
        }
    }
    private static void verifyFooterVisibility(Context context){
        Bitmap ink=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(ink);android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        try{
            for(int count:new int[]{0,1}){
                ink.eraseColor(Color.TRANSPARENT);
                WidgetNavigationGlyphs.drawDeckFooter(context,canvas,paint,0,count);
                for(int y=0;y<416;y++)for(int x=0;x<416;x++){
                    check(Color.alpha(ink.getPixel(x,y))==0,"No footer artwork with fewer than two widgets");
                }
            }
            WidgetNavigationGlyphs.drawDeckFooter(context,canvas,paint,0,2);
            check(Color.alpha(ink.getPixel((int)(SketchNavigation.LEFT_X-SketchNavigation.CHEVRON_HALF_WIDTH),(int)SketchNavigation.Y))>0,
                    "Previous chevron appears with two widgets");
            check(Color.alpha(ink.getPixel((int)(SketchNavigation.RIGHT_X+SketchNavigation.CHEVRON_HALF_WIDTH),(int)SketchNavigation.Y))>0,
                    "Next chevron appears with two widgets");
            int counterPixels=0;
            for(int y=393;y<=407;y++)for(int x=190;x<=226;x++){
                if(Color.alpha(ink.getPixel(x,y))>0)counterPixels++;
            }
            check(counterPixels>0,"Page counter appears with two widgets");
            for(int count=2;count<=WidgetPages.COUNT;count++)for(int position=0;position<count;position++){
                ink.eraseColor(Color.TRANSPARENT);
                WidgetNavigationGlyphs.drawDeckFooter(context,canvas,paint,position,count);
                for(int y=387;y<416;y++)for(int x=140;x<276;x++){
                    if(Color.alpha(ink.getPixel(x,y))>0)check(Math.hypot(x-208,y-208)<204,
                            "Smooth footer glyphs retain a safe inset from the circular edge");
                }
            }
        }finally{ink.recycle();}
    }
    private static void configure(Context context,int[] enabled){
        ArrayList<AppPreferences.WidgetPage> order=new ArrayList<>();
        for(int page:enabled)order.add(AppPreferences.WidgetPage.fromId(page));
        AppPreferences.setWidgetPageOrder(context,order);
        for(AppPreferences.WidgetPage page:AppPreferences.WidgetPage.values())AppPreferences.setWidgetPageEnabled(context,page,true);
        for(AppPreferences.WidgetPage page:AppPreferences.WidgetPage.values())if(SketchNavigation.positionOf(enabled,page.id)<0)
            AppPreferences.setWidgetPageEnabled(context,page,false);
        check(Arrays.equals(enabled,AppPreferences.getEnabledWidgetPageIds(context)),"Fixture enabled order");
    }
    private void saveGrid(PodWidgetDeckActivity.PodDeckView view,int[] pages,String name)throws Exception{
        Bitmap grid=Bitmap.createBitmap(416*4,416*((pages.length+3)/4),Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(grid);canvas.drawColor(Color.BLACK);
        try{
            for(int index=0;index<pages.length;index++){
                view.setPage(pages[index]);Bitmap frame=render(view);
                check(near(frame.getPixel((int)(SketchNavigation.LEFT_X-SketchNavigation.CHEVRON_HALF_WIDTH),(int)SketchNavigation.Y),PodUi.SECONDARY),"Enabled arrow is light gray");
                canvas.drawBitmap(frame,(index%4)*416f,(index/4)*416f,null);frame.recycle();
            }
            try(FileOutputStream output=new FileOutputStream(new File(getTargetContext().getExternalCacheDir(),name))){
                check(grid.compress(Bitmap.CompressFormat.PNG,100,output),"Render grid export");
            }
        }finally{grid.recycle();}
    }
    private static Bitmap render(PodWidgetDeckActivity.PodDeckView view){
        Bitmap frame=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);view.draw(new Canvas(frame));return frame;
    }
    private static boolean near(int color,int expected){return Math.abs(Color.red(color)-Color.red(expected))<12
            &&Math.abs(Color.green(color)-Color.green(expected))<12&&Math.abs(Color.blue(color)-Color.blue(expected))<12;}
    private static int page(Object target)throws Exception{Field field=target.getClass().getDeclaredField("page");field.setAccessible(true);return field.getInt(target);}
    private static void set(Object target,String name,Object value)throws Exception{Field field=target.getClass().getDeclaredField(name);field.setAccessible(true);field.set(target,value);}
    private static void event(android.view.View view,int action,float x,float y){
        long now=android.os.SystemClock.uptimeMillis();MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
        try{view.onTouchEvent(event);}finally{event.recycle();}
    }
    private static void touchTap(android.view.View view,float x,float y){event(view,MotionEvent.ACTION_DOWN,x,y);event(view,MotionEvent.ACTION_UP,x,y);}
    private static void touchSwipe(android.view.View view,float sx,float sy,float ex,float ey){
        float size=Math.min(view.getWidth(),view.getHeight()),scale=size/416f;
        float ox=(view.getWidth()-size)/2f,oy=(view.getHeight()-size)/2f;
        event(view,MotionEvent.ACTION_DOWN,ox+sx*scale,oy+sy*scale);
        event(view,MotionEvent.ACTION_MOVE,ox+(sx+ex)*.5f*scale,oy+(sy+ey)*.5f*scale);
        event(view,MotionEvent.ACTION_UP,ox+ex*scale,oy+ey*scale);
    }
    private static void raw(PodWidgetDeckWindowView view,int action,float x,float y){view.handleRawPointer(action,x,y);}
    private static void rawTap(PodWidgetDeckWindowView view,float x,float y){raw(view,MotionEvent.ACTION_DOWN,x,y);raw(view,MotionEvent.ACTION_UP,x,y);view.handleRawGesture(x,y,x,y,80);}
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
