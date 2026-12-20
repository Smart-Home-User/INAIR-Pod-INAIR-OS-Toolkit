package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

final class HubSpacing1003 {
    private final Instrumentation runner;
    private final List<String> measurements = new ArrayList<>();
    private int reference;

    HubSpacing1003(Instrumentation runner) { this.runner = runner; }

    String run(String run, boolean permissionsOnly) throws Exception {
        if (run == null || !run.matches("[a-f0-9]{16}")) throw new IllegalArgumentException("Preview run");
        var dir = new File(runner.getTargetContext().getExternalFilesDir(null), "audit/hub1003_" + run);
        require(dir.isDirectory() || dir.mkdirs(),"Create preview folder");
        for (String name : permissionsOnly ? List.of("RESOURCES","PERMISSIONS") : List.of("RESOURCES","SETTINGS","PERMISSIONS")) {
            Activity page = runner.startActivitySync(new Intent(runner.getTargetContext(),SettingsHubActivity.class)
                    .putExtra(SettingsSearch.EXTRA_HUB_PAGE,name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                runner.waitForIdleSync();
                View decor = page.getWindow().getDecorView();
                Throwable[] error = {null};
                runner.runOnMainSync(() -> {
                    try { checkPage(decor,name); } catch (Throwable problem) { error[0]=problem; }
                });
                if (error[0] != null) throw new AssertionError(error[0]);
                saveScreen(decor, new File(dir, "hub-"+name.toLowerCase(java.util.Locale.ROOT)+"-"+decor.getWidth()+".png"));
                if ("SETTINGS".equals(name) && decor.getWidth()==810) {
                    runner.runOnMainSync(() -> {
                        View link = decor.findViewWithTag("settings-haptic-levels");
                        link.requestRectangleOnScreen(new android.graphics.Rect(0,0,link.getWidth(),link.getHeight()),true);
                    });
                    saveScreen(decor,new File(dir,"hub-links-810.png"));
                }
            } finally { runner.runOnMainSync(page::finish); runner.waitForIdleSync(); }
        }
        return String.join(", ",measurements);
    }

    private void saveScreen(View decor, File file) throws Exception {
        for (int attempt=0; attempt<3; attempt++) {
            var frame = new java.util.concurrent.CountDownLatch(1);
            runner.runOnMainSync(() -> {
                decor.getViewTreeObserver().registerFrameCommitCallback(frame::countDown);
                decor.postInvalidateOnAnimation();
            });
            if (!frame.await(3,java.util.concurrent.TimeUnit.SECONDS)) continue;
            runner.getUiAutomation().waitForIdle(200,5000);
            Bitmap image = runner.getUiAutomation().takeScreenshot();
            if (image==null) continue;
            try {
                if (image.getWidth()!=decor.getWidth() || !hasContent(image)) continue;
                try (FileOutputStream out=new FileOutputStream(file)) {
                    require(image.compress(Bitmap.CompressFormat.PNG,100,out),"Save display capture");
                }
                return;
            } finally { image.recycle(); }
        }
        throw new AssertionError("No populated Android frame for "+file.getName());
    }

    private static boolean hasContent(Bitmap image) {
        int lit = 0;
        for (int y=image.getHeight()/12; y<image.getHeight(); y+=Math.max(1,image.getHeight()/30)) {
            for (int x=image.getWidth()/24; x<image.getWidth(); x+=Math.max(1,image.getWidth()/40)) {
                int pixel = image.getPixel(x,y);
                if (Math.max(android.graphics.Color.red(pixel),android.graphics.Color.green(pixel))>64 && ++lit>=8)
                    return true;
            }
        }
        return false;
    }

    private void checkPage(View decor, String page) {
        if ("RESOURCES".equals(page)) {
            ViewGroup card=card(decor,"Guides");
            reference=gap(card,(TextView)last(card));
            require(Math.abs(reference-PodUi.dp(decor.getContext(),14))<=3,"Resources reference gap "+reference);
            measurements.add("Resources="+reference);
            return;
        }
        if ("SETTINGS".equals(page)) {
            require(decor.findViewWithTag("settings-haptic-card") != null, "Haptic strength lives in Settings");
            int automationGap = linkGap(card(decor,PerAppAutomationsActivity.TITLE));
            measurements.add("Open Automations gap="+automationGap+" px");

            for (String title : List.of("All settings","Backup, restore & reset",
                    PerAppAutomationsActivity.TITLE)) {
                ViewGroup card=card(decor,title);
                View row=last(card);
                TextView label=row instanceof TextView text ? text : firstText(row);
                require(row.isClickable() && row.isFocusable() && row.getHeight()>=PodUi.dp(decor.getContext(),48),
                        title+" retains the complete focus and touch target");
                int above=textTop(label)-y(row), below=y(row)+row.getHeight()-textBottom(label);
                require(Math.abs(above-below)<=3,title+" centered tap label "+above+"/"+below);
                match(card,label,title);
            }
            for (String title : List.of("App window behavior","Multi-window distance")) {
                ViewGroup card=card(decor,title);
                match(card,(TextView)last(card),title);
            }
            return;
        }
        for (String title : List.of("Core controls","Background reliability","Bluetooth","Notifications")) {
            ViewGroup card=card(decor,title);
            ViewGroup row=(ViewGroup)last(card);
            ViewGroup column=(ViewGroup)row.getChildAt(0);
            require(row.getHeight()>=PodUi.dp(decor.getContext(),48) && row.isFocusable(),title+" row target");
            TextView status=(TextView)last(column);
            match(card,status,title);
            require(row.getPaddingTop()==row.getPaddingBottom(),title+" retains symmetric row padding");
        }
        ViewGroup utilities=card(decor,"Widgets & utilities");
        match(utilities,(TextView)last(utilities),"Widgets & utilities");
    }

    private static int linkGap(ViewGroup card) {
        TextView description = (TextView)card.getChildAt(1);
        return textTop((TextView)last(card)) - textBottom(description);
    }

    private void match(ViewGroup card, TextView last, String name) {
        int gap=gap(card,last);
        measurements.add(name+"="+gap);
        require(Math.abs(gap-reference)<=PodUi.dp(card.getContext(),3),
                "Final card spacing for "+name+" measured "+gap+" px, Resources "+reference+" px");
    }

    private static ViewGroup card(View root,String title) {
        ViewGroup found=locate(root,title);
        require(found!=null,"Find hub card "+title);
        return found;
    }

    private static ViewGroup locate(View view,String title) {
        if (!(view instanceof ViewGroup group)) return null;
        if (group.getChildCount()>0 && "settings-card-strip".equals(group.getChildAt(0).getTag())
                && title.contentEquals(firstText(group.getChildAt(0)).getText())) return group;
        for (int i=0;i<group.getChildCount();i++) {
            ViewGroup match=locate(group.getChildAt(i),title);
            if (match!=null) return match;
        }
        return null;
    }

    private static TextView firstText(View row) {
        while (row instanceof ViewGroup group) row=group.getChildAt(0);
        return (TextView)row;
    }
    private static View last(ViewGroup group) { return group.getChildAt(group.getChildCount()-1); }
    private static int y(View view) { int[] xy=new int[2]; view.getLocationInWindow(xy); return xy[1]; }
    private static int textTop(TextView text) { return y(text)+text.getBaseline()-text.getLayout().getLineBaseline(0); }
    private static int textBottom(TextView text) {
        Layout layout=text.getLayout();
        return textTop(text)+layout.getLineBottom(layout.getLineCount()-1);
    }
    private static int gap(ViewGroup card,TextView text) { return y(card)+card.getHeight()-textBottom(text); }
    private static void require(boolean ok,String message) { if (!ok) throw new AssertionError(message); }
}
