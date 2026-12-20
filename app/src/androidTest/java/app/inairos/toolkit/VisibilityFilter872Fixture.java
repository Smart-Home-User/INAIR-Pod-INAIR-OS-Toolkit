package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Actual arrangement screens, with one hidden page, shortcut, and gesture supplied by the grid fixture. */
final class VisibilityFilter872Fixture {
    private static final String[] LABELS={"All","Shown","Hidden"};
    private final Instrumentation inst;
    private final Activity page;
    private final boolean widgets;
    private final View root;
    private int checks;

    private VisibilityFilter872Fixture(Instrumentation inst,Activity page,boolean widgets) {
        this.inst=inst;this.page=page;this.widgets=widgets;root=page.getWindow().getDecorView();
    }

    static int run(Instrumentation inst,Activity page,boolean widgets) throws Exception {
        VisibilityFilter872Fixture fixture=new VisibilityFilter872Fixture(inst,page,widgets);
        fixture.inspect();return fixture.checks;
    }

    private void inspect() throws Exception {
        String[] grids=widgets?new String[]{"widget-page-rows","widget-shortcut-rows"}:new String[]{"gesture-mode-rows"};
        int[] totals=new int[grids.length];
        inst.setInTouchMode(true);
        for(int i=0;i<3;i++) {
            final int selection=i;
            ui(()->{
                TextView tab=tab(selection);
                if(selection!=0)check(tab.performClick(),"Switch to "+LABELS[selection]);
                ScrollView scroll=root.findViewWithTag(widgets?"widget-deck-scroll":"gesture-modes-scroll");
                scroll.scrollTo(0,0);
            });
            verifyTabsAtDraw(selection);
            ui(()->{
                View hint=root.findViewWithTag(widgets?"widget-filter-hint":"gesture-modes-filter-hint");
                check(hint.isShown()==(selection!=0),"Reorder hint only in filtered lists");
                if(selection!=0)check(((TextView)hint).getCurrentTextColor()==PodUi.SECONDARY,"Reorder hint keeps its neutral ink");
                for(int g=0;g<grids.length;g++) {
                    ViewGroup rows=root.findViewWithTag(grids[g]);
                    if(selection==0)totals[g]=rows.getChildCount();
                    int expected=switch(selection) {case 1->totals[g]-1;case 2->1;default->totals[g];};
                    check(totals[g]>1&&rows.getChildCount()==expected,"Native "+grids[g]+" "+LABELS[selection]
                            +" row count: expected "+expected+", found "+rows.getChildCount());
                    String prefix=widgets?(g==0?"Pages · ":"Navigation shortcuts - "):"Modes · ";
                    String expectedHeading=prefix+(totals[g]-1)+" shown, 1 hidden";
                    String actualHeading=countHeading(root,prefix);
                    check(expectedHeading.equals(actualHeading),"Live "+grids[g]+" counts: expected "+expectedHeading+", found "+actualHeading);
                    String hidden=widgets?(g==0?"widget-page-":"widget-shortcut-")+WidgetPages.WALLPAPER:"gesture-mode-DRAW";
                    check((rows.findViewWithTag(hidden)!=null)==(selection!=1),"The known hidden item follows its filter");
                    if(selection!=0)for(int j=0;j<rows.getChildCount();j++) {
                        WidgetPageRow row=(WidgetPageRow)rows.getChildAt(j);
                        check(!row.up.isEnabled()&&!row.down.isEnabled()&&!row.rowUp.isEnabled()&&!row.rowDown.isEnabled(),
                                "Filtered modes, pages and shortcuts cannot be reordered");
                    }
                }
            });
            String suffix=LABELS[selection].toLowerCase(java.util.Locale.ROOT);
            shot((widgets?"widget-":"gesture-")+suffix);
            if(widgets) {
                ui(()->{
                    View section=root.findViewWithTag("widget-shortcut-section");
                    ScrollView scroll=root.findViewWithTag("widget-deck-scroll");
                    int[] sectionAt=new int[2],scrollAt=new int[2];
                    section.getLocationInWindow(sectionAt);scroll.getLocationInWindow(scrollAt);
                    scroll.scrollBy(0,sectionAt[1]-scrollAt[1]-scroll.getPaddingTop());
                });
                inst.waitForIdleSync();
                shot("shortcut-"+suffix);
            }
        }
        ui(()->check(tab(0).performClick(),"Return to All"));
        verifyTabsAtDraw(0);
        ui(()->{
            WidgetVisibilityFilter filter=(WidgetVisibilityFilter)tab(0).getParent();
            filter.setEnabled(false);
            check(!tab(0).isEnabled()&&tab(0).getCurrentTextColor()==PodUi.DISABLED_TEXT,"Disabled filters retain the selected item with subdued text");
            filter.setEnabled(true);
        });
        verifyTabsAtDraw(0);
    }

    private String countHeading(View view,String prefix) {
        if(view instanceof TextView text) {
            String label=text.getText().toString().replace('\u00a0',' ');
            if(label.startsWith(prefix))return label;
        }
        if(view instanceof ViewGroup parent)for(int i=0;i<parent.getChildCount();i++) {
            String found=countHeading(parent.getChildAt(i),prefix);
            if(found!=null)return found;
        }
        return null;
    }

