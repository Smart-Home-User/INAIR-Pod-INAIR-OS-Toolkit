package app.inairos.toolkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;

/**
Emulator-only, run from PodTitleInstrumentation (the test manifest is at Android's 100-entry limit):
 * the helper's font image reproduces the app's system font (shapes, advances and
 * baseline), invalid images are refused, and an installed image replaces the bundled fallback.
 * When the Pod's own font files are present in /data/local/tmp/pod-fonts, also renders previews in them.
 */
final class PodTextAtlasChecks {
    private static final String[] SAMPLES = {
        "Widget Navigation", "Tap to open · Hold for options", "Couldn’t save screenshot",
        "Wireless debugging", "Timer & Stopwatch", "1 / 10", "100%", "Pod Media Volume",
        "Hold both volume buttons", "Loading controls…", "QR Card", "Widget page hidden"};

    /** Returns a note for the result line; throws on failure. */
    static String verify(Context app)throws Exception{
        Context helper=new ContextWrapper(app){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){
                android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());
                info.uid=android.os.Process.myUid()==0?2000:0;return info;
            }
        };
        SafeBitmapText.Export export=SafeBitmapText.export();
        check(export!=null,"App process renders the font image");
        check(export.png().length>0&&export.png().length<1_500_000,"Image fits one Binder transaction ("+export.png().length+" bytes)");
        int[] cps=export.codepoints();
        for(int cp=32;cp<=126;cp++)check(Arrays.binarySearch(cps,cp)>=0,"ASCII "+cp+" included");
        check(Arrays.binarySearch(cps,'’')>=0&&Arrays.binarySearch(cps,'…')>=0&&Arrays.binarySearch(cps,'·')>=0,"Typographic marks the Pod uses are included");

        SafeBitmapText atlas=SafeBitmapText.decode(export.png(),cps,export.metrics());
        check(atlas!=null,"Helper accepts the app's image");
        SafeBitmapText system=SafeBitmapText.get(app);
        compare(system,atlas);

        // Anything inconsistent is refused, keeping whatever font is already in use.
        check(SafeBitmapText.decode(null,cps,export.metrics())==null,"Missing image refused");
        check(SafeBitmapText.decode(export.png(),cps,Arrays.copyOf(export.metrics(),export.metrics().length-1))==null,"Short metrics refused");
        int[] unsorted=cps.clone();int swap=unsorted[3];unsorted[3]=unsorted[4];unsorted[4]=swap;
        check(SafeBitmapText.decode(export.png(),unsorted,export.metrics())==null,"Unsorted characters refused");
        float[] badVersion=export.metrics().clone();badVersion[0]=99;
        check(SafeBitmapText.decode(export.png(),cps,badVersion)==null,"Unknown format refused");
        float[] notFinite=export.metrics().clone();notFinite[notFinite.length-3]=Float.NaN;
        check(SafeBitmapText.decode(export.png(),cps,notFinite)==null,"Non-finite metric refused");
        float[] oversized=export.metrics().clone();oversized[2]=9999;
        check(SafeBitmapText.decode(export.png(),cps,oversized)==null,"Oversized cell refused");
        Bitmap tiny=Bitmap.createBitmap(10,10,Bitmap.Config.ARGB_8888);java.io.ByteArrayOutputStream small=new java.io.ByteArrayOutputStream();
        tiny.compress(Bitmap.CompressFormat.PNG,100,small);tiny.recycle();
        check(SafeBitmapText.decode(small.toByteArray(),cps,export.metrics())==null,"Image of the wrong size refused");
        check(SafeBitmapText.decode(new byte[]{1,2,3,4},cps,export.metrics())==null,"Undecodable image refused");
        check(SafeBitmapText.decode(new byte[2_000_000],cps,export.metrics())==null,"Oversized transfer refused");

        // The helper path uses the installed image; the app path keeps Android's own text.
        SafeBitmapText.install(atlas);
        check(SafeBitmapText.installedSystemFont()&&SafeBitmapText.get(helper)==atlas,"Installed image replaces the bundled fallback");
        check(SafeBitmapText.get(app)==system,"App process keeps the system font");
        Bitmap probe=Bitmap.createBitmap(200,60,Bitmap.Config.ARGB_8888);
        NoTextCanvas canvas=new NoTextCanvas(probe);
        atlas.draw(canvas,new Paint(),"Widget Navigation ✓ 😀",10,40,16,Color.WHITE,Paint.Align.LEFT,true);
        probe.recycle();

        String note="";
        File regular=new File("/data/local/tmp/pod-fonts/MiSans-Regular.ttf"),bold=new File("/data/local/tmp/pod-fonts/MiSans-Semibold.ttf");
        if(regular.canRead()&&bold.canRead()){
            PodFonts.useForPreview(Typeface.createFromFile(regular),Typeface.createFromFile(bold));
            try{
                SafeBitmapText.Export pod=SafeBitmapText.export();
                SafeBitmapText podAtlas=SafeBitmapText.decode(pod.png(),pod.codepoints(),pod.metrics());
                check(podAtlas!=null,"Pod font image accepted");
                compare(SafeBitmapText.get(app),podAtlas);
                SafeBitmapText.install(podAtlas);
                previews(app,helper,"pod-font");
                note=" (also with the Pod's own font)";
            }finally{PodFonts.useForPreview(null,null);}
        }
        SafeBitmapText.install(SafeBitmapText.decode(SafeBitmapText.export().png(),SafeBitmapText.export().codepoints(),SafeBitmapText.export().metrics()));
        previews(app,helper,"emulator-font");
        return note;
    }

    /** Widths within 3% and rendered ink within 1.5 px: the same font, not a lookalike. */
    private static void compare(SafeBitmapText system,SafeBitmapText atlas){
        for(String sample:SAMPLES)for(boolean strong:new boolean[]{false,true})for(float size:new float[]{11f,14f,16f,24f}){
            float a=system.width(sample,size,strong),b=atlas.width(sample,size,strong);
            check(Math.abs(a-b)<=Math.max(1.5f,a*.03f),"Width of '"+sample+"' at "+size+(strong?" bold":"")+": system "+a+" vs image "+b);
            Rect x=ink(system,sample,size,strong),y=ink(atlas,sample,size,strong);
            check(Math.abs(x.left-y.left)<=2&&Math.abs(x.right-y.right)<=Math.max(2,a*.03f)
                    &&Math.abs(x.top-y.top)<=2&&Math.abs(x.bottom-y.bottom)<=2,
                    "Ink of '"+sample+"' at "+size+(strong?" bold":"")+": system "+x+" vs image "+y);
        }
    }

    private static Rect ink(SafeBitmapText text,String value,float size,boolean strong){
        Bitmap bitmap=Bitmap.createBitmap(640,80,Bitmap.Config.ARGB_8888);
        text.draw(new Canvas(bitmap),new Paint(Paint.ANTI_ALIAS_FLAG),value,20,50,size,Color.WHITE,Paint.Align.LEFT,strong);
        int left=bitmap.getWidth(),top=bitmap.getHeight(),right=-1,bottom=-1;
        for(int y=0;y<bitmap.getHeight();y++)for(int x=0;x<bitmap.getWidth();x++){
            if(Color.alpha(bitmap.getPixel(x,y))<96)continue;
            left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
        }
        bitmap.recycle();
        return new Rect(left,top,right,bottom);
    }

    /** App-drawn Pod pages beside the helper-drawn navigation list, for a visual check. */
    private static void previews(Context app,Context helper,String name)throws Exception{
        File dir=new File(app.getExternalFilesDir(null),"pod-text-atlas");check(dir.isDirectory()||dir.mkdirs(),"Preview directory");
        int[][] pages={{0,0},{WidgetPages.SHORTCUTS,0},{WidgetPages.DEBUGGING,0},{3,0},{2,0},{WidgetPages.CONTROLS,0}};
        Bitmap grid=Bitmap.createBitmap(416*3,416*4,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(grid);canvas.drawColor(Color.DKGRAY);
        int slot=0;
        for(Context context:new Context[]{app,helper})for(int[] page:pages){
            if(context==helper&&page[0]!=WidgetPages.SHORTCUTS&&page[0]!=WidgetPages.CONTROLS&&page[0]!=WidgetPages.DEBUGGING)continue;
            PodWidgetDeckActivity.DeckState state=new PodWidgetDeckActivity.DeckState(0,0,false,1,page[1],
                    Float.NaN,Float.NaN,Float.NaN,3,false,false,0,false,Float.NaN,Float.NaN,Float.NaN,0,true,false,
                    Float.NaN,Float.NaN,Float.NaN,Float.NaN,3,Float.NaN,Float.NaN,Float.NaN);
            Bitmap shot=PodWidgetDeckActivity.renderPageBitmap(context,new String[0],"",state,page[0]);
            canvas.drawBitmap(shot,(slot%3)*416,(slot/3)*416,null);shot.recycle();slot++;
        }
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){check(grid.compress(Bitmap.CompressFormat.PNG,100,out),"Preview export");}
        grid.recycle();
    }

    /** The helper's draw path must never fall through to native text. */
    private static final class NoTextCanvas extends Canvas {
        NoTextCanvas(Bitmap bitmap){super(bitmap);}
        @Override public void drawText(String text,float x,float y,Paint paint){throw new AssertionError("Native text in helper path");}
        @Override public void drawText(String text,int start,int end,float x,float y,Paint paint){throw new AssertionError("Native text in helper path");}
        @Override public void drawText(char[] text,int index,int count,float x,float y,Paint paint){throw new AssertionError("Native text in helper path");}
        @Override public void drawText(CharSequence text,int start,int end,float x,float y,Paint paint){throw new AssertionError("Native text in helper path");}
    }

    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
