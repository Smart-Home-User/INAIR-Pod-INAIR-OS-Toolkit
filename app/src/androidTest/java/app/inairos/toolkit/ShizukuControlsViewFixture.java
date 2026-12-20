package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;

/** Called only after the parent emulator guard. No preferences/backend or real secret. */
final class ShizukuControlsViewFixture {
    private static final String KEY="SYNTHETIC_VIEW_FIXTURE_NOT_A_REAL_KEY";

    static void authMode(Instrumentation test) throws Exception {
        Context context = test.getTargetContext();
        ShizukuControlsView view = new ShizukuControlsView(context);
        TextView explanation = view.findViewWithTag("shizuku-auth-explainer");
        check(explanation != null, "Shizuku auth explainer missing");
        check(explanation.getText().toString().contains("start or stop Shizuku from Toolkit"),
                "Shizuku auth explainer changed");
        android.widget.RadioButton key = view.findViewWithTag("shizuku-auth-mode-key");
        android.widget.RadioButton none = view.findViewWithTag("shizuku-auth-mode-none");
        View editor = (View) view.secret.getParent();
        View options = view.findViewWithTag("shizuku-auth-mode-group");
        check(options.getVisibility() == View.GONE && editor.getVisibility() == View.VISIBLE,
                "Unsupported build should show the keyed editor only");
        check("Auth Key".contentEquals(key.getText()) && "No Auth Key".contentEquals(none.getText()),
                "Compact auth labels missing");
        TextView note = view.findViewWithTag("shizuku-auth-note");
        var status = ShizukuControlStatus.describe(true, false, false, false, false, "", false, "", "", true);
        view.setKeySteps(ShizukuBuildCatalog.keySteps(ShizukuBuildCatalog.THEDJCHI));
        view.render(true, false, false, false, true, false, false, false, false, status);
        check(view.keyHint.getText().toString().contains("Automation → View intents")
                        && !view.keyHint.getText().toString().contains("Shizuku-Next")
                        && note.getVisibility() == View.GONE,
                "thedjchi must show its own token instructions, including with a saved key");
        view.setKeySteps(ShizukuBuildCatalog.keySteps(ShizukuBuildCatalog.RIKKA));
        view.render(true, false, false, false, true, false, false, false, false, status);
        check(view.keyHint.getText().toString().contains("no Start or Stop intents"),
                "Original Shizuku must direct the user to its manual controls");
        check(!ShizukuBuildCatalog.keySteps(null).contains("Shizuku-Next"),
                "Generic guidance assumes Shizuku-Next");
        int[] selected = {0};
        view.setAutomationAuthListener(keyless -> selected[0] += keyless ? 1 : 10);
        view.setKeySteps(ShizukuBuildCatalog.keySteps(ShizukuBuildCatalog.NEXT));
        view.setAutomationAuthMode(true, false, true);
        view.render(true, false, false, false, false, false, false, false, false, status);
        view.scroll.setMaximumHeight(dp(context, 520));
        for (int width : new int[]{280, 320, 360, 720}) {
            layout(view, dp(context, width), dp(context, 660));
            check(key.getTop() == none.getTop() && key.getRight() < none.getLeft()
                            && none.getRight() <= options.getWidth(),
                    "Auth options must fit side by side at " + width);
            fit(options);
            fit(note);
        }
        layout(view, dp(context, 360), dp(context, 660));
        check(key.isChecked() && !none.isChecked() && !view.start.isEnabled(),
                "Compatible build should default to requiring a saved key");
        check(explanation.getTop() < options.getTop() && options.getBottom() <= editor.getTop(),
                "Explanatory copy and auth choices must precede the field");
        check(selected[0] == 0 && key.getHeight() >= dp(context, 44) && none.getHeight() >= dp(context, 44),
                "Rendering called the listener or reduced a touch target");
        check(view.keyHint.getText().toString().contains("Settings → Tools → Intents")
                        && note.getText().toString().contains("Choose No Auth Key"),
                "Shizuku-Next must show its own auth instructions");
        key.jumpDrawablesToCurrentState();
        saveAuthPreview(context, view, "shizuku-auth-key.png");
        none.performClick();
        view.setAutomationAuthMode(true, true, true);
        view.render(true, false, false, false, false, true, false, false, false, status);
        layout(view, dp(context, 360), dp(context, 660));
        check(selected[0] == 1 && none.isChecked() && editor.getVisibility() == View.GONE
                        && view.start.isEnabled() && view.keyField.getTransformationMethod() instanceof PasswordTransformationMethod,
                "No-key mode must hide the full editor and enable Start");
        fit(view);
        key.jumpDrawablesToCurrentState();
        none.jumpDrawablesToCurrentState();
        saveAuthPreview(context, view, "shizuku-auth-no-key.png");
        view.setAutomationAuthMode(true, true, false);
        check(!key.isEnabled() && !none.isEnabled() && selected[0] == 1,
                "Busy operation allowed a mode switch");
        view.setAutomationAuthMode(true, true, true);
        key.performClick();
        check(selected[0] == 11 && key.isChecked() && editor.getVisibility() == View.VISIBLE,
                "Returning to key mode did not restore the editor");
        view.dispose();
        controls924(context);
    }

