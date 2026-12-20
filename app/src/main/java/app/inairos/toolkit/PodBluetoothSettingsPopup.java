package app.inairos.toolkit;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.util.ArrayDeque;
import java.util.function.IntConsumer;

/** App-owned View tree on the existing Pod bitmap surface; it has no Activity or mouse output. */
final class PodBluetoothSettingsPopup {
    interface Host {
        boolean current(PodBluetoothSettingsPopup popup);
        void present(PodBluetoothSettingsPopup popup,byte[] png);
        void done(PodBluetoothSettingsPopup popup);
        void grant(PodBluetoothSettingsPopup popup,IntConsumer result);
    }
    private static final int CAPACITY=32,FRAME_MS=32;
    final long pageEpoch,hostEpoch;
    final Object owner;
    private final Context context;
    private final Host host;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final FrameLayout root;
    private final ToolkitScrollView scroll;
    private final PodBluetoothUiTouch touch;
    private final ArrayDeque<PodBluetoothTouchFrame> pending=new ArrayDeque<>();
    private final Bitmap bitmap=Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
    private final TextView permission;
    private final Button grant;
    private final boolean guideOnly;
    // The guide's mode dropdown: which mode's gestures it shows (opens on the current mode), the list.
    private PodBluetoothSettingsLayout layout;
    private Context visual;
    private int guideMode;
    private boolean guideMenuOpen;
    private InputSettingsDraft draft;
    private final BluetoothMouseSettingsPanel[] settingsPanels = new BluetoothMouseSettingsPanel[TAB_SECTIONS.length];
    private int activeTab;
    private boolean outsideGesture;
    private final PodBluetoothPopupButton outsideTap = new PodBluetoothPopupButton();
    private GuidePill pill;
    private volatile boolean closed;
    private boolean draining,renderPending,grantBusy;
    private long animationUntil,revision=1;
    private final Runnable drain=this::drain;
    private final Runnable render=this::render;
    private final Runnable animate=this::animate;

    PodBluetoothSettingsPopup(Context context,Object owner,long page,long receiver,boolean guide,Host host){
        this.context=context;this.owner=owner;pageEpoch=page;hostEpoch=receiver;this.host=host;guideOnly=guide;
        Context visual=PodUi.podBitmapContext(PodWindowHost.podVisualContext(context));
        this.visual=visual;
        // The guide shows the current mode's gestures only (the app shows every mode).
        int mode=BluetoothInputMode.normalize(BluetoothMouseSettings.inputMode(context));
        LinearLayout panels=null;
        WidgetVisibilityFilter tabs=null;
        if(!guide){
            // Tabs for every mode that has settings (Trackpad · Air mouse · Reader), opening on the current
            // mode's tab; D-pad, Media and Volume have none, so they open on Trackpad.
            draft = new InputSettingsDraft(visual, BluetoothMouseSettings.STORE);
            BluetoothMouseSettingsPanel.Listener listener = BluetoothMouseSettingsPanel.draftListener(draft, () -> {
                refreshReset();
                requestRender();
            });
            panels=new LinearLayout(visual);panels.setOrientation(LinearLayout.VERTICAL);
            for(int section:TAB_SECTIONS){
                BluetoothMouseSettingsPanel panel=new BluetoothMouseSettingsPanel(draft,section,
                        BluetoothMouseSettings.speed(draft),BluetoothMouseSettings.slowPrecision(draft),
                        BluetoothMouseSettings.hold(draft),BluetoothMouseSettings.pointerPacing(draft),
                        BluetoothMouseSettings.airSpeed(draft),BluetoothMouseSettings.airTouchOnly(draft),listener);
                panel.useFixedReset();
                settingsPanels[panels.getChildCount()] = panel;
                panel.setTag(TAB_TAGS[panels.getChildCount()]+"-panel");
                panels.addView(panel,new LinearLayout.LayoutParams(-1,-2));
            }
            final LinearLayout shown=panels;
            tabs=new WidgetVisibilityFilter(visual,tab->showTab(shown,tab),TAB_LABELS,TAB_TAGS,TAB_DESCRIPTIONS);
            tabs.setTag("bluetooth-settings-tabs");
        }else{
            // The mode in a pill, as on the controls screen; tapping it opens the same tiles.
            pill=new GuidePill(visual,SafeBitmapText.get(context));
            pill.setOnClickListener(v->toggleGuideMenu());
        }
        PodBluetoothSettingsLayout layout=new PodBluetoothSettingsLayout(visual,guide,panels,
                guideText(mode),
                "Input pauses while this page is open.",
                this::finishSettings,this::grant,
                guide?GUIDE_TITLE:SETTINGS_TITLE,guide?pill:tabs);
        root=layout.root;
        scroll=layout.scroll;permission=layout.permission;grant=layout.grant;
        this.layout=layout;
        if (!guide && layout.reset != null)
            layout.reset.setOnClickListener(view -> settingsPanels[activeTab].resetSection(TAB_SECTIONS[activeTab]));
        if(guide){guideMode=mode;pill.show(guideMode,false);}
        if(tabs!=null){int open=openingTab(mode);tabs.select(open);showTab(panels,open);}
        scroll.setOnScrollChangeListener((v,x,y,oldX,oldY)->requestRender());
        installButtonTouches(root);
        touch=new PodBluetoothUiTouch(SystemClock.uptimeMillis(),this::dispatch);
        refreshPermission(false);requestRender();
    }

