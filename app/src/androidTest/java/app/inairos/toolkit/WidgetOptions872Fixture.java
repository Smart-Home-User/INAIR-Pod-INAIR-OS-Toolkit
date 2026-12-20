package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.Button;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;

/** Measures the real option cards and visits the existing read-only help/choice screens through Cancel. */
final class WidgetOptions872Fixture {
    private static final String[] TITLES={"Pod widget startup","Pod wake behavior","Page indicator on Pod","Status row on Pod",
            PodVolumeOverlaySettings.TITLE,"Screenshots on Pod"};
    private static final String[] HELP={"widget-startup-help","widget-wake-help","widget-indicator-help","widget-status-help",
            null,"widget-screenshots-help"};
    private static final String[][] HELP_TOPICS={
            {"Off","Standard","Preferred Widget","Display over other apps","Shizuku","Root selected in Toolkit","Start on boot",
                    "no external display","Current service setup"},
            {"Preferred Widget","unlocked","Miracast","service","Shizuku","Root"},
            {"arrows","page number","Always","3 seconds","Off","volume buttons","first page","Widget setup"},
            {"battery","Wi-Fi","3 seconds","Back","Close","Widget setup"}, {},
            {"both volume buttons","2 seconds","countdown finishes","release both to save","no external display",
                    "Pictures/INAIR Toolkit","Round","With Pod frame","private info"}};
    private final Instrumentation inst;
    private final Activity page;
    private final View root;
    private final ViewGroup options;
    private int checks;

    private WidgetOptions872Fixture(Instrumentation inst,Activity page) {
        this.inst=inst;this.page=page;root=page.getWindow().getDecorView();
        options=root.findViewWithTag("widget-options");
    }

    static int run(Instrumentation inst,Activity page) throws Exception {
        WidgetOptions872Fixture fixture=new WidgetOptions872Fixture(inst,page);
        fixture.inspect();return fixture.checks;
    }