    /**
     * Title + Help icon + Close, one status card, Open Shizuku and Uninstall side by side under the
     * actions, the Build section always shown with Details folded, and rows whose hover clears the text.
     */
    private static void controls924(Context context) throws Exception {
        ShizukuControlsView view = new ShizukuControlsView(context, true);
        View card = view.findViewWithTag("shizuku-status-card");
        check(card != null && card == view.serviceValue.getParent().getParent()
                        && view.toolkitValue.getParent() == view.serviceValue.getParent(),
                "Show Shizuku's state and Toolkit's connection in one status card");
        check(view.help.getText().length() == 0 && "Help".contentEquals(view.help.getContentDescription())
                        && view.help.getParent() == view.close.getParent()
                        && view.open.getParent() != view.close.getParent(),
                "Keep only the Help icon and Close beside the title; Open Shizuku sits with the actions");
        ShizukuBuildChooser.Host host = new ShizukuBuildChooser.Host() {
            @Override public boolean helperReady() { return false; }
            @Override public boolean rootHelperReady() { return false; }
            @Override public boolean shizukuSelected() { return true; }
            @Override public PrivilegeBridge bridge() { return null; }
            @Override public android.app.Activity activity() { return null; }
            @Override public void openPage(String url) { throw new AssertionError("Unexpected browser launch"); }
            @Override public int maxDialogHeight() { return 600; }
        };
        ShizukuBuildChooser chooser = new ShizukuBuildChooser(context, host);
        view.addChooser(chooser);
        chooser.refresh();  // as MainActivity's refresh does; draws the build section without a window
        var running = ShizukuControlStatus.describe(true, true, true, true, false, "", false, "", "", true);
        view.render(true, true, true, true, true, true, false, false, false, running);
        view.setUninstall(ShizukuBuildCatalog.NEXT, true);
        view.setMoreIntents(true);
        view.scroll.setMaximumHeight(dp(context, 2000));
        layout(view, dp(context, 360), dp(context, 2200));
        View keyRow = view.findViewWithTag("shizuku-key-row");
        View buildLabel = view.findViewWithTag("shizuku-build-label");
        View details = chooser.findViewWithTag("shizuku-build-description-toggle");
        View detailsBody = chooser.findViewWithTag("shizuku-build-details");
        View hint = chooser.findViewWithTag("shizuku-build-details-hint");
        View chooserUninstall = chooser.findViewWithTag("shizuku-build-uninstall");
        TextView keySummary = view.findViewWithTag("shizuku-key-summary");
        View authSection = view.findViewWithTag("shizuku-auth-section");
        check(view.chooserSlot.getVisibility() == View.VISIBLE && buildLabel.getVisibility() == View.VISIBLE
                        && view.findViewWithTag("shizuku-build-row") == null
                        && authSection.getVisibility() == View.GONE && "Saved".contentEquals(keySummary.getText())
                        && "Running".contentEquals(view.serviceValue.getText()),
                "The Build section is always shown; the saved key stays folded");
        check(view.open.getVisibility() == View.VISIBLE && view.uninstall.getVisibility() == View.VISIBLE
                        && view.open.getParent() == view.uninstall.getParent()
                        && view.open.getTop() == view.uninstall.getTop()
                        && Math.abs(view.open.getWidth() - view.uninstall.getWidth()) <= 1
                        && view.open.getHeight() >= dp(context, 44)
                        && "Open Shizuku".contentEquals(view.open.getContentDescription())
                        && "Open Shizuku".contentEquals(view.open.getText())
                        && "Uninstall Shizuku".contentEquals(view.uninstall.getText())
                        && view.uninstall.getBackground() != null && view.open.getBackground() != null
                        && view.uninstall.getContentDescription().toString().contains(ShizukuBuildCatalog.NEXT.fullName()),
                "Open Shizuku (no chevron) and Uninstall Shizuku are equal outlined buttons in one row: "
                        + view.open.getText() + " | " + view.uninstall.getText());
        for (Button button : new Button[]{view.open, view.uninstall}) {
            android.text.Layout text = button.getLayout();
            int room = button.getWidth() - button.getTotalPaddingLeft() - button.getTotalPaddingRight();
            check(text != null && text.getLineCount() == 1 && text.getWidth() <= room
                            && text.getLineWidth(0) <= room && button.getScrollX() == 0,
                    "Button text must be laid out inside " + button.getContentDescription() + ": layout "
                            + (text == null ? -1 : text.getWidth()) + " room " + room);
        }
        check(chooserUninstall.getVisibility() == View.GONE,
                "Uninstall leaves the build section of Shizuku controls");
        android.graphics.Rect openRow = rect(view, (View) view.open.getParent());
        android.graphics.Rect label = rect(view, buildLabel);
        android.graphics.Rect key = rect(view, keyRow);
        android.graphics.Rect intents = rect(view, view.moreIntents);
        android.graphics.Rect status = rect(view, card);
        android.graphics.Rect detailsRow = rect(view, details);
        check(openRow.bottom <= label.top && label.top < detailsRow.top && detailsRow.top < key.top
                        && key.top < intents.top,
                "Order: actions, Open Shizuku | Uninstall, Build, Details, Authentication key, More intents");
        int bleed = dp(context, 12);
        check(key.left == status.left - bleed && key.right == status.right + bleed
                        && intents.left == key.left && intents.right == key.right
                        && detailsRow.left == key.left && detailsRow.right == key.right,
                "Plain rows reach 12 dp past the content on both sides: key " + key + " intents " + intents
                        + " details " + detailsRow + " card " + status);
        check(keyRow.getPaddingStart() == bleed && details.getPaddingStart() == bleed
                        && view.moreIntents.getPaddingStart() == bleed
                        && key.left + keyRow.getPaddingStart() == status.left,
                "Row text stays aligned with the status card");
        check(keyRow.getHeight() >= dp(context, 48) && details.getHeight() >= dp(context, 48)
                        && view.moreIntents.getHeight() >= dp(context, 48),
                "Rows keep 48 dp targets");
        check(detailsBody.getVisibility() == View.GONE && hint.getVisibility() == View.VISIBLE
                        && details.getContentDescription().toString().contains("collapsed")
                        && "Why this build is recommended".equals(((TextView) hint).getText().toString().replace(' ', ' '))
                        && ((TextView) hint).getLayout() != null
                        && ((TextView) hint).getLayout().getEllipsisCount(0) == 0
                        && !details.getContentDescription().toString().contains("release notes"),
                "Details starts folded with a hint naming only what it holds: " + ((TextView) hint).getText());
        // Release notes (far left) and View on GitHub (far right) always show under the status line,
        // with the GitHub chevron as far from the right edge as Release notes is from the left.
        TextView notes = chooser.findViewWithTag("shizuku-build-notes");
        TextView github = chooser.findViewWithTag("shizuku-build-github");
        View statusLine = chooser.findViewWithTag("shizuku-build-status");
        check(notes.getParent() == github.getParent() && notes.getParent() != detailsBody
                        && notes.getVisibility() == View.VISIBLE && github.getVisibility() == View.VISIBLE
                        && "shizuku-build-links".equals(((View) notes.getParent()).getTag()),
                "Release notes and View on GitHub share one always-visible row");
        android.graphics.Rect notesRect = rect(view, notes);
        android.graphics.Rect githubRect = rect(view, github);
        android.graphics.Rect statusRect = rect(view, statusLine);
        int githubInk = githubRect.right - github.getPaddingRight();
        check(statusRect.bottom <= notesRect.top && notesRect.top == githubRect.top
                        && githubRect.bottom <= detailsRow.top && notesRect.right < githubRect.left
                        && notesRect.left + notes.getPaddingLeft() == status.left && githubInk == status.right,
                "Release notes at the far left, the GitHub chevron ends as far from the right: notes " + notesRect
                        + " github " + githubRect + " card " + status + " status " + statusRect);
        check(notes.getHeight() >= dp(context, 40) && github.getHeight() >= dp(context, 40),
                "Both links keep 40 dp targets");
        check(details.performClick() && detailsBody.getVisibility() == View.VISIBLE
                        && hint.getVisibility() == View.INVISIBLE
                        && chooser.findViewWithTag("shizuku-build-why").getVisibility() == View.VISIBLE
                        && notes.getParent() != detailsBody && github.getVisibility() == View.VISIBLE
                        && ((TextView) chooser.findViewWithTag("shizuku-build-why")).getText().toString()
                                .replace(' ', ' ').startsWith("Updated more often than the other builds.")
                        && details.getContentDescription().toString().contains("expanded"),
                "Details opens the why text in place; the links stay above it");
        layout(view, dp(context, 360), dp(context, 2200));
        saveAuthPreview(context, view, "shizuku-details-925.png");
        details.performClick();
        check(detailsBody.getVisibility() == View.GONE, "Details folds again");
        view.uninstall.setPressed(true);
        view.moreIntents.setHovered(true);
        layout(view, dp(context, 360), dp(context, 2200));
        saveAuthPreview(context, view, "shizuku-controls-925.png");
        view.moreIntents.setHovered(false);
        view.uninstall.setPressed(false);
        view.setUninstall(ShizukuBuildCatalog.NEXT, false);
        check(view.uninstall.getVisibility() == View.GONE && view.open.getVisibility() == View.VISIBLE,
                "Uninstall hides while a job runs or no known build is installed");
        chooser.dispose();
        view.dispose();
        ShizukuControlsView missing = new ShizukuControlsView(context);
        var absent = ShizukuControlStatus.describe(false, false, false, false, false, "", false, "", "", false);
        missing.setUninstall(ShizukuBuildCatalog.NEXT, true);
        missing.render(false, false, false, false, false, false, false, false, false, absent);
        check(missing.chooserSlot.getVisibility() == View.VISIBLE && "Not installed".contentEquals(missing.serviceValue.getText())
                        && missing.uninstall.getVisibility() == View.GONE
                        && "View on GitHub".contentEquals(missing.open.getContentDescription()),
                "Without Shizuku the Build section shows and Uninstall hides");
        missing.dispose();
    }

