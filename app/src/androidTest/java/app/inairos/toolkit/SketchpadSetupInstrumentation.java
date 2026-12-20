package app.inairos.toolkit;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Disposable-emulator fixtures only. No real microphone, sensor, device backend or drawing export. */
public final class SketchpadSetupInstrumentation extends Instrumentation {
    private int checks;private Activity host;private boolean practiceFixture,sharedFixture,toolPanelsFixture,settingsShakeFixture;
    private String fixture;
    @Override public void onCreate(Bundle args){super.onCreate(args);fixture=args==null?null:args.getString("fixture");
        settingsShakeFixture="settingsShake886".equals(fixture)||"polish887".equals(fixture)||"polish888".equals(fixture);
        toolPanelsFixture=settingsShakeFixture||"toolPanels885".equals(fixture);
        sharedFixture=toolPanelsFixture||"shared884".equals(fixture);practiceFixture=sharedFixture||"practice883".equals(fixture);start();}
    @Override public void onStart(){Bundle out=new Bundle();try{
        if("spacingOnly887".equals(fixture)||"polish887".equals(fixture)||"polish888".equals(fixture))main(this::dividerSpacing);
        if("headerOnly887".equals(fixture)||"polish887".equals(fixture)||"polish888".equals(fixture))popupCursorHeader();
        if("spacingOnly887".equals(fixture)||"headerOnly887".equals(fixture)){
            out.putString("result","PASS: "+checks+" focused interface checks");finish(-1,out);return;
        }
        if(practiceFixture){
            main(this::checkPracticeEntry);
            main(()->{for(int width:new int[]{810,1440,1920})practice(width,1080);practice(540,690);practiceInput();});
            if(toolPanelsFixture)main(()->{toolPanels();nativeToolSession();});
        }
        main(()->{model();preferences();for(int[] size:new int[][]{{540,690},{540,1080},{1440,1080},{1080,810},{1920,1080},{800,600}})layout(size[0],size[1]);starfield();});
        activity();if(sharedFixture)sharedSketch();
        out.putString("result","PASS: "+checks+" Sketchpad "+(sharedFixture?"shared sketch and picker timing/":"")+"draft/lifecycle/responsive checks");finish(-1,out);
    }catch(Throwable failure){if(host!=null)try{main(host::finish);}catch(Throwable ignored){}out.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,out);}}

    private void checkPracticeEntry()throws Exception{
        Context c=context(1440,1080);
        SketchpadLivePreview preview=new SketchpadLivePreview(c);
        SketchpadSettingsView view=new SketchpadSettingsView(c,preview,new Actions());
        try{
            check(view.findViewWithTag("sketch-practice-start")!=null,"Sketchpad has a Start drawing button outside the canvas");
            if(sharedFixture)check(view.findViewWithTag("sketch-practice-finish")!=null,"Sketchpad has a fixed two-finger finish strip");
            if(toolPanelsFixture)check(view.findViewWithTag("sketch-canvas-history")!=null,"Sketchpad has a fixed history row beneath the canvas");
            if(settingsShakeFixture){
                View brushPanel=(View)field(view,"brushPanel");
                check(brushPanel.getVisibility()==View.GONE,
                        "Sketchpad opens with Brush controls collapsed");
            }
        }
        finally{view.release();preview.release();}
    }

    private void dividerSpacing()throws Exception{
        for(int[] size:new int[][]{{540,690},{1440,1080},{1920,1080}}){
            Context c=context(size[0],size[1]);
            SketchpadLivePreview preview=new SketchpadLivePreview(c);
            SketchpadSettingsView view=new SketchpadSettingsView(c,preview,new Actions());
            try{
                View sample=view.findViewWithTag("sketch-setup-sample");
                check(((ViewGroup.MarginLayoutParams)sample.getLayoutParams()).topMargin==0,
                        "Sketchpad divider owns the gap before tool options");
                ViewGroup shapes=view.findViewWithTag("sketch-practice-shapes");
                check(((ViewGroup.MarginLayoutParams)shapes.getChildAt(0).getLayoutParams()).topMargin==0,
                        "first shape row uses the divider gap");
                checkDividerGaps(view,c,size,2);
                View canvasDivider=(View)field(view,"canvasDivider");
                check(canvasDivider.getTranslationY()<0,"collapsed divider accounts for padding below the tool labels");
                TextView hint=view.findViewWithTag("sketch-tool-options-hint");
                ViewGroup heading=(ViewGroup)hint.getParent();
                check("Tools".contentEquals(((TextView)heading.getChildAt(0)).getText())
                        && Math.abs(hint.getLeft()+hint.getRight()-heading.getWidth())<=1,
                        "Tools heading has a centered options hint");
                view.findViewWithTag("sketch-practice-tool-brush").performClick();
                checkDividerGaps(view,c,size,4);
                check(canvasDivider.getTranslationY()>0,"expanded Brush divider accounts for the Canvas background label inset");
                if(size[0]==1440)save(view,size[0],size[1],"sketch-spacing-brush.png");
                view.findViewWithTag("sketch-practice-tool-eraser").performClick();
                checkDividerGaps(view,c,size,3);
                check(canvasDivider.getTranslationY()<0,"Eraser divider accounts for the slider touch target");
                view.findViewWithTag("sketch-practice-tool-shapes").performClick();
                checkDividerGaps(view,c,size,3);
                check(canvasDivider.getTranslationY()<0,"Shapes divider accounts for padding below the shape labels");
                view.findViewWithTag("sketch-practice-tool-shapes").performClick();
                checkDividerGaps(view,c,size,3);
            }finally{view.release();preview.release();}
        }
    }

    private void checkDividerGaps(View layout, Context context, int[] size, int expected) {
        measure(layout,size[0],size[1]);
        check(visibleDividers(layout,PodUi.dp(context,8))==expected,"one divider per visible section boundary");
    }

    private int visibleDividers(View view,int gap){
        if(view.getVisibility()!=View.VISIBLE)return 0;
        if("sketch-settings-divider".equals(view.getTag())){
            ViewGroup parent=(ViewGroup)view.getParent();
            int index=parent.indexOfChild(view),before=index-1,after=index+1;
            while(parent.getChildAt(before).getVisibility()==View.GONE)before--;
            while(parent.getChildAt(after).getVisibility()==View.GONE)after++;
            check(view.getTop()-parent.getChildAt(before).getBottom()==gap
                    &&parent.getChildAt(after).getTop()-view.getBottom()==gap,"equal measured gaps around the divider");
            return 1;
        }
        int count=0;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)count+=visibleDividers(group.getChildAt(i),gap);
        return count;
    }

    private void popupCursorHeader()throws Exception{
        Context c=getTargetContext();
        ActivityMonitor monitor=addMonitor(CustomGesturesActivity.class.getName(),null,false);
        Activity modes=startActivitySync(new Intent(c,GestureModesActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            waitForIdleSync();
            main(()->{
                View decor=modes.getWindow().getDecorView();
                TextView popup=decor.findViewWithTag("gesture-popup-cursor-link");
                check(popup!=null&&popup.getCompoundDrawablesRelative()[0]!=null,"Custom gestures uses the popup and cursor icon");
                TextView guides=decor.findViewWithTag("gesture-modes-guides");
                View divider=decor.findViewWithTag("gesture-header-divider");
                View header=(View)popup.getParent().getParent().getParent();
                int originalWidth=header.getWidth(), height=header.getHeight();
                for(int width:new int[]{1440,480,1920}){
                    boolean compact=width==480;
                    measure(header,width,height);
                    String popupLabel=popup.getText().toString().replace('\u00a0',' ');
                    String guidesLabel=guides.getText().toString();
                    check((compact?"":"Popups & cursor").equals(popupLabel)
                            &&(compact?"":"Guides").equals(guidesLabel),"header labels adapt together at "+width+" px");
                    check(divider.getVisibility()==(compact?View.GONE:View.VISIBLE),"divider only appears with labels");
                    check(popup.getWidth()>=PodUi.dp(c,44)&&popup.getHeight()>=PodUi.dp(c,44)
                            &&popup.getCurrentTextColor()==PodUi.CYAN&&guides.getRight()<=popup.getLeft()
                            &&"Popups and cursor settings".contentEquals(popup.getContentDescription()),"cyan actions retain full targets and accessible names");
                    if(!compact)check(divider.getLeft()>=guides.getRight()&&divider.getRight()<=popup.getLeft(),"divider sits between the actions");
                    save(header,width,header.getHeight(),"popup-cursor-header-"+width+".png");
                }
                measure(header,originalWidth,height);
                check(decor.findViewWithTag("gesture-settings-TRACKPAD")!=null,"Trackpad keeps its own settings action");
                decor.findViewWithTag("gesture-popup-cursor-link").performClick();
            });
            Activity settings=waitForMonitorWithTimeout(monitor,5000);
            check(settings!=null,"popup and cursor action opens Gesture settings");
            main(settings::finish);
        }finally{main(modes::finish);removeMonitor(monitor);waitForIdleSync();}
    }

    private void practice(int width,int height)throws Exception{
        Context c=context(width,height);
        SketchpadLivePreview preview=new SketchpadLivePreview(c);
        Actions actions=new Actions();
        SketchpadSettingsView view=new SketchpadSettingsView(c,preview,actions);
        view.setBackground(PodUi.pageBackground(c));
        try{
            int ink=0xFF3285EF, paper=0xFFF7F7F4;
            int[] style={8,20,ink,paper,0,0,1};
            preview.style(style,0);
            preview.document(syntheticDrawing());
            view.setState(new SketchpadSettingsState(8,20,ink,paper,true,true,false));
            view.setPracticeState(false,false,true,false,false,"");
            measure(view,width,height);
            View start=view.findViewWithTag("sketch-practice-start");
            View history=view.findViewWithTag("sketch-canvas-history");
            TextView status=view.findViewWithTag("sketch-practice-status");
            check(status.getText().toString().contains("Choose a tool, select Start drawing"),"idle canvas explains the tool-first workflow");
            check(start.getParent()!=preview&&absoluteY(start)>=absoluteY(preview)+preview.getHeight(),"capture controls stay below the canvas");
            check(history.getVisibility()==View.VISIBLE&&absoluteY(history)>=absoluteY(preview)+preview.getHeight()
                    &&absoluteY(history)+history.getHeight()<=absoluteY(start),"Undo, Redo and Clear sit before Start directly under the preview");
            int startBefore=absoluteY(start), historyHeight=history.getHeight();
            start.performClick();
            check(actions.toggles==1,"Start drawing routes to the capture controller");
            view.setPracticeState(true,true,true,false,false,"");
            check(((Button)start).getText().toString().equals("Stop drawing"),"active capture can be stopped");
            check(view.findViewWithTag("sketch-practice-retry")==null
                    && !view.findViewWithTag("sketch-setup-brush-size").isEnabled()
                    && !view.findViewWithTag("sketch-practice-tool-shapes").isEnabled(),"capture freezes practice tool and style controls");
            measure(view,width,height);
            TextView finish=view.findViewWithTag("sketch-practice-finish");
            View scroll=view.findViewWithTag("sketch-setup-scroll");
            check(history.getVisibility()==View.GONE&&history.getParent()==finish.getParent()
                    &&absoluteY(finish)>=startBefore-historyHeight-PodUi.dp(c,16),"the finish instruction occupies the fixed canvas action area");
            check(finish.getVisibility()==View.VISIBLE&&absoluteY(finish)>=absoluteY(preview)+preview.getHeight()
                    &&absoluteY(finish)+finish.getHeight()<=height,"two-finger finish strip stays fully visible under the canvas");
            check(finish.getCurrentTextColor()==PodUi.CYAN&&finish.getBackground()==null&&!finish.isClickable(),
                    "finish reads as the same cyan instruction as Test gestures");
            check(absoluteY(start)+start.getHeight()<=height,"Stop drawing stays fully visible");
            if(width<height)check(absoluteY(finish)+finish.getHeight()<=absoluteY(scroll)&&scroll.getHeight()>0,
                    "Portrait keeps the finish strip above the separately scrolling tools");

            PodWidgetDeckWindowView renderer=(PodWidgetDeckWindowView)field(preview,"sketch");
            byte[] original=renderer.exportSketchDocument();
            float[] stroke={115,130,144,149,177,133,198,143};
            check(renderer.renderSketchpadFrame().getPixel(177,133)==paper,"fixture stroke starts over clean canvas");
            preview.path(stroke,0,false);
            check(renderer.renderSketchpadFrame().getPixel(177,133)==ink&&!preview.canUndo()
                    && Arrays.equals(original,renderer.exportSketchDocument()),"live path renders without an early commit");
            preview.path(stroke,0,true);
            byte[] drawn=renderer.exportSketchDocument();
            check(preview.canUndo()&&!Arrays.equals(original,drawn),"finished path creates one undo checkpoint");
            preview.history(false);
            check(Arrays.equals(original,renderer.exportSketchDocument())&&preview.canRedo(),"Undo restores the practice source");
            preview.history(true);
            check(Arrays.equals(drawn,renderer.exportSketchDocument()),"Redo restores the practice stroke");
            preview.style(style,1);
            preview.path(new float[]{177,133},1,true);
            check(renderer.renderSketchpadFrame().getPixel(177,133)==paper,"eraser clears through to the selected background");
            preview.style(style,0);
            preview.path(new float[]{235,135},0,true);
            check(renderer.renderSketchpadFrame().getPixel(235,135)==ink,"one-finger point draws a dot");
            preview.path(new float[]{250,125,310,170},2,true);
            // Tool 2 is an ellipse drawn corner to corner; this point is on its outline, clear of the selection box.
            check(renderer.renderSketchpadFrame().getPixel(301,132)==ink,"shape uses the Pod renderer");
            save(view,width,height,"sketch-finish-"+width+".png");
            view.setPracticeState(false,false,true,preview.canUndo(),preview.canRedo(),"");
            check(history.getVisibility()==View.VISIBLE,"history returns when drawing stops");
            view.findViewWithTag("sketch-practice-tool-shapes").performClick();
            view.findViewWithTag("sketch-practice-shape-heart").performClick();
            check(actions.tool==7&&view.findViewWithTag("sketch-practice-shape-heart").isSelected(),"shape buttons select the intended practice tool");
            measure(view,width,height);
            check(finish.getVisibility()==View.GONE&&((View)field(view,"brushPanel")).getVisibility()==View.GONE,
                    "idle Shapes shows only its own context and hides the finish instruction");
            for(String tag:new String[]{"tool-brush","tool-eraser","tool-shapes","undo","redo","clear",
                    "shape-circle","shape-square","shape-rectangle","shape-triangle","shape-star","shape-heart"}){
                Button tool=view.findViewWithTag("sketch-practice-"+tag);
                android.graphics.drawable.Drawable icon=tool.getCompoundDrawables()[1];
                check(icon!=null&&hasColor(icon)&&tool.getBackground().getCurrent() instanceof android.graphics.drawable.ColorDrawable tile
                        &&tile.getColor()==Color.TRANSPARENT,"tool uses a colored glyph above its label without a resting tile: "+tag);
            }
            validate(view,0,width,c);
            for(String tag:new String[]{"tool-brush","tool-eraser","tool-shapes",
                    "shape-circle","shape-square","shape-rectangle","shape-triangle","shape-star","shape-heart"}){
                check(toolLabelVisible(view.findViewWithTag("sketch-practice-"+tag)),"practice label is legible: "+tag);
            }
            save(view,width,height,"sketch-practice-"+width+".png");
            preview.clear();
            Bitmap blank=renderer.renderSketchpadFrame();
            check(blank.getPixel(208,75)==paper&&blank.getPixel(208,358)==paper,"clear leaves a clean canvas without tool or page chrome");
            check(preview.canUndo(),"Clear is undoable");
            preview.document(original);
            check(Arrays.equals(original,renderer.exportSketchDocument())&&!preview.canRedo()&&!preview.canUndo(),"incoming Pod document replaces the previous canvas and history");
        }finally{view.release();preview.release();}
    }

    private void toolPanels()throws Exception{
        Context c=context(540,690);
        SketchpadLivePreview preview=new SketchpadLivePreview(c);
        Actions actions=new Actions();
        SketchpadSettingsView view=new SketchpadSettingsView(c,preview,actions);
        try{
            Button brush=view.findViewWithTag("sketch-practice-tool-brush");
            Button eraser=view.findViewWithTag("sketch-practice-tool-eraser");
            Button shapes=view.findViewWithTag("sketch-practice-tool-shapes");
            View brushPanel=(View)field(view,"brushPanel"),eraserPanel=(View)field(view,"eraserPanel");
            View grid=view.findViewWithTag("sketch-practice-shapes");
            check(brush.isSelected()&&brushPanel.getVisibility()==(settingsShakeFixture?View.GONE:View.VISIBLE),"new settings session selects Brush");
            View optionsDivider=settingsShakeFixture?(View)field(view,"toolOptionsDivider"):null;
            if(settingsShakeFixture){
                check(optionsDivider.getVisibility()==View.GONE&&"Brush, show options".contentEquals(brush.getContentDescription()),"collapsed Brush has one divider and announces its action");
                brush.performClick();
                check(optionsDivider.getVisibility()==View.VISIBLE&&"Brush, hide options".contentEquals(brush.getContentDescription()),"open Brush shows its options divider and announces its action");
            }
            brush.performClick();
            check(brush.isSelected()&&brushPanel.getVisibility()==View.GONE&&actions.toolChanges==0,"collapsing Brush preserves the tool");
            if(settingsShakeFixture)check(optionsDivider.getVisibility()==View.GONE,"collapse hides the extra divider");
            brush.performClick();
            check(brushPanel.getVisibility()==View.VISIBLE,"Brush controls reopen on a second tap");
            eraser.performClick();
            check(eraser.isSelected()&&actions.tool==1&&eraserPanel.getVisibility()==View.VISIBLE,"choosing Eraser opens its controls");
            int edits=actions.toolChanges;
            eraser.performClick();
            check(eraser.isSelected()&&eraserPanel.getVisibility()==View.GONE&&actions.toolChanges==edits,"collapsing Eraser preserves the tool");
            if(settingsShakeFixture)check(optionsDivider.getVisibility()==View.GONE,"collapsed Eraser leaves a single divider");
            eraser.performClick();
            shapes.performClick();
            check(eraser.isSelected()&&grid.getVisibility()==View.VISIBLE&&eraserPanel.getVisibility()==View.GONE
                    &&actions.toolChanges==edits,"opening Shapes to browse keeps the previous tool");
            shapes.performClick();
            check(grid.getVisibility()==View.GONE&&eraserPanel.getVisibility()==View.VISIBLE,"closing a browse restores the previous options");
            shapes.performClick();
            view.findViewWithTag("sketch-practice-shape-heart").performClick();
            shapes.performClick();
            check(actions.tool==7&&shapes.isSelected()&&grid.getVisibility()==View.GONE
                    &&"Shapes · Heart".contentEquals(shapes.getText()),"collapsed Shapes shows the active shape");
            if(settingsShakeFixture)check(optionsDivider.getVisibility()==View.GONE,"collapsed Shapes leaves a single divider");
            view.setPracticeState(true,true,false,false,false,"");
            view.setPracticeState(false,false,false,false,false,"");
            check(view.toolState().selected()==7&&view.toolState().expanded()==false,"the active tool and expansion survive Stop drawing");
            shapes.performClick();
            check(grid.getVisibility()==View.VISIBLE&&view.findViewWithTag("sketch-practice-shape-heart").isSelected(),"Shapes reopen with the same selected shape");
            eraser.performClick();eraser.performClick();shapes.performClick();shapes.performClick();
            check(eraser.isSelected()&&eraserPanel.getVisibility()==View.GONE,"closing browse keeps a previously collapsed panel collapsed");
        }finally{view.release();preview.release();}
    }

    private void nativeToolSession()throws Exception{
        SketchpadLivePreview preview=new SketchpadLivePreview(context(540,690));
        try{
            PodWidgetDeckWindowView deck=(PodWidgetDeckWindowView)field(preview,"sketch");
            deck.setEnabledPages(new int[]{0,5});
            deck.showPage(0);
            deck.setSketchDocument(syntheticDrawing());
            byte[] drawing=deck.exportSketchDocument();
            deck.setSketchSettings(12,30,0xFF226644,0xFFFFFFFF,2,true);
            deck.showPage(5);
            check(!(boolean)field(deck,"sketchEraser"),"fresh Pod page starts with Brush even with an old Eraser setting");
            invoke(deck,"openSketchSizePicker",boolean.class,true);
            deck.showPage(5); // The wake handler can reopen the page on the same view.
            check((boolean)field(deck,"sketchEraser"),"same-page wake retains Eraser");
            deck.setSketchAppearance(12,29,0xFF226644,0xFFFFFFFF);
            check((boolean)field(deck,"sketchEraser"),"live appearance refresh retains the active tool");
            deck.showPage(0);deck.showPage(5);
            check(!(boolean)field(deck,"sketchEraser")&&Arrays.equals(drawing,deck.exportSketchDocument()),
                    "returning from another Pod page starts Brush and keeps the shared sketch");
        }finally{preview.release();}
    }

    private void sharedSketch()throws Exception{
        Context c=getTargetContext();
        byte[] podDrawing=syntheticDrawing();
        SketchDocumentStore.Snapshot stale=SketchDocumentStore.snapshot(c);
        SketchDocumentStore.saveAsync(c,podDrawing);
        check(SketchDocumentStore.saveEdit(c,stale,podDrawing)==null,"a stale editor cannot overwrite a newer Pod sketch");
        check(GestureNoticePolicy.pickerGuideDuration(1600L)==5000L
                &&GestureNoticePolicy.pickerGuideDuration(3000L)==5000L
                &&GestureNoticePolicy.pickerGuideDuration(0L)==0L
                &&GestureNoticePolicy.pickerGuideDuration(-1L)==-1L,"picker gives timed guides five seconds while respecting Off and Always");
        check(NativeGestureNoticeHost.visibleDuration(5000L,false,true)==5000L
                &&NativeGestureNoticeHost.visibleDuration(5000L,false,false)==3500L
                &&NativeGestureNoticeHost.visibleDuration(1600L,false,false)==1600L,
                "compact picker gets five seconds and normal switching keeps its own timing");
        host=startActivitySync(new Intent(c,SketchpadSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        main(()->{
            SketchpadSettingsView view=(SketchpadSettingsView)field(host,"content");
            View guide=view.guideButton(),save=view.saveButton();
            check(guide.getParent()==save.getParent()&&guide.getRight()<=save.getLeft(),"Guide is in the header directly left of Save");
            SketchpadLivePreview canvas=(SketchpadLivePreview)field(host,"preview");
            Runnable stroke=()->canvas.path(new float[]{180,145,204,155,238,142},0,true);
            invoke(host,"editSketch",Runnable.class,stroke);
            byte[] drawn=SketchDocumentStore.load(c);
            check(!Arrays.equals(drawn,podDrawing)&&Arrays.equals(drawn,canvas.export()),"settings draws on the shared Pod sketch and auto-saves on lift");
            SketchpadLivePreview reopened=new SketchpadLivePreview(host);
            try{reopened.document(SketchDocumentStore.load(c));check(Arrays.equals(drawn,reopened.export()),"reopened Sketchpad shows the completed edit");}
            finally{reopened.release();}
            view.findViewWithTag("sketch-practice-undo").performClick();
            check(Arrays.equals(podDrawing,SketchDocumentStore.load(c)),"Undo saves the previous Pod drawing");
        });
        if(settingsShakeFixture)shakeConfirmation(c,podDrawing);
        main(host::finish);waitForIdleSync();host=null;
        File saved=new File(c.getFilesDir(),SketchDocumentStore.FILE_NAME);
        long deadline=SystemClock.uptimeMillis()+3000;
        while(SystemClock.uptimeMillis()<deadline&&(!saved.isFile()
                ||!Arrays.equals(podDrawing,java.nio.file.Files.readAllBytes(saved.toPath()))))SystemClock.sleep(40);
        check(saved.isFile()&&Arrays.equals(podDrawing,java.nio.file.Files.readAllBytes(saved.toPath())),"shared document is durably saved at the existing Pod file path");
    }

    private void shakeConfirmation(Context c,byte[] saved)throws Exception{
        long now=SystemClock.uptimeMillis()+1000L;
        main(()->{
            if (!"polish888".equals(fixture)) check(staticInt(AppDrawerActivity.class,"FOLDER_CARD_FILL")==0xE0263747
                    &&staticInt(AppDrawerActivity.class,"FOLDER_CARD_SOLID")==0xFF263747,
                    "folder surface and scroll fade use matching blue-gray at 88% opacity");
            SketchpadPracticeInput drawing=(SketchpadPracticeInput)field(host,"drawing");
            SketchpadSettingsModel model=(SketchpadSettingsModel)field(host,"model");
            sendShake(now);
            check(field(host,"clearDialog")==null,"shake is idle before Start drawing");
            model.change(6,0);
            setCaptureReady(drawing);
            sendShake(now+1000L);
            check(field(host,"clearDialog")==null,"shake setting Off suppresses confirmation");
            model.change(6,1);
            drawing.progress(new float[]{150,140},null,1);
            sendShake(now+2000L);
            check(field(host,"clearDialog")==null,"shake is suppressed while a stroke is in progress");
            drawing.discard();
            sendShake(now+3000L);
            AlertDialog cancel=(AlertDialog)field(host,"clearDialog");
            check(cancel!=null&&cancel.isShowing()&&!drawing.active(),"shake between strokes opens Clear / Cancel and stops capture");
            check(Arrays.equals(saved,SketchDocumentStore.load(c)),"opening the confirmation keeps the sketch");
            cancel.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        });waitForIdleSync();
        main(()->{
            check(field(host,"clearDialog")==null&&Arrays.equals(saved,SketchDocumentStore.load(c)),"Cancel keeps the shared sketch");
            setCaptureReady((SketchpadPracticeInput)field(host,"drawing"));
            sendShake(now+6500L);
            AlertDialog clear=(AlertDialog)field(host,"clearDialog");
            check(clear!=null&&clear.isShowing(),"shake can prompt again after restarting capture");
            clear.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        });waitForIdleSync();
        main(()->{
            SketchpadSettingsView view=(SketchpadSettingsView)field(host,"content");
            SketchpadLivePreview canvas=(SketchpadLivePreview)field(host,"preview");
            byte[] cleared=SketchDocumentStore.load(c);
            check(!canvas.hasContent()&&!Arrays.equals(saved,cleared)&&Arrays.equals(canvas.export(),cleared)
                    &&view.findViewWithTag("sketch-practice-undo").isEnabled(),"Clear updates the shared document and can be undone");
            view.findViewWithTag("sketch-practice-undo").performClick();
            check(Arrays.equals(saved,SketchDocumentStore.load(c)),"Undo restores the sketch after a shake clear");
        });
    }

    private void sendShake(long start)throws Exception{
        Method sample=SketchpadSettingsActivity.class.getDeclaredMethod("onSketchAcceleration",float.class,long.class);
        sample.setAccessible(true);
        for(int pulse=0;pulse<3;pulse++){
            sample.invoke(host,1.0f,start+pulse*100L);
            sample.invoke(host,2.6f,start+pulse*100L+50L);
        }
    }

    private static int staticInt(Class<?> type,String name)throws ReflectiveOperationException{
        Field field=type.getDeclaredField(name);field.setAccessible(true);return field.getInt(null);
    }

    private static void setCaptureReady(SketchpadPracticeInput drawing)throws ReflectiveOperationException{
        for(String name:new String[]{"active","ready"}){
            Field state=SketchpadPracticeInput.class.getDeclaredField(name);
            state.setAccessible(true);state.setBoolean(drawing,true);
        }
    }

    private static boolean toolLabelVisible(Button button){
        int w=button.getWidth(),h=button.getHeight();
        Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        button.draw(new Canvas(frame));
        int ink=0;
        for(int y=h/4;y<3*h/4;y++)for(int x=w/4;x<3*w/4;x++){
            int p=frame.getPixel(x,y);
            if(Color.alpha(p)>225&&Color.red(p)>120&&Color.green(p)>130&&Color.blue(p)>140)ink++;
        }
        frame.recycle();
        return ink>20;
    }

    private static boolean hasColor(android.graphics.drawable.Drawable icon){
        int w=icon.getIntrinsicWidth(),h=icon.getIntrinsicHeight();
        Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        icon.draw(new Canvas(image));
        int colored=0;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int pixel=image.getPixel(x,y);
            int max=Math.max(Color.red(pixel),Math.max(Color.green(pixel),Color.blue(pixel)));
            int min=Math.min(Color.red(pixel),Math.min(Color.green(pixel),Color.blue(pixel)));
            if(Color.alpha(pixel)>192&&max-min>35)colored++;
        }
        image.recycle();
        return colored>10;
    }

    private void practiceInput()throws Exception{
        Context c=getTargetContext();
        int[] gestures={0,0};
        SketchpadPracticeInput input=new SketchpadPracticeInput(c,new SketchpadPracticeInput.Listener(){
            @Override public void practiceStateChanged(){}
            @Override public void practicePath(float[] points,boolean finished){
                if(points!=null&&finished)gestures[points.length==2?0:1]++;
            }
        });
        DrawModeController controller=new DrawModeController(c,null,
                ignored->{throw new AssertionError("Practice launched an action");},
                ignored->{throw new AssertionError("Practice launched the assistant");});
        setCaptureReady(input);
        DrawModeController.setRecorder(input);
        float[] points={150,160,180,190,200,220};
        int flag=DrawStrokeCapture.FLAG_RECORDER_ONLY;
        try{
            if(settingsShakeFixture){
                controller.onProgressTracks(21,new int[]{0},new float[][]{points},1,0L);
                check(input.contactInProgress(),"first touch frame suspends shake detection");
                controller.onProgressTracks(20,new int[]{0},new float[][]{new float[0]},1,0L);
                check(input.contactInProgress(),"previous-stroke discard cannot release the current contact");
                controller.onProgressTracks(21,new int[]{0},new float[][]{new float[0]},1,0L);
                check(!input.contactInProgress(),"a discarded touch lift releases shake detection");
                controller.onProgressTracks(22,new int[]{0},new float[][]{points},3,0L);
                controller.onStroke(points,3,120,3,0,flag);
                check(!input.contactInProgress()&&input.active(),"an unused three-finger tap releases contact without finishing capture");
            }
            controller.onStroke(points,1,70,1,0,flag);
            controller.onStroke(points,1,300,0,0,flag);
            controller.onStroke(points,2,300,0,0,flag);
            check(gestures[0]==1&&gestures[1]==1,"Draw stream routes dots and strokes and ignores a two-finger drawing");
            controller.onStroke(points,2,100,2,0,flag);
            check(!input.active()&&DrawModeController.recorder()==null,"two-finger tap ends practice and releases the recorder");
            controller.onStroke(points,1,300,0,0,flag);
            check(gestures[0]==1&&gestures[1]==1,"late recorder-only stroke stays out of Draw matching");
        }finally{input.stop();DrawModeController.setRecorder(null);}
    }
    private void model(){
        int[] base={8,20,0xFF181F26,0xFFF7F7F4,5,1,1};Store store=new Store();ArrayDeque<Runnable> io=new ArrayDeque<>(),ui=new ArrayDeque<>();
        SketchpadSettingsModel m=new SketchpadSettingsModel(base,null,store,io::add,ui::add);int[] refreshes={0};m.listen(()->refreshes[0]++);
        check(!m.dirty()&&!m.busy(),"fresh model clean");m.apply();check(io.isEmpty()&&store.saves==0,"opening/clean Apply never saves");
        m.change(0,14);m.change(1,36);m.change(2,0x00123456);m.change(3,0x00ABCDEF);m.change(6,0);
        check(m.dirty()&&store.saves==0&&store.pushes==0,"edits stay draft");int[] copy=m.values();copy[0]=39;check(m.values()[0]==14,"draft snapshot defensive");
        m.change(4,0);m.change(5,0);check(m.values()[4]==5&&m.values()[5]==1,"page cannot edit native tool/menu");
        m.apply();check(m.busy()&&io.size()==1,"explicit Apply queues exactly once");m.apply();m.change(0,40);m.resetDraft();check(io.size()==1&&m.values()[0]==14,"saving gates repeat/reset/edits");
        io.remove().run();check(store.saves==1&&store.pushes==0&&m.busy(),"write completes before main result and push");ui.remove().run();
        check(!m.busy()&&!m.dirty()&&store.pushes==1,"success updates baseline and existing typed push");check(m.takeNotice().contains("saved")&&m.takeNotice().isEmpty(),"feedback consumed once");
        m.resetDraft();check(m.values()[0]==8&&m.values()[1]==20&&m.values()[4]==5&&m.values()[5]==1&&m.values()[6]==1&&m.dirty(),"reset is draft defaults preserving tool/menu");
        store.success=false;m.apply();io.remove().run();ui.remove().run();check(m.dirty()&&!m.busy()&&store.pushes==1&&m.takeNotice().contains("try again"),"failed Save stays editable and dirty, no push");
        SketchpadSettingsModel restored=new SketchpadSettingsModel(base,m.values(),store,Runnable::run,Runnable::run);check(Arrays.equals(restored.values(),m.values()),"scalar draft restored");
        m.close();int before=refreshes[0];m.change(0,18);m.apply();check(refreshes[0]==before&&io.isEmpty(),"closed model refuses new work");restored.close();
        int[] invalid=SketchpadSettingsModel.normalize(new int[]{100,-1,0,0,99,9,-1});check(invalid[0]==40&&invalid[1]==4&&invalid[2]==0xFF000000&&invalid[4]==5&&invalid[5]==1&&invalid[6]==1,"input bounds normalized");
    }
    private void preferences()throws Exception{
        Context c=context(1440,1080);AppPreferences.setSketchSettings(c,7,17,0xFF112233,0xFFF1F1F1,5);AppPreferences.setSketchShakeClearEnabled(c,true);
        c.getSharedPreferences("inair_os_toolkit",Context.MODE_PRIVATE).edit().putBoolean("sketch_eraser_selected",true).commit();
        check(AppPreferences.saveSketchSetupSettings(c,new int[]{12,31,0xFF445566,0xFF010203,0,0,0}),"scoped existing preference save succeeds");
        int[] saved=AppPreferences.getSketchSettings(c);check(saved[0]==12&&saved[1]==31&&saved[2]==0xFF445566&&saved[3]==0xFF010203&&saved[6]==0,"five style keys saved");
        check(saved[4]==5&&saved[5]==0,"appearance preserves the menu and starts each fresh sketch with Brush");
        check(!AppPreferences.saveSketchSetupSettings(c,new int[]{1}),"malformed save refused");
        SettingsBackup.Snapshot backup=SettingsBackup.capture(c);
        java.nio.charset.Charset utf8=java.nio.charset.StandardCharsets.UTF_8;
        org.json.JSONObject encoded=new org.json.JSONObject(new String(SettingsBackup.encode(backup),utf8));
        org.json.JSONObject entries=encoded.getJSONObject("settings");
        String legacy="inair_os_toolkit/sketch_eraser_selected";
        check(!entries.has(legacy)&&entries.getInt("inair_os_toolkit/sketch_brush_size")==12,"backup carries appearance without the session tool");
        entries.put(legacy,true);
        check(SettingsBackup.decode(encoded.toString().getBytes(utf8)).count()==backup.count(),"older backups can contain a saved Eraser tool");
    }
    private void layout(int width,int height)throws Exception{
        Context c=context(width,height);SketchpadLivePreview preview=new SketchpadLivePreview(c);byte[] drawing=syntheticDrawing();preview.document(drawing);
        PodWidgetDeckWindowView nativeView=(PodWidgetDeckWindowView)field(preview,"sketch");byte[] before=nativeView.exportSketchDocument();
        Actions actions=new Actions();SketchpadSettingsView view=new SketchpadSettingsView(c,preview,actions);
        LinearLayout root=new LinearLayout(c);root.setOrientation(LinearLayout.VERTICAL);root.setBackground(PodUi.pageBackground(c));
        LinearLayout header=new LinearLayout(c);header.setGravity(Gravity.CENTER_VERTICAL);Button back=PodUi.backButton(c);header.addView(back,PodUi.backLayout(c));TextView title=PodUi.text(c,"Sketchpad",20,PodUi.TEXT);header.addView(title);
        view.setGuideCompact(width<PodUi.dp(c,400));
        header.addView(view.guideButton(),new LinearLayout.LayoutParams(-2,PodUi.dp(c,44)));header.addView(view.saveButton(),PodUi.headerSaveLayout(c));
        root.addView(PodUi.pageHeader(c,header,back,title,"Shared Pod sketch"));PodUi.addFixedSectionGap(root);root.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        int[] styles={8,20,0xFF3285EF,0xFFF7F7F4,0,0,1};preview.style(styles,0);view.setState(new SketchpadSettingsState(8,20,styles[2],styles[3],true,false,false));measure(root,width,height);
        for(String tag:new String[]{"sketch-setup-scroll","sketch-setup-guide","sketch-setup-shake","sketch-setup-brush-size","sketch-setup-eraser-size","sketch-setup-brush-color","sketch-setup-background","sketch-setup-sample","sketch-setup-reset","sketch-setup-apply"})check(root.findViewWithTag(tag)!=null,"required control "+tag);
        check(actions.calls==0,"construct/state/measurement have no actions");validate(root,0,width,c);
        View circle=(View)preview.getParent();check(circle.getWidth()==circle.getHeight()&&circle.getWidth()>0,"preview remains circular");
        View apply=root.findViewWithTag("sketch-setup-apply"),reset=root.findViewWithTag("sketch-setup-reset");
        check(absoluteY(apply)+apply.getHeight()<=absoluteY(root.findViewWithTag("sketch-setup-scroll"))&&apply.getHeight()>=PodUi.dp(c,44),"Save sits in the header, visible and accessible");
        check(!apply.isEnabled()&&reset.isEnabled(),"clean state cannot Apply");view.setState(new SketchpadSettingsState(8,20,0xFF181F26,0xFFF7F7F4,true,false,false));check(!reset.isEnabled(),"reset greys out at defaults");view.setState(new SketchpadSettingsState(8,20,styles[2],styles[3],true,false,false));check(reset.isEnabled(),"reset re-enables when not default");
        MotionEvent down=MotionEvent.obtain(1,1,MotionEvent.ACTION_DOWN,180,180,0),move=MotionEvent.obtain(1,10,MotionEvent.ACTION_MOVE,240,200,0);
        check(!preview.dispatchTouchEvent(down)&&!preview.dispatchTouchEvent(move),"preview refuses drawing input");down.recycle();move.recycle();
        view.setState(new SketchpadSettingsState(18,36,0xFF00AA44,0xFF161A20,false,true,false));preview.style(new int[]{18,36,0xFF00AA44,0xFF161A20,0,0,0},0);measure(root,width,height);
        check(actions.calls==0&&apply.isEnabled(),"rebind has no callbacks, dirty Apply available");
        ((SeekBar)root.findViewWithTag("sketch-setup-brush-size")).setProgress(25);check(actions.calls==0,"programmatic slider not a user change");
        ((Switch)root.findViewWithTag("sketch-setup-shake")).performClick();apply.performClick();reset.performClick();root.findViewWithTag("sketch-setup-guide").performClick();check(actions.calls==4,"explicit control calls exact actions");
        view.setState(new SketchpadSettingsState(18,36,0xFF00AA44,0xFF161A20,false,true,true));
        for(String tag:new String[]{"sketch-setup-shake","sketch-setup-brush-size","sketch-setup-eraser-size","sketch-setup-brush-color","sketch-setup-background","sketch-setup-reset","sketch-setup-apply"})check(!root.findViewWithTag(tag).isEnabled(),"saving disables edit "+tag);
        check(Arrays.equals(before,nativeView.exportSketchDocument()),"draft/background/reset/input leave synthetic drawing unchanged");
        view.setState(new SketchpadSettingsState(8,20,0xFF3285EF,0xFFF7F7F4,true,true,false));preview.style(styles,0);measure(root,width,height);
        if(width==540||width==1440||width==1920)save(root,width,height,"sketch594-"+width+".png");
        if(width==540&&height==690){
            view.setPracticeState(true,true,true,false,false,"");measure(root,width,height);
            View finish=view.findViewWithTag("sketch-practice-finish"),stop=view.findViewWithTag("sketch-practice-start");
            check(finish.getVisibility()==View.VISIBLE&&absoluteY(finish)+finish.getHeight()<=height
                    &&absoluteY(stop)+stop.getHeight()<=height,"finish and Stop drawing fit beneath the full header in short Portrait");
            save(root,width,height,"sketch-portrait-finish.png");
        }
        view.release();preview.release();
    }
    private void starfield(){
        Context c=context(1440,1080);ToolkitStarfield bg=new ToolkitStarfield(c);bg.setBounds(0,0,1440,1080);
        Bitmap a=Bitmap.createBitmap(1440,1080,Bitmap.Config.ARGB_8888),b=Bitmap.createBitmap(1440,1080,Bitmap.Config.ARGB_8888);bg.draw(new Canvas(a));bg.draw(new Canvas(b));check(a.sameAs(b),"starfield deterministic, no animation state");
        int points=0;for(int y=8;y<1080-8;y++)for(int x=8;x<1440-8;x++){int color=a.getPixel(x,y);if(Color.red(color)>30)points++;}
        check(points>150,"static star image remains visible");a.recycle();b.recycle();
    }
    private void activity()throws Exception{
        byte[] original=SketchDocumentStore.load(getTargetContext());int[] preferences=AppPreferences.getSketchSettings(getTargetContext());
        host=startActivitySync(new Intent(getTargetContext(),SketchpadSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));waitForIdleSync();
        main(()->{check(!host.isFinishing(),"real page launches");SketchpadSettingsModel m=(SketchpadSettingsModel)field(host,"model");m.change(0,m.values()[0]==39?38:39);check((boolean)invoke(host,"hasUnsavedChanges"),"actual Back sees draft");
            SketchpadSettingsView view=(SketchpadSettingsView)field(host,"content");int color=m.values()[2];
            invoke(view,"showColorDialog",boolean.class,true);Dialog dialog=(Dialog)field(view,"colorDialog");check(dialog!=null&&dialog.isShowing(),"custom color dialog opens on real page");
            View decor=dialog.getWindow().getDecorView();EditText input=findEdit(decor);Button use=findButton(decor,"Use color");input.setText("#123");check(!use.isEnabled(),"invalid custom hex cannot apply");
            input.setText("#1A2B3C");check(use.isEnabled(),"six-digit custom hex accepted");findButton(decor,"Cancel").performClick();check(m.values()[2]==color,"custom color Cancel preserves draft");
            invoke(view,"showColorDialog",boolean.class,true);dialog=(Dialog)field(view,"colorDialog");decor=dialog.getWindow().getDecorView();findEdit(decor).setText("#1A2B3C");findButton(decor,"Use color").performClick();check(m.values()[2]==0xFF1A2B3C,"custom color updates only the draft");
            check(field(host,"observer")!=null,"visible page watches private document");Bundle state=new Bundle();invoke(host,"onSaveInstanceState",Bundle.class,state);
            check(state.getIntArray("sketch_setup_draft").length==7,"state stores scalar style only");
            Parcel parcel=Parcel.obtain();parcel.writeBundle(state);check(parcel.marshall().length<10000,"drawing never serialized into saved state");parcel.recycle();});
        Activity old=host;ActivityMonitor monitor=addMonitor(SketchpadSettingsActivity.class.getName(),null,false);main(old::recreate);host=waitForMonitorWithTimeout(monitor,7000);removeMonitor(monitor);check(host!=null&&host!=old,"actual page recreated");waitForIdleSync();
        main(()->{check((boolean)invoke(host,"hasUnsavedChanges"),"recreation retains draft");check(ToolkitNavigation.parentFor(host.getClass())==WidgetDeckSettingsActivity.class,"Back parent is Widget Deck");
            host.onBackPressed();check(!host.isFinishing(),"Back protects unsaved draft");Object warning=field(host,"discardDialog");check(warning instanceof AlertDialog&&((AlertDialog)warning).isShowing(),"actual unsaved confirmation shown");((AlertDialog)warning).getButton(AlertDialog.BUTTON_NEGATIVE).performClick();host.finish();});waitForIdleSync();
        check(field(host,"observer")==null,"leaving stops private document observation");
        check(Arrays.equals(original,SketchDocumentStore.load(getTargetContext()))&&Arrays.equals(preferences,AppPreferences.getSketchSettings(getTargetContext())),"open/edit/recreate/Cancel/close preserve actual drawing and preferences");host=null;
    }
    private static final class Store implements SketchpadSettingsModel.Store{int saves,pushes;boolean success=true;public boolean save(int[] v){saves++;return success;}public void push(){pushes++;}}
    private static final class Actions implements SketchpadSettingsView.Actions{int calls,toggles,tool,toolChanges;public void brushSize(int v){calls++;}public void eraserSize(int v){calls++;}public void brushColor(int v){calls++;}public void backgroundColor(int v){calls++;}public void shake(boolean v){calls++;}public void apply(){calls++;}public void reset(){calls++;}public void guide(){calls++;}public void practiceToggle(){toggles++;}public void practiceTool(int v){tool=v;toolChanges++;}}
    private byte[] syntheticDrawing()throws Exception{Bitmap b=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);Paint p=new Paint(3);p.setColor(0xFF3285EF);p.setStrokeWidth(7);p.setStyle(Paint.Style.STROKE);Path wave=new Path();wave.moveTo(100,215);wave.cubicTo(140,140,235,300,315,180);c.drawPath(wave,p);ByteArrayOutputStream bytes=new ByteArrayOutputStream();b.compress(Bitmap.CompressFormat.PNG,100,bytes);b.recycle();return bytes.toByteArray();}
    private Context context(int width,int height){Context base=getTargetContext();android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();metrics.setTo(base.getResources().getDisplayMetrics());metrics.widthPixels=width;metrics.heightPixels=height;
        Resources resources=new Resources(base.getAssets(),metrics,new Configuration(base.getResources().getConfiguration())){@Override public android.util.DisplayMetrics getDisplayMetrics(){return metrics;}};
        WindowManager wm=(WindowManager)Proxy.newProxyInstance(WindowManager.class.getClassLoader(),new Class[]{WindowManager.class},(p,m,a)->{if(m.getName().equals("getCurrentWindowMetrics")||m.getName().equals("getMaximumWindowMetrics"))return new WindowMetrics(new Rect(0,0,width,height),WindowInsets.CONSUMED);throw new AssertionError(m.getName());});
        return new ContextWrapper(base){@Override public Resources getResources(){return resources;}@Override public Context getApplicationContext(){return this;}@Override public SharedPreferences getSharedPreferences(String n,int m){return base.getSharedPreferences("sketch594_fixture_"+n,m);}@Override public Object getSystemService(String n){return WINDOW_SERVICE.equals(n)?wm:(DISPLAY_SERVICE.equals(n)||SENSOR_SERVICE.equals(n)||VIBRATOR_SERVICE.equals(n)||"vibrator_manager".equals(n))?null:super.getSystemService(n);}@Override public Display getDisplay(){throw new UnsupportedOperationException("Synthetic window");}};
    }
    private void validate(View v,int left,int width,Context c){if(v.getVisibility()!=View.VISIBLE)return;int x=left+v.getLeft();if(v instanceof Button||v instanceof SeekBar||v instanceof Switch){check(x>=0&&x+v.getWidth()<=width,"control in horizontal bounds");check(v.getHeight()>=PodUi.dp(c,48),"48-unit control target");}if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)validate(group.getChildAt(i),x,width,c);}
    private static int absoluteY(View v){int y=0;for(View q=v;q!=null;q=q.getParent() instanceof View parent?parent:null)y+=q.getTop();return y;}
    private static EditText findEdit(View v){if(v instanceof EditText edit)return edit;if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){EditText found=findEdit(group.getChildAt(i));if(found!=null)return found;}return null;}
    private static Button findButton(View v,String label){if(v instanceof Button button&&label.contentEquals(button.getText()))return button;if(v instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++){Button found=findButton(group.getChildAt(i),label);if(found!=null)return found;}return null;}
    private void measure(View v,int w,int h){for(int i=0;i<3;i++){v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));v.layout(0,0,w,h);}}
    private void save(View v,int w,int h,String name)throws Exception{Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));try(FileOutputStream out=new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null),name))){b.compress(Bitmap.CompressFormat.PNG,100,out);}b.recycle();}
    private static Object field(Object owner,String name)throws Exception{for(Class<?> t=owner.getClass();t!=null;t=t.getSuperclass())try{Field f=t.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}catch(NoSuchFieldException ignored){}throw new NoSuchFieldException(name);}
    private static Object invoke(Object owner,String name)throws Exception{for(Class<?> t=owner.getClass();t!=null;t=t.getSuperclass())try{Method m=t.getDeclaredMethod(name);m.setAccessible(true);return m.invoke(owner);}catch(NoSuchMethodException ignored){}throw new NoSuchMethodException(name);}
    private static Object invoke(Object owner,String name,Class<?> type,Object value)throws Exception{for(Class<?> t=owner.getClass();t!=null;t=t.getSuperclass())try{Method m=t.getDeclaredMethod(name,type);m.setAccessible(true);return m.invoke(owner,value);}catch(NoSuchMethodException ignored){}throw new NoSuchMethodException(name);}
    private interface Work{void run()throws Exception;}private void main(Work w)throws Exception{AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{w.run();}catch(Throwable t){error.set(t);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private void check(boolean result,String message){if(!result)throw new AssertionError(message);checks++;}
}
