package app.inairos.toolkit;

import android.app.AlertDialog;
import android.os.*;
import android.text.InputFilter;
import android.view.Gravity;
import android.widget.*;
import java.util.UUID;
import java.util.concurrent.*;

/** Opt-in legacy TCP debugging setup for devices without a paired remote. */
public final class AdbDevicesActivity extends ToolkitActivity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private LinearLayout rows;private TextView status;
    private Button add,cancel;
    private volatile int attempt;private volatile AdbMediaWire connection;
    private volatile String temporaryKey;private boolean active;
    @Override public void onCreate(Bundle state){super.onCreate(state);AdbMediaDevices.init(this);
        int inset=PodUi.windowClass(this)==PodUi.WindowClass.PORTRAIT?16:24;
        LinearLayout root=column();root.setBackground(PodUi.pageBackground(this));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setBackgroundColor(PodUi.SURFACE_RAISED);header.setPadding(dp(inset),dp(12),dp(inset),dp(10));
        Button back=PodUi.backButton(this);back.setOnClickListener(v->onBackPressed());header.addView(back,PodUi.backLayout(this));
        TextView title=PodUi.readingText(this,"ADB devices",21,PodUi.TEXT);title.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        title.setMaxLines(1);title.setEllipsize(android.text.TextUtils.TruncateAt.END);header.addView(title,new LinearLayout.LayoutParams(0,dp(46),1));
        root.addView(PodUi.pageHeader(this,header,back,title,
                "Manage unencrypted network ADB devices"),new LinearLayout.LayoutParams(-1,-2));
        /* The Clear top bar draws its own line once the page scrolls. */PodUi.addFixedSectionGap(root);
        ToolkitScrollView scroll=new ToolkitScrollView(this);scroll.setPalette(PodUi.BG,PodUi.BORDER,PodUi.BLUE);scroll.setAdaptiveRailGutter(true);
        scroll.setVerticalScrollBarEnabled(true);scroll.setScrollbarFadingEnabled(false);
        LinearLayout content=new CenteredColumn(this,dp(1080)+2*dp(inset));content.setPadding(dp(inset),0,dp(inset),dp(24));
        content.addView(PodUi.readingText(this,"For Android TV or Google TV, pair with the code on the TV instead. Other Android receivers can use legacy network ADB if they already have it enabled.",14,PodUi.SECONDARY));
        Button tv=PodUi.pageButton(this,"Pair Android TV / Google TV",false);
        tv.setOnClickListener(v->startActivity(new android.content.Intent(this,TvRemoteSetupActivity.class)));
        LinearLayout.LayoutParams tvParams=buttonGap(8);tvParams.width=-2;content.addView(tv,tvParams);
        // Amber callout keeps the full security warning visible above the controls.
        LinearLayout warning=column();warning.setPadding(dp(14),dp(12),dp(14),dp(12));
        warning.setBackground(PodUi.roundRect(Callout.withAlpha(PodUi.WARNING,20),Callout.withAlpha(PodUi.WARNING,70),14,this));  // See-through
        warning.addView(PodUi.readingText(this,"Legacy ADB sends unencrypted traffic and cannot verify the receiver’s identity. Use it only on a private network you trust. Toolkit sends only remote and media buttons, but Android grants debugging access. Confirm trust again after a network change or Pod restart.",14,PodUi.WARNING));
        content.addView(warning,gap(12));
        LinearLayout cards=column(),setup=card("Connect a device"),saved=card("Saved devices");
        setup.addView(PodUi.readingText(this,"Enter the receiver’s local IP and legacy ADB port. Unlock its display and approve the debugging prompt. Android wireless-debugging pairing codes use a different protocol.",14,PodUi.SECONDARY),gap(6));
        add=PodUi.button(this,"Add ADB device",true);add.setOnClickListener(v->edit(null));add.setMinimumWidth(dp(168));
        add.setBackground(PodUi.interactiveRect(PodUi.PRIMARY_FILL,PodUi.BLUE,18,this));
        LinearLayout.LayoutParams addParams=buttonGap(12);addParams.width=-2;setup.addView(add,addParams);
        status=PodUi.readingText(this,"No automatic connection or background scans.",13,PodUi.SECONDARY);status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);setup.addView(status,gap(10));
        cancel=PodUi.button(this,"Cancel authorization",false);cancel.setOnClickListener(v->{cancelAttempt();status.setText("Authorization canceled. No new device saved.");});
        cancel.setTextColor(PodUi.ERROR);cancel.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL,PodUi.ERROR,18,this));cancel.setMinimumWidth(dp(168));
        cancel.setVisibility(android.view.View.GONE);LinearLayout.LayoutParams cancelParams=buttonGap(10);cancelParams.width=-2;setup.addView(cancel,cancelParams);
        rows=column();saved.addView(rows,gap(2));
        saved.addView(PodUi.readingText(this,"Turn on Network media controls in Settings, then open the device in Remotes or Media Controls on the Pod. Titles, inputs and playback progress aren’t available. Forget removes the local key. Revoke it on the other device to remove its authorization too.",13,PodUi.SECONDARY),gap(12));
        cards.addView(setup);cards.addView(saved);content.addView(new SettingsCardsLayout(this,cards),gap(14));
        scroll.addView(content,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_HORIZONTAL));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);PodUi.immersive(root);render();
    }
    private int dp(int n){return PodUi.dp(this,n);}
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
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout.LayoutParams gap(int n){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(n);return p;}
    private LinearLayout.LayoutParams buttonGap(int n){LinearLayout.LayoutParams p=gap(n);p.height=dp(48);return p;}
    private LinearLayout card(String title){LinearLayout v=column();v.setPadding(dp(16),dp(14),dp(16),dp(14));
        v.setBackground(PodUi.pageCard(18, this));
        TextView heading=PodUi.readingText(this,title,15,PodUi.TEXT);heading.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);v.addView(heading);return v;}
    private void render(){rows.removeAllViews();
        if(AdbMediaDevices.needsRepair()){
            add.setEnabled(false);
            rows.addView(PodUi.readingText(this,"The saved ADB device list is damaged. Controls are paused until you reset the list.",14,PodUi.WARNING));
            Button reset=PodUi.pageButton(this,"Reset saved ADB devices",false);
            reset.setOnClickListener(v->ToolkitDialog.builder(this).setTitle("Reset saved ADB devices?")
                    .setMessage("Remove all saved legacy ADB receivers and their debugging keys from this Pod? Revoke the old approvals on the receivers as well.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Reset",(dialog,which)->
                            changeSaved(AdbMediaDevices::resetDamaged,R.string.adb_list_repaired)).show());
            rows.addView(reset,buttonGap(8));return;
        }
        add.setEnabled(!active);
        if(AdbMediaDevices.devices().isEmpty())rows.addView(PodUi.readingText(this,"No ADB devices saved",13,PodUi.SECONDARY),gap(8));
        AdbMediaNetwork currentLan=null;
        try{currentLan=AdbMediaNetwork.current(this);}catch(java.io.IOException | SecurityException ignored){}
        for(AdbMediaDevices.Device d:AdbMediaDevices.devices()){
            boolean trusted=false;
            try{trusted=currentLan!=null && currentLan.permits(d);}catch(java.io.IOException ignored){}
            PairedDeviceRow row=new PairedDeviceRow(this,d.name,true,trusted?"Authorized on this connection":"Confirm trust on this network");row.setMinimumHeight(dp(60));row.setPadding(dp(14),dp(10),dp(14),dp(10));row.setTooltipText("Rename, authorize again, or forget this ADB device");
            row.setOnClickListener(v->{if(active)return;
                boolean authorizedNow=false;
                try{authorizedNow=AdbMediaNetwork.current(this).permits(d);}
                catch(java.io.IOException | SecurityException ignored){}
                final boolean approved=authorizedNow;
                String[] choices=approved?new String[]{"Rename","Authorize again / edit address","Forget device"}
                        :new String[]{"Trust this network","Rename","Authorize again / edit address","Forget device"};
                ToolkitDialog.builder(this).setTitle(d.name).setItems(choices,(dialog,which)->{
                    if(!approved && which==0){confirmNetwork(d);return;}
                    int index=approved?which:which-1;
                    if(index==0){EditText name=field("Device name",40);name.setText(d.name);
                        ToolkitDialog.builder(this).setTitle("Rename device").setView(name).setNegativeButton("Cancel",null)
                            .setPositiveButton("Save",(x,y)->{try{AdbMediaDevices.rename(d,name.getText().toString().trim());render();}
                            catch(Exception e){status.setText(e.getMessage());}}).show();}
                    else if(index==1)edit(d);
                    else ToolkitDialog.builder(this).setTitle("Forget "+d.name+"?").setMessage("Remove this Pod’s saved ADB key? The other device may still list its authorization.")
                        .setNegativeButton("Cancel",null).setPositiveButton("Forget",(x,y)->{try{AdbMediaDevices.forget(d.key());VoiceTv.forget(this,d.key());render();}catch(Exception e){status.setText(e.getMessage());}}).show();
                }).show();});rows.addView(row,gap(8));
        }
    }
    private interface SavedChange { void apply() throws Exception; }
    private void changeSaved(SavedChange change,int success){
        io.execute(()->{
            try{
                change.apply();
                main.post(()->{if(!isDestroyed()){status.setText(success);render();}});
            }catch(Exception e){
                main.post(()->{if(!isDestroyed()){status.setText(e.getMessage());render();}});
            }
        });
    }
    private void confirmNetwork(AdbMediaDevices.Device device){
        final AdbMediaNetwork shown;
        try{shown=AdbMediaNetwork.current(this);}
        catch(java.io.IOException | SecurityException e){status.setText(R.string.adb_network_unavailable);return;}
        ToolkitDialog.builder(this).setTitle("Trust this network?")
                .setMessage("Use the saved debugging key for "+device.name+" at "+device.host+" (port "+device.port+") on this "+shown.transport+" connection? Check the address on the receiver first. Toolkit sends it remote and media buttons. Legacy ADB cannot verify its identity.")
                .setNegativeButton("Cancel",null).setPositiveButton("Trust network",(dialog,which)->{
                    changeSaved(()->AdbMediaDevices.trust(device,shown),R.string.adb_network_confirmed);
                }).show();
    }
    private EditText field(String hint,int limit){EditText e=new EditText(this);e.setTextColor(PodUi.TEXT);e.setHintTextColor(PodUi.SECONDARY);e.setTextSize(16);
        e.setSingleLine(true);e.setHint(hint);e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});return e;}
    private void edit(AdbMediaDevices.Device previous){
        if(AdbMediaDevices.needsRepair()){render();return;}
        final AdbMediaNetwork displayed;
        try{displayed=AdbMediaNetwork.current(this);}
        catch(java.io.IOException | SecurityException e){status.setText(R.string.adb_network_unavailable);return;}
        LinearLayout body=column();body.setPadding(dp(20),0,dp(20),0);
        EditText name=field("Device name",40),host=field("Local IP address",64),port=field("Network ADB port",5);
        port.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        if(previous!=null){name.setText(previous.name);host.setText(previous.host);port.setText(String.valueOf(previous.port));}
        body.addView(name);body.addView(host);body.addView(port);
        body.addView(PodUi.readingText(this,getString(R.string.adb_network_transport,displayed.transport),13,PodUi.SECONDARY));
        CheckBox consent=new CheckBox(this);consent.setText("I trust this private network and understand ADB grants debugging access.");consent.setTextColor(PodUi.SECONDARY);body.addView(consent);PodUi.hoverSelf(consent);// Hover
        AlertDialog dialog=ToolkitDialog.builder(this).setTitle(previous==null?"Add ADB device":"Authorize ADB again")
            .setView(body).setNegativeButton("Cancel",null).setPositiveButton("Authorize",null).create();
        ToolkitDialog.onShow(dialog,v->dialog.getButton(-1).setOnClickListener(w->{
            String n=name.getText().toString().trim(),h=host.getText().toString().trim();int p;
            if(n.isEmpty()){name.setError("Enter a name");return;}if(!consent.isChecked()){consent.setError("Confirm before continuing");return;}
            try{p=Integer.parseInt(port.getText().toString());AdbMediaWire.address(h,p);}catch(Exception e){host.setError("Use a private IP and a valid port");return;}
            try{displayed.requireCurrent(this,h);}
            catch(java.io.IOException | SecurityException e){dialog.dismiss();status.setText(R.string.adb_network_changed);return;}
            dialog.dismiss();begin(previous,n,h,p,displayed);
        }));dialog.show();
    }
    private void begin(AdbMediaDevices.Device previous,String name,String host,int port,AdbMediaNetwork approved){
        cancelAttempt();active=true;int epoch=attempt;add.setEnabled(false);cancel.setVisibility(android.view.View.VISIBLE);
        status.setText("Unlock the other device and approve its Android debugging prompt. Waiting up to 30 seconds…");
        main.postDelayed(()->{if(active&&epoch==attempt){cancelAttempt();status.setText("Authorization timed out. Check the address and approve the prompt, then retry.");}},30000);
        io.execute(()->{String alias=null;
            try{approved.requireCurrent(this,host);alias=TvRemoteWire.newIdentity("toolkit-adb-");
                synchronized(this){if(epoch!=attempt){TvRemoteWire.deleteIdentity(alias);return;}temporaryKey=alias;}
                String fingerprint=AdbMediaWire.fingerprint(alias);
                main.post(()->{if(active&&epoch==attempt)status.setText(getString(R.string.adb_approve_prompt,fingerprint));});
                try(AdbMediaWire current=new AdbMediaWire(approved.network,host,port)){
                    synchronized(this){if(epoch!=attempt)return;connection=current;}approved.requireCurrent(this,host);current.authorize(alias,true);
                    synchronized(this){if(epoch!=attempt)return;
                        approved.requireCurrent(this,host);
                        AdbMediaDevices.Device next=new AdbMediaDevices.Device(previous==null?UUID.randomUUID().toString():previous.id,name,host,port,alias,approved.boot,approved.network.getNetworkHandle(),approved.routeKey(host));
                        if(previous==null)AdbMediaDevices.save(next);else AdbMediaDevices.replace(previous,next);
                        temporaryKey=null;
                    }
                }
                main.post(()->{if(epoch==attempt){active=false;connection=null;add.setEnabled(true);cancel.setVisibility(android.view.View.GONE);
                    status.setText("Authorized and saved. Open it in Remotes or Media Controls on the Pod.");render();}});
            }catch(Exception e){if(alias!=null)TvRemoteWire.deleteIdentity(alias);
                main.post(()->{if(epoch==attempt){cancelAttempt();status.setText(e instanceof java.net.SocketTimeoutException
                    ?"No response. Check the network ADB port and approve the debugging prompt.":"Could not authorize: "+e.getMessage());}});
            }
        });
    }
    private synchronized void cancelAttempt(){attempt++;active=false;AdbMediaWire current=connection;connection=null;if(current!=null)current.close();
        String alias=temporaryKey;temporaryKey=null;if(alias!=null)TvRemoteWire.deleteIdentity(alias);
        if(add!=null)add.setEnabled(true);if(cancel!=null)cancel.setVisibility(android.view.View.GONE);
    }
    @Override protected void onPause(){cancelAttempt();super.onPause();}
    @Override protected void onDestroy(){main.removeCallbacksAndMessages(null);cancelAttempt();io.shutdownNow();super.onDestroy();}
}
