package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Synthetic emulator evidence for the shared Pod artwork, masks, buffer bounds and real MP4 export. */
final class CameraPodStyleChecks {
    static String verify(Context app,File dir) throws Exception {
        photo(app,dir); buffers(app); preview(app,dir); video(app,dir);
        return "; camera style dropdown/natural descriptions, opaque round mask and foreground border; Pod-framed PNG and moving MP4, crop/bezel alignment and padded/interleaved YUV bounds";
    }
    private static void photo(Context app,File dir) throws Exception {
        int saved=CameraStyle.get(app);
        try { CameraStyle.set(app,CameraStyle.POD);check(CameraStyle.get(app)==CameraStyle.POD,"Pod style persists"); }
        finally {CameraStyle.set(app,saved);}
        Bitmap source=Bitmap.createBitmap(640,480,Bitmap.Config.ARGB_8888);
        source.eraseColor(Color.RED);
        Bitmap framed=CameraPodFrame.photo(app,source,new int[]{80,40,320,240});
        try {
            check(framed.getWidth()==536&&framed.getHeight()==1282,"Same screenshot artwork canvas");
            check(Color.alpha(framed.getPixel(0,0))==0,"Transparent outside Pod photo");
            check(framed.getPixel(Math.round(PodScreenshotFrame.SCREEN_X), Math.round(PodScreenshotFrame.SCREEN_Y))==Color.RED,"Camera is in the screen center");
            check(Color.red(framed.getPixel(Math.round(PodScreenshotFrame.SCREEN_X+199),Math.round(PodScreenshotFrame.SCREEN_Y)))<90,"Screenshot edge is retained");
            save(framed,dir,"camera-pod-photo-691.png");
            java.io.ByteArrayOutputStream png=new java.io.ByteArrayOutputStream();framed.compress(Bitmap.CompressFormat.PNG,100,png);
            Uri uri=WidgetScreenshotStore.saveCameraPhoto(app,png.toByteArray());
            try(android.database.Cursor row=app.getContentResolver().query(uri,new String[]{android.provider.MediaStore.Images.Media.MIME_TYPE},null,null,null)) {
                check(row!=null&&row.moveToFirst()&&"image/png".equals(row.getString(0)),"Pod camera photo is stored as PNG");
            } finally {app.getContentResolver().delete(uri,null,null);}
        } finally {source.recycle();framed.recycle();}
    }
    private static void buffers(Context app) {
        for(int pixel:new int[]{1,2}) {
            int[] releases={0},calls={0};
            CameraRecorder.Frames source=new CameraRecorder.Frames(){
                public int copy(int last,int timeout,ByteBuffer y,int yr,ByteBuffer u,ByteBuffer v,int ur,int up){
                    calls[0]++;for(int i=0;i<y.capacity();i++)y.put(i,(byte)200);
                    for(int i=0;i<u.capacity();i++){u.put(i,(byte)112);v.put(i,(byte)144);}return calls[0];
                }
                public void release(){releases[0]++;}
            };
            CameraPodVideoFrames frames=new CameraPodVideoFrames(app,source,pixel==1?CameraPodFrame.SCREEN_SIDE:32);
            int w=CameraPodFrame.VIDEO_WIDTH,h=CameraPodFrame.VIDEO_HEIGHT,yr=w+13,ur=(w/2)*pixel+17;
            int yn=(h-1)*yr+w,un=(h/2-1)*ur+(w/2-1)*pixel+1;
            ByteBuffer y=guard(yn),u=guard(un),v=guard(un);
            try {
                check(frames.copy(0,100,y,yr,u,v,ur,pixel)==1,"Framed copy supports padded planes and chroma pixel "+pixel);
                int cx=Math.round(CameraPodFrame.VIDEO_LEFT+PodScreenshotFrame.SCREEN_X),cy=Math.round(CameraPodFrame.VIDEO_TOP+PodScreenshotFrame.SCREEN_Y);
                check((y.get(11+cy*yr+cx)&255)==200,"Moving luma only fills the Pod screen");
                check((u.get(11+(cy/2)*ur+(cx/2)*pixel)&255)==112&&(v.get(11+(cy/2)*ur+(cx/2)*pixel)&255)==144,"Moving chroma follows the screen");
                check((y.get(11)&255)==16&&(u.get(11)&255)==128&&(v.get(11)&255)==128,"Video background is black");
                check((y.get(11+(cy+180)*yr+cx+180)&255)!=200,"Camera square corners never overwrite the Pod body");
                check(y.position()==11&&u.position()==11&&v.position()==11,"Caller buffer positions preserved");
                ByteBuffer all=y.duplicate();all.clear();
                check(y.get(0)==90&&all.get(y.limit())==90&&y.get(11+w)==90,"Prefix/suffix/row padding untouched");
                ByteBuffer small=ByteBuffer.allocate(4);
                check(frames.copy(1,100,small,yr,u,v,ur,pixel)==-2&&calls[0]==1,"Short buffers refused before reading camera");
                check(frames.copy(1,100,y.asReadOnlyBuffer(),yr,u,v,ur,pixel)==-2,"Read-only output refused");
                if(pixel==2) {
                    ByteBuffer joined=ByteBuffer.allocateDirect(un+1);
                    ByteBuffer uAlias=joined.duplicate();uAlias.limit(un);
                    ByteBuffer vAlias=joined.duplicate();vAlias.position(1);vAlias=vAlias.slice();
                    check(frames.copy(1,100,y,yr,uAlias,vAlias,ur,2)==2,"Actual aliased semi-planar chroma is supported");
                    int at=(cy/2)*ur+(cx/2)*2;
                    check((uAlias.get(at)&255)==112&&(vAlias.get(at)&255)==144,"Interleaved U/V samples do not overwrite each other");
                }
            } finally {frames.release();frames.release();}
            check(releases[0]==1&&frames.copy(0,1,y,yr,u,v,ur,pixel)==-1,"Upstream released exactly once");
        }
    }
    private static ByteBuffer guard(int size) {
        ByteBuffer b=ByteBuffer.allocateDirect(size+24);for(int i=0;i<b.capacity();i++)b.put(i,(byte)90);
        b.position(11);b.limit(11+size);return b;
    }
    private static void preview(Context app,File dir) throws Exception {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            var render = new java.util.concurrent.FutureTask<Void>(() -> { preview(app,dir); return null; });
            new android.os.Handler(android.os.Looper.getMainLooper()).post(render);
            render.get(45,java.util.concurrent.TimeUnit.SECONDS);
            return;
        }
        Context themed=new android.view.ContextThemeWrapper(app,R.style.Theme_INAIROSToolkit);
        CameraSetupPreview preview=new CameraSetupPreview(themed);
        preview.live.state().mode=PodCameraWidget.LIVE;
        field(preview.live,"frameWidth",640);field(preview.live,"frameHeight",480);
        int[] shown={CameraStyle.FULL};
        View color=new View(themed){@Override protected void onDraw(Canvas c){
            c.drawColor(Color.BLACK);android.graphics.Paint p=new android.graphics.Paint();p.setColor(Color.RED);
            RectF picture=shown[0]==CameraStyle.POD?CameraPodFrame.screenBounds(getWidth(),getHeight())
                    :CameraSetupPreview.picture(640,480,getWidth(),getHeight());c.drawRect(picture,p);
        }};
        preview.addView(color,1,new android.widget.FrameLayout.LayoutParams(-1,-1));
        preview.refresh();
        int spec=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);
        for(int style=0;style<=2;style++) {
            shown[0]=style;preview.setStyle(style);preview.measure(spec,spec);preview.layout(0,0,416,416);
            Bitmap b=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);preview.draw(new Canvas(b));
            try {
                check(b.getPixel(0,208)!=Color.RED,"Foreground border stays above bright video in style "+style);
                if(style==CameraStyle.ROUND) {
                    check(b.getPixel(20,208)==Color.BLACK&&b.getPixel(208,208)==Color.RED,"Round outside is opaque black, inside remains video");
                } else if(style==CameraStyle.POD) {
                    RectF screen=CameraPodFrame.screenBounds(416,416);
                    check(b.getPixel((int)screen.centerX(),(int)screen.centerY())==Color.RED,"Pod aperture contains the live camera");
                    check(b.getPixel(40,208)==Color.BLACK,"Outside Pod preview is black");
                }
                save(b,dir,"camera-style-preview-"+style+"-691.png");
            } finally {b.recycle();}
        }
        int[] changes={0};CameraSettingsView[] page={null};
        CameraSettingsPanel panel=new CameraSettingsPanel(themed,new CameraSettingsPanel.Listener(){
            public void sizeChanged(){}public void styleChanged(int style){
                changes[0]++;shown[0]=style;preview.setStyle(style);
                if(page[0]!=null)page[0].previewBox.setCaption(CameraSettingsActivity.caption(new float[]{640,480,15},style));
            }
        });
        java.lang.reflect.Method refresh=CameraSettingsPanel.class.getDeclaredMethod("refreshStyle");
        refresh.setAccessible(true);
        CameraStyle.set(app,CameraStyle.FULL);refresh.invoke(panel);panel.measure(spec,View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int shortHeight=panel.styleNote.getMeasuredHeight(), afterFull=changes[0];
        CameraStyle.set(app,CameraStyle.POD);refresh.invoke(panel);panel.measure(spec,View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        check(panel.styleNote.getMeasuredHeight()>shortHeight,"Descriptions use natural height, not reserved longest space");
        check(panel.styleSelector.selectedIndex()==CameraStyle.POD&&changes[0]==afterFull+1,"Dropdown, saved style and description update together");
        page[0]=new CameraSettingsView(themed,preview,panel);
        float density=themed.getResources().getDisplayMetrics().density;
        for(int[] size:new int[][]{{1440,810},{810,1440}})for(int style=0;style<=2;style++) {
            CameraStyle.set(app,style);refresh.invoke(panel);
            int w=Math.round(size[0]*density/1.5f),h=Math.round(size[1]*density/1.5f);
            for(int pass=0;pass<2;pass++) {
                page[0].measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                page[0].layout(0,0,w,h);
            }
            Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);page[0].draw(new Canvas(b));
            save(b,dir,"camera-settings-"+size[0]+"-style-"+style+"-691.png");b.recycle();
        }
        preview.onDetachedFromWindow();preview.live.release();
        CameraStyle.set(app,CameraStyle.FULL);
    }
    private static void field(Object owner,String name,int value) throws Exception {
        java.lang.reflect.Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);f.setInt(owner,value);
    }
    private static void video(Context app,File dir) throws Exception {
        int[] released={0},count={0};
        CameraRecorder.Frames input=new CameraRecorder.Frames(){
            public int copy(int last,int timeout,ByteBuffer y,int yr,ByteBuffer u,ByteBuffer v,int ur,int up){
                if(count[0]>=24)return -1;
                try{Thread.sleep(25);}catch(InterruptedException stop){return -1;}
                count[0]++;byte value=(byte)(count[0]<=12?65:180);
                for(int i=0;i<y.capacity();i++)y.put(i,value);
                for(int i=0;i<u.capacity();i++){u.put(i,(byte)128);v.put(i,(byte)128);}return count[0];
            }
            public void release(){released[0]++;}
        };
        CountDownLatch done=new CountDownLatch(1);boolean[] saved={false};Uri[] uri={null};
        CameraRecorder recorder=new CameraRecorder(app,new CameraPodVideoFrames(app,input,96),CameraPodFrame.VIDEO_WIDTH,CameraPodFrame.VIDEO_HEIGHT,
                (r,ok,message)->{saved[0]=ok;uri[0]=r.savedUri();done.countDown();});
        recorder.start();
        check(done.await(12,TimeUnit.SECONDS),"Framed recording completes within bound");
        check(saved[0]&&uri[0]!=null&&released[0]==1,"Framed MP4 is published and source released");
        MediaMetadataRetriever media=new MediaMetadataRetriever();
        try {
            media.setDataSource(app,uri[0]);
            check("544".equals(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH))
                    &&"1296".equals(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)),"Framed MP4 encoder dimensions");
            long ms=Long.parseLong(media.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            Bitmap first=media.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST);
            Bitmap last=media.getFrameAtTime(Math.max(0,ms-40)*1000,MediaMetadataRetriever.OPTION_CLOSEST);
            check(first!=null&&last!=null,"Framed MP4 decodes");
            try {
                int cx = Math.round(CameraPodFrame.VIDEO_LEFT + PodScreenshotFrame.SCREEN_X);
            int cy = Math.round(CameraPodFrame.VIDEO_TOP + PodScreenshotFrame.SCREEN_Y);
                check(Color.red(last.getPixel(cx,cy))-Color.red(first.getPixel(cx,cy))>50,"Camera content moves inside the recorded Pod screen");
                check(Color.red(first.getPixel(0,0))<8&&Color.red(last.getPixel(0,0))<8,"MP4 has black outside the Pod");
                save(first,dir,"camera-pod-video-first-691.png");save(last,dir,"camera-pod-video-last-691.png");
            } finally {first.recycle();last.recycle();}
            try(java.io.InputStream in=app.getContentResolver().openInputStream(uri[0]);FileOutputStream out=new FileOutputStream(new File(dir,"camera-pod-video-691.mp4"))){
                check(in!=null,"Recorded video input");in.transferTo(out);
            }
        } finally {media.release();app.getContentResolver().delete(uri[0],null,null);}
    }
    private static void save(Bitmap b,File dir,String name) throws Exception {
        try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(b.compress(Bitmap.CompressFormat.PNG,100,out),"Render export");}
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