    /** The settings tabs, in order; each tab is one panel section. */
    static final String SETTINGS_TITLE="Settings";
    static final String[] TAB_LABELS={"Trackpad","Air mouse","Reader"};
    static final String[] TAB_TAGS={"bluetooth-settings-tab-trackpad","bluetooth-settings-tab-air","bluetooth-settings-tab-reader"};
    private static final String[] TAB_DESCRIPTIONS={"Trackpad settings","Air mouse settings","Reader settings"};
    static final int[] TAB_SECTIONS={BluetoothMouseSettingsPanel.TRACKPAD,BluetoothMouseSettingsPanel.AIR,
            BluetoothMouseSettingsPanel.READER};

    /** Air mouse and Reader open on their own tab; Trackpad, D-pad, Media and Volume on Trackpad. */
    static int openingTab(int mode){
        return mode==BluetoothInputMode.AIR_MOUSE?1:mode==BluetoothInputMode.READER?2:0;
    }

    private void finishSettings() {
        if (closed || !host.current(this)) return;
        if (draft != null && draft.save()) BluetoothMouseController.refreshVisibleSettings();
        host.done(this);
    }

    private void refreshReset() {
        if (layout == null || layout.reset == null || settingsPanels[activeTab] == null) return;
        layout.reset.setEnabled(settingsPanels[activeTab].canResetSection(TAB_SECTIONS[activeTab]));
        layout.reset.setContentDescription("Reset " + TAB_LABELS[activeTab] + " defaults");
    }

    private void showTab(LinearLayout panels,int tab){
        if(panels==null)return;
        activeTab = tab;
        refreshReset();
        for(int i=0;i<panels.getChildCount();i++)panels.getChildAt(i).setVisibility(i==tab?View.VISIBLE:View.GONE);
        if(scroll!=null)scroll.scrollTo(0,0);
        requestRender();
    }

    // ---- The guide's mode dropdown ----

    static String guideText(int mode){return BluetoothInputMode.SWITCH_LINE+"\n\n"+BluetoothInputMode.gestures(mode);}

    /** The guide's title; the mode pill under it says which mode's gestures are shown. */
    static final String GUIDE_TITLE="Gesture guide";

    /** The modes the guide offers: the Pod's mode list (its order, its shown modes, and the current one). */
    static int[] guideModes(Context context,int current){
        return BluetoothInputMode.shown(BluetoothMouseSettings.order(context),BluetoothMouseSettings.hidden(context),current);
    }

