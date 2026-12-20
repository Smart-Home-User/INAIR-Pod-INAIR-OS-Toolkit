package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Debug;
import android.view.View;
import java.util.Arrays;

/** Only used by the guarded emulator renderer. Observe actual objects handed to Canvas. */
final class DrawGeometryChecks {
    private static final int DRAWS=16;
    private final StringBuilder samples;
    private final Bitmap surface=Bitmap.createBitmap(512,512,Bitmap.Config.ARGB_8888);
    private final Probe canvas=new Probe(surface);
    private final int[] pixels=new int[512*512];
    private int replacements;

    DrawGeometryChecks(StringBuilder samples){this.samples=samples;}
    private static void require(boolean valid,String what){if(!valid)throw new AssertionError(what);}
    private static final class Probe extends Canvas {
        Path clip;
        Rect source,destination;
        RectF preview;
        Bitmap last;
        int paths,bitmaps,changes;
        Probe(Bitmap surface){super(surface);}
        @Override public boolean clipPath(Path path){
            if(clip!=path)changes++;
            clip=path;
            paths++;
            return super.clipPath(path);
        }
        @Override public void drawBitmap(Bitmap bitmap,Rect src,RectF dst,Paint paint){
            require(src==null,"Preview should use the whole image");
            if(preview!=dst)changes++;
            preview=dst;
            last=bitmap;
            bitmaps++;
            super.drawBitmap(bitmap,src,dst,paint);
        }
        @Override public void drawBitmap(Bitmap bitmap,Rect src,Rect dst,Paint paint){
            if(source!=src)changes++;
            if(destination!=dst)changes++;
            source=src;
            destination=dst;
            last=bitmap;
            bitmaps++;
            super.drawBitmap(bitmap,src,dst,paint);
        }
        private Path arrow;
        boolean watchArrows;
        int arrows,inkColor;
        @Override public void drawPath(Path path,Paint paint){
            if(watchArrows&&paint.getStrokeCap()==Paint.Cap.ROUND){
                if(arrow!=path)changes++;
                arrow=path;
                inkColor=paint.getColor();
                arrows++;
            }
            super.drawPath(path,paint);
        }
        void reset(){paths=bitmaps=changes=arrows=0;}
    }
    private static long bytes(){
        return Long.parseLong(Debug.getRuntimeStat("art.gc.bytes-allocated"));
    }
    private int hash(int top,int height){
        surface.getPixels(pixels,0,512,0,top,512,height);
        return Arrays.hashCode(Arrays.copyOf(pixels,512*height));
    }
    private int frame(View view,int w,int h,boolean media){
        surface.eraseColor(0);
        view.layout(0,0,w,h);
        canvas.reset();
        int saved=canvas.getSaveCount();
        view.draw(canvas);
        require(canvas.getSaveCount()==saved&&canvas.bitmaps==1,"Balanced frame");
        if(media){
            require(canvas.paths==1&&canvas.preview.equals(new RectF(2,2,w-2,h-2)),"Preview inset");
            require(surface.getPixel(0,0)==0&&surface.getPixel(w/2,h/2)!=0,"Circular preview");
            // Omit the live status row from cross-build comparisons.
            return hash(h/4,h*2/3);
        }
        int size=Math.min(w,h),left=(w-size)/2,top=(h-size)/2;
        require(canvas.source.equals(new Rect(0,0,416,416)),"Fresh frame crop");
        require(canvas.destination.equals(new Rect(left,top,left+size,top+size)),"Centered destination");
        return hash(0,512);
    }
    private void measure(String label,View view,boolean media){
        int square=frame(view,416,416,media);
        int small=frame(view,media?293:489,293,media);
        int tall=frame(view,313,media?313:482,media);
        if(media){
            // A wide layout distinguishes the remote's min-axis radius from the other previews.
            frame(view,481,293,true);
            RectF clip=new RectF();
            canvas.clip.computeBounds(clip,true);
            float radius=view instanceof RemoteControlsLivePreview?144.5f:238.5f;
            require(clip.equals(new RectF(240.5f-radius,146.5f-radius,240.5f+radius,146.5f+radius)),"Wide clip "+label);
            view.layout(0,0,2,2);
        }
        require(frame(view,416,416,media)==square,"Resize back "+label);
        samples.append(label).append(':').append(square).append(',').append(small).append(',').append(tall);
        batches(label,view,1,media?1:0,0);
    }
    private void batches(String label,View view,int bitmaps,int clips,int arrows){
        for(int batch=-1;batch<7;batch++){
            canvas.reset();
            long startBytes=bytes(),start=Debug.threadCpuTimeNanos();
            for(int i=0;i<DRAWS;i++)view.draw(canvas);
            long cpu=Debug.threadCpuTimeNanos()-start,used=bytes()-startBytes;
            require(canvas.bitmaps==bitmaps*DRAWS&&canvas.paths==clips*DRAWS&&canvas.arrows==arrows*DRAWS,"Draw count "+label);
            if(batch>=0){
                replacements+=canvas.changes;
                samples.append('|').append(canvas.changes).append(',').append(cpu/DRAWS).append(',').append(used/DRAWS);
            }
        }
        samples.append(';');
    }
    private static PodWidgetDeckWindowView deck(Context context){
        return new PodWidgetDeckWindowView(context,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}
            public void onMediaAction(String token,int action){throw new AssertionError("Media command");}
            public void onVolume(int direction){}
            public void onWidgetAction(int action){}
            public void onHaptic(){}
            public void onPageChanged(){}
            public void onVisualChanged(){}
            public void onSketchSettingsChanged(int a,int b,int c,int d,int e,boolean f){}
        });
    }
    private void released(View view,Bitmap last){
        canvas.reset();
        surface.eraseColor(0);
        view.draw(canvas);
        require(last.isRecycled()&&canvas.bitmaps==0&&surface.getPixel(208,208)==0,"Empty released preview");
    }
    private int updated(String label,View view,int before){
        Bitmap old=canvas.last;
        int after=frame(view,416,416,true);
        require(old.isRecycled()&&old!=canvas.last&&before!=after,"Fresh artwork "+label);
        samples.append(label).append("Edit:").append(before).append(',').append(after).append(';');
        return after;
    }
    private void previews(Context context){
        RemoteControlsLivePreview remote=new RemoteControlsLivePreview(context);
        UtilitiesLivePreview utilities=new UtilitiesLivePreview(context);
        PodPagePreview qr=new PodPagePreview(context,null);
        // NavigationProbe gives this test its own preferences. Use only the public sample.
        android.content.SharedPreferences fixture=context.getSharedPreferences("inair_os_toolkit",0);
        require(AppPreferences.getQrPrimary(context).equals(QrDefaults.WEBSITE)&&!QrCard.savedContainsWifiPassword(context),"Public QR fixture");
        try{
            String[] track={"cast:Test","Synthetic track","Example player","2","895","10000","300000","test-session","fixture","manual"};
            remote.show(1,track,null);
            measure("remote",remote,true);
            int initial=frame(remote,416,416,true);
            track[5]="235000";
            remote.show(1,track,null);
            int progress=updated("remote",remote,initial);
            remote.show(0,null,null);
            int mouse=updated("mouse",remote,progress);
            remote.show(2,null,null);
            updated("tv",remote,mouse);
            require(!remote.isClickable()&&!remote.isLongClickable(),"Read-only remote");
            remote.release();
            released(remote,canvas.last);

            utilities.show(PodWidgetDeckActivity.DeckState.empty());
            measure("utilities",utilities,true);
            int launcher=frame(utilities,416,416,true);
            float na=Float.NaN;
            utilities.show(new PodWidgetDeckActivity.DeckState(0,0L,false,1,2,
                    0f,15f,10f,3,false,false,0f,false,
                    na,na,na,0,false,false,na,na,na,na,0,na,na,na));
            updated("utilities",utilities,launcher);
            utilities.release();
            released(utilities,canvas.last);

            qr.refresh();
            measure("qr",qr,true);
            int sample=frame(qr,416,416,true);
            fixture.edit().putBoolean("qr_card_deleted",true).apply();
            qr.refresh();
            updated("qr",qr,sample);
            Bitmap displayed=canvas.last;
            qr.onDetachedFromWindow();
            require(displayed.isRecycled(),"Detached QR released");
        }finally{
            remote.release();
            utilities.release();
            fixture.edit().remove("qr_card_deleted").apply();
        }
    }
    private int controlFrame(View view,int width,int height,boolean arrow){
        surface.eraseColor(0);
        view.layout(0,0,width,height);
        canvas.reset();
        int saved=canvas.getSaveCount();
        view.draw(canvas);
        require(canvas.getSaveCount()==saved,"Unbalanced control");
        if(arrow){
            require(canvas.arrows==1&&canvas.bitmaps==0,"Expected one arrow");
        }else{
            require(canvas.bitmaps==1&&canvas.source==null&&canvas.destination.equals(new Rect(0,0,416,416)),
                    "Wallpaper frame must fill the scaled Pod square");
            require(surface.getPixel(width/2,height/2)!=0&&surface.getPixel(0,0)==0,"Wallpaper centering");
        }
        return hash(0,512);
    }
    private int control(String label,View view,boolean arrow){
        int w=arrow?80:480,h=arrow?74:384;
        int first=controlFrame(view,w,h,arrow);
        int narrow=controlFrame(view,arrow?63:257,arrow?55:353,arrow);
        int wide=controlFrame(view,arrow?104:481,arrow?62:295,arrow);
        require(controlFrame(view,w,h,arrow)==first,"Resize back "+label);
        samples.append(label).append(':').append(first).append(',').append(narrow).append(',').append(wide);
        batches(label,view,arrow?0:1,0,arrow?1:0);
        return first;
    }
    private void changed(String label,int first,int second){
        require(first!=second,"Unchanged pixels "+label);
        samples.append(label).append(':').append(first).append(',').append(second).append(';');
    }
    private void wallpaper(Context context) throws Exception {
        // Only the private view is used. No photo picker or display is opened.
        Class<?> type=Class.forName(WallpaperSettingsActivity.class.getName()+"$Preview");
        var create=type.getDeclaredConstructor(WallpaperSettingsActivity.class,Context.class);
        create.setAccessible(true);
        View preview=(View)create.newInstance(new WallpaperSettingsActivity(),context);
        var setFrame=type.getDeclaredMethod("setFrame",Bitmap.class);
        var release=type.getDeclaredMethod("release");
        setFrame.setAccessible(true);
        release.setAccessible(true);
        Bitmap first=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        Bitmap next=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        first.eraseColor(0xff345690);
        next.eraseColor(0xffab4321);
        try{
            setFrame.invoke(preview,first);
            int initial=control("photo",preview,false);
            setFrame.invoke(preview,next);
            int replaced=controlFrame(preview,480,384,false);
            require(first.isRecycled()&&canvas.last==next,"Wallpaper replacement");
            changed("photoEdit",initial,replaced);
            release.invoke(preview);
            surface.eraseColor(0);
            canvas.reset();
            preview.draw(canvas);
            require(next.isRecycled()&&canvas.bitmaps==0,"Released wallpaper");
            changed("photoEmpty",replaced,hash(0,512));
        }finally{
            release.invoke(preview);
        }
    }
    private void arrows(Context context) throws Exception {
        Class<?> type=Class.forName(AndroidWidgetPicker.class.getName()+"$Glyph");
        var create=type.getDeclaredConstructor(Context.class,int.class);
        create.setAccessible(true);
        var opened=type.getDeclaredField("opened");
        opened.setAccessible(true);
        View picker=(View)create.newInstance(context,2);
        picker.setClickable(false);
        picker.setFocusable(false);
        canvas.watchArrows=true;
        int closed=control("picker",picker,true);
        opened.setBoolean(picker,true);
        changed("pickerEdit",closed,controlFrame(picker,80,74,true));
        opened.setBoolean(picker,false);
        require(controlFrame(picker,80,74,true)==closed,"Closed picker restored");
        for(int kind:new int[]{1,3}){
            View other=(View)create.newInstance(context,kind);
            other.layout(0,0,80,74);
            canvas.reset();
            other.draw(canvas);
            require(canvas.arrows==0,"Magnifier and plus are not arrows");
        }

        // Change scale while keeping dimensions fixed, as when moving between displays.
        class ScaleContext extends android.content.ContextWrapper {
            final Context fixed;
            boolean pod;
            ScaleContext(Context base){super(base);fixed=PodUi.podBitmapContext(base);}
            @Override public Context getBaseContext(){return pod?fixed:super.getBaseContext();}
        }
        ScaleContext scaled=new ScaleContext(context);
        View back=PodUi.backButton(scaled);
        int idle=control("back",back,true);
        int normal=canvas.inkColor;
        require(normal==PodUi.SECONDARY,"Back resting color");
        back.setPressed(true);
        changed("backPress",idle,controlFrame(back,80,74,true));
        require(canvas.inkColor==PodUi.BLUE,"Back pressed color");
        back.setPressed(false);
        back.setHovered(true);
        changed("backHover",idle,controlFrame(back,80,74,true));
        require(canvas.inkColor==PodUi.BLUE,"Back hover color");
        back.setHovered(false);
        back.setFocusableInTouchMode(true);
        require(back.requestFocus(),"Back focus");
        changed("backFocus",idle,controlFrame(back,80,74,true));
        require(canvas.inkColor==PodUi.BLUE,"Back focus color");
        back.clearFocus();
        back.setEnabled(false);
        changed("backEdit",idle,controlFrame(back,80,74,true));
        require(canvas.inkColor==PodUi.BORDER,"Back disabled color");
        back.setEnabled(true);
        require(controlFrame(back,80,74,true)==idle,"Back resting state restored");
        scaled.pod=true;
        changed("backScale",idle,controlFrame(back,80,74,true));
        scaled.pod=false;
        require(controlFrame(back,80,74,true)==idle,"Back scale restored");
        canvas.watchArrows=false;
    }
    void run(Context context) throws Exception {
        MediaLivePreview media=new MediaLivePreview(context);
        PodWidgetDeckWindowView deck=deck(context);
        try{
            String[] data={"cast:Test","Synthetic track","Example player","2","895","10000","300000","test-session","fixture","manual"};
            media.show(data);
            measure("media",media,true);
            Bitmap old=canvas.last;
            int start=frame(media,416,416,true);
            int generation=old.getGenerationId();
            data[5]="235000";
            media.show(data);
            int end=frame(media,416,416,true);
            require(start!=end&&canvas.last==old&&!old.isRecycled()
                    &&old.getGenerationId()!=generation,"Progress redraws the same live preview");
            samples.append("progress:").append(start).append(',').append(end).append(';');
            media.release();
            canvas.reset();
            surface.eraseColor(0);
            media.draw(canvas);
            require(canvas.bitmaps==0&&canvas.last.isRecycled()&&surface.getPixel(208,208)==0,"Released preview is empty");
            media.show(null);
            frame(media,416,416,true);
            require(canvas.last!=old&&!canvas.last.isRecycled(),"New preview after release");

            deck.setEnabledPages(WidgetPages.defaultOrder());
            java.lang.reflect.Field child=deck.getClass().getDeclaredField("podSettingsChildPage");
            child.setAccessible(true);
            int[] pages={WidgetPages.POD_SETTINGS,WidgetPages.WIDGET_SETUP,WidgetPages.WALLPAPER,
                    WidgetPages.CONTROLS,WidgetPages.SHORTCUTS};
            String[] names={"settings","setup","wallpaper","controls","shortcuts"};
            for(int i=0;i<pages.length;i++){
                int page=pages[i],parent=WidgetPages.deckPage(page);
                require(deck.showPage(parent),"Deck parent page");
                if(page!=parent)child.setInt(deck,page);
                require(deck.getPage()==page,"Deck page");
                Bitmap base=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                base.eraseColor(0xff305175+page);
                deck.setPageImage(base);
                measure(names[i],deck,false);
                int before=frame(deck,416,416,false);
                Bitmap replacement=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
                replacement.eraseColor(0xff872120+page);
                deck.setPageImage(replacement);
                int after=frame(deck,416,416,false);
                require(base.isRecycled()&&after!=before,"New artwork visible "+names[i]);
                samples.append(names[i]).append("Edit:").append(before).append(',').append(after).append(';');
            }
            previews(context);
            wallpaper(context);
            arrows(context);
            require(replacements==0,"repeated draw geometry "+replacements);
        }finally{
            media.release();
            deck.release();
            surface.recycle();
        }
    }
}