    private void inspect() throws Exception {
        int method=WidgetStartup.method(page);
        long revision=WidgetStartup.revision(page);
        inst.setInTouchMode(true);
        ui(this::geometry);
        visitHelp("widget-pages-help","Pages",null,"Preview","gear","eye","star","Preferred Widget","arrows","Reset page order","Show all pages");
        visitHelp("widget-shortcuts-help","Navigation shortcuts",null,"Widget Navigation","eye","widget page","arrows",
                "Show all shortcuts","Reset shortcut order");
        scrollTo(options.getChildAt(2));shot("middle");
        scrollTo(options.getChildAt(options.getChildCount()-1));shot("bottom");
        for(int i=0;i<HELP.length;i++) {
            if(HELP[i]==null)continue;
            scrollTo(options.getChildAt(i));
            visitHelp(HELP[i],TITLES[i],i==0?"help":null,HELP_TOPICS[i]);
        }
        scrollTo(options.getChildAt(0));shot("top");
        ui(()->check(dialogWith("Done")==null&&root.findViewWithTag("widget-startup-method").performClick(),
                "Close help and open native startup method choices"));
        settle();
        ui(()->{
            View menu=dialogWith("Startup method");
            check(menu!=null&&findText(menu,"Off")!=null&&findText(menu,"Standard — no root needed")!=null
                    &&findText(menu,"Root startup script — root required")!=null,"The original three startup choices are available");
        });
        shot("method");
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);settle();
        ui(()->check(dialogWith("Startup method")==null&&!page.isFinishing()&&method==WidgetStartup.method(page)
                &&revision==WidgetStartup.revision(page),"Cancel leaves the startup method and its revision unchanged"));
    }

    private void visitHelp(String tag,String title,String image,String... topics) throws Exception {
        ui(()->{
            View help=root.findViewWithTag(tag);
            check(help!=null&&help.isShown()&&help.isEnabled(),"Visible "+title+" help control");
            help.requestRectangleOnScreen(new Rect(0,0,help.getWidth(),help.getHeight()),true);
        });
        settle();
        ui(()->check(root.findViewWithTag(tag).performClick(),"Open "+title+" help"));
        settle();
        ui(()->{
            View dialog=dialogWith("Done");
            check(dialog!=null&&findText(dialog,title)!=null,"The corresponding help dialog opens: "+title);
            TextView message=dialog.findViewById(android.R.id.message);
            check(message!=null,"A help message is displayed for "+title);
            String displayed=message.getText().toString().replace('\u00a0',' ').toLowerCase(Locale.ROOT);
            for(String topic:topics)check(displayed.contains(topic.toLowerCase(Locale.ROOT)),title+" help explains "+topic);
        });
        if(image!=null)shot(image);
        ui(()->check(findText(dialogWith("Done"),"Done").performClick(),"Close "+title+" help"));
        settle();
    }

    private void geometry() {
        check(options!=null&&findText(options,TITLES[0])!=null,"Widget Deck uses the Pod widget startup heading");
        check(findText(root.findViewWithTag("toolkit-page-subtitle"),"For the INAIR Pod screen when no external display is connected.")!=null,
                "Widget Deck explains the Pod screen and external-display condition");
        check(options.getChildCount()==TITLES.length,"All six option cards are present");
        for(int i=0;i<TITLES.length;i++) {
            ViewGroup card=(ViewGroup)options.getChildAt(i);
            ViewGroup strip=card.findViewWithTag("widget-option-strip"),body=card.findViewWithTag("widget-option-body");
            check(strip!=null&&body!=null&&strip.getParent()==card&&body.getParent()==card,"Each option uses a header and body");
            check(card.getLeft()==0&&card.getWidth()==options.getWidth(),"Cards align with both pane edges");
            check(strip.getLeft()==0&&strip.getWidth()==card.getWidth()&&strip.getTop()==0&&body.getTop()==strip.getBottom(),
                    "The header runs across the card directly above its contents");
            check(strip.getBackground() instanceof ColorDrawable fill&&fill.getColor()==AllSettingsActivity.STRIP_FILL,
                    "The option uses the muted All settings header tint");
            if(i>0)check(Math.abs(card.getTop()-options.getChildAt(i-1).getBottom()-dp(12))<=1,"Consistent gaps between cards");
            check(body.getPaddingLeft()==dp(16)&&body.getPaddingRight()==dp(16)&&body.getPaddingTop()==dp(12)
                    &&body.getPaddingBottom()==dp(12),"All option bodies share horizontal and vertical padding");
            int previousBottom=-1;
            for(int j=0;j<body.getChildCount();j++) {
                View child=body.getChildAt(j);
                if(child.getVisibility()==View.GONE)continue;
                int inset="widget-startup-method".equals(child.getTag())?dp(6):0;
                check(Math.abs(child.getTop()+inset-(previousBottom<0?body.getPaddingTop():previousBottom+dp(8)))<=1,
                        "Visible option rows have an even eight-unit gap");
                previousBottom=child.getBottom()-inset;
            }
            check(previousBottom>0&&Math.abs(body.getHeight()-previousBottom-body.getPaddingBottom())<=1,
                    "The last visible row keeps the same bottom inset");
            TextView title=findText(strip,TITLES[i]);
            check(title!=null&&title.isAccessibilityHeading()&&Math.abs(title.getTextSize()-14f*PodUi.scale(page))<1
                    &&bounds(title).left-bounds(card).left==dp(16)&&strip.getHeight()>=dp(48),
                    "Card title and controls align to the same column");
            if(title instanceof android.widget.Switch)
                check(title.isClickable()&&title.isFocusable()&&title.getHeight()>=dp(48),"Header switch retains its own 48-unit target");
            if(i==0&&root.getWidth()>=root.getHeight())
                check(title.getLayout()!=null&&title.getLayout().getLineCount()==1&&title.getLayout().getEllipsisCount(0)==0,
                        "Landscape shows the complete Pod widget startup title on one line");
            if(HELP[i]!=null) {
                View help=strip.findViewWithTag(HELP[i]);
                check(help!=null&&help.isClickable()&&help.isFocusable()&&help.getWidth()>=dp(48)&&help.getHeight()>=dp(48),
                        "Header help has its own 48-unit target");
                int ringInset=bounds(strip).right-bounds(help).right+rightInkInset(help);
                int titleInset=bounds(title).left-bounds(strip).left;
                check(Math.abs(ringInset-titleInset)<=1&&bounds(title).right<=bounds(help).left,
                        "Help icon ring matches the title edge inset: ring="+ringInset+", title="+titleInset);
            }
        }
        ViewGroup wake=options.getChildAt(1).findViewWithTag("widget-option-body");
        ViewGroup indicatorBody=options.getChildAt(2).findViewWithTag("widget-option-body");
        check(wake.getChildCount()==1&&wake.getChildAt(0)==wake.findViewWithTag("widget-wake-switch"),
                "The wake switch stands alone with its prerequisites in help");
        check(indicatorBody.getChildCount()==1&&indicatorBody.getChildAt(0)==indicatorBody.findViewWithTag("widget-indicator-selector"),
                "The page indicator control stands alone with its navigation instructions in help");
        check(findText(options.getChildAt(4),PodVolumeOverlaySettings.SUMMARY)!=null,"Volume explains the built-in interface and display condition");
        ViewGroup shots=options.getChildAt(5).findViewWithTag("widget-option-body");
        check(shots.getChildCount()==2&&findText(shots,WidgetScreenshotSettings.STYLE_TITLE)!=null
                &&shots.findViewWithTag("widget-deck-screenshot-note")==null,"Screenshots keeps the style control without the duplicate display note");
        TextView privacy=findText(shots,WidgetScreenshotSettings.PRIVACY);
        check(privacy!=null&&privacy.getCurrentTextColor()==PodUi.WARNING,"The screenshot privacy warning remains visible in amber");
        int selected=WidgetStartup.method(page);
        TextView startupStatus=root.findViewWithTag("widget-startup-status");
        check(startupStatus.getVisibility()==(selected==WidgetStartupPolicy.STANDARD||selected==WidgetStartupPolicy.ROOT_SCRIPT?View.VISIBLE:View.GONE),
                "Startup keeps status available for methods with permissions or helper state");
        if(startupStatus.getVisibility()==View.VISIBLE) {
            String status=startupStatus.getText().toString().replace('\u00a0',' ');
            check(status.contains(selected==WidgetStartupPolicy.STANDARD?"Display over other apps":"Root startup helper"),
                    "The startup status describes the selected method's permission or helper");
        }
        Button startup=root.findViewWithTag("widget-startup-method");
        ViewGroup indicator=root.findViewWithTag("widget-indicator-selector");
        View reference=indicator.getChildAt(0);
        check(startup.getHeight()>=dp(48)&&startup.isClickable()&&startup.isFocusable(),"Startup selector retains a 48-unit hit target");
        Drawable background=startup.getBackground();
        check(background instanceof InsetDrawable,"Startup has a compact visible plate inside its larger target");
        Rect plate=((InsetDrawable)background).getDrawable().getBounds();
        check(plate.top==dp(6)&&startup.getHeight()-plate.bottom==dp(6),"The startup plate keeps six-unit optical insets");
        check(startup.getCompoundDrawablesRelative()[2]!=null,"Startup and the other methods show a disclosure chevron");
        check(restFill(startup)==restFill(reference),"Startup and Page indicator use the same resting dropdown fill");
        WidgetStartupControls standard=new WidgetStartupControls(page);
        check(findText(standard,"Open Pod widgets at startup")!=null&&standard.findViewWithTag("widget-option-strip")==null
                &&!(standard.findViewWithTag("widget-startup-method").getBackground() instanceof InsetDrawable),
                "The shared startup card outside Widget Deck keeps its original title and button");
    }

    private static int rightInkInset(View view) {
        Bitmap ink=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
        try {
            view.draw(new Canvas(ink));
            for(int x=ink.getWidth()-1;x>=0;x--)
                for(int y=0;y<ink.getHeight();y++)
                    if(android.graphics.Color.alpha(ink.getPixel(x,y))>=128)return ink.getWidth()-x-1;
            throw new AssertionError("Help icon has no visible ring");
        } finally {ink.recycle();}
    }

    private int restFill(View view) {
        Drawable background=view.getBackground();
        int[] state=background.getState().clone();
        Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
        try {
            background.setState(new int[]{android.R.attr.state_enabled});
            background.draw(new Canvas(bitmap));
            int color=bitmap.getPixel(bitmap.getWidth()/2,bitmap.getHeight()/2);
            check(android.graphics.Color.alpha(color)>0,"The dropdown plate has visible fill");
            return color;
        } finally {background.setState(state);bitmap.recycle();}
    }

    private void scrollTo(View card) {
        ui(()->{
            ScrollView scroll=scrollFor(card);
            scroll.scrollBy(0,bounds(card).top-bounds(scroll).top-scroll.getPaddingTop());
        });
        settle();
    }
    private static ScrollView scrollFor(View card) {
        for(View v=card;v.getParent() instanceof View parent;v=parent)
            if(parent instanceof ScrollView scroll)return scroll;
        throw new AssertionError("Options must remain inside a scrollable pane");
    }

    private static Rect bounds(View view) {
        int[] xy=new int[2];view.getLocationInWindow(xy);return new Rect(xy[0],xy[1],xy[0]+view.getWidth(),xy[1]+view.getHeight());
    }
    private View dialogWith(String text) {
        for(View window:WindowInspector.getGlobalWindowViews())
            if(window!=root&&window.isShown()&&findText(window,text)!=null)return window;
        return null;
    }
    private static TextView findText(View view,String expected) {
        if(view instanceof TextView text&&expected.equals(text.getText().toString().replace('\u00a0',' ')))return text;
        if(view instanceof ViewGroup parent)for(int i=0;i<parent.getChildCount();i++) {
            TextView found=findText(parent.getChildAt(i),expected);if(found!=null)return found;
        }
        return null;
    }
    private void settle() {inst.waitForIdleSync();SystemClock.sleep(150);inst.waitForIdleSync();}
    private void shot(String suffix) throws Exception {
        Bitmap bitmap=inst.getUiAutomation().takeScreenshot();check(bitmap!=null,"Capture the native Widget Deck");
        try {saveShot(bitmap,suffix);} finally {bitmap.recycle();}
    }
    private void saveShot(Bitmap bitmap,String suffix) throws Exception {
        File dir=new File(page.getExternalFilesDir(null),"audit/872");
        check(dir.isDirectory()||dir.mkdirs(),"Create widget options evidence directory");
        try(FileOutputStream out=new FileOutputStream(new File(dir,"widget-options-"+suffix+".png"))){
            check(bitmap.compress(Bitmap.CompressFormat.PNG,100,out),"Save the Widget Deck screenshot");
        }
    }
    private int dp(int value){return PodUi.dp(page,value);}
    private void check(boolean ok,String message){if(!ok)throw new AssertionError(message);checks++;}
    private void ui(Runnable work) {
        Throwable[] error={null};inst.runOnMainSync(()->{try{work.run();}catch(Throwable t){error[0]=t;}});
        if(error[0]!=null)throw new AssertionError(error[0].getMessage(),error[0]);
    }
}