    private void toggleGuideMenu(){
        if(closed)return;
        guideMenuOpen=!guideMenuOpen;
        if(guideMenuOpen)layout.showInGuide(guideMenu());
        else layout.showGuide(guideText(guideMode));
        pill.show(guideMode,guideMenuOpen);requestRender();
    }

    private void pickGuide(int mode){
        if(closed)return;
        guideMode=mode;guideMenuOpen=false;
        layout.showGuide(guideText(mode));pill.show(mode,false);requestRender();
    }

    /**
     * The controls screen's mode tiles (two across): the one shown is selected with a check, the mode in use says
     * "In use". Picking a tile shows its gestures; the mode itself is unchanged.
     */
    private View guideMenu(){
        LinearLayout list=new LinearLayout(visual);list.setOrientation(LinearLayout.VERTICAL);list.setTag("bluetooth-guide-modes");
        // As wide as the card allows (D-pad's "Arrows, OK, Back" fits unshortened), still inside its rounded corners.
        list.setPadding(0,PodUi.dp(visual,4),0,PodUi.dp(visual,4));  // two 140 px tiles, as on the controls screen
        int current=BluetoothInputMode.normalize(BluetoothMouseSettings.inputMode(context));
        int[] modes=guideModes(context,current);
        SafeBitmapText font=SafeBitmapText.get(context);
        for(int i=0;i<modes.length;i+=2){
            LinearLayout row=new LinearLayout(visual);row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            for(int j=i;j<Math.min(modes.length,i+2);j++){
                int mode=modes[j];
                GuideTile tile=new GuideTile(visual,font,mode,mode==guideMode,mode==current?IN_USE:BluetoothInputMode.note(mode));
                tile.setOnClickListener(v->pickGuide(mode));
                boolean lone=modes.length%2==1&&j==modes.length-1;
                LinearLayout.LayoutParams lp=lone?new LinearLayout.LayoutParams(0,PodUi.dp(visual,TILE_HEIGHT),0.5f)
                        :new LinearLayout.LayoutParams(0,PodUi.dp(visual,TILE_HEIGHT),1f);
                if(j>i)lp.setMarginStart(PodUi.dp(visual,TILE_GAP));
                row.addView(tile,lp);
            }
            if(modes.length%2==1&&i==modes.length-1)row.setWeightSum(1f);
            LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(-1,-2);
            if(i>0)rowParams.topMargin=PodUi.dp(visual,6);
            list.addView(row,rowParams);
        }
        installButtonTouches(list);
        return list;
    }

    static final String IN_USE="In use";
    static final float TILE_HEIGHT=50f,TILE_GAP=4f;