    private static void saveAuthPreview(Context context, View view, String filename) throws Exception {
        Bitmap preview = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            view.draw(new Canvas(preview));
            try (FileOutputStream stream = new FileOutputStream(new File(context.getExternalFilesDir(null), filename))) {
                check(preview.compress(Bitmap.CompressFormat.PNG, 100, stream), "Could not save auth preview");
            }
        } finally {
            preview.recycle();
        }
    }

    static void run(Instrumentation test)throws Exception{
        Context c=test.getTargetContext();
        boolean[][] states={
            {false,false,false,false,false,false,false,false},
            {true,false,false,false,false,false,false,false},
            {true,false,false,false,true,false,false,false},
            {true,true,false,false,true,false,false,false},
            {true,true,true,false,true,false,false,false},
            {true,true,true,true,true,false,false,false},
            {true,false,false,false,true,true,false,false},
            {true,true,true,true,true,true,true,false},
            {true,true,true,false,true,false,false,true},
            {true,true,true,true,false,false,false,false}
        };
        for(boolean[] s:states)for(int width:new int[]{280,320,440,720})for(int height:new int[]{360,620,720}){
            ShizukuControlsView v=new ShizukuControlsView(c,s[4]);
            int[] actions={0};for(Button b:new Button[]{v.start,v.stop,v.restart,v.authorize,v.reconnect,v.save,v.clear,v.open})
                b.setOnClickListener(view->actions[0]++);
            v.scroll.setMaximumHeight(dp(c,height-128));render(v,s);
            layout(v,dp(c,width),dp(c,height));
            check(v.getHeight()<=dp(c,height),"Popup exceeds available height");
            check(v.start.isEnabled()==(s[0]&&!s[1]&&s[4]&&!s[5]),"Start eligibility changed");
            check(v.stop.isEnabled()==(s[0]&&s[4]&&(s[1]||s[5])&&!s[6]),"Stop/cancel eligibility changed");
            check(v.restart.isEnabled()==(s[0]&&s[1]&&s[4]&&!s[5]),"Restart eligibility changed");
            check(v.reconnect.isEnabled()==(s[0]&&s[1]&&s[2]&&!s[5]),"Reconnect eligibility changed");
            check(v.authorize.isEnabled()==(s[0]&&s[1]&&!s[2]&&!s[5]),"Authorization eligibility changed");
            check(v.clear.isEnabled()==s[4],"Clear eligibility changed");
            check(v.keyField.getTransformationMethod() instanceof PasswordTransformationMethod,"Field not masked");
            check(!v.keyField.hasFocus(),"Popup opening auto-focused key");
            check(actions[0]==0,"Rendering executed an action");
            if(s[7])check(v.toolkitValue.getText().toString().equals("Root selected"),"Root selection misreported");
            if(s[1]&&!s[5])check(v.serviceValue.getText().toString().equals("Running"),"Missing key conflated with service state");
            fit(v);v.dispose();
        }
        // A saved key folds the Authentication key row; opening it shows the masked editor.
        ShizukuControlsView v=new ShizukuControlsView(c,true);
        TextView keySummary=v.findViewWithTag("shizuku-key-summary");
        View authSection=v.findViewWithTag("shizuku-auth-section");
        check(!v.expanded()&&authSection.getVisibility()==View.GONE&&"Saved".contentEquals(keySummary.getText()),
                "A saved key folds its row and says Saved");
        v.setExpanded(true);
        check(authSection.getVisibility()==View.VISIBLE&&v.keyField.getVisibility()==View.VISIBLE,"Opening the row shows the editor");
        v.keyField.setText("synthetic unsaved draft");v.secret.setShown(true);
        v.setExpanded(false);check(v.keyField.getTransformationMethod() instanceof PasswordTransformationMethod,"Folding did not mask");
        check(!v.expanded()&&authSection.getVisibility()==View.GONE,"Folding hides the editor");
        check(keySummary.getText().toString().contains("Not saved"),"Draft claimed saved");
        render(v,states[5]);v.setExpanded(true);
        check(v.keyField.getText().toString().equals("synthetic unsaved draft"),"Refresh replaced draft");
        v.secret.setShown(true);v.maskKey();check(v.keyField.getTransformationMethod() instanceof PasswordTransformationMethod,"Help mask failed");
        v.keySaved(true);check(!v.expanded()&&"Saved".contentEquals(keySummary.getText()),"Save folds the row and shows Saved");
        v.keySaved(false);check(v.expanded()&&v.keyField.length()==0,"Clear did not reopen empty setup");
        v.dispose();check(v.keyField.length()==0,"Dismiss retained draft");
        preview(test,states);
    }
    static void reflowTapGuard(Instrumentation test,android.app.Activity c)throws Exception{
        for(int initial:new int[]{0,1,2}){
            ShizukuControlsView[] panel={null};android.app.AlertDialog[] dialog={null};int[] stopped={0};
            android.graphics.Rect original=new android.graphics.Rect();
            try{
                test.runOnMainSync(()->{
                    ShizukuControlsView v=panel[0]=new ShizukuControlsView(c,true);
                    check(!v.stop.isEnabled()&&!v.start.isEnabled()&&!v.restart.isEnabled(),"Pre-render lifecycle action enabled");
                    v.stop.setOnClickListener(view->{if(v.secondaryActionReady())stopped[0]++;});v.scroll.setMaximumHeight(dp(c,550));
                    v.render(true,initial!=0,initial==2,false,true,false,false,false,
                            new ShizukuControlStatus.Status("Synthetic status",ShizukuControlStatus.Tone.WARNING));
                    dialog[0]=new android.app.AlertDialog.Builder(c).create();dialog[0].setView(v,0,0,0,0);
                    dialog[0].show();ShizukuControlsView.sizeWindow(dialog[0],true);
                });test.waitForIdleSync();android.os.SystemClock.sleep(100);
                test.runOnMainSync(()->{
                    ShizukuControlsView v=panel[0];Button primary=initial==0?v.start:initial==1?v.authorize:v.reconnect;
                    original.set(rect(v,primary));
                    touch(v,MotionEvent.ACTION_DOWN,original.right-dp(c,32),original.centerY());
                    v.render(true,false,false,false,true,true,false,false,
                            new ShizukuControlStatus.Status("Synthetic status",ShizukuControlStatus.Tone.WARNING));
                });test.waitForIdleSync();
                test.runOnMainSync(()->{
                    ShizukuControlsView v=panel[0];touch(v,MotionEvent.ACTION_UP,original.right-dp(c,32),original.centerY());
                    tap(v,original.right-dp(c,32),original.centerY());
                    android.graphics.Rect stop=rect(v,v.stop);tap(v,stop.centerX(),stop.centerY());
                    v.stop.performClick();
                    v.stop.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,null);
                    v.stop.requestFocus();
                    v.stop.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_ENTER));
                    v.stop.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,android.view.KeyEvent.KEYCODE_ENTER));
                });test.waitForIdleSync();check(stopped[0]==0,"Reflow/repeat tap dispatched Stop");
                android.os.SystemClock.sleep(550);
                test.runOnMainSync(()->{android.graphics.Rect stop=rect(panel[0],panel[0].stop);tap(panel[0],stop.centerX(),stop.centerY());});
                test.waitForIdleSync();check(stopped[0]==1,"Settled Stop touch was blocked");
            }finally{test.runOnMainSync(()->{if(dialog[0]!=null)dialog[0].dismiss();if(panel[0]!=null)panel[0].dispose();});}
        }
    }
    private static android.graphics.Rect rect(ViewGroup root,View child){android.graphics.Rect r=new android.graphics.Rect();child.getDrawingRect(r);root.offsetDescendantRectToMyCoords(child,r);return r;}
    private static void tap(View root,float x,float y){touch(root,MotionEvent.ACTION_DOWN,x,y);touch(root,MotionEvent.ACTION_UP,x,y);}
    private static void touch(View root,int action,float x,float y){long now=android.os.SystemClock.uptimeMillis();MotionEvent e=MotionEvent.obtain(now,now,action,x,y,0);root.dispatchTouchEvent(e);e.recycle();}
    private static void render(ShizukuControlsView v,boolean[] s){
        v.render(s[0],s[1],s[2],s[3],s[4],s[5],s[6],s[7],new ShizukuControlStatus.Status(
                s[3]?"Connected":"Synthetic connection status. Open Help for setup or recovery.",
                s[3]?ShizukuControlStatus.Tone.SUCCESS:ShizukuControlStatus.Tone.WARNING));
    }
    private static void fit(View root){
        if(root.getVisibility()!=View.VISIBLE)return;
        if(root instanceof TextView text&&text.getLayout()!=null){
            check(text.getLayout().getHeight()<=text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom()+2,
                    "Text clipped: "+(text instanceof android.widget.EditText?"key field":text.getText())
                            +" needed="+text.getLayout().getHeight()+" available="+(text.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom())
                            +" width="+text.getWidth());
            for(int i=0;i<text.getLineCount();i++)check(text.getLayout().getEllipsisCount(i)==0,"Text ellipsized");
        }
        if(root instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)fit(group.getChildAt(i));
    }
    private static void layout(View root,int width,int maxHeight){
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(maxHeight,View.MeasureSpec.AT_MOST));
        root.layout(0,0,root.getMeasuredWidth(),root.getMeasuredHeight());
    }
    private static void preview(Instrumentation test,boolean[][] states)throws Exception{
        Context c=test.getTargetContext();Bitmap b=Bitmap.createBitmap(1000,1420,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(b);canvas.drawColor(PodUi.BG);
        Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);label.setColor(PodUi.TEXT);label.setTextSize(19);
        int[] choices={5,1,4,6};String[] labels={"Connected · saved key","Missing key · setup","Reconnect Toolkit","Starting · Stop remains available"};
        float scale=PodUi.scale(c);
        for(int i=0;i<4;i++){
            boolean[] s=states[choices[i]];ShizukuControlsView v=new ShizukuControlsView(c,s[4]);
            v.scroll.setMaximumHeight(dp(c,550));render(v,s);layout(v,dp(c,440),dp(c,660));
            int x=i%2*500,y=i/2*710;canvas.drawText(labels[i],x+16,y+26,label);
            int save=canvas.save();canvas.translate(x+20,y+44);canvas.scale(1f/scale,1f/scale);v.draw(canvas);canvas.restoreToCount(save);v.dispose();
        }
        try(FileOutputStream out=new FileOutputStream(new File(c.getExternalFilesDir(null),"shizuku-states411.png"))){b.compress(Bitmap.CompressFormat.PNG,100,out);}b.recycle();
    }
    private static int dp(Context c,float value){return PodUi.dp(c,value);}
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
