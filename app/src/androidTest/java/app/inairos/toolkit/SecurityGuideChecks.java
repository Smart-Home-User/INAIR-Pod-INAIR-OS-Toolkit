package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;

final class SecurityGuideChecks {
    private static void require(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}

    private static void onMain(Instrumentation test,Runnable action)throws Exception {
        java.util.concurrent.FutureTask<Void> task=new java.util.concurrent.FutureTask<>(action,null);
        test.runOnMainSync(task);
        task.get();
    }

    static void run(Instrumentation test)throws Exception {
        for(String tab:new String[]{"RESOURCES","PERMISSIONS"}){
            Activity hub=test.startActivitySync(new Intent(test.getTargetContext(),SettingsHubActivity.class)
                    .putExtra(SettingsSearch.EXTRA_HUB_PAGE,tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Instrumentation.ActivityMonitor monitor=test.addMonitor(SecurityPrivacyActivity.class.getName(),null,false);
            Activity guide=null;
            try{
                test.waitForIdleSync();
                boolean resources="RESOURCES".equals(tab);
                String entryTag=resources?"resources-security-guide":"permissions-security-guide";
                View entry=hub.getWindow().getDecorView().findViewWithTag(entryTag);
                require(entry!=null && entry.isShown() && entry.isFocusable() && entry.isClickable(),"Missing interactive "+tab+" entry");
                if(resources){
                    onMain(test,()->{
                        checkResourceCards(hub.getWindow().getDecorView(),PodUi.windowClass(hub)==PodUi.WindowClass.PORTRAIT);
                        checkLinkHover(hub,entry,"View details");
                    });
                    picture(test,hub,"resources-hover");
                    onMain(test,()->{
                        View license=hub.getWindow().getDecorView().findViewWithTag("resources-licenses");
                        checkLinkHover(hub,license,"View licenses");
                        hover(hub,license,MotionEvent.ACTION_HOVER_EXIT);
                    });
                }
                waitForWindowFocus(hub);
                onMain(test,()->{entry.requestFocusFromTouch();require(entry.hasFocus(),"D-pad entry focus");});
                if(resources)picture(test,hub,"resources");
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
                guide=test.waitForMonitorWithTimeout(monitor,5000);
                require(guide!=null,"Guide failed to open from "+tab);
                test.waitForIdleSync();
                checkContents(test,guide,resources);
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                test.waitForIdleSync();
                long end=SystemClock.uptimeMillis()+3000;
                while(!hub.hasWindowFocus() && SystemClock.uptimeMillis()<end) SystemClock.sleep(30);
                onMain(test,()->{
                    View restored=hub.getWindow().getDecorView().findViewWithTag(entryTag);
                    require(hub.hasWindowFocus() && restored!=null && restored.isShown(),"Back did not restore "+tab);
                    require(restored.hasFocus(),"Back did not restore D-pad focus to "+tab+" entry");
                });
                if(resources)checkLicenses(test,hub);
                var match=SettingsSearch.search("security privacy").stream()
                        .filter(e->"Security & privacy".equals(e.title())).findFirst().orElseThrow();
                require(SettingsSearch.intent(hub,match).getComponent().getClassName().equals(SecurityPrivacyActivity.class.getName()),
                        "Search opens a different page");
            }finally{
                test.removeMonitor(monitor);
                Activity opened=guide;
                onMain(test,()->{if(opened!=null && !opened.isFinishing())opened.finish();hub.finish();});
                test.waitForIdleSync();
            }
        }
    }

    static void checkDisclosureAndTcp(Instrumentation test)throws Exception{
        var hit=SettingsSearch.search("Claude").stream().filter(e->"How Toolkit was built".equals(e.title()))
                .findFirst().orElseThrow();
        Activity entry=test.startActivitySync(new Intent(test.getTargetContext(),SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        var monitor=test.addMonitor(SecurityPrivacyActivity.class.getName(),null,false);
        Activity target=null;
        try{
            onMain(test,()->entry.startActivity(SettingsSearch.intent(entry,hit)));
            target=test.waitForMonitorWithTimeout(monitor,5000);
            require(target!=null,"Search failed to open Security & privacy");
            View decor=target.getWindow().getDecorView();
            test.waitForIdleSync();
            TextView note=SettingsSearch.findLabel(decor,SecurityPrivacyActivity.BUILD_NOTE);
            require(note!=null,"Authorship text missing at search destination");
            long end=SystemClock.uptimeMillis()+5000;
            while(!fullyVisible(note) && SystemClock.uptimeMillis()<end)SystemClock.sleep(50);
            require(fullyVisible(note),"Search did not scroll to the authorship note");
            require(SecurityPrivacyActivity.BUILD_NOTE_TAG.equals(SettingsSearch.outlineTarget(note).getTag()),
                    "Search must highlight the authorship card");
            picture(test,target,"authorship");
            Activity activity=target;
            onMain(test,()->{
                java.util.concurrent.atomic.AtomicReference<String> opened=new java.util.concurrent.atomic.AtomicReference<>();
                ShizukuSetupGuide guide=new ShizukuSetupGuide(activity,new ShizukuSetupGuide.Host(){
                    public void openShizukuControls(){}
                    public boolean shizukuInstalled(){return true;}
                    public boolean shizukuRunning(){return false;}
                    public ShizukuBuildChooser newBuildChooser(){return null;}
                    public void openPage(String url){opened.set(url);}
                });
                TextView link=guide.findViewWithTag("main-shizuku-guide-tcp-link");
                require(link!=null && SettingsSearch.labelMatches(link.getText(),"TCP mode and its security risks"),
                        "Incorrect TCP mode warning label");
                require(link.performClick() && ShizukuBuildCatalog.TCP_MODE_URL.equals(opened.get()),
                        "TCP help link did not open its documentation section");
            });
        }finally{
            test.removeMonitor(monitor);
            Activity opened=target;
            onMain(test,()->{if(opened!=null)opened.finish();entry.finish();});
        }
        Activity backup=test.startActivitySync(new Intent(test.getTargetContext(),BackupRestoreActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            test.waitForIdleSync();
            View decor=backup.getWindow().getDecorView();
            TextView summary=SettingsSearch.findLabel(decor,"Choose a password-protected backup");
            require(summary!=null && fullyVisible(summary),"Backup format must be clear before export");
            require(SettingsSearch.findLabel(decor,"Anyone with an unencrypted backup")!=null,"Missing backup privacy warning");
            picture(test,backup,"backup");
        }finally{onMain(test,backup::finish);}
    }

    static void checkLinkTaps(Instrumentation test)throws Exception {
        Activity hub=test.startActivitySync(new Intent(test.getTargetContext(),SettingsHubActivity.class)
                .putExtra(SettingsSearch.EXTRA_HUB_PAGE,"RESOURCES").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            for(String action:new String[]{"View details","View licenses"}){
                Class<?> destination="View details".equals(action)?SecurityPrivacyActivity.class:OpenSourceLicensesActivity.class;
                String tag="View details".equals(action)?"resources-security-guide":"resources-licenses";
                for(boolean tapLabel:new boolean[]{true,false}){
                    test.waitForIdleSync();
                    var monitor=test.addMonitor(destination.getName(),null,false);
                    Activity opened=null;
                    try{
                        ViewGroup card=hub.getWindow().getDecorView().findViewWithTag(tag);
                        View target=tapLabel?SettingsSearch.findLabel(card,action):card.getChildAt(1);
                        require(target!=null,"Missing "+action+" link");
                        int[] at=new int[2];
                        target.getLocationOnScreen(at);
                        long down=SystemClock.uptimeMillis();
                        for(int type:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                            MotionEvent tap=MotionEvent.obtain(down,SystemClock.uptimeMillis(),type,
                                    at[0]+target.getWidth()/2f,at[1]+target.getHeight()/2f,0);
                            tap.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                            try{test.sendPointerSync(tap);}finally{tap.recycle();}
                        }
                        opened=test.waitForMonitorWithTimeout(monitor,5000);
                        require(opened!=null,"Tap failed for "+action+" at "+(tapLabel?"label":"description"));
                        test.waitForIdleSync();
                        test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                        long until=SystemClock.uptimeMillis()+3000;
                        while(!hub.hasWindowFocus() && SystemClock.uptimeMillis()<until)SystemClock.sleep(20);
                        require(hub.hasWindowFocus(),"Back after tap");
                    }finally{
                        test.removeMonitor(monitor);
                        Activity page=opened;
                        if(page!=null && !page.isFinishing())onMain(test,page::finish);
                    }
                }
            }
        }finally{onMain(test,hub::finish);}
    }

    static void checkResourceSearch() {
        for(String term:new String[]{"Codex","Claude","INAIR OS Toolkit Codex",SecurityPrivacyActivity.BUILD_NOTE_TITLE}){
            var hits=SettingsSearch.search(term);
            var hit=hits.stream().filter(e->SecurityPrivacyActivity.BUILD_NOTE_TITLE.equals(e.title()))
                    .findFirst().orElseThrow();
            require(hit.page()==SecurityPrivacyActivity.class && SecurityPrivacyActivity.BUILD_NOTE_TITLE.equals(hit.find()),
                    "Authorship search does not open the note in Security & privacy");
            var row=AllSettingsCatalog.rows().stream().filter(r->r.entry().equals(hit) && r.foundIn(hits))
                    .findFirst().orElseThrow();
            require(SecurityPrivacyActivity.TITLE.equals(AllSettingsCatalog.pageOf(row.entry())),
                    "Incorrect All settings section");
        }
        for(String[] term:new String[][]{
                {"tcp mode security risks","Manage Shizuku"},{"open source licenses","Open-source licenses"},
                {"View details","Security & privacy"},{"View licenses","Open-source licenses"},
                {"apksig","Open-source licenses"},{"original code MIT","Open-source licenses"},
                {"AES-GCM","Security & privacy"},{"unencrypted backup","What a backup contains"},
                {"password protect","Password-protect this backup"}}){
            var hits=SettingsSearch.search(term[0]);
            require(hits.stream().anyMatch(hit->term[1].equals(hit.title())), "Missing search result for "+term[0]);
            require(AllSettingsCatalog.rows().stream().anyMatch(row->term[1].equals(row.name()) && row.foundIn(hits)),
                    "Missing All settings result for "+term[0]);
        }
    }

    static void checkResourceCards(View decor,boolean stacked){
        View note=decor.findViewWithTag("resources-unofficial");
        View security=decor.findViewWithTag("resources-security-guide");
        View licenses=decor.findViewWithTag("resources-licenses");
        require(note!=null && licenses!=null && security!=null,"Resource entries");
        int[] n=new int[2], s=new int[2], l=new int[2];
        note.getLocationOnScreen(n);
        security.getLocationOnScreen(s);
        licenses.getLocationOnScreen(l);
        require(s[1]>=n[1]+note.getHeight(),"Unofficial note above cards");
        if(stacked)require(l[0]==s[0] && l[1]>=s[1]+security.getHeight(),"Stacked card order");
        else require(s[1]==l[1] && l[0]>=s[0]+security.getWidth()
                && security.getHeight()==licenses.getHeight(),"Side-by-side cards of equal height");
        for(View card:new View[]{security,licenses}){
            ViewGroup strip=card.findViewWithTag("settings-card-strip");
            require(strip!=null && card.isClickable() && card.isFocusable(),"Actionable titled card");
            String action=card==security?"View details":"View licenses";
            TextView link=SettingsSearch.findLabel(card,action);
            require(link!=null,"Missing "+action+" link");
            require(((TextView)strip.getChildAt(0)).getCompoundDrawablesRelative()[2]==null,"Duplicate title arrow");
            float labelWidth=android.text.Layout.getDesiredWidth(link.getText(),link.getPaint());
            int visibleWidth=(int)Math.ceil(labelWidth)+link.getCompoundPaddingLeft()+link.getCompoundPaddingRight();
            require(link.getWidth()<=visibleWidth+2,"Hover target extends beyond "+action);
            require(link.getCompoundDrawablesRelative()[2]!=null && link.isClickable() && !link.isFocusable(),
                    "Cyan link should forward activation without a second D-pad stop");
            TextView summary=(TextView)((ViewGroup)card).getChildAt(1);
            int[] linkAt=new int[2], summaryAt=new int[2];
            link.getLocationInWindow(linkAt);
            summary.getLocationInWindow(summaryAt);
            int[] cardAt=new int[2];
            card.getLocationInWindow(cardAt);
            int lineBottom=linkAt[1]+link.getBaseline()-link.getLayout().getLineBaseline(0)+link.getLayout().getHeight();
            require(Math.abs(cardAt[1]+card.getHeight()-lineBottom-card.getPaddingBottom())<=1,
                    "Final Resources link must end one card inset above its bottom");
            require(linkAt[0]+link.getPaddingLeft()==summaryAt[0]+summary.getPaddingLeft()
                    && linkAt[1]>=summaryAt[1]+summary.getHeight(),"Link alignment below description");
            require(link.getImportantForAccessibility()==View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    && card.getContentDescription().toString().contains(action),"Single accessible action");
            require(!drawsFeedback(card,android.R.attr.state_hovered) && drawsFeedback(card,android.R.attr.state_focused),
                    "Card outline must respond to focus only");
        }
        require(SettingsSearch.findLabel(decor,SecurityPrivacyActivity.BUILD_NOTE_TITLE)==null,
                "Authorship disclosure duplicated in Resources");
    }

    private static boolean drawsFeedback(View card,int state){
        var feedback=card.getForeground().getConstantState().newDrawable().mutate();
        feedback.setBounds(0,0,64,64);
        feedback.setState(new int[]{android.R.attr.state_enabled,state});
        Bitmap frame=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        try{
            feedback.draw(new android.graphics.Canvas(frame));
            for(int y=0;y<frame.getHeight();y++){
                if(android.graphics.Color.alpha(frame.getPixel(32,y))>0)return true;
            }
            return false;
        }finally{frame.recycle();}
    }

    private static void checkLinkHover(Activity hub,View card,String action){
        TextView link=SettingsSearch.findLabel(card,action);
        View summary=((ViewGroup)card).getChildAt(1);
        hover(hub,summary,MotionEvent.ACTION_HOVER_MOVE);
        require(!link.isHovered() && link.getCurrentTextColor()==PodUi.CYAN,"Body hover must leave link idle");
        hover(hub,link,MotionEvent.ACTION_HOVER_MOVE);
        require(link.isHovered() && link.getCurrentTextColor()!=PodUi.CYAN,"Hover must highlight only "+action);
        int[] cardAt=new int[2],linkAt=new int[2];
        link.getLocationInWindow(linkAt);
        card.getLocationInWindow(cardAt);
        hoverAt(hub,cardAt[0]+card.getWidth()-card.getPaddingRight(),linkAt[1]+link.getHeight()/2f,
                MotionEvent.ACTION_HOVER_MOVE);
        require(!link.isHovered(),"Empty space beside the link kept its hover highlight");
        hover(hub,link,MotionEvent.ACTION_HOVER_MOVE);
    }

    private static void hover(Activity activity,View view,int action){
        int[] at=new int[2];
        view.getLocationInWindow(at);
        hoverAt(activity,at[0]+view.getWidth()/2f,at[1]+view.getHeight()/2f,action);
    }

    private static void hoverAt(Activity activity,float x,float y,int action){
        long now=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(now,now,action,x,y,0);
        try{
            event.setSource(InputDevice.SOURCE_MOUSE);
            activity.dispatchGenericMotionEvent(event);
        }finally{event.recycle();}
    }

    private static void checkLicenses(Instrumentation test,Activity hub)throws Exception{
        var monitor=test.addMonitor(OpenSourceLicensesActivity.class.getName(),null,false);
        Activity licenses=null;
        try{
            View entry=hub.getWindow().getDecorView().findViewWithTag("resources-licenses");
            onMain(test,entry::requestFocusFromTouch);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            licenses=test.waitForMonitorWithTimeout(monitor,5000);
            require(licenses!=null,"License card opens third-party notices");
            test.waitForIdleSync();
            waitForWindowFocus(licenses);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            long end=SystemClock.uptimeMillis()+3000;
            while(!hub.hasWindowFocus() && SystemClock.uptimeMillis()<end)SystemClock.sleep(30);
            onMain(test,()->{
                View returned=hub.getWindow().getDecorView().findViewWithTag("resources-licenses");
                require(hub.hasWindowFocus() && returned!=null && returned.hasFocus(),"Back to license card");
            });
        }finally{
            test.removeMonitor(monitor);
            Activity opened=licenses;
            if(opened!=null && !opened.isFinishing())onMain(test,opened::finish);
        }
    }

    private static void waitForWindowFocus(Activity activity){
        long deadline=SystemClock.uptimeMillis()+5000;
        while(!activity.hasWindowFocus() && SystemClock.uptimeMillis()<deadline)SystemClock.sleep(25);
        require(activity.hasWindowFocus(),"Activity must receive window focus before sending a key");
    }

    private static void checkContents(Instrumentation test,Activity guide,boolean capture)throws Exception {
        ToolkitScrollView scroll=guide.findViewById(android.R.id.content).findViewWithTag("security-guide-scroll");
        require(scroll!=null,"Missing guide scroll");
        onMain(test,()->{
            ViewGroup cards=(ViewGroup)scroll.getChildAt(0);
            int[] headings={R.string.security_access_question,R.string.security_storage_question,
                    R.string.security_backup_question,R.string.security_network_question};
            require(cards.getChildCount()==1+headings.length,"Guide section count");
            ViewGroup note=(ViewGroup)cards.getChildAt(0);
            TextView title=(TextView)note.getChildAt(0);
            TextView body=(TextView)note.getChildAt(1);
            require(SecurityPrivacyActivity.BUILD_NOTE_TAG.equals(note.getTag()) && note.getChildCount()==2,
                    "First card must be the authorship note");
            require(title.isAccessibilityHeading() && SettingsSearch.labelMatches(title.getText(),SecurityPrivacyActivity.BUILD_NOTE_TITLE)
                    && SettingsSearch.labelMatches(body.getText(),SecurityPrivacyActivity.BUILD_NOTE),
                    "Incorrect authorship heading or copy");
            require(fullyVisible(note) && body.getLayout()!=null && body.getLayout().getEllipsisCount(body.getLineCount()-1)==0,
                    "Authorship note must be fully readable on entry");
            TextView firstQuestion=(TextView)((ViewGroup)cards.getChildAt(1)).getChildAt(0);
            require(title.getTextSize()<firstQuestion.getTextSize() && fullyVisible(firstQuestion),
                    "First security question must be prominent and visible below the note");
            for(int i=0;i<headings.length;i++){
                ViewGroup section=(ViewGroup)cards.getChildAt(i+1);
                TextView heading=(TextView)section.getChildAt(0);
                require(heading.getText().toString().replace('\u00a0',' ').equals(guide.getString(headings[i])) && heading.isAccessibilityHeading(),"Section heading "+i);
                require(section.getChildCount()>=2,"Missing answer "+i);
                for(int k=0;k<section.getChildCount();k++){
                    TextView text=(TextView)section.getChildAt(k);
                    int[] xy=new int[2];text.getLocationInWindow(xy);
                    require(xy[0]>=0 && xy[0]+text.getWidth()<=guide.getWindow().getDecorView().getWidth(),"Horizontal clipping");
                    require(text.getLayout()!=null && text.getLayout().getEllipsisCount(text.getLineCount()-1)==0,"Truncated text");
                }
            }
        });
        if(capture)picture(test,guide,"guide");
        if(scroll.canScrollVertically(1)){
            onMain(test,scroll::requestFocusFromTouch);
            test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            long end=SystemClock.uptimeMillis()+1500;
            while(scroll.getScrollY()==0 && SystemClock.uptimeMillis()<end)SystemClock.sleep(20);
            require(scroll.getScrollY()>0,"D-pad did not scroll");
            ViewGroup cards=(ViewGroup)scroll.getChildAt(0);
            ViewGroup last=(ViewGroup)cards.getChildAt(cards.getChildCount()-1);
            View lastParagraph=last.getChildAt(last.getChildCount()-1);
            for(int step=0;step<30 && !fullyVisible(lastParagraph);step++){
                test.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
                SystemClock.sleep(100);
            }
            require(fullyVisible(lastParagraph),"D-pad could not reveal the final paragraph");
        }
    }

    private static boolean fullyVisible(View view){
        android.graphics.Rect visible=new android.graphics.Rect();
        return view.getLocalVisibleRect(visible) && visible.top==0 && visible.bottom==view.getHeight();
    }

    private static void picture(Instrumentation test,Activity activity,String name)throws Exception{
        View decor=activity.getWindow().getDecorView();
        java.util.concurrent.CountDownLatch drawn=new java.util.concurrent.CountDownLatch(1);
        onMain(test,()->{
            decor.getViewTreeObserver().registerFrameCommitCallback(drawn::countDown);
            decor.invalidate();
        });
        require(drawn.await(4,java.util.concurrent.TimeUnit.SECONDS),"Preview frame was not drawn");
        Bitmap image=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);
        java.util.concurrent.CompletableFuture<Integer> copied=new java.util.concurrent.CompletableFuture<>();
        android.view.PixelCopy.request(activity.getWindow(),image,copied::complete,
                new android.os.Handler(android.os.Looper.getMainLooper()));
        require(copied.get(4,java.util.concurrent.TimeUnit.SECONDS)==android.view.PixelCopy.SUCCESS,"Preview window copy failed");
        File folder=new File(test.getTargetContext().getExternalFilesDir(null),"guide1061");
        require(folder.isDirectory()||folder.mkdirs(),"Preview directory");
        try(FileOutputStream out=new FileOutputStream(new File(folder,name+".png"))){
            require(image.compress(Bitmap.CompressFormat.PNG,100,out),"Preview write");
        }finally{image.recycle();}
    }
}
