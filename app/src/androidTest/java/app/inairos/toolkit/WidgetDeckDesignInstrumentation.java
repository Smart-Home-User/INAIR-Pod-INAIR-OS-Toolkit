package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Emulator-only real Widget Deck UI checks and private design renders. No backend commands. */
public final class WidgetDeckDesignInstrumentation extends Instrumentation {    private int checks;
    private Bundle arguments;
    @Override public void onCreate(Bundle args){super.onCreate(args);arguments=args;start();}
    @Override public void onStart(){
        Bundle result=new Bundle();Activity activity=null;
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu)&&Build.MODEL.contains("sdk")&&Build.VERSION.SDK_INT==35,"API35 isolated emulator required");
            check(!rikka.shizuku.Shizuku.pingBinder()&&!ControlOverlayService.isRunning(),"No real privilege/controller session");
            getTargetContext().getSharedPreferences("inair_os_toolkit",0).edit().clear().commit();
            getTargetContext().getSharedPreferences("widget_navigation",0).edit().clear().commit();
            runOnMainSync(()->{AppPreferences.setStartOnBootEnabled(getTargetContext(),false);
                getTargetContext().stopService(new Intent(getTargetContext(),ControlOverlayService.class));});
            AppPreferences.setControllerRequested(getTargetContext(),false);
            WidgetWakeSettings.save(getTargetContext(),true);
            activity=open();waitForIdleSync();setInTouchMode(false);Activity owner=activity;
            View root=((ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0);
            boolean captureOnly=arguments!=null&&"true".equals(arguments.getString("captureOnly"));
            if(captureOnly){
                main(()->save(root,"widget-deck-portrait412.png"));
            }else{
                main(()->{
                    for(int[] size:new int[][]{{320,480},{420,720},{600,480},{840,480},{1024,720},{1280,720},{1920,540},{1280,1080}})
                        geometry(root,size[0],size[1]);
                    layout(root,1920,1080);save(root,"widget-deck-wide412.png");
                    ToolkitScrollView scroll=root.findViewWithTag("widget-deck-scroll");scroll.scrollTo(0,scroll.getChildAt(0).getHeight());
                    save(root,"widget-deck-bottom412.png");scroll.scrollTo(0,0);
                    actions(root,owner);iconComparison();
                });
                main(owner::finish);waitForIdleSync();activity=open();Activity reopened=activity;
                main(()->{
                    View next=((ViewGroup)reopened.findViewById(android.R.id.content)).getChildAt(0);
                    check(AppPreferences.getPreferredHomeWidget(reopened)==AppPreferences.WidgetPage.MEDIA,"Preferred persists after reopen");
                    check(AppPreferences.getWidgetPageOrder(reopened).get(0)==AppPreferences.WidgetPage.MEDIA,"Order persists after reopen");
                    check(!AppPreferences.isWidgetPageEnabled(reopened,AppPreferences.WidgetPage.QR),"Hidden state persists after reopen");
                    check(!((Switch)next.findViewWithTag("widget-wake-switch")).isChecked(),"Wake toggle restores saved state");
                    check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(reopened).isConnected(),"UI does not start a controller or backend");
                });
            }
            result.putString("result",captureOnly?"PASS: actual portrait emulator Widget Deck render":"PASS: "+checks+" Widget Deck layout/target/text/hover/accessibility/visibility/preferred/order/reopen checks; private icon comparison; emulator only");finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}
        finally{Activity last=activity;if(last!=null)mainUnchecked(last::finish);}
    }
    private Activity open(){return startActivitySync(new Intent(getTargetContext(),WidgetDeckSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
    private void geometry(View root,int width,int height){
        int w=PodUi.dp(root.getContext(),width),h=PodUi.dp(root.getContext(),height);layout(root,w,h);
        ToolkitScrollView scroll=root.findViewWithTag("widget-deck-scroll");
        View header=((ViewGroup)root).getChildAt(0);
        View preview=root.findViewWithTag("widget-preview-"+AppPreferences.WidgetPage.QR.id);
        PinnedHeaderScroll pinned=root.findViewWithTag("widget-pages-column");
        int[] bodyAt=new int[2],headerAt=new int[2];
        pinned.getLocationInWindow(bodyAt);header.getLocationInWindow(headerAt);
        check(bodyAt[1]==headerAt[1]+header.getHeight()+PodUi.dp(root.getContext(),11),"Fixed header gap retained");
        check(preview!=null&&preview.getVisibility()==View.VISIBLE&&descendant(preview,scroll),"Row Preview link scrolls with its list");
        check(scroll.getHeight()>0,"Scrollable area remains reachable: "+width);
        View content=scroll.getChildAt(0);ViewGroup rows=root.findViewWithTag("widget-page-rows");
        check(content.getWidth()<=scroll.getWidth()-scroll.getPaddingRight(),"Content clears reserved rail");
        check(descendant(preview,root.findViewWithTag("widget-page-"+AppPreferences.WidgetPage.QR.id)),"Preview link sits in its own row");
        View pagesHeader=root.findViewWithTag("widget-pages-header"), options=root.findViewWithTag("widget-options");
        check(rows instanceof OrderGrid && descendant(rows,scroll)
                        && descendant(root.findViewWithTag("widget-shortcut-section"),scroll),
                "Pages and shortcut grids share the arrangement scroll");
        ToolkitScrollView sidebar=root.findViewWithTag("widget-options-scroll");
        if(sidebar!=null && sidebar.isShown() && descendant(options,sidebar)){
            View panes=root.findViewWithTag("widget-deck-columns");
            check(descendant(pinned,panes)&&descendant(sidebar,panes)&&!descendant(sidebar,scroll),
                    "Wide arrangement and options have independent scrolling panes");
        }else{
            check(descendant(options,scroll)&&options.getTop()>=rows.getBottom(),
                    "In a single pane, secondary settings follow the arrangement");
        }
        check(descendant(pagesHeader,scroll)!=pinned.pinned(),"The page controls follow the pin decision");
        if(pinned.pinned()){
            check(scroll.getTop()==pagesHeader.getBottom(),"The page scrollbar begins below the pinned controls");
            int top=pagesHeader.getTop();scroll.scrollTo(0,content.getHeight());
            check(pagesHeader.getTop()==top,"The page header stays put while scrolling through options");scroll.scrollTo(0,0);
        }
        for(int i=0;i<rows.getChildCount();i++){
            WidgetPageRow row=(WidgetPageRow)rows.getChildAt(i);
            check(row.preview.isClickable()&&row.preview.isFocusable()&&row.preview.getVisibility()==View.VISIBLE
                    &&!row.nameTarget.isClickable(),"Only the Preview word opens the preview; eye owns visibility");
            check(row.nameTarget.getHeight()>=PodUi.dp(root.getContext(),48),"48-unit name block: "+row.name.getText());
            Bitmap nameRest=render(row.nameTarget);row.nameTarget.setHovered(true);Bitmap nameHover=render(row.nameTarget);row.nameTarget.setHovered(false);
            check(nameRest.sameAs(nameHover),"Name block has no hover feedback");nameRest.recycle();nameHover.recycle();
            Bitmap linkRest=render(row.preview);row.preview.setHovered(true);Bitmap linkHover=render(row.preview);row.preview.setHovered(false);
            check(!linkRest.sameAs(linkHover),"Preview word shows hover feedback");linkRest.recycle();linkHover.recycle();
            for(View target:new View[]{row.eye,row.favorite,row.up,row.down}){
                if((target==row.up||target==row.down)&&!target.isEnabled()){
                    check(!target.isShown(),"Unavailable move arrows stay hidden: "+row.name.getText());
                    continue;
                }
                check(target.getWidth()>=PodUi.dp(root.getContext(),48)&&target.getHeight()>=PodUi.dp(root.getContext(),48),"48-unit targets: "+row.name.getText());
                check(target.getContentDescription()!=null&&target.getContentDescription().length()>8,"Accessible action name");
            }
            check(row.stacked()==(row.getWidth()<PodUi.dp(root.getContext(),400)),"Row stacks from available width");
            complete(row.name);complete(row.state);complete(row.preview);
            View statusLine=(View)row.state.getParent(),titleParent=(View)row.name.getParent();
            int titleBottom=row.name.getBottom()+(titleParent==row.nameTarget?0:titleParent.getTop());
            check(statusLine.getTop()-titleBottom==PodUi.dp(root.getContext(),WidgetPageRow.STATE_GAP_DP),"Status line sits the same gap below the title: "+row.name.getText());
            int titleTop=row.name.getTop()+(titleParent==row.nameTarget?0:titleParent.getTop());
            check(titleTop==PodUi.dp(root.getContext(),WidgetPageRow.TITLE_INSET_DP),"Title sits at the same height in every row: "+row.name.getText());
            if(row.settings!=null)check(row.settings.getHeight()==titleParent.getHeight()&&row.settings.getBottom()<=statusLine.getTop(),"Gear target never covers the status line: "+row.name.getText());
            check(row.nameTarget.getRight()<=((View)row.favorite.getParent()).getLeft()||row.stacked(),"Names/icons do not overlap");
            check(row.favorite.getBackground()==null&&row.up.getBackground()==null,"Icon targets remain unboxed");
            View glyph=row.up.isEnabled()?row.up:row.down;
            Bitmap resting=render(glyph);glyph.setHovered(true);check(glyph.isHovered(),"Hover state supported");
            Bitmap hovered=render(glyph);glyph.setHovered(false);
            check(!resting.sameAs(hovered),"Hover visibly changes glyph color");resting.recycle();hovered.recycle();
            setInTouchMode(false);
            row.favorite.requestFocus();check(row.favorite.isFocused(),"Keyboard focus supported: "+row.name.getText()+", touch="+row.favorite.isInTouchMode()+", attached="+row.favorite.isAttachedToWindow()+", shown="+row.favorite.isShown());
        }
        completeTree(preview);completeTree(options);
        int oldY=header.getTop();scroll.scrollTo(0,Math.max(0,content.getHeight()-scroll.getHeight()));check(header.getTop()==oldY,"Page header stays fixed when scrolled");scroll.scrollTo(0,0);
        WidgetPageRow longRow=new WidgetPageRow(root.getContext(),"An intentionally very long widget page label for truncation",1,true,false,true,true,()->{},()->{},()->{},()->{});
        layout(longRow,PodUi.dp(root.getContext(),270),PodUi.dp(root.getContext(),120));
        check(longRow.name.getMaxLines()==3&&longRow.nameTarget.getContentDescription().toString().contains("truncation"),"Long label wraps within bounds and accessible name survives");
        WidgetPageRow longGear=new WidgetPageRow(root.getContext(),"Another intentionally long widget page label with a gear",1,true,false,true,true,()->{},()->{},()->{},()->{});
        longGear.setSettingsAction("Long settings",()->{});longGear.setPreviewAction(()->{});
        layout(longGear,PodUi.dp(root.getContext(),270),PodUi.dp(root.getContext(),200));
        View gearTitle=(View)longGear.name.getParent();
        check(longGear.name.getLineCount()>1&&((View)longGear.state.getParent()).getTop()-(gearTitle.getTop()+longGear.name.getBottom())
                >=PodUi.dp(root.getContext(),WidgetPageRow.STATE_GAP_DP),"Wrapped gear title keeps the status gap");
    }
    private void actions(View root,Activity owner)throws Exception{
        List<AppPreferences.WidgetPage> original=AppPreferences.getWidgetPageOrder(owner);
        check(!root.findViewWithTag("widget-up-"+original.get(0).id).isEnabled(),"First up disabled");
        check(!root.findViewWithTag("widget-down-"+original.get(original.size()-1).id).isEnabled(),"Last down disabled");
        root.findViewWithTag("widget-eye-"+AppPreferences.WidgetPage.MEDIA.id).performClick();
        WidgetPageRow hidden=root.findViewWithTag("widget-page-"+AppPreferences.WidgetPage.MEDIA.id);
        check("Hidden".contentEquals(hidden.state.getText()),"Hidden row has no misleading page number");
        root.findViewWithTag("widget-preferred-"+AppPreferences.WidgetPage.MEDIA.id).performClick();
        check(AppPreferences.isWidgetPageEnabled(owner,AppPreferences.WidgetPage.MEDIA)&&AppPreferences.getPreferredHomeWidget(owner)==AppPreferences.WidgetPage.MEDIA,"Star unhides and selects Preferred");
        boolean movedByRow=false;
        for(int i=0;i<original.size();i++){
            View move=root.findViewWithTag("widget-up-"+AppPreferences.WidgetPage.MEDIA.id);
            boolean vertical=!move.isEnabled();
            if(vertical)move=root.findViewWithTag("widget-row-up-"+AppPreferences.WidgetPage.MEDIA.id);
            if(move==null||!move.isEnabled())break;
            movedByRow=vertical;
            move.requestFocus();move.performClick();
        }
        check(AppPreferences.getWidgetPageOrder(owner).get(0)==AppPreferences.WidgetPage.MEDIA,"Move uses current identity/order and stops at first");
        String opposite=movedByRow?"widget-row-down-":"widget-down-";
        check(root.findViewWithTag(opposite+AppPreferences.WidgetPage.MEDIA.id).isFocused(),"Boundary focus stays on the same page's enabled opposite arrow");
        for(AppPreferences.WidgetPage page:AppPreferences.WidgetPage.values())if(page!=AppPreferences.WidgetPage.MEDIA&&page!=AppPreferences.WidgetPage.SHORTCUTS)
            root.findViewWithTag("widget-eye-"+page.id).performClick();
        check(!root.findViewWithTag("widget-eye-"+AppPreferences.WidgetPage.MEDIA.id).isEnabled(),"Last visible content eye disabled");
        check(AppPreferences.isWidgetPageEnabled(owner,AppPreferences.WidgetPage.MEDIA),"Last content page cannot be hidden");
        for(AppPreferences.WidgetPage page:AppPreferences.WidgetPage.values())if(page!=AppPreferences.WidgetPage.QR&&!AppPreferences.isWidgetPageEnabled(owner,page))
            root.findViewWithTag("widget-eye-"+page.id).performClick();
        int number=0;
        for(AppPreferences.WidgetPage page:AppPreferences.getWidgetPageOrder(owner)){
            WidgetPageRow row=root.findViewWithTag("widget-page-"+page.id);
            if(AppPreferences.isWidgetPageEnabled(owner,page))check(row.state.getText().toString().startsWith("Page "+(++number)),"Visible numbers re-sequence");
            else check("Hidden".contentEquals(row.state.getText()),"Hidden number omitted");
        }
        ((Switch)root.findViewWithTag("widget-wake-switch")).performClick();
        // The Sketchpad shake switch moved to the Sketchpad setup page in build 594.
        check(!WidgetWakeSettings.enabled(owner),"Existing Wake save used");
        root.findViewWithTag("widget-wake-switch").jumpDrawablesToCurrentState();
        layout(root,1920,1080);save(root,"widget-deck-hidden412.png");
        Switch wake=root.findViewWithTag("widget-wake-switch");Bitmap switchImage=Bitmap.createBitmap(wake.getWidth(),wake.getHeight(),Bitmap.Config.ARGB_8888);
        Canvas switchCanvas=new Canvas(switchImage);switchCanvas.drawColor(PodUi.SURFACE_RAISED);wake.draw(switchCanvas);
        android.graphics.Rect track=wake.getTrackDrawable().getBounds();
        int trackColor=switchImage.getPixel(track.right-Math.max(4,track.width()/8),track.centerY());
        check(androidx.core.graphics.ColorUtils.calculateContrast(trackColor,PodUi.SURFACE_RAISED)>=3,"Rendered off-track contrast at least3:1; color="+Integer.toHexString(trackColor)+", bounds="+track);switchImage.recycle();
        check(!AppPreferences.isControllerRequested(owner),"Customization does not request service start");
        CaptureLaunch launches=new CaptureLaunch();Field field=null;
        for(Field candidate:org.lsposed.hiddenapibypass.HiddenApiBypass.getInstanceFields(Activity.class))if(candidate.getName().equals("mInstrumentation")){field=candidate;break;}
        check(field!=null,"Activity launch seam available");field.setAccessible(true);Object previous=field.get(owner);field.set(owner,launches);
        try{
            View androidGear=root.findViewWithTag("widget-settings-"+AppPreferences.WidgetPage.ANDROID.id);
            View qrGear=root.findViewWithTag("widget-settings-"+AppPreferences.WidgetPage.QR.id);
            check(androidGear!=null&&qrGear!=null&&androidGear.isEnabled()&&qrGear.isEnabled(),"Per-page setup gears remain reachable");
            androidGear.performClick();qrGear.performClick();
            Class<?>[] expected={AndroidWidgetSettingsActivity.class,QrCardSettingsActivity.class};
            check(launches.opened.size()==expected.length,"All setup actions reachable");
            for(int i=0;i<expected.length;i++)check(launches.opened.get(i).getComponent().getClassName().equals(expected[i].getName()),"Unchanged setup destination");
            // QR is hidden at this point: its name still opens the floating preview, and no page is launched.
            root.findViewWithTag("widget-preview-"+AppPreferences.WidgetPage.QR.id).performClick();
            WidgetPreviewDialog shown=((WidgetDeckSettingsActivity)owner).previewDialog();
            check(launches.opened.size()==expected.length&&shown!=null&&shown.isShowing()&&shown.page()==AppPreferences.WidgetPage.QR,"Name opens the floating preview for a hidden page");
            shown.dismiss();check(((WidgetDeckSettingsActivity)owner).previewDialog()==null,"Dismissing clears the preview");
        }finally{field.set(owner,previous);}
    }
    private static boolean descendant(View child,View ancestor){
        for(android.view.ViewParent parent=child.getParent();parent!=null;parent=parent.getParent())
            if(parent==ancestor)return true;
        return false;
    }
    private void completeTree(View view){if(view instanceof TextView text)complete(text);if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)completeTree(group.getChildAt(i));}
    private void complete(TextView text){
        if(text.getVisibility()!=View.VISIBLE||text.length()==0)return;
        // Text inside a hidden section (for example independent-mode shortcuts) is never laid out.
        for(android.view.ViewParent p=text.getParent();p instanceof View parent;p=parent.getParent())
            if(parent.getVisibility()!=View.VISIBLE)return;
        android.text.Layout layout=text.getLayout();check(layout!=null,"Text measured: "+text.getText());int last=layout.getLineCount()-1;
        check(layout.getEllipsisCount(last)==0&&layout.getLineEnd(last)==text.length(),"Full real label: "+text.getText());
        check(layout.getHeight()<=text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom(),"Text height fits: "+text.getText());
    }
    private void iconComparison()throws Exception{
        Bitmap image=Bitmap.createBitmap(1200,850,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(image);c.drawColor(PodUi.BG);
        Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setTextSize(27);label.setColor(PodUi.TEXT);c.drawText("Existing icon / conservative refinement (NOT shipped)",28,44,label);
        Drawable current=getTargetContext().getApplicationInfo().loadIcon(getTargetContext().getPackageManager());
        Drawable proposed=new AdaptiveIconDrawable(new ColorDrawable(0xFF0A1019),new IconCandidate());
        for(int row=0;row<2;row++){
            c.drawText(row==0?"Current — 4 segments":"Candidate — 3 segments, larger ring",28,100+row*370,label);
            Drawable icon=row==0?current:proposed;int x=35,y=125+row*370;
            for(int size:new int[]{240,48,36,24}){icon.setBounds(x,y,x+size,y+size);icon.draw(c);label.setTextSize(19);c.drawText(size==240?"Enlarged":size+" px",x,y+size+30,label);x+=size+70;}
            label.setTextSize(27);
        }
        write(image,"icon-comparison412.png");image.recycle();
    }
    private static final class CaptureLaunch extends Instrumentation {
        final ArrayList<Intent> opened=new ArrayList<>();
        public ActivityResult execStartActivity(android.content.Context who,IBinder thread,IBinder token,
                Activity target,Intent intent,int requestCode,Bundle options){opened.add(intent);return null;}
    }
    private static final class IconCandidate extends Drawable {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(Canvas c){int saved=c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/108f,getBounds().height()/108f);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(6.5f);p.setStrokeCap(Paint.Cap.ROUND);
            int[] colors={0xFF65E6FF,0xFF3D97FF,0xFF8D83FF};
            // Rounded caps need an additional angular gap; 12 degrees alone would visually close.
            for(int i=0;i<3;i++){p.setColor(colors[i]);c.drawArc(new RectF(34,34,74,74),-84+i*120,90,false,p);}
            p.setStyle(Paint.Style.FILL);p.setColor(0xFF8D83FF);Path pointer=new Path();pointer.moveTo(49,48);pointer.lineTo(61,67);pointer.lineTo(68,61);pointer.close();c.drawPath(pointer,p);
            p.setColor(0xFF65E6FF);c.drawCircle(64,63,5,p);c.restoreToCount(saved);
        }
        @Override public void setAlpha(int alpha){p.setAlpha(alpha);invalidateSelf();}
        @Override public void setColorFilter(ColorFilter filter){p.setColorFilter(filter);invalidateSelf();}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
    private void save(View root,String name)throws Exception{Bitmap image=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);root.draw(new Canvas(image));write(image,name);image.recycle();}
    private Bitmap render(View view){Bitmap image=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);view.draw(new Canvas(image));return image;}
    private void write(Bitmap image,String name)throws Exception{try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){image.compress(Bitmap.CompressFormat.PNG,100,out);}}
    private static void layout(View v,int w,int h){v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(0,0,w,h);}
    private void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    private interface Work{void run()throws Exception;}
    private void main(Work work)throws Exception{AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable e){failure.set(e);}});if(failure.get()!=null)throw new AssertionError(failure.get());}
    private void mainUnchecked(Runnable work){runOnMainSync(work);}
}
