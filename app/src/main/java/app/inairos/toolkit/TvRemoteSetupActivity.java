package app.inairos.toolkit;

import android.app.AlertDialog;
import android.os.*;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;

/** User-initiated TV pairing. No root or companion install required. ADB devices are set up in {@link AdbDevicesActivity}. */
public final class TvRemoteSetupActivity extends ToolkitActivity {
    static final String OPEN_ANDROID_REMOTE="app.inairos.toolkit.CONTINUE_POD_REMOTE";
    static final String OPEN_LG="app.inairos.toolkit.OPEN_LG_PAIRING";
    static final String OPEN_TV="app.inairos.toolkit.SETUP_TV";
    private TvSetup tvSetup;
    private AlertDialog tvDialog;
    private static final java.util.concurrent.Executor TV_WORK=new java.util.concurrent.ThreadPoolExecutor(
            0,2,10,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.SynchronousQueue<>());
    static final String OPEN_SAMSUNG="app.inairos.toolkit.SEARCH_SAMSUNG_MEDIA";
    static final String OPEN_CAST="app.inairos.toolkit.SEARCH_CAST_MEDIA";
    private AlertDialog receiverDialog;
    private final Handler main=new Handler(Looper.getMainLooper());
    private LinearLayout savedRows,nearbyRows;
    private TextView progress;
    private Button pairLg;
    private TextView scanStatus;
    private DeviceScanIcon scanIcon;
    private long scanDeadline;
    private boolean scanning;
    private java.util.List<TvRemoteDevices.Found> scanResults=new java.util.ArrayList<>();
    private final Runnable scanTick=this::updateScan;
    private TvCodePairing pairing;
    private boolean resumed;
    private AlertDialog codeDialog;
    private WebOsSetupDialog lgSetup;
    private final Runnable refresh=this::renderLists;
    static final String IR_TITLE="IR remotes";
    static final String IR_NOTE="Add a remote here or on the Pod. To learn buttons with a compatible USB IR blaster or IR hub, "
            +"open Remotes → Paired devices → IR on the Pod, choose the remote and tap Learn.";
    private LinearLayout irRows;
    private TextView irStatus;
    private DeviceGroupsCard groupsCard;
    private final IrBlaster.Listener irListener=this::renderIr;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);TvRemoteDevices.init(this);AdbMediaDevices.init(this);
        int inset=PodUi.windowClass(this)==PodUi.WindowClass.PORTRAIT?16:24;
        LinearLayout root=column();root.setBackground(PodUi.pageBackground(this));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setBackgroundColor(PodUi.SURFACE_RAISED);header.setPadding(dp(inset),dp(12),dp(inset),dp(10));
        Button back=PodUi.backButton(this);back.setOnClickListener(v->onBackPressed());header.addView(back,PodUi.backLayout(this));
        TextView title=PodUi.readingText(this,"Paired devices",21,PodUi.TEXT);title.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        title.setMaxLines(1);title.setEllipsize(android.text.TextUtils.TruncateAt.END);header.addView(title,new LinearLayout.LayoutParams(0,dp(46),1));
        root.addView(PodUi.pageHeader(this,header,back,title,
                "Pair TVs and streaming devices, and add IR remotes"),new LinearLayout.LayoutParams(-1,-2));
        /* The Clear top bar draws its own line once the page scrolls. */PodUi.addFixedSectionGap(root);
        ToolkitScrollView scroll=new ToolkitScrollView(this);scroll.setPalette(PodUi.BG,PodUi.BORDER,PodUi.BLUE);scroll.setAdaptiveRailGutter(true);
        scroll.setVerticalScrollBarEnabled(true);scroll.setScrollbarFadingEnabled(false);
        LinearLayout content=new CenteredColumn(this,dp(1080)+2*dp(inset));content.setPadding(dp(inset),0,dp(inset),dp(24));
        TextView note=PodUi.readingText(this,"For Android TV / Google TV devices. Pair on your trusted Wi-Fi network with the code on the connected display; no companion app is needed.",14,PodUi.SECONDARY);
        content.addView(note,spacing(0));
        TextView limits=PodUi.readingText(this,"Remote buttons control the current media app. Button support varies, and titles and playback progress aren’t shown. Select a device from Choose source on the Pod media widget.",13,PodUi.SECONDARY);
        content.addView(limits,spacing(6));
        LinearLayout cards=column();savedRows=column();nearbyRows=column();
        LinearLayout saved=card("Saved devices");saved.addView(savedRows);cards.addView(saved);
        LinearLayout nearby=card("Available devices");
        TextView availableTitle=(TextView)nearby.getChildAt(0);nearby.removeView(availableTitle);
        LinearLayout scanHeader=new LinearLayout(this);scanHeader.setGravity(Gravity.CENTER_VERTICAL);
        availableTitle.setMaxLines(2);availableTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        // Status sits under the title, so the countdown can never overlap the refresh icon.
        LinearLayout scanText=column();scanText.addView(availableTitle,spacing(0));
        scanStatus=PodUi.readingText(this,"",12.5f,PodUi.SECONDARY);scanStatus.setMinHeight(dp(16));
        scanText.addView(scanStatus,spacing(2));
        scanHeader.addView(scanText,new LinearLayout.LayoutParams(0,-2,1));
        scanIcon=new DeviceScanIcon(this);scanIcon.setOnClickListener(v->startScan());
        LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(44),dp(44));iconParams.setMarginStart(dp(8));
        scanHeader.addView(scanIcon,iconParams);
        nearby.addView(scanHeader);nearby.addView(nearbyRows);
        Button manual=PodUi.pageButton(this,"Add by IP address",false);manual.setOnClickListener(v->manual());manual.setMinimumWidth(dp(168));
        LinearLayout.LayoutParams manualParams=actionSpacing(10);manualParams.width=-2;nearby.addView(manual,manualParams);cards.addView(nearby);
        // LG webOS has its own explicit entry; Android TV scanning above is unchanged.
        LinearLayout lg=card("LG webOS TV");
        lg.addView(PodUi.readingText(this,"Keep the TV on the same Wi-Fi as this Pod, then choose Allow with your TV remote. No pairing code is needed. On the Pod, open the device list in Remotes and tap + Pair a TV to search or enter the TV’s IP address and secure port.",13,PodUi.SECONDARY),spacing(6));
        lg.addView(PodUi.readingText(this,"Turn on Network media controls in Remotes under TVs or Streaming, or in Media Controls settings. IR works with it off.",13,PodUi.SECONDARY),spacing(6));
        pairLg=PodUi.pageButton(this,"Pair LG TV",false);pairLg.setOnClickListener(v->{if(lgSetup!=null)lgSetup.dismiss();lgSetup=WebOsSetupDialog.show(this,()->{lgSetup=null;renderLists();});});
        pairLg.setMinimumWidth(dp(168));pairLg.setMinHeight(dp(48));pairLg.setMinimumHeight(dp(48));pairLg.setContentDescription("Pair LG TV. Opens webOS pairing");
        LinearLayout.LayoutParams lgParams=spacing(10);lgParams.width=-2;lg.addView(pairLg,lgParams);cards.addView(lg);
        LinearLayout samsung=card("Samsung TV");
        samsung.addView(PodUi.readingText(this,"Pair a compatible TV on your Wi-Fi for volume, channels, source and navigation.",13,PodUi.SECONDARY),spacing(6));
        setupButton(samsung,"Set up Samsung TV",TvSetup.Brand.SAMSUNG);cards.addView(samsung);
        LinearLayout fire=card(TvSetup.Brand.FIRE_TV.title);
        fire.addView(PodUi.readingText(this,"Find a Fire TV on your Wi-Fi and enter the 4-digit code it shows. No companion app or ADB debugging is needed. Some newer Fire TV sticks may not support it.",13,PodUi.SECONDARY),spacing(6));
        setupButton(fire,"Set up Fire TV",TvSetup.Brand.FIRE_TV);cards.addView(fire);
        // IR remotes: added here or on the Pod; their buttons are learned on the Pod, next to the blaster.
        LinearLayout ir=card(IR_TITLE);
        irStatus=PodUi.readingText(this,"",13,PodUi.WARNING);irStatus.setTag("tv-setup-ir-status");
        ir.addView(irStatus,spacing(6));
        ir.addView(PodUi.readingText(this,IR_NOTE,13,PodUi.SECONDARY),spacing(6));
        TextView blasters=PodUi.textLink(this,TvDevicePickerFace.IR_BLASTERS,"Compatible IR blasters. Opens the tested model");
        blasters.setTag("tv-setup-ir-blasters");blasters.setMinHeight(dp(44));blasters.setOnClickListener(v->irBlasters());
        LinearLayout.LayoutParams blastersParams=spacing(2);blastersParams.width=-2;ir.addView(blasters,blastersParams);
        irRows=column();ir.addView(irRows);
        Button addIr=PodUi.pageButton(this,"Add an IR remote",false);addIr.setTag("tv-setup-ir-add");
        addIr.setMinimumWidth(dp(168));addIr.setOnClickListener(v->addIrRemote());
        LinearLayout.LayoutParams irParams=actionSpacing(10);irParams.width=-2;ir.addView(addIr,irParams);
        cards.addView(ir);
        groupsCard=new DeviceGroupsCard(this);cards.addView(groupsCard.view);
        LinearLayout untested=card(LgRemotePanel.UNTESTED);
        untested.addView(PodUi.readingText(this,"Pairing or some buttons may not work.",13,PodUi.SECONDARY),spacing(6));
        // Each device under its own small label, so the three are easy to tell apart in one card.
        untested.addView(deviceLabel(TvSetup.Brand.APPLE_TV.title),spacing(14));
        untested.addView(PodUi.readingText(this,"Apple TV shows a 4-digit code to enter. If no code appears, check Settings → AirPlay and HomeKit on the Apple TV.",13,PodUi.SECONDARY),spacing(4));
        setupButton(untested,"Set up Apple TV",TvSetup.Brand.APPLE_TV);
        untested.addView(deviceLabel(TvSetup.Brand.ROKU.title),spacing(18));
        untested.addView(PodUi.readingText(this,"Roku has no pairing code and its commands aren’t encrypted, so use a network you trust. On the Roku, open Settings → System → Advanced system settings → Control by mobile apps and choose Enabled.",13,PodUi.SECONDARY),spacing(4));
        setupButton(untested,"Set up Roku",TvSetup.Brand.ROKU);
        untested.addView(deviceLabel(TvSetup.Brand.VIZIO.title),spacing(18));
        untested.addView(PodUi.readingText(this,"A Vizio SmartCast TV shows a 4-digit code to enter. It has no number keys or input list here: Source switches to the next input.",13,PodUi.SECONDARY),spacing(4));
        setupButton(untested,"Set up Vizio TV",TvSetup.Brand.VIZIO);cards.addView(untested);
        content.addView(new SettingsCardsLayout(this,cards),spacing(14));
        progress=PodUi.readingText(this,"Pairing keys stay protected on this Pod. Forget removes this Pod’s saved key; the other device may still list the old remote.",13,PodUi.SECONDARY);
        progress.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        content.addView(progress,spacing(12));scroll.addView(content,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_HORIZONTAL));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);PodUi.immersive(root);TvRemoteDevices.listen(refresh);renderLists();
    }
    @Override protected void onResume(){super.onResume();resumed=true;
        IrBlaster blaster=IrBlaster.get(this);
        android.content.Context app=getApplicationContext();
        blaster.setGranter(name->PrivilegeBridge.get(app).grantIrBlasterUsb(name));
        blaster.addListener(irListener);blaster.connect();renderIr();
        if(groupsCard!=null)groupsCard.render();
        long ticket=getIntent().getLongExtra(WidgetSetupPolicy.EXTRA,0);
        if(ticket!=0){
            android.view.Display display=getWindowManager().getDefaultDisplay();
            LgRemoteController.ForegroundSearch route=WidgetSetupHandoff.consumeTv(this,ticket,
                    ExternalDisplayMonitor.isExternalOrMiracastActive(this) && WidgetSetupPolicy.destination(display.getDisplayId(),display.getName()));
            if(route==null){finish();return;}
            setIntent(route.intent(this));
        }
        if(OPEN_ANDROID_REMOTE.equals(getIntent().getAction())){
            String id=getIntent().getStringExtra("saved_remote");getIntent().setAction(null);getIntent().removeExtra("saved_remote");
            boolean approval=getIntent().getBooleanExtra("approval",false);getIntent().removeExtra("approval");
            if(id!=null && AppPreferences.areRemoteCastControlsEnabled(this) && (TvRemoteDevices.device(id)!=null || TvSetup.Brand.saved(this,id) || AdbMediaDevices.device(id)!=null || WebOsDevices.keys(this).contains(id))){
                // A paused first LG approval: the Pod's remote asks the TV again, nothing to tap on the Pod. If the Pod
                // isn't showing that TV's remote (a connecting display closes it), nothing went out: say what to tap.
                boolean asking=approval && WebOsDevices.keys(this).contains(id) && !WebOsDevices.remoteApproved(this,id);
                boolean sent=ControlOverlayService.resumePodTvRemote(id,asking);
                // The Pod's own page follows the request; this page can't, so it doesn't promise the TV asked.
                showError(asking && sent?"Keep this page open. The Pod is asking your LG TV again: approve it there. If the TV doesn't ask, check Remotes on the Pod."
                        :asking?"Keep this page open. On the Pod, select your LG TV in Remotes and choose Request access on this TV."
                        :"Keep this page open. Select your saved device in Remotes on the Pod and tap Connect.");
            }
            return;
        }
        if(OPEN_LG.equals(getIntent().getAction())){
            getIntent().setAction(null);
            if(AppPreferences.areRemoteCastControlsEnabled(this)){
                String endpoint=getIntent().getStringExtra("endpoint");getIntent().removeExtra("endpoint");
                lgSetup=WebOsSetupDialog.show(this,()->{lgSetup=null;renderLists();},endpoint);
            }
        }else if(OPEN_TV.equals(getIntent().getAction())){
            getIntent().setAction(null);
            String endpoint=getIntent().getStringExtra("endpoint");getIntent().removeExtra("endpoint");
            openTvSetup(TvSetup.Brand.valueOf(getIntent().getStringExtra("brand")),endpoint==null?"":endpoint);
        }else if(OPEN_SAMSUNG.equals(getIntent().getAction()) || OPEN_CAST.equals(getIntent().getAction())){
            ManualMediaAddress.Kind kind=OPEN_SAMSUNG.equals(getIntent().getAction())
                    ?ManualMediaAddress.Kind.SAMSUNG:ManualMediaAddress.Kind.CAST;
            getIntent().setAction(null);
            receiverDialog=MediaReceiverDialog.show(this,kind);
        }else startScan();}
    private void closeTvSetup(){
        if(tvSetup!=null){tvSetup.close();tvSetup=null;}
        if(tvDialog!=null){tvDialog.dismiss();tvDialog=null;}
    }
    private void openTvSetup(TvSetup.Brand brand,String target){
        closeTvSetup();
        if(!resumed || !AppPreferences.areRemoteCastControlsEnabled(this)){showError("Turn on Network media controls first");return;}
        PairingDialog form=new PairingDialog(this,brand.title);
        AlertDialog dialog=tvDialog=form.dialog;
        SamsungTvSetup.View view=new SamsungTvSetup.View(){
            public void searching(long until,java.util.List<SamsungTvSetup.Row> rows){
                form.searching(until);
                for(SamsungTvSetup.Row row:rows)form.choice(row.title(),"",row.select());
                form.link("Enter IP address",()->address());
            }
            public void show(String status,java.util.List<SamsungTvSetup.Row> rows){
                form.step(status);
                for(SamsungTvSetup.Row row:rows)form.choice(row.title(),"",row.select());
                if(status.startsWith("Saving")||status.startsWith("Choose Allow")||status.endsWith("code…"))return;
                form.link("Enter IP address",()->address());
                if(!status.startsWith("Searching"))form.link(tvSetup.searchAgainLabel(),tvSetup::searchAgain);
            }
            @Override public void code(String hint,int length,java.util.function.Consumer<String> submit){
                form.step(hint);
                EditText digits=form.code(length,PairingDialog.DIGITS);
                form.main("Pair",()->{
                    if(digits.length()==length){
                        String typed=digits.getText().toString();
                        digits.setText("");submit.accept(typed);
                    }
                    else digits.setError("Enter all "+length+" digits");
                });
            }
            private void address(){
                boolean samsung=brand==TvSetup.Brand.SAMSUNG;
                tvSetup.close();
                form.step("Find the IP address in the device’s network settings.");
                EditText host=form.field("Local IP address","",15,PairingDialog.ADDRESS);
                EditText port=samsung?form.field("Secure port",String.format(java.util.Locale.ROOT,"%d",SamsungTv.PORT),5,PairingDialog.DIGITS):null;
                form.main(samsung?"Pair":"Find",()->{
                    try{openTvSetup(brand,samsung?SamsungTv.endpoint(host.getText().toString(),port.getText().toString())
                            :WebOsDiscovery.address(host.getText().toString().trim()).getHostAddress());}
                    catch(java.io.IOException invalid){host.setError(invalid.getMessage());}
                });
                form.link("Search again",()->openTvSetup(brand,""));
                host.requestFocus();
            }
            public void saved(String id){dialog.dismiss();renderLists();}
        };
        tvSetup=brand.setup(this,TV_WORK,view);
        dialog.setOnDismissListener(ignored->{if(tvDialog==dialog){tvDialog=null;if(tvSetup!=null)tvSetup.close();tvSetup=null;}});
        dialog.show();if(target.isEmpty())tvSetup.search();else tvSetup.pair(target);
    }
    @Override protected void onPause(){closeTvSetup();IrBlaster.get(this).removeListener(irListener);
        if(receiverDialog!=null){receiverDialog.dismiss();receiverDialog=null;}if(lgSetup!=null)lgSetup.dismiss();resumed=false;stopScan("Scan paused");cancelPairing();super.onPause();}
    @Override protected void onDestroy(){TvRemoteDevices.unlisten(refresh);cancelPairing();super.onDestroy();}
    private int dp(int value){return PodUi.dp(this,value);}
    /** Scroll content bounded to a readable width; centered by its FrameLayout gravity. */
    private static final class CenteredColumn extends LinearLayout{
        private final int maxWidth;
        CenteredColumn(android.content.Context context,int maxWidth){super(context);setOrientation(VERTICAL);this.maxWidth=maxWidth;}
        @Override protected void onMeasure(int widthSpec,int heightSpec){
            int mode=MeasureSpec.getMode(widthSpec),size=MeasureSpec.getSize(widthSpec);
            if(mode!=MeasureSpec.UNSPECIFIED&&size>maxWidth)widthSpec=MeasureSpec.makeMeasureSpec(maxWidth,MeasureSpec.EXACTLY);
            super.onMeasure(widthSpec,heightSpec);
        }
    }
    private void startScan(){
        if(!resumed||scanning)return;
        TvRemoteDevices.discovery(this,"setup",false);scanResults.clear();
        scanning=true;scanDeadline=SystemClock.elapsedRealtime()+20000;
        TvRemoteDevices.discovery(this,"setup",true);scanIcon.scanning(true);updateScan();renderLists();
    }
    private void updateScan(){
        main.removeCallbacks(scanTick);if(!scanning)return;
        scanResults=TvRemoteDevices.found();
        if(TvRemoteDevices.discoveryFailed()){stopScan("Scan failed");return;}
        long remaining=scanDeadline-SystemClock.elapsedRealtime();
        if(remaining<=0){stopScan("Scan complete");return;}
        scanStatus.setText("Scanning · "+((remaining+999)/1000)+"s");
        main.postDelayed(scanTick,1000);
    }
    private void stopScan(String label){
        main.removeCallbacks(scanTick);
        if(scanning)scanResults=TvRemoteDevices.found();
        scanning=false;TvRemoteDevices.discovery(this,"setup",false);
        if(scanIcon!=null)scanIcon.scanning(false);
        if(scanStatus!=null)scanStatus.setText(label);
        renderLists();
    }
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout.LayoutParams spacing(int top){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(top);return p;}
    private LinearLayout.LayoutParams actionSpacing(int top){LinearLayout.LayoutParams p=spacing(top);p.height=dp(48);return p;}
    private void setupButton(LinearLayout card,String label,TvSetup.Brand brand){
        Button setup=PodUi.pageButton(this,label,false);setup.setMinimumWidth(dp(168));
        setup.setOnClickListener(v->openTvSetup(brand,""));
        LinearLayout.LayoutParams params=actionSpacing(8);params.width=-2;card.addView(setup,params);
    }
    private LinearLayout card(String title){LinearLayout c=column();c.setPadding(dp(16),dp(14),dp(16),dp(14));c.setBackground(PodUi.pageCard(18, this));
        TextView heading=PodUi.readingText(this,title,15,PodUi.TEXT);heading.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);c.addView(heading,spacing(0));return c;}
    /** A small label naming one device inside the Untested devices card (smaller than the card's own heading). */
    private TextView deviceLabel(String name){
        TextView label=PodUi.readingText(this,name,13.5f,PodUi.TEXT);
        label.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);label.setAccessibilityHeading(true);
        return label;
    }
    /** Compact device row: the shared row's 80-unit minimum is too tall for a one-line name. */
    private PairedDeviceRow compact(PairedDeviceRow row){row.setMinimumHeight(dp(60));row.setPadding(dp(14),dp(10),dp(14),dp(10));return row;}
    private void renderLists(){
        if(savedRows==null||isFinishing())return;savedRows.removeAllViews();nearbyRows.removeAllViews();
        java.util.List<TvRemoteDevices.Device> devices=TvRemoteDevices.devices();
        java.util.List<String> lgKeys=new java.util.ArrayList<>();for(String key:WebOsDevices.keys(this))lgKeys.add(key);
        for(TvSetup.Brand brand:TvSetup.Brand.values())
            for(String id:brand.keys(this))savedRemote(id,brand.label(this,id),brand.brief,()->brand.forget(this,id));
        for(AdbMediaDevices.Device device:AdbMediaDevices.devices()){
            PairedDeviceRow row=compact(new PairedDeviceRow(this,device.name,true,"ADB · Unencrypted"));
            row.setOnClickListener(v->startActivity(new android.content.Intent(this,AdbDevicesActivity.class)));
            savedRows.addView(row,spacing(8));
        }
        if(savedRows.getChildCount()==0&&devices.isEmpty()&&lgKeys.isEmpty())savedRows.addView(PodUi.readingText(this,"No paired devices yet. Pair an Android TV with its on-screen code, or an LG webOS TV with Pair LG TV.",13,PodUi.SECONDARY),spacing(8));
        for(TvRemoteDevices.Device d:devices){PairedDeviceRow b=compact(new PairedDeviceRow(this,d.name,true));b.setOnClickListener(v->manage(d));savedRows.addView(b,spacing(8));}
        for(String key:lgKeys){
            String label=WebOsDevices.label(this,key);String name=label==null||label.trim().isEmpty()?"LG TV":label.trim();
            PairedDeviceRow b=compact(new PairedDeviceRow(this,name,true,"LG webOS · Pairing saved"));
            b.setContentDescription(name+", LG webOS TV, paired device. Manage");b.setTooltipText("Forget this LG webOS TV");
            b.setOnClickListener(v->forgetWebOs(key,name));savedRows.addView(b,spacing(8));
        }
        int count=0;
        if(scanning)scanResults=TvRemoteDevices.found();
        for(TvRemoteDevices.Found f:scanResults){
            boolean paired=false;for(TvRemoteDevices.Device d:devices)if(!f.service.isEmpty()&&f.service.equals(d.service))paired=true;
            if(paired)continue;count++;PairedDeviceRow b=compact(new PairedDeviceRow(this,f.name,false));b.setOnClickListener(v->begin(f));nearbyRows.addView(b,spacing(8));
        }
        if(count==0)nearbyRows.addView(PodUi.readingText(this,scanning
                ?"Looking for compatible devices… Keep the device awake and on the same network."
                :"No additional devices found. Refresh to search again, or add a local IP address.",13,PodUi.SECONDARY),spacing(8));
    }
    /** The IR remotes card: the blaster's state and each remote (tap to rename or delete). */
    private void renderIr(){
        if(irRows==null||isFinishing())return;
        irRows.removeAllViews();
        String status=IrBlaster.get(this).status();
        irStatus.setText(status);irStatus.setVisibility(status.isEmpty()?View.GONE:View.VISIBLE);
        for(IrRemotes.Remote r:IrRemotes.all(this)){
            int learned=r.learned();
            String detail=r.kind.label+" · "+(learned==0?"No buttons learned":learned==1?"1 button":learned+" buttons");
            PairedDeviceRow row=compact(new PairedDeviceRow(this,r.name,true,detail));
            row.setTag("tv-setup-ir-row:"+r.id);
            row.setOnClickListener(v->manageIr(r.id));
            irRows.addView(row,spacing(8));
        }
        // The paired AnyMote Home IR hub: works like a plugged-in blaster.
        IrHub hub=IrBlaster.get(this).hub();
        if(hub.paired()){
            String state=hub.ready()?"Ready":hub.status();
            PairedDeviceRow row=compact(new PairedDeviceRow(this,hub.name(),hub.ready(),"IR hub"+(state.isEmpty()?"":" · "+state)+(hub.details().isEmpty()?"":" · "+hub.details())));
            row.setTag("tv-setup-ir-hub");
            row.setOnClickListener(v->manageHub());
            irRows.addView(row,spacing(8));
        }
    }
    /** The paired hub: pair it again or forget it. */
    private void manageHub(){
        IrHub hub=IrBlaster.get(this).hub();
        ToolkitDialog.builder(this).setTitle(hub.name()).setItems(new String[]{"Pair again","Forget hub"},(dialog,index)->{
            if(index==0)pairHub();
            else ToolkitDialog.builder(this).setTitle("Forget "+hub.name()+"?")
                    .setMessage("Learned remotes stay. To use the hub again, press its pair button and pair it.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Forget",(confirm,which)->{hub.forget();renderIr();}).show();
        }).setNegativeButton("Cancel",null).show();
    }
    /** Pairs the AnyMote Home IR hub: its pair button first, then Pair within a minute. */
    private void pairHub(){
        AlertDialog waiting=ToolkitDialog.builder(this).setTitle("Pair the IR hub")
                .setMessage("Looking for the hub… Keep it close to the Pod.")
                .setNegativeButton("Cancel",(d,w)->IrBlaster.get(this).hub().cancelPair()).show();
        IrHub.PairResult done=(paired,line)->{
            if(isFinishing()||!waiting.isShowing())return;
            waiting.dismiss();
            showError(line.startsWith("No IR hub")?line+". Press its pair button, then try again."
                    :line.startsWith("Couldn't connect")?line+". Keep it close to the Pod and try again.":line);
            renderIr();
        };
        PrivilegeBridge bridge=PrivilegeBridge.get(this);
        IrHub hub=IrBlaster.get(this).hub();
        if(checkSelfPermission(ToolkitPermissionSwitches.SCAN)==android.content.pm.PackageManager.PERMISSION_GRANTED)hub.pair(done);
        else if(bridge.isConnected())bridge.setToolkitRuntimePermission(ToolkitPermissionSwitches.NEARBY,true,ok->hub.pair(done));
        else{pendingHubPair=done;requestPermissions(new String[]{ToolkitPermissionSwitches.SCAN,ToolkitPermissionSwitches.NEARBY},HUB_PERMISSION_REQUEST);}
    }
    private static final int HUB_PERMISSION_REQUEST=4117;
    private IrHub.PairResult pendingHubPair;
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code!=HUB_PERMISSION_REQUEST||pendingHubPair==null)return;
        IrHub.PairResult done=pendingHubPair;pendingHubPair=null;
        IrBlaster.get(this).hub().pair(done);
    }
    /** The tested blaster and others from its maker, with a link to the tested one's store page. */
    private void irBlasters(){

        ToolkitDialog.builder(this).setTitle(TvDevicePickerFace.IR_BLASTERS)
                .setMessage("Tested with Toolkit: "+IrBlaster.TESTED+" (USB-C). Plug it into the Pod's USB-C port.\n\n"
                        +"May work: other "+IrBlaster.FAMILY+" USB IR blasters of the same family. Toolkit accepts them when they answer the same way, but they haven't been tested.\n\n"
                        +"Bluetooth: the "+IrHub.MODEL+". Press its pair button, then tap Pair hub within a minute. You can try saved buttons with either device.")
                .setNeutralButton("Pair hub",(dialog,which)->pairHub())
                .setNegativeButton("Close",null)
                .setPositiveButton("View the tested blaster",(dialog,which)->{
                    try{startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(IrBlaster.TESTED_URL)));}
                    catch(android.content.ActivityNotFoundException none){showError("No browser to open the page");}
                }).show();
    }
    private void addIrRemote(){
        if(IrRemotes.all(this).size()>=IrRemotes.MAX_REMOTES){showError("Up to "+IrRemotes.MAX_REMOTES+" IR remotes");return;}
        IrRemotes.Kind[] kinds=IrRemotes.Kind.values();
        String[] labels=new String[kinds.length];
        for(int i=0;i<kinds.length;i++)labels[i]=kinds[i].label;
        ToolkitDialog.builder(this).setTitle("Choose a template").setItems(labels,(dialog,index)->{
            IrRemotes.Kind kind=kinds[index];
            if(kind!=IrRemotes.Kind.FAN && kind!=IrRemotes.Kind.LIGHT){addIr(kind,kind.label,-1);return;}
            // A fan or light: which kind, so its Pod page starts with the buttons that kind's remote has.
            boolean fan=kind==IrRemotes.Kind.FAN;
            String[] styles=fan?new String[]{"Ceiling fan · Off, Low, Med, High, Light, Timer","Tower or desk fan · Power, Slower, Faster, Oscillate, Timer"}
                    :new String[]{"Color light · color buttons, effects and brightness","Mode and Speed light · Mode, Speed and scenes"};
            ToolkitDialog.builder(this).setTitle(fan?"Which fan?":"Which light?").setItems(styles,(choice,which)->{
                if(fan)addIr(kind,which==0?"Ceiling fan":"Fan",which==0?IrRemotes.FAN_CEILING:IrRemotes.FAN_TOWER);
                else addIr(kind,"Light",which==0?IrRemotes.LIGHT_COLOR:IrRemotes.LIGHT_WHEEL);
            }).setNegativeButton("Cancel",null).show();
        }).setNegativeButton("Cancel",null).show();
    }
    private void addIr(IrRemotes.Kind kind,String suggested,int buttons){
        nameIr(suggested,"Name this remote","Add",name->{
            IrRemotes.Remote r=IrRemotes.add(this,name,kind);
            if(r!=null && buttons>=0)IrRemotes.update(this,r.id,x->{
                if(kind==IrRemotes.Kind.FAN)x.fanButtons=buttons;
                else{x.lightButtons=buttons;x.lightColors=(buttons&IrRemotes.L_WHEEL)!=0?0:IrRemotes.COLOR_COUNT;}
            });
            showError(r==null?"Couldn’t add the remote":"Added "+r.name+". Learn its buttons on the Pod.");
            renderIr();
        });
    }
    private void manageIr(String id){
        IrRemotes.Remote r=IrRemotes.find(this,id);
        if(r==null){renderIr();return;}
        ToolkitDialog.builder(this).setTitle(r.name).setItems(new String[]{"Rename","Flip page: "+IrRemotes.FLIP_NAMES[r.flip],"Send through: "+IrRemotes.VIA_NAMES[r.via],DeviceGroupsCard.label(this,id),"Delete remote"},(dialog,index)->{
            if(index==3){DeviceGroupsCard.choose(this,id,r.name,this::groupsChanged);return;}
            if(index==2){
                ToolkitDialog.builder(this).setTitle("Send through")
                        .setSingleChoiceItems(new String[]{"Automatic · USB IR when ready, otherwise the IR hub",
                                "USB IR only","IR hub only"},r.via,(choice,which)->{
                            choice.dismiss();
                            IrRemotes.update(this,id,x->x.via=which);
                            renderIr();
                        }).setNegativeButton("Cancel",null).show();
                return;
            }
            if(index==1){
                ToolkitDialog.builder(this).setTitle("Flip page")
                        .setSingleChoiceItems(IrRemotes.FLIP_NAMES,r.flip,(choice,which)->{
                            choice.dismiss();
                            IrRemotes.update(this,id,x->x.flip=which);
                            renderIr();
                        }).setNegativeButton("Cancel",null).show();
                return;
            }
            if(index==0)nameIr(r.name,"Rename remote","Save",name->{
                if(!IrRemotes.rename(this,id,name))showError("Couldn’t save the name");
                renderIr();
            });
            else ToolkitDialog.builder(this).setTitle("Delete "+r.name+"?")
                    .setMessage("Its saved buttons are removed from this Pod.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Delete",(confirm,which)->{
                        IrRemotes.delete(this,id);VoiceTv.forget(this,id);DeviceGroups.forget(this,id);renderIr();groupsChanged();
                        if(IrSteps.all(this).values().stream().anyMatch(t->IrSend.id(t).equals(id)))
                            ControlOverlayService.pushWindowLayoutPolicy(getApplicationContext());  // Its automation steps stop
                    }).show();
        }).setNegativeButton("Cancel",null).show();
    }
    private void nameIr(String draft,String title,String action,java.util.function.Consumer<String> done){
        EditText field=new EditText(this);field.setSingleLine(true);field.setText(draft);field.setSelectAllOnFocus(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(IrRemotes.MAX_NAME)});
        field.setTextColor(PodUi.TEXT);field.setTag("tv-setup-ir-name");
        FrameLayout box=new FrameLayout(this);box.setPadding(dp(22),dp(8),dp(22),0);box.addView(field);
        AlertDialog dialog=ToolkitDialog.builder(this).setTitle(title).setView(box)
                .setNegativeButton("Cancel",null).setPositiveButton(action,null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=field.getText().toString().trim();
            if(name.isEmpty()){field.setError("Enter a name");return;}
            dialog.dismiss();done.accept(name);
        });
        field.requestFocus();
    }
    private void groupsChanged(){if(groupsCard!=null)groupsCard.render();}
    private void savedRemote(String id,String name,String kind,Runnable forget){
        PairedDeviceRow row=compact(new PairedDeviceRow(this,name,true,kind+" remote"));
        row.setOnClickListener(v->ToolkitDialog.builder(this).setTitle("Forget this "+kind+"?").setMessage(name)
                .setNeutralButton(DeviceGroupsCard.label(this,id),(dialog,w)->DeviceGroupsCard.choose(this,id,name,this::groupsChanged))
                .setNegativeButton("Cancel",null).setPositiveButton("Forget",(dialog,w)->{forget.run();DeviceGroups.forget(this,id);renderLists();groupsChanged();}).show());
        savedRows.addView(row,spacing(8));
    }
    private void manage(TvRemoteDevices.Device d){
        boolean menu=TvSettingsButton.sendsMenu(this,d.key());
        ToolkitDialog.builder(this).setTitle(d.name).setItems(new String[]{"Rename","Pair again",
                "Settings button: "+TvSettingsButton.keyName(menu),"Forget device",DeviceGroupsCard.label(this,d.key())},(dialog,index)->{
            if(index==2){settingsButton(d);return;}
            if(index==4){DeviceGroupsCard.choose(this,d.key(),d.name,this::groupsChanged);return;}
            if(index==0){
                PairingDialog form=new PairingDialog(this,"Rename device");
                form.step("This name is only used on the Pod.");
                EditText name=form.field("Device name",d.name,40,PairingDialog.TEXT);name.requestFocus();
                form.main("Save",()->{
                    try{TvRemoteDevices.rename(d.key(),name.getText().toString());}catch(Exception e){showError(e.getMessage());}
                    form.dialog.dismiss();
                });
            }
            else if(index==1){
                ToolkitDialog.builder(this).setTitle("Pair again with "+d.name+"?")
                    .setMessage("Enter a fresh code from the device’s display. Your saved name stays the same. The existing key on this Pod is replaced only after successful pairing.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Continue",(x,y)->{
                        TvRemoteDevices.Found target=new TvRemoteDevices.Found(d.service,d.name,d.host,d.port);
                        for(TvRemoteDevices.Found f:scanResults)if(!d.service.isEmpty()&&d.service.equals(f.service)){target=f;break;}
                        begin(target,d);
                    }).show();
            }
            else ToolkitDialog.builder(this).setTitle("Forget "+d.name+"?").setMessage("This removes its saved pairing key from the Pod. You will need the device’s pairing code to connect again.")
                .setNegativeButton("Cancel",null).setPositiveButton("Forget",(x,y)->{try{TvRemoteDevices.forget(d.key());VoiceTv.forget(this,d.key());TvSettingsButton.forget(this,d.key());DeviceGroups.forget(this,d.key());groupsChanged();}catch(Exception e){showError(e.getMessage());}}).show();
        }).show();
    }
    /** Which key the remote's Settings button sends to this TV. */
    private void settingsButton(TvRemoteDevices.Device d){
        boolean menu=TvSettingsButton.sendsMenu(this,d.key());
        ToolkitDialog.builder(this).setTitle("Settings button")
            .setSingleChoiceItems(new String[]{"Settings key (most TVs)","Menu key (if Menu opens Settings on your TV)"},menu?1:0,(dialog,which)->{
                if(!TvSettingsButton.setSendsMenu(this,d.key(),which==1))showError("Couldn’t save the choice");
                dialog.dismiss();
            })
            .setNegativeButton("Cancel",null).show();
    }
    private void forgetWebOs(String key,String name){
        ToolkitDialog.builder(this).setTitle("Forget "+name+"?")
            .setMessage("This removes the saved LG webOS pairing from this Pod. You will need to approve a new request on the TV to connect again.")
            .setNeutralButton(DeviceGroupsCard.label(this,key),(x,y)->DeviceGroupsCard.choose(this,key,name,this::groupsChanged))
            .setNegativeButton("Cancel",null).setPositiveButton("Forget",(x,y)->{
                boolean removed=WebOsDevices.forget(this,key);
                if(removed){VoiceTv.forget(this,key);DeviceGroups.forget(this,key);groupsChanged();}
                showError(removed?"Forgot "+name+".":"Could not forget "+name+". Try again.");
                renderLists();
                // The tapped row is gone; keep D-pad focus on a stable control instead of dropping it.
                if(pairLg!=null)pairLg.requestFocus();
            }).show();
    }
    private void manual(){
        PairingDialog form=new PairingDialog(this,"Pair by IP address");
        form.step("Pairing uses the next port (normally 6467).");
        EditText name=form.field("Device name","",40,PairingDialog.TEXT),host=form.field("Local IP address","",64,PairingDialog.TEXT);
        EditText port=form.field("Remote port",String.format(java.util.Locale.ROOT,"%d",6466),5,PairingDialog.DIGITS);
        form.main("Pair",()->{String h=host.getText().toString().trim(),n=name.getText().toString().trim();
            if(n.isEmpty()){name.setError("Enter a device name");return;}
            if(!h.matches("[0-9.]+")&&!h.matches("[0-9a-fA-F:]+")){host.setError("Enter the device’s local IP address");return;}
            int remotePort;
            try{remotePort=WebOsEndpoint.port(port.getText().toString().trim(),65534);}
            catch(java.io.IOException invalid){port.setError(invalid.getMessage());return;}
            form.dialog.dismiss();begin(new TvRemoteDevices.Found("",n,h,remotePort));
        });
    }
    private void begin(TvRemoteDevices.Found found){
        begin(found,null);
    }
    private void begin(TvRemoteDevices.Found found,TvRemoteDevices.Device previous){
        cancelPairing();
        if (previous == null && TvRemoteDevices.alreadyPaired(found)) {
            showError("Already paired. Choose the saved device to pair again.");
            return;
        }
        progress.setText("Connecting to "+found.name+"…");
        pairing = new TvCodePairing(found, previous, () -> true, new TvCodePairing.Listener() {
            public void enterCode() { if (resumed) askCode(found); }
            public void retryCode() {
                if (resumed && codeDialog != null) {
                    progress.setText("Code didn’t match. Check the TV and enter it again.");
                    codeDialog.getButton(-1).setEnabled(true);
                }
            }
            public void finished(String error) {
                cancelPairing();
                if(error.isEmpty()) progress.setText("Paired with "+found.name+". Choose it in Media Controls.");
                else showError(error);
                renderLists();
            }
        });
        pairing.start();
    }
    private void askCode(TvRemoteDevices.Found found){
        progress.setText("Enter the code shown on "+found.name+". The code is not saved.");
        PairingDialog form=new PairingDialog(this,"Pair "+found.name);
        codeDialog=form.dialog;codeDialog.setOnCancelListener(d->cancelPairing());
        form.step("Enter the six characters on the TV. The code expires after two minutes.");
        EditText code=form.code(6,PairingDialog.TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        form.main("Pair",()->{
            if (pairing == null || !pairing.submit(code.getText().toString().trim())) {
                code.setError("Enter all six characters (0–9, A–F)");
                return;
            }
            code.setText("");
            codeDialog.getButton(-1).setEnabled(false);
        });
    }
    private void cancelPairing(){
        if(pairing!=null){pairing.close();pairing=null;}
        if(codeDialog!=null){codeDialog.dismiss();codeDialog=null;}
    }
    private void showError(String text){if(progress!=null)progress.setText(text==null?"Could not complete this action":text);}
}
