package app.inairos.toolkit;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

/** Presentation only: no preferences, Binder calls, permission requests or automation. */
final class ShizukuControlsView extends LinearLayout {
    final ToolkitScrollView scroll;
    final Button start,stop,restart,reconnect,authorize,save,clear,open,help,keyToggle,addKey;
    /** A neutral X in the top bar (icon control: color-only hover), Help and Open Shizuku beside it. */
    final ImageView close;
    /** The main actions share one row (Pair Shizuku left of Start Shizuku); hidden when none is shown. */
    private final LinearLayout primaryRow;
    /** Open Shizuku as a button beside a lone action in that row; otherwise the top-bar link. */
    private final Button openInRow;
    /** Restart | Stop, shown only while Shizuku runs or is starting/stopping (they're disabled otherwise). */
    private final LinearLayout secondaryRow;
    /**
     * The border of enabled neutral buttons in the Shizuku, Root and Pair Shizuku popups, light enough to
     * see on the glasses (PodUi.CONTROL_BORDER stays for disabled ones).
     */
    static final int BUTTON_BORDER = Color.rgb(96, 104, 115);
    /** A filled button's border, a lighter shade of its fill (lavender on violet) so its edge shows too. */
    static int filledBorder(int fill){return lighter(fill,45);}
    private static int lighter(int color,int percent){
        return Color.rgb(Color.red(color)+(255-Color.red(color))*percent/100,
                Color.green(color)+(255-Color.green(color))*percent/100,Color.blue(color)+(255-Color.blue(color))*percent/100);
    }
    /**
     * A filled button in the Shizuku popups, with a hover and press you can see. PodUi.interactiveRect
     * tints toward the button's own color, which shows nothing on a filled one; here hover and focus lighten the
     * fill with a white edge, and press lightens it more. Disabled is the shared dark grey.
     */
    static android.graphics.drawable.StateListDrawable filledButton(int fill,float radiusDp,Context c){
        android.graphics.drawable.StateListDrawable states=new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},
                PodUi.roundRect(Color.rgb(28,29,32),Color.rgb(52,54,59),radiusDp,c));
        states.addState(new int[]{android.R.attr.state_pressed},PodUi.roundRect(lighter(fill,32),Color.WHITE,radiusDp,c,2));
        states.addState(new int[]{android.R.attr.state_hovered},PodUi.roundRect(lighter(fill,18),Color.WHITE,radiusDp,c,2));
        states.addState(new int[]{android.R.attr.state_focused},PodUi.roundRect(lighter(fill,18),Color.WHITE,radiusDp,c,2));
        states.addState(new int[]{},PodUi.roundRect(fill,filledBorder(fill),radiusDp,c));
        return states;
    }
    /** Opens Toolkit's Shizuku pairing-code window while Shizuku's pairing notification is showing. */
    final Button pair;
    /** Shown when Toolkit can't see Shizuku's pairing notification (notification access off). */
    final TextView pairAccess;
    private ShizukuPairingCodes.State pairing=ShizukuPairingCodes.State.NONE;
    final EditText keyField;
    final SecretField secret;
    final TextView serviceValue,toolkitValue,detail,keyHint;
    /** The status card's colored dot and the folded Authentication key row. */
    private final View statusDot,intentsRule;
    private final TextView keySummary;
    static final String CHECK_KEY="Check saved key",ALLOW_CHECK="Allow Notification access";
    final TextView keyCheck;
    private final TextView keyResult;
    private final android.graphics.drawable.Drawable allowChevron;
    private boolean keyRejected,keyChecking;
    private final PodUi.DisclosureChevron keyChevron;
    private final LinearLayout keyRow,authSection;
    /** Open Shizuku and Uninstall share a row of outlined buttons under the actions. */
    final Button uninstall;
    private final LinearLayout openRow;
    /** Hover on the plain rows reaches this far past their text (the rows bleed into the padding). */
    private static final int ROW_BLEED_DP=12;
    /** Between a folded row under the action buttons and what is above and below it. */
    private static final int ROW_GAP_DP=6;
    private final Callout bootHint;
    private final TextView bootHintText;
    // Live access comes from the helper. Advanced only exposes explicit startup actions for the app.
    private final LinearLayout advancedRow;
    private final PodUi.DisclosureChevron advancedChevron;
    private final TextView manualResult;
    private boolean advancedOpen, manualBusy;
    /** "TCP port 5555 is open", a folded row shown only while it is, with what that means and how to close it. */
    private final LinearLayout tcpRow;
    private final View buildRule;
    private final TextView tcpLabel;
    private final PodUi.DisclosureChevron tcpChevron;
    final TcpModeNotes tcpNotes;
    private boolean tcpOpen;
    final TextView runsAsRoot,runsAsNoRoot,useSui,useApp;
    private final LinearLayout runsAsGroup,useGroup;
    private final TextView runsAsNote,useNote,recommendIntro,cannotBody;
    private ShizukuKind helpSession;
    private String rootFeatures="", startupNote="";
    private static String authExplainerText(){
        return "An auth key lets Toolkit start or stop supported builds. Copy it from Intents or Automation in "
                +ShizukuApp.name()+". Pairing codes go in Pair Shizuku.";
    }
    /** The texts that send the user to the app follow the installed build's name. */
    private void nameApp(){
        say(authExplainer,authExplainerText());say(recommendIntro,ShizukuStartSupport.boxIntro());
        say(cannotBody,ShizukuStartSupport.noteBody());say(runsAsNote,runsAsNote());
    }
    private static void say(TextView view,String text){
        if(!text.contentEquals(view.getText().toString().replace(LastWords.NO_BREAK,' ')))view.setText(text);
    }
    static String runsAsNote(){
        return "Root uses Toolkit's root access only if Magisk also allows Shizuku. "
                +"No root may stop Shizuku for all apps. Then start it with wireless debugging in "+ShizukuApp.name()+".";
    }
    static String shellSession(){
        return "Toolkit follows Shizuku automatically. Change the startup method in "+ShizukuApp.name()+" to switch access.";
    }
    static final String ROOT_SESSION="Toolkit follows Shizuku automatically. Revoking access in Magisk can leave this root session running. Stop Shizuku to end it.",
            SUI_SESSION="Sui provides root through its module. Manage the module in Magisk.",
            USE_NOTE="Toolkit connects through the one you pick, after Toolkit restarts. To remove Sui itself, use Magisk.";
    /** Shizuku-Next's own switch, in the words of the main page's key card. */
    static final String REQUIRE_TOKEN="Require the auth token",
            AUTH_REQUIRED=REQUIRE_TOKEN+" is on by default in Shizuku-Next. Keeping it on is recommended. If it's off, "
                    +"any app can start or stop Shizuku.",
            AUTH_KEYLESS=REQUIRE_TOKEN+" must be off in Shizuku-Next for this. While it's off, any app can start or stop Shizuku.";
    /** Opens the Shizuku intents page (MainActivity sets the click). */
    final TextView moreIntents;
    static final String MORE_INTENTS="Intents for automation apps";
    /** The Shizuku build chooser (ShizukuBuildChooser) goes here, above the status. */
    final LinearLayout chooserSlot;
    private final LinearLayout keyBody;
    /** Automation auth mode choice (rendered through setAutomationAuthMode; user picks go to authListener). */
    private final RadioGroup authGroup;
    private final RadioButton authKey,authNone;
    private final TextView authNote;
    private java.util.function.Consumer<Boolean> authListener;
    private boolean authShowChoice,authKeyless,authEnabled=true,authRendering;
    /** Toolkit can send Start right now (render's automationReady); the green saved line needs it. */
    private boolean startReady;
    private final Button getShizuku;
    /**
     * The auth key guidance follows what the installed build accepts (ShizukuStartSupport), not its name:
     * an amber Recommended box (where the token is) while a build Toolkit can start has no key, a green line once the
     * key is saved, and an amber-headed note for a build Toolkit can't start. Without a support value the general
     * explainer stays, as before.
     */
    private final TextView authExplainer,buildLabel,savedLine,recommendUntested,cannotLast;
    private final LinearLayout recommendGroup,cannotNote;
    private final NumberedSteps recommendSteps;
    /** The note's link to the Build section above. */
    final TextView seeBuilds;
    private ShizukuStartSupport support;
    private boolean expanded,dirty,settingText,hasSavedKey,notInstalled;
    private String keySteps=ShizukuBuildCatalog.keySteps(null);
    private final Rect stopBounds=new Rect(),restartBounds=new Rect();
    private final Rect nextStopBounds=new Rect(),nextRestartBounds=new Rect();
    private boolean actionsLaidOut,swallowTouch,touchActive;
    private int layoutGeneration,touchGeneration;
    private long secondaryTouchReadyAt;

    ShizukuControlsView(Context c){this(c,false);}
    ShizukuControlsView(Context c,boolean savedKey){
        super(c);setOrientation(VERTICAL);setTag("shizuku-controls-panel");
        setBackground(PodUi.roundRect(PodUi.DIALOG_FILL,PodUi.PAGE_CARD_BORDER, 20,c));
        setFocusableInTouchMode(true);
        LinearLayout header=row();header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(18),dp(6),dp(4),0);
        TextView title=text("Manage Shizuku",19,PodUi.TEXT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title,new LayoutParams(0,dp(44),1));
        // The top bar is the title, a Help icon and Close, so the title is never cut short.
        help=plain("");help.setTag("shizuku-controls-help");help.setContentDescription("Help");help.setTooltipText("Help");
        help.setMinWidth(0);help.setMinimumWidth(0);help.setMinHeight(0);help.setMinimumHeight(0);
        HelpGlyph helpGlyph=new HelpGlyph(c);helpGlyph.setBounds(0,0,dp(20),dp(20));
        help.setCompoundDrawablesRelative(helpGlyph,null,null,null);help.setPaddingRelative(dp(12),0,0,0);
        header.addView(help,new LayoutParams(dp(44),dp(44)));
        close=closeIcon();header.addView(close,new LayoutParams(dp(44),dp(44)));addView(header);
        // An outlined button beside Uninstall, under the actions. No chevron (it is a
        // button), and "Uninstall Shizuku" so it can't read as uninstalling Toolkit.
        // One line without setSingleLine: its horizontal scrolling can push centred button text out of view.
        open=action(ShizukuApp.open());open.setTag("shizuku-open-link");open.setMaxLines(1);
        open.setEllipsize(android.text.TextUtils.TruncateAt.END);
        uninstall=action("Uninstall Shizuku");uninstall.setTag("shizuku-uninstall");uninstall.setMaxLines(1);
        uninstall.setEllipsize(android.text.TextUtils.TruncateAt.END);
        uninstall.setVisibility(GONE);

        scroll=new ToolkitScrollView(c);scroll.setAdaptiveRailGutter(true);scroll.setFillViewport(false);
        scroll.setPalette(Color.TRANSPARENT,PodUi.BORDER,PodUi.BLUE);
        LinearLayout body=new LinearLayout(c);body.setOrientation(VERTICAL);
        body.setPadding(dp(18),dp(2),dp(18),dp(16));  // Bottom gap matches the space above the title
        // One status card: a colored dot, Shizuku's state, Toolkit's connection and any detail line.
        LinearLayout statusGroup=row();statusGroup.setGravity(Gravity.TOP);statusGroup.setTag("shizuku-status-card");
        statusGroup.setPadding(dp(14),dp(12),dp(14),dp(12));
        statusGroup.setBackground(PodUi.roundRect(PodUi.BG,PodUi.BORDER,14,c));
        statusDot=new View(c);statusDot.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams dotParams=new LayoutParams(dp(10),dp(10));dotParams.topMargin=dp(6);dotParams.setMarginEnd(dp(12));
        statusGroup.addView(statusDot,dotParams);
        LinearLayout statusLines=new LinearLayout(c);statusLines.setOrientation(VERTICAL);
        serviceValue=text("Checking…",16,PodUi.TEXT);serviceValue.setTag("shizuku-service-state");
        serviceValue.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        statusLines.addView(serviceValue,new LayoutParams(-1,-2));
        toolkitValue=text("",13,PodUi.SECONDARY);toolkitValue.setTag("shizuku-toolkit-state");
        LayoutParams toolkitParams=new LayoutParams(-1,-2);toolkitParams.topMargin=dp(2);
        statusLines.addView(toolkitValue,toolkitParams);
        detail=text("",13,PodUi.WARNING);detail.setTag("shizuku-status-detail");
        LayoutParams detailParams=new LayoutParams(-1,-2);detailParams.topMargin=dp(4);
        statusLines.addView(detail,detailParams);
        statusGroup.addView(statusLines,new LayoutParams(0,-2,1));
        body.addView(statusGroup,params(-2,4));
        statusDot(PodUi.SECONDARY);
        // Shizuku's own Start on boot is off, so it won't come back after a restart (seen on the Pod).
        bootHint=new Callout(c,PodUi.WARNING,ShizukuSetupSteps.BOOT_HINT_TITLE,"shizuku-boot-hint");
        bootHintText=bootHint.addText("",PodUi.TEXT);bootHint.setVisibility(GONE);
        body.addView(bootHint,params(-2,10));
        useGroup=choiceRow("Use","shizuku-use");useSui=choice(useGroup,"Sui","shizuku-use-sui");
        useApp=choice(useGroup,"Shizuku app","shizuku-use-app");useNote=choiceNote(useGroup,USE_NOTE);
        body.addView(useGroup,params(-2,10));
        useGroup.setVisibility(GONE);

        start=action("Start Shizuku");reconnect=action("Reconnect Toolkit");
        authorize=action("Authorize Toolkit");addKey=action("Add auth key");getShizuku=action("Get Shizuku-Next");
        pair=action("Enter pairing code");pair.setTag("shizuku-pairing-button");pair.setVisibility(GONE);
        // One row; the shown buttons share its width 8 dp apart (dividers only between visible ones).
        primaryRow=row();primaryRow.setShowDividers(SHOW_DIVIDER_MIDDLE);
        android.graphics.drawable.GradientDrawable gap=new android.graphics.drawable.GradientDrawable();
        gap.setColor(Color.TRANSPARENT);gap.setSize(dp(8),1);primaryRow.setDividerDrawable(gap);
        openInRow=action(ShizukuApp.open());openInRow.setTag("shizuku-open-in-row");openInRow.setVisibility(GONE);
        openInRow.setOnClickListener(v->open.performClick());  // the same action as the top-bar link
        for(Button button:new Button[]{pair,start,reconnect,authorize,addKey,getShizuku,openInRow})
            primaryRow.addView(button,new LayoutParams(0,dp(44),1));
        body.addView(primaryRow,params(-2,12));
        pairAccess=text("Pairing code help needs notification access",13,PodUi.CYAN);
        pairAccess.setTag("shizuku-pairing-access");pairAccess.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        pairAccess.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));pairAccess.setClickable(true);pairAccess.setFocusable(true);
        android.graphics.drawable.Drawable chevron=c.getDrawable(R.drawable.ic_link_chevron);
        if(chevron!=null){chevron=chevron.mutate();chevron.setTintList(pairAccess.getTextColors());chevron.setBounds(0,0,dp(8),dp(12));
            pairAccess.setCompoundDrawablesRelative(null,null,chevron,null);
            pairAccess.setCompoundDrawablePadding(Math.round(pairAccess.getPaint().measureText("  ")));}
        pairAccess.setVisibility(GONE);
        LayoutParams accessParams=new LayoutParams(-2,dp(40));accessParams.topMargin=dp(4);body.addView(pairAccess,accessParams);
        PodUi.linkHover(pairAccess);  // Hover
        // The always-visible editor replaces the Add key call to action; the field stays for callers.
        addKey.setVisibility(GONE);
        LinearLayout secondary=row();secondaryRow=secondary;restart=action("Restart Shizuku");stop=action("Stop Shizuku");
        secondary.addView(restart,new LayoutParams(0,dp(44),1));
        LayoutParams stopParams=new LayoutParams(0,dp(44),1);stopParams.setMarginStart(dp(8));secondary.addView(stop,stopParams);
        body.addView(secondary,params(44,8));
        for(Button button:new Button[]{start,stop,restart,reconnect,authorize})button.setEnabled(false);
        openRow=row();openRow.setTag("shizuku-open-row");
        openRow.addView(open,new LayoutParams(0,dp(44),1));
        LayoutParams uninstallParams=new LayoutParams(0,dp(44),1);uninstallParams.setMarginStart(dp(8));
        openRow.addView(uninstall,uninstallParams);
        body.addView(openRow,params(44,8));
        setOpenLabel(ShizukuApp.open());

        TextView advanced=text("Advanced",15,PodUi.TEXT);
        advancedChevron=new PodUi.DisclosureChevron(c);
        advancedRow=sectionRow(advanced,text("Manual startup",13,PodUi.SECONDARY),advancedChevron,
                ()->setAdvanced(!advancedOpen));
        advancedRow.setTag("shizuku-advanced");
        advancedRow.setVisibility(GONE);
        body.addView(advancedRow,underButtons(advancedRow));
        runsAsGroup=choiceRow("Change access","shizuku-runs-as");
        runsAsRoot=choice(runsAsGroup,"Root","shizuku-runs-as-root");
        runsAsNoRoot=choice(runsAsGroup,"No root","shizuku-runs-as-no-root");
        runsAsNote=choiceNote(runsAsGroup,runsAsNote());
        body.addView(runsAsGroup,params(-2,0));
        manualResult=text("",13,PodUi.WARNING);
        manualResult.setTag("shizuku-manual-result");
        manualResult.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        manualResult.setVisibility(GONE);
        body.addView(manualResult,params(-2,4));
        setAdvanced(false);
        tcpLabel=text("",15,PodUi.TEXT);
        tcpChevron=new PodUi.DisclosureChevron(c);
        tcpRow=sectionRow(new PairedLine(c,tcpLabel,text(TcpModeNotes.HOW,13,PodUi.SECONDARY)),text("",13,PodUi.SECONDARY),
                tcpChevron,()->setTcpOpen(!tcpOpen));
        tcpRow.setTag("shizuku-tcp");tcpRow.setVisibility(GONE);
        body.addView(tcpRow,underButtons(tcpRow));
        tcpNotes=new TcpModeNotes(c,"shizuku-tcp-notes");
        body.addView(tcpNotes,params(-2,0));
        setTcpOpen(false);

        // The Build section is always shown (build menu, status, action), so Shizuku can be installed
        // or changed at any time; its longer text folds under Details. Authentication key stays a folded row.
        buildRule=rule();body.addView(buildRule,params(1,14));
        buildLabel=text("Build",15,PodUi.TEXT);buildLabel.setTag("shizuku-build-label");
        androidx.core.view.ViewCompat.setAccessibilityHeading(buildLabel,true);
        body.addView(buildLabel,params(-2,10));
        chooserSlot=new LinearLayout(c);chooserSlot.setOrientation(VERTICAL);chooserSlot.setPadding(0,0,0,dp(4));
        LayoutParams slotParams=params(-2,4);slotParams.setMarginStart(-dp(ROW_BLEED_DP));slotParams.setMarginEnd(-dp(ROW_BLEED_DP));
        body.addView(chooserSlot,slotParams);
        body.addView(rule(),params(1,0));
        keyToggle=plain("");keyToggle.setText(c.getString(R.string.authentication_key));
        keyToggle.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        keyToggle.setPadding(0,0,0,0);keyToggle.setTextColor(PodUi.TEXT);
        keyToggle.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(15));keyToggle.setTypeface(Typeface.DEFAULT);
        keyToggle.setClickable(false);keyToggle.setFocusable(false);keyToggle.setLongClickable(false);
        keyToggle.setStateListAnimator(null);keyToggle.setDuplicateParentStateEnabled(true);
        keySummary=text("",13,PodUi.SECONDARY);keySummary.setTag("shizuku-key-summary");keySummary.setMaxLines(1);
        keyChevron=new PodUi.DisclosureChevron(c);
        keyRow=sectionRow(keyToggle,keySummary,keyChevron,()->setExpanded(!expanded));
        keyRow.setTag("shizuku-key-row");
        body.addView(keyRow,bleedParams());
        authSection=new LinearLayout(c);authSection.setOrientation(VERTICAL);authSection.setTag("shizuku-auth-section");
        authSection.setPadding(0,0,0,dp(10));
        body.addView(authSection,params(-2,0));
        authExplainer=text(authExplainerText(),12.5f,PodUi.SECONDARY);
        authExplainer.setTag("shizuku-auth-explainer");authExplainer.setPadding(0,0,0,dp(6));
        authSection.addView(authExplainer,params(-2,0));
        // "Recommended: let Toolkit start Shizuku for you": amber heading and edge, white steps, then the
        // two limits in grey under the box. Shown while a build Toolkit can start has no key saved.
        recommendGroup=new LinearLayout(c);recommendGroup.setOrientation(VERTICAL);
        recommendGroup.setTag("shizuku-auth-recommended-group");recommendGroup.setPadding(0,0,0,dp(10));
        Callout recommend=new Callout(c,PodUi.WARNING,ShizukuStartSupport.BOX_TITLE,"shizuku-auth-recommended");
        recommend.title.setTextColor(PodUi.WARNING);
        recommendIntro=recommend.addText(ShizukuStartSupport.boxIntro(),PodUi.TEXT);
        recommendSteps=new NumberedSteps(c);recommendSteps.setTag("shizuku-auth-steps");
        LayoutParams stepsParams=new LayoutParams(-1,-2);stepsParams.topMargin=dp(8);
        recommend.addBody(recommendSteps,stepsParams);
        TextView after=recommend.addText(ShizukuStartSupport.BOX_AFTER,PodUi.TEXT);
        ((LayoutParams)after.getLayoutParams()).topMargin=dp(8);
        recommendUntested=recommend.addText(ShizukuStartSupport.UNTESTED,PodUi.SECONDARY);
        recommendUntested.setTag("shizuku-auth-untested");
        recommendGroup.addView(recommend,params(-2,0));
        TextView limitCheck=text(ShizukuStartSupport.LIMIT_CHECK,12,PodUi.SECONDARY);limitCheck.setTag("shizuku-auth-limit-check");
        recommendGroup.addView(limitCheck,params(-2,6));
        TextView limitWindow=text(ShizukuStartSupport.LIMIT_WINDOW,12,PodUi.SECONDARY);limitWindow.setTag("shizuku-auth-limit-window");
        recommendGroup.addView(limitWindow,params(-2,2));
        recommendGroup.setVisibility(GONE);authSection.addView(recommendGroup,params(-2,0));
        savedLine=text(ShizukuStartSupport.SAVED_LINE,13,PodUi.SUCCESS);savedLine.setTag("shizuku-auth-saved");
        savedLine.setPadding(0,0,0,dp(8));savedLine.setVisibility(GONE);authSection.addView(savedLine,params(-2,0));
        // A build Toolkit can't start: amber heading, white body, grey last line and a link to the builds.
        cannotNote=new LinearLayout(c);cannotNote.setOrientation(VERTICAL);cannotNote.setTag("shizuku-auth-cannot");
        TextView cannotTitle=text(ShizukuStartSupport.NOTE_TITLE,14,PodUi.WARNING);
        cannotTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);cannotTitle.setTag("shizuku-auth-cannot-title");
        androidx.core.view.ViewCompat.setAccessibilityHeading(cannotTitle,true);
        cannotNote.addView(cannotTitle,params(-2,0));
        cannotBody=text(ShizukuStartSupport.noteBody(),13,PodUi.TEXT);cannotBody.setTag("shizuku-auth-cannot-body");
        cannotNote.addView(cannotBody,params(-2,4));
        cannotLast=text("",12.5f,PodUi.SECONDARY);cannotLast.setTag("shizuku-auth-cannot-last");
        cannotNote.addView(cannotLast,params(-2,8));
        seeBuilds=text(ShizukuStartSupport.NOTE_LINK,13,PodUi.CYAN);seeBuilds.setTag("shizuku-auth-see-builds");
        seeBuilds.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        seeBuilds.setTextColor(PodUi.iconFeedbackTint(PodUi.CYAN));seeBuilds.setClickable(true);seeBuilds.setFocusable(true);
        android.graphics.drawable.Drawable buildsChevron=c.getDrawable(R.drawable.ic_link_chevron);
        if(buildsChevron!=null){buildsChevron=buildsChevron.mutate();buildsChevron.setTintList(seeBuilds.getTextColors());
            buildsChevron.setBounds(0,0,dp(8),dp(12));seeBuilds.setCompoundDrawablesRelative(null,null,buildsChevron,null);
            seeBuilds.setCompoundDrawablePadding(Math.round(seeBuilds.getPaint().measureText("  ")));}
        LayoutParams seeParams=new LayoutParams(-2,dp(40));cannotNote.addView(seeBuilds,seeParams);
        PodUi.linkHover(seeBuilds);
        seeBuilds.setOnClickListener(v->{v.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK);
            scroll.smoothScrollTo(0,Math.max(0,buildLabel.getTop()-dp(8)));});
        cannotNote.setVisibility(GONE);authSection.addView(cannotNote,params(-2,0));
        authGroup=new RadioGroup(c);authGroup.setOrientation(HORIZONTAL);authGroup.setTag("shizuku-auth-mode-group");
        authKey=authOption("Auth Key","shizuku-auth-mode-key");authNone=authOption("No Auth Key","shizuku-auth-mode-none");
        authGroup.addView(authKey,new RadioGroup.LayoutParams(-2,-1,1));
        RadioGroup.LayoutParams noKeyParams=new RadioGroup.LayoutParams(-2,-1,1);
        noKeyParams.setMarginStart(dp(8));
        authGroup.addView(authNone,noKeyParams);
        authGroup.setOnCheckedChangeListener((group,id)->{
            if(authRendering)return;
            boolean none=id==authNone.getId();
            authKeyless=none;applyAuthMode();
            if(authListener!=null)authListener.accept(none);
        });
        authGroup.setVisibility(GONE);authSection.addView(authGroup,params(-2,0));
        authNote=text("",12.5f,PodUi.SECONDARY);authNote.setTag("shizuku-auth-note");
        authNote.setPadding(0,dp(4),0,dp(8));authNote.setVisibility(GONE);
        authSection.addView(authNote,params(-2,0));
        keyBody=new LinearLayout(c);keyBody.setOrientation(VERTICAL);
        keyField=new EditText(c);keyField.setSingleLine(true);keyField.setHint("Paste auth key");
        keyField.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(15));
        keyField.setTextColor(PodUi.TEXT);keyField.setHintTextColor(PodUi.SECONDARY);
        keyField.setIncludeFontPadding(false);keyField.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        CredentialDisplay.privateEntry(keyField);
        keyField.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        keyField.setPadding(dp(12),0,dp(12),0);
        keyField.setBackground(GlassSurface.field(c, 12));  // See-through
        secret=new SecretField(keyField);keyBody.addView(secret,params(48,0));
        keyHint=text("",12.5f,PodUi.WARNING);
        keyBody.addView(keyHint,params(-2,8));
        LinearLayout storage=row();storage.setGravity(Gravity.TOP);
        ImageView lock=new ImageView(c);lock.setImageResource(R.drawable.ic_privacy_lock);
        lock.setImageTintList(android.content.res.ColorStateList.valueOf(PodUi.SECONDARY));
        lock.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams icon=new LayoutParams(dp(14),dp(14));icon.setMarginEnd(dp(6));icon.topMargin=dp(2);storage.addView(lock,icon);
        storage.addView(text("Encrypted and saved locally on this Pod. Not uploaded.",12.5f,Color.rgb(184,193,202)),new LayoutParams(0,-2,1));
        keyBody.addView(storage,params(-2,6));
        LinearLayout keyActions=row();save=action("Save key");clear=action("Clear key");
        keyActions.addView(save,new LayoutParams(0,dp(44),1));
        LayoutParams clearParams=new LayoutParams(0,dp(44),1);clearParams.setMarginStart(dp(8));keyActions.addView(clear,clearParams);
        keyBody.addView(keyActions,params(44,10));authSection.addView(keyBody,params(-2,0));
        // Asks Shizuku about the saved key; its answer goes on the line under it.
        keyCheck=PodUi.textLink(c,CHECK_KEY,CHECK_KEY);keyCheck.setTag("shizuku-key-check");keyCheck.setVisibility(GONE);
        allowChevron=keyCheck.getCompoundDrawablesRelative()[2];  // Only for the link that opens Android's settings
        keyCheck.setCompoundDrawablesRelative(null,null,null,null);
        LayoutParams checkParams=new LayoutParams(-2,dp(40));checkParams.topMargin=dp(6);
        checkParams.setMarginStart(-keyCheck.getPaddingStart());  // Its words start on the buttons' left edge
        authSection.addView(keyCheck,checkParams);
        keyResult=text("",13,PodUi.SECONDARY);keyResult.setTag("shizuku-key-result");keyResult.setVisibility(GONE);
        keyResult.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        authSection.addView(keyResult,params(-2,2));
        intentsRule=rule();body.addView(intentsRule,params(1,0));
        // The Shizuku intents page, shown when the installed build has automation intents.
        // A plain row (white label, gray chevron) rather than another cyan link.
        // Thedjchi's build only has Start and Stop, so "More intents" promised too much.
        moreIntents=text(MORE_INTENTS,15,PodUi.TEXT);moreIntents.setTag("shizuku-more-intents");
        moreIntents.setMinHeight(dp(52));moreIntents.setClickable(true);moreIntents.setFocusable(true);
        moreIntents.setBackground(PodUi.interactiveRect(Color.TRANSPARENT,Color.TRANSPARENT,10,c));
        moreIntents.setTextColor(PodUi.iconFeedbackTint(PodUi.TEXT));
        android.graphics.drawable.Drawable intentsChevron=c.getDrawable(R.drawable.ic_link_chevron);
        if(intentsChevron!=null){intentsChevron=intentsChevron.mutate();intentsChevron.setBounds(0,0,dp(8),dp(12));
            intentsChevron.setTintList(GlassSurface.ROW_ARROW);moreIntents.setCompoundDrawablesRelative(null,null,intentsChevron,null);}
        moreIntents.setPaddingRelative(dp(ROW_BLEED_DP),0,dp(ROW_BLEED_DP+4),0);
        moreIntents.setVisibility(GONE);intentsRule.setVisibility(GONE);
        body.addView(moreIntents,bleedParams());
        body.setClipToPadding(false);  // The rows' hover reaches into the body's side padding
        scroll.addView(body,new android.widget.ScrollView.LayoutParams(-1,-2));addView(scroll,new LayoutParams(-1,-2));
        // Compatibility: Add key opens the folded Authentication key row and focuses the field.
        addKey.setOnClickListener(v->{setExpanded(true);keyField.requestFocus();scroll.post(()->scroll.smoothScrollTo(0,keyRow.getTop()));});
        getShizuku.setOnClickListener(v->open.performClick());
        keyField.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable value){if(!settingText){dirty=value.toString().trim().length()>0;updateKeyLabel();emphasizeSave();}}
        });
        keySaved(savedKey);requestFocus();
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        super.onLayout(changed,left,top,right,bottom);
        bounds(stop,nextStopBounds);bounds(restart,nextRestartBounds);
        if(actionsLaidOut&&(!stopBounds.equals(nextStopBounds)||!restartBounds.equals(nextRestartBounds))){
            layoutGeneration++;secondaryTouchReadyAt=SystemClock.uptimeMillis()+500L;
        }
        stopBounds.set(nextStopBounds);restartBounds.set(nextRestartBounds);actionsLaidOut=true;
    }
    private void bounds(View view,Rect rect){view.getDrawingRect(rect);offsetDescendantRectToMyCoords(view,rect);}
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            touchActive=true;touchGeneration=layoutGeneration;
            visibleBounds(stop,nextStopBounds);visibleBounds(restart,nextRestartBounds);
            swallowTouch=SystemClock.uptimeMillis()<secondaryTouchReadyAt
                    &&(nextStopBounds.contains((int)event.getX(),(int)event.getY())
                    ||nextRestartBounds.contains((int)event.getX(),(int)event.getY()));
        }else if(touchActive&&!swallowTouch&&touchGeneration!=layoutGeneration){
            MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);cancel.recycle();swallowTouch=true;
        }
        boolean handled=swallowTouch||super.dispatchTouchEvent(event);
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){touchActive=false;swallowTouch=false;}
        return handled;
    }
    private void visibleBounds(View view,Rect rect){
        if(view.getLocalVisibleRect(rect))offsetDescendantRectToMyCoords(view,rect);else rect.setEmpty();
    }
    boolean secondaryActionReady(){return SystemClock.uptimeMillis()>=secondaryTouchReadyAt;}
    /** A hairline between the folded rows. */
    private View rule(){
        View line=new View(getContext());line.setBackgroundColor(Color.rgb(0x2E,0x30,0x36));
        line.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);return line;
    }
    /** A folded row: label, a short summary at the end, and a gray chevron; the whole row is the target. */
    private LinearLayout sectionRow(View label,TextView summary,PodUi.DisclosureChevron chevron,Runnable toggle){
        LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);line.setMinimumHeight(dp(52));
        line.setPaddingRelative(dp(ROW_BLEED_DP),0,dp(ROW_BLEED_DP),0);  // Paired with bleedParams()
        line.setClickable(true);line.setFocusable(true);
        line.setBackground(PodUi.interactiveRect(Color.TRANSPARENT,Color.TRANSPARENT,10,getContext()));
        line.addView(label,new LayoutParams(0,-2,1));
        LayoutParams summaryParams=new LayoutParams(-2,-2);summaryParams.setMarginStart(dp(8));
        line.addView(summary,summaryParams);
        ImageView arrow=new ImageView(getContext());arrow.setImageDrawable(chevron);arrow.setDuplicateParentStateEnabled(true);
        arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams arrowParams=new LayoutParams(dp(16),dp(16));arrowParams.setMarginStart(dp(8));arrowParams.setMarginEnd(dp(4));
        line.addView(arrow,arrowParams);
        line.setOnClickListener(v->toggle.run());
        return line;
    }
    /** A row's label with its summary at the end of the same line, or under it when the popup is too narrow for both. */
    @android.annotation.SuppressLint("ViewConstructor")  // made in code with its two lines, never from XML
    static final class PairedLine extends LinearLayout {
        private final TextView label,summary;
        private final int gap;
        private final LayoutParams beside=new LayoutParams(0,-2,1),above=new LayoutParams(-1,-2);
        PairedLine(Context c,TextView label,TextView summary){
            super(c);this.label=label;this.summary=summary;gap=PodUi.dp(c,8);
            setGravity(Gravity.CENTER_VERTICAL);
            addView(label,beside);addView(summary,new LayoutParams(-2,-2));
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int any=MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED);
            label.measure(any,any);summary.measure(any,any);
            boolean stacked=label.getMeasuredWidth()+gap+summary.getMeasuredWidth()>MeasureSpec.getSize(widthSpec);
            if(stacked!=(getOrientation()==VERTICAL)){
                setOrientation(stacked?VERTICAL:HORIZONTAL);setGravity(stacked?Gravity.START:Gravity.CENTER_VERTICAL);
                label.setLayoutParams(stacked?above:beside);
                setPadding(0,stacked?gap:0,0,stacked?gap:0);
            }
            super.onMeasure(widthSpec,heightSpec);
        }
    }
    private void statusDot(int color){
        android.graphics.drawable.GradientDrawable dot=new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);dot.setColor(color);statusDot.setBackground(dot);
    }
    /** The build chooser goes in the always-shown Build section; its Details row bleeds like the other rows. */
    void addChooser(ShizukuBuildChooser chooser){
        chooserSlot.addView(chooser,new LayoutParams(-1,-2));
        chooser.useRowBleed(dp(ROW_BLEED_DP));
        chooser.hideUninstall();
    }
    /** Uninstall sits beside Open Shizuku while a known Shizuku build is installed and no job runs. */
    void setUninstall(ShizukuBuildCatalog.Build installed,boolean available){
        uninstall.setVisibility(available&&installed!=null?VISIBLE:GONE);
        if(installed!=null)uninstall.setContentDescription("Uninstall "+installed.fullName()+" by "+installed.owner());
        style(uninstall,true,false,PodUi.ERROR);
    }
    /** Plain centred text; the outlined button already reads as tappable. */
    private void setOpenLabel(String label){
        open.setText(label);open.setContentDescription(label);
    }
    /** A folded row right under the action buttons: as high as a touch target needs, its highlight clear of them. */
    private LayoutParams underButtons(View line){
        line.setMinimumHeight(dp(48));LayoutParams p=bleedParams();p.topMargin=dp(ROW_GAP_DP);return p;
    }
    /** The line above Build: the same gap under such a row as over it, more under buttons and texts. */
    private void spaceBuildRule(){
        if(buildRule==null)return;  // Still being made
        boolean row=tcpRow.getVisibility()==VISIBLE
                ||advancedRow.getVisibility()==VISIBLE&&!advancedOpen&&manualResult.getVisibility()!=VISIBLE;
        LayoutParams p=(LayoutParams)buildRule.getLayoutParams();int top=dp(row?ROW_GAP_DP:14);
        if(p.topMargin!=top){p.topMargin=top;buildRule.setLayoutParams(p);}
    }
    /** A full-width row whose hover reaches ROW_BLEED_DP past the text on both sides. */
    private LayoutParams bleedParams(){
        LayoutParams p=params(-2,0);p.setMarginStart(-dp(ROW_BLEED_DP));p.setMarginEnd(-dp(ROW_BLEED_DP));return p;
    }
    /** A stroked help glyph: gray at rest, white while hovered, pressed or focused (no box, 923). */
    private static final class HelpGlyph extends android.graphics.drawable.Drawable {
        private final android.graphics.Paint ink=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path mark=new android.graphics.Path();
        private final float unit;
        private int color=PodUi.SECONDARY;
        HelpGlyph(Context context){
            unit=context.getResources().getDisplayMetrics().density;
            ink.setStyle(android.graphics.Paint.Style.STROKE);ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            ink.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        @Override public boolean isStateful(){return true;}
        @Override protected boolean onStateChange(int[] state){
            boolean active=false;
            for(int value:state)if(value==android.R.attr.state_pressed||value==android.R.attr.state_hovered
                    ||value==android.R.attr.state_focused)active=true;
            int next=active?PodUi.TEXT:PodUi.SECONDARY;
            if(next==color)return false;
            color=next;invalidateSelf();return true;
        }
        @Override public void draw(android.graphics.Canvas canvas){
            Rect bounds=getBounds();float cx=bounds.exactCenterX(),cy=bounds.exactCenterY(),u=bounds.width()/20f;
            ink.setColor(color);ink.setStrokeWidth(1.6f*unit);
            canvas.drawCircle(cx,cy,8.5f*u,ink);
            mark.reset();mark.moveTo(cx-2.6f*u,cy-2.4f*u);
            mark.cubicTo(cx-2.6f*u,cy-5.6f*u,cx+2.8f*u,cy-5.6f*u,cx+2.8f*u,cy-2.2f*u);
            mark.cubicTo(cx+2.8f*u,cy-0.2f*u,cx,cy+0.2f*u,cx,cy+2f*u);
            canvas.drawPath(mark,ink);
            ink.setStrokeWidth(2f*unit);canvas.drawPoint(cx,cy+4.6f*u,ink);
        }
        @Override public void setAlpha(int alpha){ink.setAlpha(alpha);}
        @Override public void setColorFilter(android.graphics.ColorFilter filter){ink.setColorFilter(filter);}
        @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
    }
    void render(boolean installed,boolean running,boolean authorized,boolean connected,boolean hasKey,
            boolean busy,boolean stopPending,boolean rootSelected,ShizukuControlStatus.Status status){
        render(installed,running,authorized,connected,hasKey,hasKey,busy,stopPending,rootSelected,status);
    }
    void render(boolean installed,boolean running,boolean authorized,boolean connected,boolean hasKey,
            boolean automationReady,boolean busy,boolean stopPending,boolean rootSelected,ShizukuControlStatus.Status status){
        hasSavedKey=hasKey;notInstalled=!installed;startReady=automationReady;updateKeyLabel();
        // One status card. The first line is Shizuku itself, the second is Toolkit's connection.
        serviceValue.setText(!installed?"Not installed":busy?(stopPending?"Stopping…":running?runningLabel():"Starting…"):running?runningLabel():"Not running");
        toolkitValue.setText(rootSelected?"Root selected":running&&!authorized?"Toolkit needs permission"
                :connected?(kind==ShizukuKind.SUI?"Toolkit connected through Sui":"Toolkit connected")
                :busy?"Toolkit waiting…":"Toolkit disconnected");
        toolkitValue.setTextColor(running&&!authorized&&!rootSelected?PodUi.WARNING:PodUi.SECONDARY);
        // Never present a selected source, an old grant or a successful start as current access.
        helpSession=running&&authorized&&connected&&!rootSelected&&!stopPending&&kind!=null ? kind : null;
        statusDot(!installed||rootSelected?PodUi.SECONDARY:running&&authorized&&connected&&!busy?PodUi.SUCCESS:PodUi.WARNING);
        detail.setText(status.text);detail.setTextColor(status.tone==ShizukuControlStatus.Tone.ERROR?PodUi.ERROR:PodUi.WARNING);
        boolean permissionShown = running && !authorized && !rootSelected
                && ShizukuControlStatus.AUTHORIZATION_REQUIRED.equals(status.text);
        detail.setVisibility(status.tone==ShizukuControlStatus.Tone.SUCCESS || permissionShown ? GONE : VISIBLE);
        style(start,installed&&!running&&automationReady&&!busy&&kind!=ShizukuKind.SUI,true,PodUi.SUCCESS);
        style(stop,installed&&automationReady&&(running||busy)&&!stopPending,false,PodUi.ERROR);
        style(restart,installed&&running&&automationReady&&!busy,false,PodUi.VIOLET);
        // No dead Restart and Stop for a build Toolkit can't start or stop (its note says where to do it).
        // Sui has no Start or Stop (it runs while its Magisk module is on).
        secondaryRow.setVisibility(installed&&(running||busy)&&!cannotStart()&&kind!=ShizukuKind.SUI?VISIBLE:GONE);
        style(reconnect,installed&&running&&authorized&&!busy,true,PodUi.VIOLET);
        style(authorize,installed&&running&&!authorized&&!busy,true,PodUi.VIOLET);
        style(addKey,true,false,PodUi.VIOLET);style(getShizuku,true,true,PodUi.VIOLET);
        style(clear,hasKey,false,PodUi.SECONDARY);
        for(Button b:new Button[]{start,reconnect,authorize,addKey,getShizuku})b.setVisibility(GONE);
        // No Get Shizuku button; the build chooser above installs Shizuku.
        if(installed&&!busy){
            if(running&&!authorized)authorize.setVisibility(VISIBLE);
            else if(running&&authorized&&!connected)reconnect.setVisibility(VISIBLE);
            else if(!running&&automationReady&&kind!=ShizukuKind.SUI)start.setVisibility(VISIBLE);
        }
        syncPrimaryRow();emphasizeSave();
        if(support==null||!support.canStart())keyHint.setText(keySteps);  // Else applyGuidance names the token's place
        keyHint.setTextColor(hasKey?PodUi.SECONDARY:PodUi.WARNING);
        applyGuidance();
        nameApp();
        setOpenLabel(installed?ShizukuApp.open():"View on GitHub");openInRow.setText(open.getContentDescription());
        style(open,true,false,PodUi.VIOLET);style(openInRow,true,false,PodUi.VIOLET);
        if(!installed)uninstall.setVisibility(GONE);
        syncPrimaryRow();
    }
    /** Shows the pairing button while Shizuku asks for (or reports) a pairing code; filled while it waits. */
    void setPairing(ShizukuPairingCodes.State state,boolean accessNeeded){
        pairAccess.setVisibility(accessNeeded?VISIBLE:GONE);
        pairing=state==null?ShizukuPairingCodes.State.NONE:state;
        boolean waiting=pairing==ShizukuPairingCodes.State.WAITING;
        pair.setText(waiting?"Enter pairing code":"Shizuku pairing");
        style(pair,true,waiting,PodUi.VIOLET);
        pair.setVisibility(pairing==ShizukuPairingCodes.State.NONE?GONE:VISIBLE);
        syncPrimaryRow();emphasizeSave();
    }
    /** Offers "Pair Shizuku" (steps and shortcuts) while Shizuku is installed but not running and not pairing. */
    void setPairingAvailable(boolean available){
        if(pairing!=ShizukuPairingCodes.State.NONE)return;
        pair.setText(available?"Pair Shizuku":"Shizuku pairing");
        style(pair,true,false,PodUi.VIOLET);
        pair.setVisibility(available?VISIBLE:GONE);
        syncPrimaryRow();
    }
    /**
     * The shared action row takes no space when none of its buttons is shown. With exactly one action in it,
     * Open Shizuku joins it as a button and leaves the top bar; with two, it stays the top-bar link.
     */
    private void syncPrimaryRow(){
        int actions=0;
        for(int i=0;i<primaryRow.getChildCount();i++){
            View child=primaryRow.getChildAt(i);
            if(child!=openInRow&&child.getVisibility()==VISIBLE)actions++;
        }
        // Open Shizuku always has its own row beside Uninstall, so it no longer joins a lone action.
        openInRow.setVisibility(GONE);
        open.setVisibility(VISIBLE);
        primaryRow.setVisibility(actions>0?VISIBLE:GONE);
    }
    /** The top bar's Close, a plain cross like the app drawer's (no box; color-only hover, press and focus). */
    private ImageView closeIcon(){
        ImageView x=new ImageView(getContext());x.setImageResource(R.drawable.ic_close);
        x.setImageTintList(PodUi.iconFeedbackTint(PodUi.SECONDARY));x.setScaleType(ImageView.ScaleType.FIT_CENTER);
        x.setPadding(dp(11),dp(11),dp(11),dp(11));x.setClickable(true);x.setFocusable(true);
        x.setDefaultFocusHighlightEnabled(false);x.setContentDescription("Close");x.setTooltipText("Close");
        x.setTag("shizuku-controls-close");return x;
    }
    /** The link under the pairing button: notification access off, or on but not connected (Reconnect). */
    void setPairingLink(boolean accessNeeded,boolean unbound){
        pairAccess.setText(accessNeeded?"Pairing code help needs notification access"
                :"Pairing code help isn't connected · Reconnect");
        pairAccess.setVisibility(accessNeeded||unbound?VISIBLE:GONE);
    }
    /** Where the installed (or chosen) Shizuku build shows its auth token; shown while no key is saved. */
    void setKeySteps(String steps){keySteps=steps==null||steps.isEmpty()?keySteps:steps;}
    /** Shows "More intents ›" when the installed Shizuku has intents for automation apps (ShizukuIntents). */
    void setMoreIntents(boolean available){
        moreIntents.setVisibility(available?VISIBLE:GONE);intentsRule.setVisibility(available?VISIBLE:GONE);
    }
    /** How the connected Shizuku runs (null while not connected); set before render. */
    private ShizukuKind kind;
    void setKind(ShizukuKind kind){this.kind=kind;}
    private String runningLabel(){
        return kind==null?"Running":kind==ShizukuKind.SUI?"Sui running":kind.root()?"Running as root":"Running without root";
    }
    /** A label over a slim two-segment track (the Settings tabs' look); the track is the group's second child. */
    private LinearLayout choiceRow(String label,String tag){
        LinearLayout group=new LinearLayout(getContext());group.setOrientation(VERTICAL);group.setTag(tag);
        TextView title=text(label,13,PodUi.SECONDARY);title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        androidx.core.view.ViewCompat.setAccessibilityHeading(title,true);
        group.addView(title,new LayoutParams(-1,-2));
        LinearLayout track=PodUi.segmentTrack(getContext(),true);
        LayoutParams trackParams=new LayoutParams(-1,-2);trackParams.topMargin=dp(2);group.addView(track,trackParams);
        return group;
    }
    private TextView choice(LinearLayout group,String label,String tag){
        LinearLayout track=(LinearLayout)group.getChildAt(1);
        TextView segment=text(label,14,PodUi.SECONDARY);segment.setTag(tag);segment.setGravity(Gravity.CENTER);
        segment.setTypeface(Typeface.DEFAULT,Typeface.BOLD);segment.setTextColor(PodUi.segmentText());
        segment.setBackground(PodUi.trackSegmentBackground(getContext(),17,7));segment.setDefaultFocusHighlightEnabled(false);
        segment.setClickable(true);segment.setFocusable(true);segment.setMaxLines(1);
        LayoutParams params=new LayoutParams(0,dp(48),1);if(track.getChildCount()>0)params.setMarginStart(dp(2));
        track.addView(segment,params);return segment;
    }
    private TextView choiceNote(LinearLayout group,String note){
        TextView line=text(note,12.5f,PodUi.SECONDARY);LayoutParams params=new LayoutParams(-1,-2);params.topMargin=dp(2);
        group.addView(line,params);return line;
    }
    private void setAdvanced(boolean open){
        advancedOpen=open&&advancedRow.getVisibility()==VISIBLE;
        if(!advancedOpen&&runsAsGroup.hasFocus()&&advancedRow.getVisibility()==VISIBLE)advancedRow.requestFocus();
        show(runsAsGroup,advancedOpen);
        advancedChevron.setExpanded(advancedOpen);
        advancedRow.setContentDescription("Advanced, manual startup, "+(advancedOpen?"expanded":"collapsed"));
        updateManualActions();
        spaceBuildRule();
    }
    private void setTcpOpen(boolean open){
        tcpOpen=open&&tcpRow.getVisibility()==VISIBLE;
        if(!tcpOpen&&tcpNotes.hasFocus()){if(tcpRow.getVisibility()==VISIBLE)tcpRow.requestFocus();else requestFocus();}
        show(tcpNotes,tcpOpen);
        tcpChevron.setExpanded(tcpOpen);
        tcpRow.setContentDescription(tcpLabel.getText()+", "+TcpModeNotes.HOW+", "+(tcpOpen?"expanded":"collapsed"));
    }
    /** The open ADB TCP port (AdbTcpPort.open), 0 for none; the steps follow the installed build. */
    void setTcpPort(int port,boolean kept,boolean installed,ShizukuBuildCatalog.Build build){
        if(port>0){
            String label=String.format(java.util.Locale.ROOT,TcpModeNotes.TITLE,port);
            if(!label.contentEquals(tcpLabel.getText())){tcpLabel.setText(label);setTcpOpen(tcpOpen);}
            tcpNotes.update(installed,build,kept);
        }
        show(tcpRow,port>0);
        if(port<=0&&tcpOpen)setTcpOpen(false);
        spaceBuildRule();
    }
    private void updateManualActions(){
        boolean enabled=advancedOpen&&!manualBusy;
        runsAsRoot.setEnabled(enabled);
        runsAsNoRoot.setEnabled(enabled);
    }
    /** A refresh preserves disclosure state while the same controls remain available. */
    void setRunsAs(boolean rooted,boolean appInstalled,ShizukuKind kind,boolean busy,String message){
        boolean available=rooted&&appInstalled&&kind!=ShizukuKind.SUI;
        show(advancedRow,available);
        manualBusy=busy;
        if(!available&&advancedOpen)setAdvanced(false);
        runsAsRoot.setSelected(available&&kind==ShizukuKind.ROOT);
        runsAsNoRoot.setSelected(available&&kind==ShizukuKind.NO_ROOT);
        updateManualActions();
        // Keep a pending start, failed start or wireless instructions readable even after folding.
        boolean result=available&&message!=null&&!message.isEmpty()&&!ShizukuRootStart.STARTED.equals(message);
        String line=result?message:"";
        if(!line.contentEquals(manualResult.getText()))manualResult.setText(line);
        show(manualResult,result);
        spaceBuildRule();
        show(runsAsNote,!result);
    }
    void setRootFeatures(String line){ rootFeatures=line==null?"":line; }

    /** Keep the card to service and connection state. Build the extra context only when Help opens. */
    String connectionHelp(String guidance){
        StringBuilder text=new StringBuilder(guidance);
        if(helpSession!=null){
            text.append("\n\n").append(switch(helpSession){
                case ROOT -> ROOT_SESSION;
                case NO_ROOT -> shellSession();
                case SUI -> SUI_SESSION;
            });
            if(!rootFeatures.isEmpty())text.append(" ").append(rootFeatures);
        }
        if(!startupNote.isEmpty())text.append("\n\n").append(startupNote);
        return text.toString();
    }

    /** The Use row: shown while the Sui module and the Shizuku app are both installed; {@code sui} is the choice. */
    void setUse(boolean shown,boolean sui,boolean pending){
        useGroup.setVisibility(shown?VISIBLE:GONE);useSui.setSelected(sui);useApp.setSelected(!sui);
        String note=pending?"Restart Toolkit to switch: close it and open it again.":USE_NOTE;
        if(!note.contentEquals(useNote.getText()))useNote.setText(note);
    }
    /** Keep boot guidance separate from live access and from Toolkit's own startup preference. */
    void setStartup(boolean available, ShizukuBootStart.State startup, ShizukuKind kind){
        String hint = available && kind != ShizukuKind.SUI && kind != ShizukuKind.ROOT ? startup.hint() : null;
        setBootHint(hint);
        startupNote = available && hint == null ? startup.status(kind) : "";
    }
    void setBootHint(String text){
        bootHint.setVisibility(text==null?GONE:VISIBLE);
        if(text!=null&&!text.contentEquals(bootHintText.getText()))bootHintText.setText(text);
    }
    boolean savedKey(){return hasSavedKey;}
    void keySaved(boolean saved){
        maskKey();settingText=true;keyField.setText("");settingText=false;dirty=false;hasSavedKey=saved;
        keyField.setHint(saved ? "Paste replacement auth key" : "Paste auth key");
        save.setText(saved ? "Replace key" : "Save key");
        setExpanded(!hasSavedKey);updateKeyLabel();emphasizeSave();applyGuidance();
    }
    /**
     * What Toolkit can do with the installed build (ShizukuStartSupport.of). Null keeps the general
     * explainer. The first time a build Toolkit can't start is reported, the row opens so its note is read.
     */
    void setStartSupport(ShizukuStartSupport value){
        boolean open=value!=null&&value.cannotStart()&&(support==null||!support.cannotStart());
        support=value;applyGuidance();
        if(open&&!expanded)setExpanded(true);
    }
    ShizukuStartSupport startSupport(){return support;}
    private boolean cannotStart(){return support!=null&&support.cannotStart();}
    private boolean keyBodyShown(){return !authKeyless&&!cannotStart();}
    private void applyGuidance(){
        boolean guided=support!=null&&support.kind!=ShizukuStartSupport.Kind.NONE;
        boolean cannot=cannotStart();
        boolean keyed=guided&&support.canStart()&&!authKeyless;
        boolean box=keyed&&!hasSavedKey;
        show(authExplainer,!guided);
        show(recommendGroup,box);
        if(box){
            recommendSteps.setSteps(NumberedSteps.parse(ShizukuStartSupport.steps(support.build)));
            show(recommendUntested,support.custom());
        }
        show(savedLine,keyed&&hasSavedKey&&startReady&&!keyRejected);
        show(keyCheck,keyed&&hasSavedKey&&startReady&&kind!=ShizukuKind.SUI);
        show(cannotNote,cannot);
        if(cannot){
            String last=support.noteLast();
            if(!last.contentEquals(cannotLast.getText()))cannotLast.setText(last);
            show(authGroup,false);show(authNote,false);
        }
        show(keyBody,keyBodyShown());
        // The box already says where the token is; with a saved key the grey hint keeps saying it.
        show(keyHint,!box);
        if(guided&&support.canStart()){
            String hint=ShizukuBuildCatalog.tokenHint(support.build);
            if(!hint.contentEquals(keyHint.getText()))keyHint.setText(hint);
        }
        updateKeyLabel();
    }
    /** What Shizuku said about the saved key. A rejection opens the row once, so it's read. */
    void setKeyCheck(boolean rejected,ShizukuKeyCheck.State state,String why,boolean canListen){
        boolean news=rejected&&!keyRejected,checking=state==ShizukuKeyCheck.State.CHECKING;
        boolean changed=rejected!=keyRejected;
        keyRejected=rejected;keyChecking=checking;
        String label=canListen?CHECK_KEY:ALLOW_CHECK;
        if(!label.contentEquals(keyCheck.getText())){
            keyCheck.setText(label);keyCheck.setContentDescription(label);
            keyCheck.setCompoundDrawablesRelative(null,null,canListen?null:allowChevron,null);
        }
        keyCheck.setEnabled(!checking);keyCheck.setAlpha(checking?.5f:1f);
        String line=checking?"Checking the key with Shizuku…":rejected?authKeyless?KEY_WANTED:KEY_REJECTED
                :state==ShizukuKeyCheck.State.LOOKS_RIGHT?KEY_RIGHT:canListen?state==ShizukuKeyCheck.State.NOT_CHECKED?why:""
                :hasSavedKey&&!authKeyless?ALLOW_WHY:"";
        if(!line.contentEquals(keyResult.getText()))keyResult.setText(line);
        keyResult.setTextColor(checking||!rejected&&state!=ShizukuKeyCheck.State.LOOKS_RIGHT?PodUi.SECONDARY
                :rejected?PodUi.WARNING:PodUi.SUCCESS);
        show(keyResult,!line.isEmpty()&&!cannotStart()&&(hasSavedKey||authKeyless));
        if(changed)applyGuidance();
        if(news&&!expanded)setExpanded(true);
    }
    static final String ALLOW_WHY="Toolkit needs it to see whether Shizuku rejects the key.";
    static final String KEY_RIGHT="The key looks right. Shizuku reported no error.";
    static final String KEY_REJECTED="Shizuku rejected this key. Copy the current one from the Shizuku app and replace it.";
    static final String KEY_WANTED="Shizuku asks for an auth key. Choose Auth Key and save the current one.";
    private static void show(View view,boolean shown){
        int wanted=shown?VISIBLE:GONE;
        if(view.getVisibility()!=wanted)view.setVisibility(wanted);
    }
    /**
     * Opens or folds the Authentication key row. Folding masks the key and releases focus; it opens by
     * itself while no key is saved (keySaved).
     */
    void setExpanded(boolean value){
        if(!value){maskKey();if(keyField.hasFocus()){
            keyField.clearFocus();requestFocus();
            InputMethodManager keyboard=getContext().getSystemService(InputMethodManager.class);
            if(keyboard!=null&&keyField.getWindowToken()!=null)keyboard.hideSoftInputFromWindow(keyField.getWindowToken(),0);
        }}
        expanded=value;authSection.setVisibility(value?VISIBLE:GONE);keyChevron.setExpanded(value);
        keyBody.setVisibility(keyBodyShown()?VISIBLE:GONE);updateKeyLabel();
    }
    /** Receives a user's choice (true = no key); never called for setAutomationAuthMode renders. */
    void setAutomationAuthListener(java.util.function.Consumer<Boolean> listener){authListener=listener;}
    /**
     * Renders the auth mode. showChoice=false (unsupported build) hides both options and keeps the key editor;
     * keyless hides the whole editor. Repeating the same state changes nothing (no layout, no focus change).
     */
    void setAutomationAuthMode(boolean showChoice,boolean keyless,boolean enabled){
        keyless=showChoice&&keyless;
        boolean modeSame=showChoice==authShowChoice&&keyless==authKeyless;
        if(modeSame&&enabled==authEnabled)return;
        authShowChoice=showChoice;authKeyless=keyless;authEnabled=enabled;applyAuthMode();
    }
    private void applyAuthMode(){
        authRendering=true;
        try{
            authGroup.setVisibility(authShowChoice?VISIBLE:GONE);
            if(authShowChoice){
                int want=authKeyless?authNone.getId():authKey.getId();
                if(authGroup.getCheckedRadioButtonId()!=want)authGroup.check(want);
            }else authGroup.clearCheck();
            for(RadioButton option:new RadioButton[]{authKey,authNone}){
                option.setEnabled(authEnabled);
                option.setTextColor(authEnabled?PodUi.TEXT:PodUi.DISABLED_TEXT);
            }
            authGroup.setEnabled(authEnabled);
        }finally{authRendering=false;}
        authNote.setVisibility(authShowChoice?VISIBLE:GONE);
        authNote.setText(authKeyless?AUTH_KEYLESS
                :AUTH_REQUIRED+" Choose No Auth Key only if you turned it off.");
        if(authKeyless)maskKey();
        keyBody.setVisibility(keyBodyShown()?VISIBLE:GONE);
        updateKeyLabel();
        applyGuidance();
    }
    private RadioButton authOption(String label,String tag){
        RadioButton option=new RadioButton(getContext());option.setId(View.generateViewId());option.setTag(tag);
        option.setText(label);option.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(14));
        option.setTextColor(PodUi.TEXT);option.setMinHeight(dp(44));option.setMinimumHeight(dp(44));
        option.setPaddingRelative(dp(6),dp(4),dp(6),dp(4));option.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        option.setFocusable(true);option.setBackground(PodUi.interactiveRect(Color.TRANSPARENT,PodUi.VIOLET,13,getContext()));
        option.setButtonTintList(new android.content.res.ColorStateList(new int[][]{
                {-android.R.attr.state_enabled},{android.R.attr.state_checked},{}},
                new int[]{PodUi.DISABLED_TEXT,PodUi.VIOLET,PodUi.SECONDARY}));
        return option;
    }
    boolean expanded(){return expanded;}
    /** One filled action at a time: Save is filled only when it is the sensible next step. */
    private void emphasizeSave(){
        boolean other=start.getVisibility()==VISIBLE||reconnect.getVisibility()==VISIBLE
                ||authorize.getVisibility()==VISIBLE||getShizuku.getVisibility()==VISIBLE||notInstalled
                ||pairing==ShizukuPairingCodes.State.WAITING;
        if (!dirty) { style(save,false,false,PodUi.VIOLET); return; }
        if(!other)style(save,true,true,PodUi.VIOLET);
        else{
            style(save,true,false,PodUi.VIOLET);save.setTextColor(PodUi.TEXT);
            save.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL,PodUi.VIOLET,13,getContext()));
        }
    }
    void maskKey(){secret.setShown(false);}
    void dispose(){maskKey();settingText=true;keyField.setText("");settingText=false;}
    private void updateKeyLabel(){
        // "Authentication key"; the field below shows where a key goes, so no "Add key" and no amber
        // until something typed isn't saved yet.
        // The folded row's label stays put; its short summary at the end carries the state.
        Context c=getContext();
        // A build Toolkit can't start has no key to set.
        boolean none=cannotStart();
        boolean rejected=keyRejected&&!dirty&&(hasSavedKey||authKeyless);
        String summary=none?"Not available":rejected?authKeyless?"Needed":"Rejected"
                :authKeyless?"Not needed":dirty?c.getString(R.string.automation_key_unsaved)
                :hasSavedKey?c.getString(R.string.automation_key_saved):"Not set";
        keySummary.setText(summary);
        keySummary.setTextColor(none||authKeyless&&!rejected?PodUi.SECONDARY:rejected||dirty||!hasSavedKey?PodUi.WARNING:PodUi.SUCCESS);
        keyToggle.setTextColor(PodUi.TEXT);
        keyToggle.setContentDescription(null);
        keyRow.setContentDescription(c.getString(R.string.automation_key_label,summary)+(expanded?", expanded":", collapsed"));
        keyToggle.invalidate();
    }
    private void style(Button b,boolean enabled,boolean primary,int accent){
        b.setEnabled(enabled);b.setAlpha(1f);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(primary?15:14));
        b.setTextColor(!enabled?PodUi.DISABLED_TEXT:primary?PodUi.BG:accent==PodUi.ERROR?PodUi.ERROR:PodUi.TEXT);
        b.setBackground(primary?filledButton(accent,13,getContext())  // Visible hover on filled buttons
                :PodUi.interactiveRect(PodUi.CONTROL_FILL,enabled?BUTTON_BORDER:PodUi.CONTROL_BORDER,13,getContext()));
    }
    private Button action(String label){Button b=PodUi.button(getContext(),label,false);
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,dp(14));b.setMaxLines(2);return b;}
    private Button plain(String label){Button b=action(label);b.setBackground(null);b.setDefaultFocusHighlightEnabled(false);
        b.setTextColor(PodUi.iconFeedbackTint(PodUi.SECONDARY));return b;}
    private TextView text(String value,float size,int color){TextView t=PodUi.readingText(getContext(),value,size,color);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);return t;}
    private LinearLayout row(){LinearLayout r=new LinearLayout(getContext());r.setOrientation(HORIZONTAL);return r;}
    private LayoutParams params(int height,int top){LayoutParams p=new LayoutParams(-1,height<0?height:dp(height));p.topMargin=dp(top);return p;}
    private int dp(float value){return PodUi.dp(getContext(),value);}
    static void sizeWindow(AlertDialog dialog,boolean ownPanel){
        Window window=dialog.getWindow();if(window==null)return;Context c=dialog.getContext();
        int available=c.getResources().getDisplayMetrics().widthPixels;
        WindowManager manager=c.getSystemService(WindowManager.class);
        if(android.os.Build.VERSION.SDK_INT>=30&&manager!=null)available=manager.getCurrentWindowMetrics().getBounds().width();
        window.setBackgroundDrawable(ownPanel?new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)
                :PodUi.roundRect(PodUi.DIALOG_FILL,PodUi.PAGE_CARD_BORDER, 20,c));
        window.setLayout(Math.max(1,Math.min(PodUi.dp(c,440),available-PodUi.dp(c,32))),-2);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }
}
