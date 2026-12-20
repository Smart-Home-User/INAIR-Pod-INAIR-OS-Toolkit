package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;

/**
 * Actual Activity measurement/render checks; run on an isolated emulator, not a live Pod.
 * Use a short emulator display (for example, `wm size 840x960`) so the real Activity
 * scrolls and its saved-scroll recreation check is exercised as well as offscreen sizing.
 */
public final class RemappingPageInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args) { super.onCreate(args); start(); }

    @Override public void onStart() {
        Bundle result = new Bundle();
        Activity activity = null;
        try {
            if (!android.os.Build.MODEL.contains("sdk") && !android.os.Build.FINGERPRINT.contains("generic"))
                throw new AssertionError("Use an isolated emulator for actual Activity tests");
            activity = startActivitySync(new Intent(getTargetContext(), ButtonRemappingActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            final Activity page = activity;
            final Throwable[] error = {null};
            runOnMainSync(() -> {
                try {
                    View root = page.findViewById(android.R.id.content).findViewWithTag("remapping-page");
                    ScrollView scroll = root.findViewWithTag("remapping-scroll");
                    View header = root.findViewWithTag("remapping-header");
                    View shortcut = root.findViewWithTag("remapping-service-shortcut");
                    View screenshotCard = root.findViewWithTag("remapping-widget-screenshots");
                    MatchedMappingCards cards = root.findViewWithTag("remapping-contexts");
                    check(root.findViewWithTag("remapping-external-mode") == null,
                            "No page-wide mode switch beside Pod-only mappings");
                    LinearLayout externalCard = root.findViewWithTag("remapping-external");
                    LinearLayout podCard = root.findViewWithTag("remapping-pod");
                    check(externalCard.getChildCount() == 4 && podCard.getChildCount() == 4,
                            "Each context keeps one header and three mappings");
                    for (int mapping = 1; mapping <= 3; mapping++) {
                        String externalText = ((TextView) externalCard.getChildAt(mapping)).getText().toString();
                        String podText = ((TextView) podCard.getChildAt(mapping)).getText().toString();
                        check(externalText.contains("Both window modes · 2D & 3D: ")||externalText.contains("Single-window · 2D")
                                        && externalText.contains("Multi-window · 2D"),
                                "External row summarizes equal choices or shows both distinct assignments");
                        check(!podText.contains("Single-window · 2D")
                                        && !podText.contains("Multi-window · 2D"),
                                "Pod-only row has no window-mode assignment");
                    }
                    check(descendant(shortcut,scroll), "shortcut belongs to scroll content");
                    check(ServiceShortcutHelp.INSTRUCTION.equals("Hold the touchscreen center and either volume button for 2 seconds, "
                            +"then release both to start or stop the INAIR OS Toolkit service."),"clear service shortcut instruction");
                    // Since build 649 the card shows the how-to as well as the requirement; details stay in help.
                    check(countText(shortcut,ServiceShortcutHelp.INSTRUCTION)==1
                            &&root.findViewWithTag("remapping-service-shortcut-help")!=null,
                            "how-to visible in the card, details reachable from help");
                    TextView serviceStatus=root.findViewWithTag("remapping-service-shortcut-status");
                    TextView serviceSwitch=root.findViewWithTag("remapping-service-shortcut-switch");
                    String serviceTitle=serviceSwitch==null?"":serviceSwitch.getText().toString();
                    boolean notAvailable=serviceTitle.endsWith("● Not available");
                    check(serviceStatus!=null&&descendant(serviceStatus,shortcut)
                            &&serviceTitle.startsWith(ServiceShortcutHelp.TITLE+"  ")
                            &&(serviceTitle.endsWith("● Ready")||notAvailable||serviceTitle.endsWith("○ Off")),
                            "status label sits beside the Service shortcut title");
                    check(notAvailable==(serviceStatus.getVisibility()==View.VISIBLE)
                            &&(!notAvailable||serviceStatus.getText().toString().replace('\u00a0',' ').endsWith(" isn't connected")),
                            "reason line only when the shortcut can't work");
                    check(countText(root,"Widgets or the Pod screen")==0,"screenshot summary line removed");
                    check(WidgetScreenshotSettings.TITLE.equals("Screenshots")
                            &&countText(screenshotCard,WidgetScreenshotSettings.TITLE)==1
                            &&countText(screenshotCard,WidgetScreenshotSettings.SUBTITLE)==1,
                            "The screenshot card identifies the Pod screen below its title");
                    check(countText(shortcut,ServiceShortcutHelp.REQUIREMENT)==0,"static requirement replaced");
                    check(countText(shortcut,"Start: 1 s · Stop: 2 s")==0,"timing shorthand removed from the card");
                    check(ServiceShortcutHelp.HELP_TEXT.contains("for 2 seconds. Release both to start or stop Toolkit")
                            &&ServiceShortcutHelp.HELP_TEXT.contains("Hold the center of the Pod screen"),"full timing and release instructions remain in help");
                    check(java.util.Arrays.equals(WidgetScreenshotSettings.STYLE_LABELS,new String[]{"Round","With Pod frame"}),
                            "screenshot styles named after the saved image");
                    ScreenshotStyleRow styleRow=(ScreenshotStyleRow)root.findViewWithTag("remapping-screenshot-style-row");
                    check(styleRow!=null&&styleRow.selector()==root.findViewWithTag("remapping-screenshot-style"),"style label and dropdown share one row view");
                    // No description on the card; the styles are explained in help.
                    check(styleRow.getChildCount()==2,"style row holds only the label and dropdown");
                    for(int style:new int[]{WidgetScreenshotSettings.STYLE_POD,WidgetScreenshotSettings.STYLE_ROUNDED}){
                        WidgetScreenshotSettings.saveStyle(getTargetContext(),style);styleRow.refresh();
                        check(styleRow.selector().selectedIndex()==style,"dropdown shows the saved style");
                        check(countText(root,WidgetScreenshotSettings.STYLE_DESCRIPTIONS[style])==0,"style description stays out of the card");
                    }
                    boolean shotsOn=WidgetScreenshotSettings.enabled(getTargetContext());
                    try {
                        WidgetScreenshotSettings.save(getTargetContext(),false);styleRow.refresh();
                        check(styleRow.selector().isEnabled()
                                &&((TextView)styleRow.getChildAt(0)).getCurrentTextColor()==PodUi.TEXT,
                                "Capture styles stays available for the camera when screenshots are off");
                        WidgetScreenshotSettings.save(getTargetContext(),true);styleRow.refresh();
                        check(styleRow.selector().isEnabled()
                                &&((TextView)styleRow.getChildAt(0)).getCurrentTextColor()==PodUi.TEXT,
                                "style row usable while screenshots are on");
                    } finally { WidgetScreenshotSettings.save(getTargetContext(),shotsOn);styleRow.refresh(); }
                    CharSequence help=WidgetScreenshotSettings.helpText(page);
                    String helpText=help.toString();
                    check(helpText.contains("Captures the Pod screen when neither an external display nor Miracast is connected."),
                            "Screenshot help names the Pod screen, external displays and Miracast");
                    check(!helpText.contains("Pod is used on its own")&&!helpText.contains("same setting"),
                            "button-takeover paragraph and same-setting sentence removed from help");
                    check(helpText.contains("Round: "+WidgetScreenshotSettings.STYLE_DESCRIPTIONS[0])
                            &&helpText.contains("With Pod frame: "+WidgetScreenshotSettings.STYLE_DESCRIPTIONS[1])
                            &&helpText.endsWith(WidgetScreenshotSettings.PRIVACY),"help lists both styles, privacy last");
                    android.text.Spanned spans=(android.text.Spanned)help;
                    check(spans.getSpans(0,help.length(),android.text.style.BulletSpan.class).length==2,"one bullet per style");
                    for(String name:WidgetScreenshotSettings.STYLE_LABELS){
                        int at=helpText.indexOf(name+":");
                        boolean bold=false, white=false;
                        for(android.text.style.StyleSpan span:spans.getSpans(at,at+1,android.text.style.StyleSpan.class))
                            bold|=span.getStyle()==android.graphics.Typeface.BOLD;
                        for(android.text.style.ForegroundColorSpan span:spans.getSpans(at,at+1,android.text.style.ForegroundColorSpan.class))
                            white|=span.getForegroundColor()==PodUi.TEXT;
                        check(bold&&white,"style name bold and white in help: "+name);
                    }
                    int[][] sizes = {{320,480}, {420,720}, {840,480}, {1280,480}, {1920,480}, {840,300}, {420,720}};
                    String[] names = {"narrow", "portrait", "landscape", "wide", "extra-wide", "short", "resized-portrait"};
                    for (int i=0; i<sizes.length; i++) {
                        scroll.scrollTo(0, 0);
                        int w=PodUi.dp(page,sizes[i][0]), h=PodUi.dp(page,sizes[i][1]);
                        root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                        root.layout(0,0,w,h);
                        ViewGroup headerRow = (ViewGroup) ((ViewGroup) header).getChildAt(0);
                        View back = headerRow.getChildAt(0);
                        View titleBox = headerRow.getChildAt(1);
                        check(headerRow.getLeft()==0 && headerRow.getWidth()==w
                                        && back.getLeft()==PodUi.dp(page,16)
                                        && titleBox.getLeft()-back.getRight()==PodUi.dp(page,16),
                                "Back, title, and description stay at left with balanced chevron space " + names[i]);
                        check(scroll.getTop()-header.getBottom()==PodUi.dp(page,11), "fixed-header gap " + names[i]);
                        check(scroll.getHeight()>=PodUi.dp(page,130), "scroll viewport too short " + names[i]);
                        boolean two=cards.getWidth()-cards.getPaddingLeft()-cards.getPaddingRight()>=PodUi.dp(page,720);
                        check(cards.getOrientation()==(two?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL), "measured breakpoint");
                        LinearLayout a=(LinearLayout)cards.getChildAt(0), b=(LinearLayout)cards.getChildAt(1);
                        check(a.getHeight()==b.getHeight(), "actual context cards differ " + names[i]);
                        View instructions = shortcut.findViewWithTag("remapping-service-shortcut-instruction");
                        check(instructions != null, "Service shortcut instruction uses a centered body");
                        View body = (View) instructions.getParent();
                        View serviceRow = shortcut.findViewWithTag("remapping-service-shortcut-row");
                        int upper = body.getTop() + instructions.getTop() - serviceRow.getBottom();
                        View lastLine = serviceStatus.getVisibility() == View.VISIBLE ? serviceStatus : instructions;
                        int lower = shortcut.getHeight() - body.getTop() - lastLine.getBottom();
                        check(Math.abs(upper - lower) <= 1 && upper >= shortcut.getPaddingBottom(),
                                "Service shortcut text has equal gaps above and below in " + names[i] + ": " + upper + "/" + lower);
                        if (two) {
                            check(shortcut.getWidth()==screenshotCard.getWidth()
                                            && shortcut.getHeight()==screenshotCard.getHeight(),
                                    "top card pair differs in size " + names[i]);
                            check(shortcut.getBottom()==screenshotCard.getBottom(),
                                    "top pair bottoms do not align " + names[i]);
                        }
                        for(int row=0;row<a.getChildCount();row++)
                            check(a.getChildAt(row).getHeight()==b.getChildAt(row).getHeight(), "actual row mismatch");
                        ScreenshotStyleRow fitted=(ScreenshotStyleRow)root.findViewWithTag("remapping-screenshot-style-row");
                        View selectorView=fitted.selector();
                        check(selectorView.getWidth()==Math.min(fitted.fittedSelectorWidth(),fitted.getWidth()),
                                "dropdown keeps its fitted width in every layout " + names[i]);
                        check(selectorView.getHeight()==PodUi.dp(page,ScreenshotStyleRow.HEIGHT_DP),
                                "dropdown is 36 units tall in every layout " + names[i]+": "+selectorView.getHeight());
                        View styleLabel=fitted.getChildAt(0);
                        boolean oneLine=fitted.getWidth()>=styleLabel.getMeasuredWidth()+PodUi.dp(page,12)+fitted.fittedSelectorWidth();
                        check(fitted.mode()==(oneLine?ScreenshotStyleRow.Mode.ROW:ScreenshotStyleRow.Mode.STACKED),
                                "style label and dropdown share a line whenever they fit " + names[i]);
                        check(selectorView.getRight()<=fitted.getWidth()
                                &&(fitted.mode()==ScreenshotStyleRow.Mode.STACKED||selectorView.getLeft()>styleLabel.getRight()),
                                "dropdown stays inside the card, right of its label on one line " + names[i]);
                        if(two)check(fitted.mode()==ScreenshotStyleRow.Mode.ROW,"side-by-side cards keep label and dropdown on one line " + names[i]);
                        check(cards.getRight()<=scroll.getWidth()-scroll.getPaddingRight(), "rail overlaps cards");
                        inspect(root);
                        Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                        try {
                            root.draw(new Canvas(image));
                            File dir=new File(getTargetContext().getExternalFilesDir(null),"ui"+BuildConfig.VERSION_CODE);
                            if(!dir.isDirectory()&&!dir.mkdirs())throw new AssertionError("Cannot create render directory");
                            try(FileOutputStream out=new FileOutputStream(new File(dir,"remapping-"+names[i]+".png"))){
                                image.compress(Bitmap.CompressFormat.PNG,100,out);
                            }
                        } finally { image.recycle(); }
                        if (i == 0 || i == 3) {
                            View edge = root.findViewWithTag("remapping-edge-holds");
                            Bitmap edgeImage = Bitmap.createBitmap(edge.getWidth(),
                                    edge.getHeight(), Bitmap.Config.ARGB_8888);
                            try {
                                edge.draw(new Canvas(edgeImage));
                                File dir = new File(getTargetContext().getExternalFilesDir(null),
                                        "ui" + BuildConfig.VERSION_CODE);
                                try (FileOutputStream out = new FileOutputStream(new File(dir,
                                        "edge-holds-" + names[i] + ".png"))) {
                                    check(edgeImage.compress(Bitmap.CompressFormat.PNG, 100, out),
                                            "Save synthetic edge card");
                                }
                            } finally { edgeImage.recycle(); }
                        }
                    }
                    // The Pod's landscape window (960x720) shows the whole page without scrolling.
                    int pw=PodUi.dp(page,960), ph=PodUi.dp(page,720);
                    for (int pass=0; pass<2; pass++) {
                        root.measure(View.MeasureSpec.makeMeasureSpec(pw,View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(ph,View.MeasureSpec.EXACTLY));
                        root.layout(0,0,pw,ph);
                    }
                    View pageContent=scroll.getChildAt(0);
                    check(pageContent.getHeight()<=scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom(),
                            "Pod landscape fits without scrolling: content="+pageContent.getHeight()+" viewport="+scroll.getHeight());
                    View touchZones=root.findViewWithTag("remapping-touch-zones");
                    View edgeReset=root.findViewWithTag("remapping-edge-reset");
                    check(touchZones.getHeight()>=PodUi.dp(page,36)&&edgeReset.getHeight()>=PodUi.dp(page,36)
                            &&touchZones.getTop()==edgeReset.getTop(),"compact edge actions stay on one row in landscape");
                    View styleDropdown=root.findViewWithTag("remapping-screenshot-style");
                    check(styleDropdown.getHeight()==edgeReset.getHeight(),
                            "screenshot style dropdown matches the Reset button height: "+styleDropdown.getHeight()+" vs "+edgeReset.getHeight());
                    root.requestLayout();
                } catch(Throwable failure) { error[0]=failure; }
            });
            if(error[0]!=null)throw error[0];
            waitForIdleSync();
            // Save the screenshot help as shown, for a visual check of its bullets.
            runOnMainSync(() -> page.findViewById(android.R.id.content)
                    .findViewWithTag("remapping-widget-screenshots-help").performClick());
            waitForIdleSync();
            Thread.sleep(400);
            Bitmap helpShot=getUiAutomation().takeScreenshot();
            check(helpShot!=null,"help dialog screenshot");
            try(FileOutputStream out=new FileOutputStream(new File(new File(getTargetContext().getExternalFilesDir(null),
                    "ui"+BuildConfig.VERSION_CODE),"screenshot-help.png"))){
                helpShot.compress(Bitmap.CompressFormat.PNG,100,out);
            } finally { helpShot.recycle(); }
            sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            waitForIdleSync();
            final int[] offset={0};
            runOnMainSync(() -> {
                ScrollView scroll=page.findViewById(android.R.id.content).findViewWithTag("remapping-scroll");
                scroll.scrollTo(0,PodUi.dp(page,40));
                offset[0]=scroll.getScrollY();
            });
            check(offset[0]>0,"recreation test requires a scrolled page");
            ActivityMonitor monitor=addMonitor(ButtonRemappingActivity.class.getName(),null,false);
            try {
                runOnMainSync(page::recreate);
                Activity restored=waitForMonitorWithTimeout(monitor,8000);
                check(restored!=null,"activity did not recreate");
                activity=restored;
                waitForIdleSync();
                final Activity restoredPage=restored;
                final int[] restoredOffset={-1};
                runOnMainSync(() -> {
                    ScrollView scroll=restoredPage.findViewById(android.R.id.content).findViewWithTag("remapping-scroll");
                    restoredOffset[0]=scroll.getScrollY();
                });
                check(Math.abs(restoredOffset[0]-offset[0])<=1,"scroll lost on recreation: "+offset[0]+" -> "+restoredOffset[0]);
            } finally { removeMonitor(monitor); }
            result.putString("result","PASS: clear service shortcut copy with timing in help; actual remapping Activity at seven sizes, left header/text/rail/card bounds, saved scroll and renders");
            finish(-1,result);
        } catch(Throwable failure) {
            result.putString("result","FAIL: "+failure);
            finish(0,result);
        } finally {
            if(activity!=null){ final Activity done=activity; runOnMainSync(done::finish); }
        }
    }

    private static int countText(View view,String value){
        int count=view instanceof TextView text&&value.equals(text.getText().toString().replace('\u00a0',' '))?1:0;
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)count+=countText(group.getChildAt(i),value);
        return count;
    }
    private static boolean descendant(View child,View ancestor){
        for(android.view.ViewParent parent=child.getParent();parent!=null;parent=parent.getParent())if(parent==ancestor)return true;
        return false;
    }

    private static void inspect(View view) {
        ViewGroup.LayoutParams p=view.getLayoutParams();
        if(p!=null)check(p.width>=-2&&p.height>=-2,"scaled layout sentinel");
        if(view instanceof TextView text && text.getText().length()>0 && text.getLayout()!=null) {
            check(text.getLayout().getHeight()<=text.getHeight()-text.getTotalPaddingTop()-text.getTotalPaddingBottom()+2,
                    "clipped text: "+text.getText());
            // The shared fixed header intentionally shortens its single-line subtitle.
            if (!"toolkit-page-subtitle".equals(text.getTag())) {
                for(int line=0;line<text.getLayout().getLineCount();line++)
                    check(text.getLayout().getEllipsisCount(line)==0,"ellipsized text: "+text.getText());
            }
        }
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)inspect(group.getChildAt(i));
    }
    private static void check(boolean condition,String reason){if(!condition)throw new AssertionError(reason);}
}