    private void verifyTabsAtDraw(int selection) throws InterruptedException {
        CountDownLatch drawn=new CountDownLatch(1);
        Throwable[] failure={null};
        ViewTreeObserver.OnPreDrawListener probe=new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                root.getViewTreeObserver().removeOnPreDrawListener(this);
                try {verifyTabs(selection);}
                catch(Throwable e) {failure[0]=e;}
                finally {drawn.countDown();}
                return true;
            }
        };
        ui(()->{
            root.getViewTreeObserver().addOnPreDrawListener(probe);
            root.postInvalidateOnAnimation();
        });
        try {
            if(!drawn.await(10,TimeUnit.SECONDS))
                throw new AssertionError(page.getClass().getSimpleName()+" did not draw "+LABELS[selection]);
        } finally {
            ui(()->root.getViewTreeObserver().removeOnPreDrawListener(probe));
        }
        if(failure[0]!=null)throw new AssertionError(failure[0].getMessage(),failure[0]);
    }

    private void verifyTabs(int selection) {
        int normal=ColorUtils.blendARGB(PodUi.SECONDARY,PodUi.TEXT,.14f);
        int selected=ColorUtils.blendARGB(PodUi.TEXT,PodUi.CYAN,.22f);
        int min=PodUi.dp(page,48);
        TextView active=tab(selection);
        check(LABELS[selection].contentEquals(active.getText()),"Selected filter shows only its label");
        WidgetVisibilityFilter rail=(WidgetVisibilityFilter)active.getParent();
        GradientDrawable base=(GradientDrawable)rail.getBackground();
        check(base.getColor().getDefaultColor()==0xC51D2228,"The shared smoky rail matches the native filter");
        for(int i=0;i<3;i++) {
            TextView v=tab(i);boolean on=i==selection;
            check(v.isSelected()==on&&v.isClickable()&&v.isFocusable(),"Filter keeps focus and click actions with one selection");
            check(Math.abs(v.getWidth()-active.getWidth())<=1&&v.getHeight()>=min&&v.getWidth()>=min,"Equal full-height tab targets");
            AccessibilityNodeInfo info=v.createAccessibilityNodeInfo();
            check("android.widget.RadioButton".contentEquals(info.getClassName())&&info.isCheckable()&&info.isChecked()==on
                    &&LABELS[i].contentEquals(info.getText())&&info.getContentDescription().toString().startsWith(LABELS[i]+" ")
                    &&!info.getContentDescription().toString().contains("✓"),"Plain accessible radio label and checked state");
            check(LABELS[i].contentEquals(v.getText()),"Each filter shows only its label");
            Layout label=v.getLayout();
            check(label!=null&&label.getLineCount()==1,page.getClass().getSimpleName()+" draws a single "+LABELS[i]+" label");
            float labelCenter=v.getTotalPaddingLeft()+(label.getLineLeft(0)+label.getLineRight(0))/2;
            check(Math.abs(labelCenter-v.getWidth()/2f)<=1,"Filter label stays centered when selected or unselected");
            int[] rest=on?new int[]{android.R.attr.state_enabled,android.R.attr.state_selected}:new int[]{android.R.attr.state_enabled};
            check(v.getTextColors().getColorForState(rest,0)==(on?selected:normal),"Native resting text colors");
        }
        Drawable background=active.getBackground();
        int[] actual=background.getState().clone();
        try {
            background.setState(new int[]{android.R.attr.state_enabled,android.R.attr.state_selected});
            Drawable rest=background.getCurrent();
            check(rest instanceof InsetDrawable,"Selected fill is inset inside the complete hit target");
            Rect padding=new Rect();rest.getPadding(padding);
            check(padding.left==PodUi.dp(page,3)&&padding.top==padding.left&&padding.right==padding.left&&padding.bottom==padding.left,
                    "Selected fill uses equal three-unit insets");
            GradientDrawable fill=(GradientDrawable)((InsetDrawable)rest).getDrawable();
            check(fill.getColor().getDefaultColor()==ColorUtils.setAlphaComponent(ColorUtils.blendARGB(0xFF182025,PodUi.CYAN,.21f),230),
                    "The selected fill is the mockup's translucent cyan");
            for(int interaction:new int[]{android.R.attr.state_focused,android.R.attr.state_hovered,android.R.attr.state_pressed}) {
                background.setState(new int[]{android.R.attr.state_enabled,android.R.attr.state_selected,interaction});
                check(background.getCurrent()!=rest,"Focus, hover and press expose distinct native states");
            }
        } finally {background.setState(actual);}
    }

    private TextView tab(int i) {return root.findViewWithTag("widget-filter-"+LABELS[i].toLowerCase(java.util.Locale.ROOT));}
    private void ui(Runnable work) {
        Throwable[] error={null};inst.runOnMainSync(()->{try{work.run();}catch(Throwable t){error[0]=t;}});
        if(error[0]!=null)throw new AssertionError(error[0].getMessage(),error[0]);
    }
    private void shot(String name) throws Exception {
        // Pre-draw verifies layout; the system screenshot reads the frame presented to the display.
        CountDownLatch presented=new CountDownLatch(1);
        ui(()->{
            Runnable nextRefresh=()->root.postOnAnimation(()->root.postOnAnimation(presented::countDown));
            if(root.isHardwareAccelerated())root.getViewTreeObserver().registerFrameCommitCallback(nextRefresh);
            else nextRefresh.run();
            root.postInvalidateOnAnimation();
        });
        if(!presented.await(10,TimeUnit.SECONDS))throw new AssertionError("No frame committed for filter-"+name);
        Bitmap bitmap=inst.getUiAutomation().takeScreenshot();
        check(bitmap!=null,"Capture native filter");
        try {
            File dir=new File(page.getExternalFilesDir(null),"audit/872");
            check(dir.isDirectory()||dir.mkdirs(),"Create filter evidence directory");
            try(FileOutputStream out=new FileOutputStream(new File(dir,"filter-"+name+".png"))){
                check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out),"Save native filter");
            }
        } finally {bitmap.recycle();}
    }
    private void check(boolean ok,String message) {if(!ok)throw new AssertionError(message);checks++;}
}
