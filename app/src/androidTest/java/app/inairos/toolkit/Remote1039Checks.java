package app.inairos.toolkit;

import android.app.Instrumentation;
import android.graphics.*;
import android.os.SystemClock;
import android.view.ViewConfiguration;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

final class Remote1039Checks {
    private final Instrumentation test;
    Remote1039Checks(Instrumentation test){this.test=test;}
    private static void require(boolean yes,String why){if(!yes)throw new AssertionError(why);}

    String footer() throws Exception {
        android.content.Context context = test.getTargetContext();
        Bitmap[] frame = new Bitmap[1];
        test.runOnMainSync(() -> frame[0] = PodWidgetDeckActivity.renderPageBitmap(context, null, "",
                PodWidgetDeckActivity.DeckState.empty(), WidgetPages.REMOTE_CONTROLS));
        java.io.File out = new java.io.File(context.getExternalFilesDir(null), "remote-controls-footer.png");
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(out)) {
            require(frame[0].compress(Bitmap.CompressFormat.PNG, 100, stream), "Save round preview");
        } finally {
            frame[0].recycle();
        }
        SafeBitmapText.Export atlas = SafeBitmapText.export();
        require(atlas != null, "Export helper font");
        SafeBitmapText[] fonts = {SafeBitmapText.get(context),
                SafeBitmapText.decode(atlas.png(), atlas.codepoints(), atlas.metrics())};
        double clearance = 208;
        int minimumGap = 416;
        for (SafeBitmapText font : fonts) {
            require(font != null, "Load widget font");
            for (boolean checked : new boolean[]{false, true}) {
                Bitmap art = Bitmap.createBitmap(416, 416, Bitmap.Config.ARGB_8888);
                RemoteControlsArtwork.draw(new Canvas(art), new Paint(Paint.ANTI_ALIAS_FLAG), font, checked, 0);
                int subtitleBottom = -1;
                for (int y = 324; y < 344; y++) {
                    for (int x = 130; x < 286; x++) {
                        if (Color.alpha(art.getPixel(x, y)) != 0) subtitleBottom = y;
                    }
                }
                require(subtitleBottom != -1, "Missing TV Remote description");
                int ink = 0;
                int footerTop = 382;
                for (int y = 344; y < 382; y++) {
                    for (int x = 0; x < 416; x++) {
                        if (Color.alpha(art.getPixel(x, y)) == 0) continue;
                        ink++;
                        footerTop = Math.min(footerTop, y);
                        clearance = Math.min(clearance, 208 - Math.hypot(x + .5 - 208, y + .5 - 208));
                        require(RemoteControlsLayout.actionAt(WidgetPages.REMOTE_CONTROLS, x, y)
                                == RemoteControlsLayout.TOGGLE_AWAKE, "Painted footer outside tap area");
                    }
                }
                art.recycle();
                require(ink > 450, "Missing footer artwork");
                minimumGap = Math.min(minimumGap, footerTop - subtitleBottom - 1);
            }
        }
        require(clearance >= 16, "Footer rim clearance was " + clearance + " px");
        require(minimumGap >= 7, "Gap below TV description was " + minimumGap + " px");
        for (String query : new String[]{"Keep screen awake in Remote Controls", "Keep screen awake on Remote Controls"}) {
            require(SettingsSearch.search(query).stream().anyMatch(e -> e.page() == RemoteControlsSettingsActivity.class),
                    "Remote Controls setting missing from search for " + query);
        }
        return "checked and unchecked footer inside the touch area, minimum rim clearance "
                + Math.floor(clearance) + " px, minimum description gap " + minimumGap + " px across app and helper fonts";
    }

    void hold(){
        int[] frame=new int[LgRemotePanel.LENGTH];
        frame[0]=LgRemotePanel.NAV;
        Arrays.fill(frame,1,frame.length,LgRemotePanel.MIN_TOKEN+123);
        frame[9]=frame[10]=frame[11]=0;
        // LG has no native held Select. Android TV and Samsung exercise their contact on their paired fixture.
        frame[LgRemotePanel.SELECT_START]=frame[LgRemotePanel.SELECT_END]=0;
        LgRemotePanel.Press press=new LgRemotePanel.Press();
        int delay=ViewConfiguration.getLongPressTimeout()+300;
        AtomicInteger sent=new AtomicInteger();
        for(int[] point:new int[][]{{208,180},{122,263},{294,263},{208,346}}){
            int before=sent.get(),x=point[0],y=point[1];
            test.runOnMainSync(()->press.event(0,x,y,frame,v->sent.incrementAndGet()));
            SystemClock.sleep(delay);
            test.runOnMainSync(()->press.event(1,x,y,frame,v->{}));
            require(sent.get()==before+1,"D-pad did not move while held");
        }
        for (int[] arm : new int[][]{{208,219,2},{164,263,3},{252,263,5},{208,307,6}})
            require(LgRemotePanel.slot(frame,arm[0],arm[1])==arm[2],"Each direction remains tappable between its glyph and Select");
        for(int[] gap:new int[][]{{169,263},{247,263},{208,224},{208,302},{158,213},{258,313},{208,164}})
            require(LgRemotePanel.slot(frame,gap[0],gap[1])==0,"Direction gap must not send a key");
        require(LgRemotePanel.slot(frame,76,323)==LgRemotePanel.NAVIGATE &&
                LgRemotePanel.slot(frame,47,307)==LgRemotePanel.NAVIGATE &&
                LgRemotePanel.slot(frame,138,353)==0,"Aligned remote icon has a generous, isolated touch target");
        int before=sent.get();
        for(int cancel:new int[]{2,3,5}){
            test.runOnMainSync(()->{
                press.event(0,208,169,frame,v->sent.incrementAndGet());
                press.event(cancel,208,260,frame,v->sent.incrementAndGet());
            });
            SystemClock.sleep(delay);
            test.runOnMainSync(()->press.event(1,208,169,frame,v->sent.incrementAndGet()));
        }
        require(sent.get()==before,"canceled contact dispatched");
        for(int[] point:new int[][]{{208,260},{76,177},{340,177}}){
            test.runOnMainSync(()->press.event(0,point[0],point[1],frame,v->sent.incrementAndGet()));
            SystemClock.sleep(delay);
            require(sent.get()==before,"OK, Back or Home repeated");
            test.runOnMainSync(()->press.event(1,point[0],point[1],frame,v->sent.incrementAndGet()));
            require(sent.get()==++before,"action should fire once on release");
        }
    }

    void wallpaper() throws Exception{
        ToolkitStarfield field=new ToolkitStarfield(test.getTargetContext());
        java.lang.reflect.Method toggle;
        try{toggle=ToolkitStarfield.class.getDeclaredMethod("setSingleWindow",boolean.class);}
        catch(NoSuchMethodException missing){throw new AssertionError("four-edge wallpaper missing");}
        int w=700,h=420;
        Bitmap normal=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Bitmap single=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        Bitmap back=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try{
            field.setBounds(0,0,w,h);
            field.draw(new Canvas(normal));toggle.invoke(field,true);field.draw(new Canvas(single));
            require(Color.alpha(single.getPixel(0,h/2))<12 && Color.alpha(single.getPixel(w-1,h/2))<12,"side alpha");
            for(int y:new int[]{0,h-1}){int a=Color.alpha(single.getPixel(w/2,y));require(a==0,"vertical edge must be clear, alpha "+a);}
            for(int color:new int[]{Color.BLACK,0xffd06791}){
                back.eraseColor(color);field.draw(new Canvas(back));
                for(int x:new int[]{0,w/2,w-1})for(int y:new int[]{0,h/2,h-1}){
                    if(x==w/2 && y==h/2)continue;
                    require(back.getPixel(x,y)==color,"host background must be visible at each edge");
                }
            }
            long oldSum=0,newSum=0;
            for(int x=w/5;x<4*w/5;x+=4)for(int y=h/8;y<7*h/8;y+=4){
                int a=normal.getPixel(x,y),b=single.getPixel(x,y);
                require(Color.alpha(b)==255,"interior alpha");
                oldSum+=Color.red(a)+Color.green(a)+Color.blue(a);
                newSum+=Color.red(b)+Color.green(b)+Color.blue(b);
            }
            require(newSum>oldSum*1.06&&newSum<oldSum*1.14,"interior brightness "+(newSum/(double)oldSum));
            toggle.invoke(field,false);field.draw(new Canvas(back));require(normal.sameAs(back),"restored Multi-window pixels");
        }finally{normal.recycle();single.recycle();back.recycle();}
    }
}