    /** The mode pill (the controls screen's), drawn centred; tag bluetooth-guide-mode-pill. */
    @android.annotation.SuppressLint("ViewConstructor")  // built in code only
    static final class GuidePill extends View{
        private final SafeBitmapText font;
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int mode;private boolean open;
        GuidePill(Context context,SafeBitmapText font){super(context);this.font=font;setTag("bluetooth-guide-mode-pill");setClickable(true);}
        void show(int mode,boolean open){
            this.mode=mode;this.open=open;
            // It replaces the guide's title, so it says what the page is.
            setContentDescription(GUIDE_TITLE+": "+BluetoothInputMode.label(mode)+(open?". Close the list of modes":". Show another mode's gestures"));
            requestLayout();invalidate();
        }
        int mode(){return mode;}
        boolean open(){return open;}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int width=(int)Math.ceil(BluetoothMouseArtwork.modePillWidth(font,mode))+4;
            setMeasuredDimension(resolveSize(width,widthSpec),resolveSize((int)Math.ceil(BluetoothMouseArtwork.MODE_PILL_HEIGHT)+4,heightSpec));
        }
        @Override protected void onDraw(Canvas canvas){
            BluetoothMouseArtwork.drawModePill(canvas,paint,font,mode,getWidth()/2f,getHeight()/2f,open);
        }
    }

    /** One mode tile (the controls screen's); tag bluetooth-guide-mode-<mode>. */
    @android.annotation.SuppressLint("ViewConstructor")  // built in code only
    static final class GuideTile extends View{
        private final SafeBitmapText font;
        private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path path=new android.graphics.Path();
        private final android.graphics.RectF bounds=new android.graphics.RectF();
        final int mode;final String note;
        GuideTile(Context context,SafeBitmapText font,int mode,boolean shown,String note){
            super(context);this.font=font;this.mode=mode;this.note=note;
            setTag("bluetooth-guide-mode-"+mode);setClickable(true);setSelected(shown);
            setContentDescription(BluetoothInputMode.label(mode)+", "+note+(shown?", shown":""));
        }
        @Override protected void onDraw(Canvas canvas){
            bounds.set(.75f,1f,getWidth()-.75f,getHeight()-1f);
            BluetoothMouseArtwork.drawModeTile(canvas,paint,font,path,bounds,mode,isSelected(),note,false);
        }
    }
    /** The mode whose gestures the guide shows (tests). */
    int guideMode(){return guideMode;}

    long revision(){return revision;}
    boolean current(long page,long receiver){return !closed&&pageEpoch==page&&hostEpoch==receiver;}

    /** Called by the bounded bridge worker; at most one main runnable and32 frames are pending. */
    void offer(int generation,long sequence,long time,boolean valid,boolean cancelled,int[] ids,float[] xs,float[] ys){
        PodBluetoothTouchFrame frame=PodBluetoothTouchFrame.copy(generation,sequence,time,valid,cancelled,ids,xs,ys);
        synchronized(pending){
            if(closed)return;
            if(frame==null||(!cancelled&&!frame.fresh(SystemClock.uptimeMillis()))||pending.size()>=CAPACITY){
                pending.clear();frame=PodBluetoothTouchFrame.cancel(generation,sequence,SystemClock.uptimeMillis());
            }
            pending.addLast(frame);
            if(!draining){draining=true;main.post(drain);}
        }
    }

    private void drain(){
        for(int count=0;count<8;count++){
            PodBluetoothTouchFrame frame;
            synchronized(pending){
                if(closed){pending.clear();draining=false;return;}
                frame=pending.pollFirst();if(frame==null){draining=false;return;}
            }
            if(!host.current(this)){host.done(this);return;}
            try{touch.accept(frame,SystemClock.uptimeMillis());}
            catch(RuntimeException failure){host.done(this);return;}
        }
        synchronized(pending){if(!closed)main.post(drain);else draining=false;}
    }

    private void dispatch(int action,long down,long time,float x,float y){
        // Raw tracking IDs stay in PodBluetoothUiTouch. Android local pointer0 is a separate namespace.
        if (!guideOnly) {
            View card = root.getChildAt(0);
            boolean outside = x < card.getLeft() || x >= card.getRight() || y < card.getTop() || y >= card.getBottom();
            if (action == MotionEvent.ACTION_DOWN) outsideGesture = outside;
            if (outsideGesture) {
                int slop = ViewConfiguration.get(root.getContext()).getScaledTouchSlop();
                if (outsideTap.event(action, x, y, root.getWidth(), root.getHeight(), slop, outside)
                        && !closed && host.current(this)) host.done(this);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) outsideGesture = false;
                return;
            }
        }
        MotionEvent event=MotionEvent.obtain(down,time,action,x,y,0);
        event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        try{root.dispatchTouchEvent(event);}finally{event.recycle();}
        if(closed)return;
        requestRender();
        if(action==MotionEvent.ACTION_UP){
            animationUntil=SystemClock.uptimeMillis()+1500L;main.removeCallbacks(animate);main.post(animate);
        }else if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_CANCEL){
            main.removeCallbacks(animate);animationUntil=0;
        }
    }

    private void installButtonTouches(View view){
        // The settings tabs are clickable TextViews; they get the same detached-tree click handling.
        // The Guide's mode pill and mode tiles are drawn views with the same click handling.
        if(view instanceof Button||view instanceof GuidePill||view instanceof GuideTile||(view instanceof TextView&&view.hasOnClickListeners())){
            PodBluetoothPopupButton click=new PodBluetoothPopupButton();
            float slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
            view.setOnTouchListener((target,event)->{
                boolean fire=click.event(event.getActionMasked(),event.getX(),event.getY(),
                        target.getWidth(),target.getHeight(),slop,!closed&&target.isEnabled());
                target.setPressed(click.pressed());
                if(fire)target.performClick();
                return true; // No detached framework performClick runnable is queued.
            });
        }
        if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)installButtonTouches(group.getChildAt(i));
    }

    private void grant(){
        if(closed||grantBusy||BluetoothMouseController.permissions(context))return;
        grantBusy=true;grant.setEnabled(false);permission.setText("Checking Nearby-device access…");requestRender();
        host.grant(this,result->{
            grantBusy=false;
            if(closed)return;
            if(!host.current(this)){host.done(this);return;}
            refreshPermission(true);requestRender();
        });
    }

    private void refreshPermission(boolean attempted){
        boolean connect=Build.VERSION.SDK_INT<31||context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;
        boolean advertise=Build.VERSION.SDK_INT<31||context.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)==PackageManager.PERMISSION_GRANTED;
        boolean allowed=connect&&advertise;
        // The connection stays while settings are open (input pauses), so the old "Settings stops the
        // connection" line is gone. Bluetooth Mouse is now Bluetooth Input.
        View pausedNote = root.findViewWithTag("bluetooth-input-paused-note");
        if (pausedNote != null) pausedNote.setVisibility(allowed ? View.VISIBLE : View.GONE);
        permission.setText(!attempted && !connect && !advertise ? "Allow Nearby devices to pair or connect."
                : allowed?"Nearby-device access allowed."
                :(attempted?"Access is not confirmed. ":"Allow access to pair or connect. ")
                +"Connect: "+(connect?"allowed":"not allowed")+"; advertise: "+(advertise?"allowed":"not allowed")+"."
                +(attempted?" Open Bluetooth Input settings in the Toolkit app for the Android permission prompt.":""));
        permission.setVisibility(allowed||guideOnly?View.GONE:View.VISIBLE);
        grant.setVisibility(allowed||guideOnly?View.GONE:View.VISIBLE);grant.setEnabled(!grantBusy);
    }

    void requestRender(){
        if(closed||renderPending)return;
        renderPending=true;main.postDelayed(render,FRAME_MS);
    }

    private void render(){
        renderPending=false;if(closed)return;
        if(!host.current(this)){host.done(this);return;}
        try{
            int exact=View.MeasureSpec.makeMeasureSpec(416,View.MeasureSpec.EXACTLY);
            root.measure(exact,exact);root.layout(0,0,416,416);
            bitmap.eraseColor(android.graphics.Color.BLACK);
            Canvas canvas=new Canvas(bitmap);Path clip=new Path();clip.addCircle(208,208,208,Path.Direction.CW);
            canvas.clipPath(clip);root.draw(canvas);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            if(bitmap.compress(Bitmap.CompressFormat.PNG,100,bytes)){
                revision++;host.present(this,bytes.toByteArray());
            }
        }catch(RuntimeException|OutOfMemoryError failure){host.done(this);}
    }

    private void animate(){
        if(closed)return;
        scroll.computeScroll();requestRender();
        if(SystemClock.uptimeMillis()<animationUntil)main.postDelayed(animate,FRAME_MS);
        else scroll.fling(0);
    }

    void close(){
        synchronized(pending){if(closed)return;closed=true;pending.clear();}
        touch.cancel(SystemClock.uptimeMillis());
        main.removeCallbacks(drain);main.removeCallbacks(render);main.removeCallbacks(animate);
        root.cancelPendingInputEvents();scroll.fling(0);bitmap.recycle();
    }
}
