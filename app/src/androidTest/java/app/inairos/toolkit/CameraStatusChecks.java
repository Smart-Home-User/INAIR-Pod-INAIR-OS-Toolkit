package app.inairos.toolkit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;

/** Synthetic emulator checks for feed-anchored loading text and the existing caption/layout. */
final class CameraStatusChecks {
    static String verify(Context app, File dir) throws Exception {
        Context themed = new android.view.ContextThemeWrapper(app, R.style.Theme_INAIROSToolkit);
        CameraSetupPreview preview = new CameraSetupPreview(themed);
        int saved = CameraStyle.get(app);
        try {
            field(preview.live,"frameWidth",640);field(preview.live,"frameHeight",480);
            preview.live.state().mode=PodCameraWidget.STARTING;
            preview.live.state().detail="Restarting the camera preview";
            for(int dp:new int[]{160,340,520})for(int style=0;style<=2;style++) {
                preview.setStyle(style);preview.refresh();
                int side=PodUi.dp(themed,dp);layout(preview,side,side);
                TextView status=preview.findViewWithTag("camera-settings-preview-status");
                RectF area=style==CameraStyle.POD?CameraPodFrame.glassBounds(side,side):new RectF(0,0,side,side);
                check(Math.abs(status.getX()+status.getWidth()/2f-area.centerX())<=1.1f
                        &&Math.abs(status.getY()+status.getHeight()/2f-area.centerY())<=1.1f,"Status centres on the actual feed, style "+style+" at "+dp);
                check(status.getText().toString().equals("Starting camera")&&!status.getText().toString().contains("Restarting"),"Only the short title overlays the feed");
                boolean fits=status.getLayout()!=null&&status.getLayout().getLineCount()<=2
                        &&status.getLayout().getEllipsisCount(status.getLayout().getLineCount()-1)==0;
                if(!fits){Bitmap failure=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);preview.draw(new Canvas(failure));save(failure,dir,"status-fit-failure-694.png");failure.recycle();}
                check(fits,"Loading title fits at "+dp+" style "+style+"; box="+status.getWidth()+"x"+status.getHeight()+" font="+status.getTextSize()+" word="+status.getPaint().measureText("Starting")+" min="+status.getAutoSizeMinTextSize()+" lines="+(status.getLayout()==null?-1:status.getLayout().getLineCount())+" ellipsis="+(status.getLayout()==null?-1:status.getLayout().getEllipsisCount(status.getLayout().getLineCount()-1)));
                if(style==CameraStyle.POD) {
                    check(status.getBottom()<=area.bottom+1&&status.getBottom()<side/2,"Pod body/button stays free of status text");
                    Bitmap with=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);preview.draw(new Canvas(with));
                    status.setVisibility(View.INVISIBLE);Bitmap without=Bitmap.createBitmap(side,side,Bitmap.Config.ARGB_8888);preview.draw(new Canvas(without));status.setVisibility(View.VISIBLE);
                    int changed=0;float r=area.width()/2f+1;
                    for(int y=0;y<side;y++)for(int x=0;x<side;x++)if(with.getPixel(x,y)!=without.getPixel(x,y)) {
                        changed++;check(Math.hypot(x-area.centerX(),y-area.centerY())<=r,"Status ink stays inside the Pod's black glass");
                    }
                    check(changed>0,"Pod loading text has visible ink");with.recycle();without.recycle();
                }
            }
            int[] callbacks={0};preview.onStatusChanged(()->callbacks[0]++);
            preview.live.state().mode=PodCameraWidget.CONSENT;preview.refresh();
            check(preview.statusDetail().contains("Allow it on the Pod")&&callbacks[0]==1,"Permission help moves below and notifies its owner");
            String caption=CameraSettingsActivity.caption(new float[]{0,0,0},CameraStyle.POD,preview.statusDetail());
            check(caption.contains("Allow it on the Pod")&&caption.contains(CameraStyle.previewHint(CameraStyle.POD)),"Help and selected style remain in caption");
            preview.live.state().mode=PodCameraWidget.LIVE;preview.refresh();
            TextView status=preview.findViewWithTag("camera-settings-preview-status");
            check(status.getVisibility()==View.GONE&&preview.statusDetail().isEmpty(),"Live video removes its status/help");

            CameraSettingsView[] page={null};int[] current={0};
            CameraSettingsPanel panel=new CameraSettingsPanel(themed,new CameraSettingsPanel.Listener(){
                public void sizeChanged(){} public void styleChanged(int value){current[0]=value;preview.setStyle(value);}
            });
            page[0]=new CameraSettingsView(themed,preview,panel);
            preview.onStatusChanged(()->page[0].previewBox.setCaption(CameraSettingsActivity.caption(new float[]{640,480,0},current[0],preview.statusDetail())));
            // The panel shows the saved style (its selector saves it, then refreshes): set it, then refresh.
            java.lang.reflect.Method choose=CameraSettingsPanel.class.getDeclaredMethod("refreshStyle");choose.setAccessible(true);
            float density=themed.getResources().getDisplayMetrics().density;
            for(int[] size:new int[][]{{1440,810},{810,1440}})for(int style=0;style<=2;style++) {
                CameraStyle.set(app,style);choose.invoke(panel);preview.live.state().mode=PodCameraWidget.STARTING;preview.live.state().detail="Restarting the camera preview";preview.refresh();
                page[0].previewBox.setCaption(CameraSettingsActivity.caption(new float[]{640,480,0},style,preview.statusDetail()));
                int w=Math.round(size[0]*density/1.5f),h=Math.round(size[1]*density/1.5f);layout(page[0],w,h);
                Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);page[0].draw(new Canvas(b));
                save(b,dir,"camera-starting-"+size[0]+"-style-"+style+"-694.png");b.recycle();
            }
        } finally {preview.onStatusChanged(null);preview.live.release();preview.onDetachedFromWindow();CameraStyle.set(app,saved);}
        return "; status centred inside Full/Round/Pod feed, Pod body clear, short loading text fits and long help below, wide/narrow renders";
    }
    private static void layout(View view,int w,int h){for(int i=0;i<2;i++){view.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));view.layout(0,0,w,h);}}
    private static void field(Object object,String name,Object value)throws Exception{java.lang.reflect.Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);field.set(object,value);}
    private static void save(Bitmap b,File dir,String name)throws Exception{try(FileOutputStream out=new FileOutputStream(new File(dir,name))){check(b.compress(Bitmap.CompressFormat.PNG,100,out),"Render PNG saved");}}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
}
