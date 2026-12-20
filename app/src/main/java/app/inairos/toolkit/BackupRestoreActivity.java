package app.inairos.toolkit;

import android.app.AlertDialog;
import android.app.ActivityManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import java.util.Arrays;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ordinary app document access only. Does not connect/start a privileged backend. */
public final class BackupRestoreActivity extends ToolkitActivity {
    static final int SAVE=10,OPEN=11,SAVE_PROTECTED=12;
    private CheckBox protectBackup;
    private byte[] preparedBackup;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"toolkit-backup");t.setDaemon(true);return t;});
    private BackupDocumentIo transfer;
    private Button backup,restore,reset,erase;
    private TextView status;
    private boolean busy;
    private volatile boolean destroyed;
    private volatile int generation;
    private SettingsBackup.Snapshot pending;
    private AlertDialog review;
    private final Runnable timeout=()->{if(transfer!=null)transfer.close();generation++;setBusy(false,"File access timed out. If saving, the selected file may be incomplete. Save a new file in another location.");};
    @Override protected void onCreate(Bundle state){super.onCreate(state);setContentView(content());
        protectBackup.setChecked(state != null && state.getBoolean("protectBackup"));
        PodUi.immersive(getWindow().getDecorView());}
    private View content(){
        boolean portrait=PodUi.windowClass(this)==PodUi.WindowClass.PORTRAIT;int inset=portrait?16:24;
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setBackground(PodUi.pageBackground(this));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(PodUi.dp(this,inset),PodUi.dp(this,12),PodUi.dp(this,inset),PodUi.dp(this,10));header.setBackgroundColor(PodUi.SURFACE_RAISED);
        Button back=PodUi.backButton(this);back.setOnClickListener(v->onBackPressed());header.addView(back,PodUi.backLayout(this));
        TextView title=PodUi.readingText(this,"Backup, restore & reset",19,PodUi.TEXT);title.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);title.setMaxLines(2);header.addView(title,new LinearLayout.LayoutParams(0,PodUi.dp(this,56),1));
        page.addView(PodUi.pageHeader(this,header,back,title,
                "Save settings, review backups, or reset Toolkit"));
        /* The Clear top bar draws its own line once the page scrolls. */PodUi.addFixedSectionGap(page);
        ToolkitScrollView scroll=new ToolkitScrollView(this);scroll.setAdaptiveRailGutter(true);scroll.setPalette(PodUi.BG,PodUi.BORDER,PodUi.BLUE);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(PodUi.dp(this,inset),0,PodUi.dp(this,inset),PodUi.dp(this,24));
        LinearLayout card=card("Backup & restore");
        card.addView(text("Choose a password-protected backup or an unencrypted JSON file. Both leave out saved access keys, Wi-Fi QR passwords and device pairings.",13,PodUi.SECONDARY),params(4));
        protectBackup=new CheckBox(this);
        protectBackup.setText(R.string.backup_password_protect);
        protectBackup.setTextColor(PodUi.TEXT);
        protectBackup.setMinHeight(PodUi.dp(this,48));
        card.addView(protectBackup,params(4));
        PodUi.hoverSelf(protectBackup);
        backup=PodUi.button(this,"Back up settings",true);backup.setOnClickListener(v->chooseSave());
        backup.setBackground(PodUi.interactiveRect(PodUi.PRIMARY_FILL,PodUi.BLUE,18,this));
        restore=PodUi.pageButton(this,"Restore settings",false);restore.setOnClickListener(v->chooseRestore());
        card.addView(new BackupActions(this,backup,restore),params(12));
        status=text("",13,PodUi.SECONDARY);status.setVisibility(View.GONE);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);card.addView(status,params(10));
        card.addView(text("Stop Toolkit service before restoring. Only settings in the backup are replaced; saved keys and excluded data stay untouched. Restore does not start the service.",13,PodUi.SECONDARY),params(10));
        LinearLayout resetCard=card("Reset Toolkit");
        resetCard.addView(text("Stop Toolkit service first. Back up settings you may want to keep.",13,PodUi.SECONDARY),params(4));
        reset=PodUi.pageButton(this,"Reset preferences",false);
        reset.setOnClickListener(v->chooseReset());
        resetCard.addView(reset,buttonParams(12));
        resetCard.addView(text("Restores default settings and arrangements. This clears recorded Draw gestures, drawer folders, favorites and Smart folder customizations. Android power rules, live INAIR display settings, device access, pairings, manual media addresses, widget bindings, calibration, camera picture and video-size settings, and startup setup stay as they are.",13,PodUi.SECONDARY),params(7));
        erase=PodUi.button(this,"Erase all Toolkit app data",false);
        erase.setTextColor(PodUi.ERROR);
        erase.setBackground(PodUi.interactiveRect(PodUi.CONTROL_FILL,PodUi.ERROR,18,this));
        erase.setOnClickListener(v->chooseErase());
        resetCard.addView(erase,buttonParams(16));
        resetCard.addView(text("Removes local settings and saved access data, including the Shizuku auth key. This does not uninstall Toolkit, erase exported backups, or reset Android battery/background rules or INAIR display settings.",13,PodUi.SECONDARY),params(7));
        // Presentation-only disclosure: the whole inclusion/exclusion wording stays in the view tree, collapsed first.
        LinearLayout contents=cardShell();contents.setTag("backup-contents-card");
        contents.setPadding(PodUi.dp(this,16),PodUi.dp(this,4),PodUi.dp(this,16),PodUi.dp(this,4));
        TextView contentsHeading=PodUi.readingText(this,"What a backup contains",15,PodUi.TEXT);contentsHeading.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        PodUi.DisclosureChevron contentsChevron=new PodUi.DisclosureChevron(this);
        android.widget.ImageView contentsArrow=new android.widget.ImageView(this);contentsArrow.setImageDrawable(contentsChevron);
        contentsArrow.setScaleType(android.widget.ImageView.ScaleType.CENTER);contentsArrow.setDuplicateParentStateEnabled(true);
        LinearLayout contentsToggle=new LinearLayout(this);contentsToggle.setTag("backup-contents-disclosure");contentsToggle.setGravity(Gravity.CENTER_VERTICAL);
        contentsToggle.setMinimumHeight(PodUi.dp(this,48));contentsToggle.setClickable(true);contentsToggle.setFocusable(true);contentsToggle.setDefaultFocusHighlightEnabled(false);
        contentsToggle.setPadding(PodUi.dp(this,12),0,PodUi.dp(this,12),0);
        android.graphics.drawable.StateListDrawable toggleStates=new android.graphics.drawable.StateListDrawable();
        toggleStates.addState(new int[]{android.R.attr.state_focused},PodUi.roundRect(android.graphics.Color.TRANSPARENT,PodUi.BLUE,10,this,2));
        toggleStates.addState(new int[]{android.R.attr.state_hovered},PodUi.roundRect(PodUi.HOVER_FILL,PodUi.HOVER_EDGE,10,this,1));  // The shared blue
        toggleStates.addState(new int[]{},PodUi.roundRect(android.graphics.Color.TRANSPARENT,android.graphics.Color.TRANSPARENT,10,this,1));
        contentsToggle.setBackground(toggleStates);
        contentsToggle.addView(contentsHeading,new LinearLayout.LayoutParams(0,-2,1));
        contentsToggle.addView(contentsArrow,new LinearLayout.LayoutParams(PodUi.dp(this,32),-2));
        contents.addView(contentsToggle,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout contentsBody=new LinearLayout(this);contentsBody.setTag("backup-contents-body");contentsBody.setOrientation(LinearLayout.VERTICAL);contentsBody.setVisibility(View.GONE);
        contentsBody.addView(text("Includes gesture order, visibility, recorded Draw gestures and preview settings, widget pages and shortcuts, keyboard choices, drawer folders and descriptions, drawer launch and close behavior, button mappings, and Trackpad preferences. Automations include window layouts and modes, window position, AI 3D, gesture modes, per-app fan rules, and each rule's on/off switch.",13,PodUi.SECONDARY),params(2));
        contentsBody.addView(text(SettingsBackup.EXCLUSIONS,13,PodUi.SECONDARY),params(8));
        contents.addView(contentsBody,new LinearLayout.LayoutParams(-1,-2));
        contentsToggle.setContentDescription("What a backup contains, collapsed");
        contentsToggle.setOnClickListener(v->{boolean open=contentsBody.getVisibility()!=View.VISIBLE;
            contentsBody.setVisibility(open?View.VISIBLE:View.GONE);contentsChevron.setExpanded(open);
            contentsToggle.setContentDescription("What a backup contains, "+(open?"expanded":"collapsed"));});
        // Amber callout: the readable-JSON / trusted-storage warning stays fully visible.
        LinearLayout warning=new LinearLayout(this);warning.setOrientation(LinearLayout.VERTICAL);warning.setPadding(PodUi.dp(this,14),PodUi.dp(this,12),PodUi.dp(this,14),PodUi.dp(this,12));
        warning.setBackground(PodUi.roundRect(Callout.withAlpha(PodUi.WARNING,20),Callout.withAlpha(PodUi.WARNING,70),14,this));  // See-through
        warning.addView(text("Anyone with an unencrypted backup can read your settings and app assignments. A protected backup uses AES-256-GCM and requires your password to restore. Keep your password somewhere safe.",13,PodUi.WARNING));
        // Logical (single-column) order: backup, reset, contents, warning. Wide: backup+contents+warning | reset.
        BackupColumns holder=new BackupColumns(this,card,resetCard,contents,warning);holder.setTag("backup-columns");
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.addView(holder);scroll.addView(body);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));return page;
    }
    private LinearLayout cardShell(){LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(PodUi.dp(this,16),PodUi.dp(this,14),PodUi.dp(this,16),PodUi.dp(this,16));card.setBackground(PodUi.pageCard(18, this));return card;}
    private LinearLayout card(String title){LinearLayout card=cardShell();
        TextView heading=PodUi.readingText(this,title,15,PodUi.TEXT);heading.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);card.addView(heading,params(0));return card;}
    private TextView text(String value,int size,int color){TextView view=PodUi.readingText(this,value,size,color);view.setLineSpacing(0,1.12f);return view;}
    private LinearLayout.LayoutParams params(int top){var p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=PodUi.dp(this,top);return p;}
    private LinearLayout.LayoutParams buttonParams(int top){var p=new LinearLayout.LayoutParams(-1,PodUi.dp(this,48));p.topMargin=PodUi.dp(this,top);return p;}
    static Intent saveIntent(String name){return new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE,name);}
    static Intent openIntent(){return new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");}
    private void chooseSave() {
        if (busy || destroyed) return;
        if (protectBackup.isChecked()) {
            review=BackupPasswordDialog.show(this,true,password -> prepareProtected(password));
        } else {
            openSavePicker(false);
        }
    }

    private void openSavePicker(boolean protectedFile) {
        String date=new SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date());
        Intent save=saveIntent("INAIR-OS-Toolkit-settings-"+date+(protectedFile?".inairbackup":".json"));
        if (protectedFile) save.setType("application/octet-stream");
        try { startActivityForResult(save,protectedFile?SAVE_PROTECTED:SAVE); }
        catch (RuntimeException error) {
            preparedBackup=null;
            setBusy(false,"File picker unavailable. No backup was saved.");
        }
    }

    private void prepareProtected(char[] password) {
        int ticket=++generation;
        setBusy(true,"Protecting backup…");
        worker.execute(() -> {
            byte[] plain=null, file=null;
            try {
                plain=SettingsBackup.encode(SettingsBackup.capture(getApplicationContext()));
                file=BackupEnvelope.encrypt(plain,password);
            } catch (Exception unavailable) {
                // The protected export can proceed only after successful encryption.
            } finally {
                Arrays.fill(password,(char)0);
                if (plain!=null) Arrays.fill(plain,(byte)0);
            }
            byte[] encrypted=file;
            main.post(() -> {
                if (destroyed || ticket!=generation) return;
                if (encrypted==null) {setBusy(false,"Could not protect the backup. No file was saved.");return;}
                preparedBackup=encrypted;
                openSavePicker(true);
            });
        });
    }

    private void unlockProtected(byte[] file,char[] password) {
        int ticket=++generation;
        setBusy(true,"Unlocking backup…");
        worker.execute(() -> {
            byte[] plain=null;
            SettingsBackup.Snapshot snapshot=null;
            String error=null;
            try {
                plain=BackupEnvelope.decrypt(file,password);
                snapshot=SettingsBackup.decode(plain);
            } catch (SettingsBackup.Invalid invalid) {error=invalid.getMessage();}
            catch (Exception invalid) {error="Could not unlock this backup. Check the password and the file.";}
            finally {
                Arrays.fill(password,(char)0);
                if (plain!=null) Arrays.fill(plain,(byte)0);
            }
            String failure=error;
            SettingsBackup.Snapshot parsed=snapshot;
            main.post(() -> {
                if (destroyed || ticket!=generation) return;
                setBusy(false,failure==null?"Backup unlocked. Review the settings before restoring.":failure);
                if (failure==null) showReview(parsed,true);
            });
        });
    }

    private void chooseRestore(){if(busy||destroyed)return;if(!SettingsBackup.canRestore(this)){message("Stop Toolkit service before restoring settings.");return;}try{startActivityForResult(openIntent(),OPEN);}catch(RuntimeException unavailable){message("File picker unavailable. Nothing was restored.");}}
    private void chooseReset(){
        if(busy||destroyed)return;
        if(!SettingsBackup.canRestore(this)){message("Stop Toolkit service before resetting settings.");return;}
        review=resetConfirmation(this,this::applyReset);
        review.show();
    }
    static AlertDialog resetConfirmation(android.content.Context owner,Runnable onConfirmed){
        return ToolkitDialog.builder(owner).setTitle("Reset preferences?")
                .setMessage("Reset Toolkit preferences, including Automations, keyboard choices, drawer settings, and gesture and widget settings? This also clears recorded Draw gestures, IR remotes and their learned buttons, drawer folders, favorites, and Smart folder customizations. Saved access keys, passwords, pairings, manual media addresses, widget bindings, startup setup, live INAIR settings (fan speed and fan curve included), and Android's dark theme stay on this device.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Reset preferences",(d,w)->onConfirmed.run()).create();
    }
    private void applyReset(){
        if(busy||destroyed)return;
        if(!SettingsBackup.canRestore(this)){message("Stop Toolkit service before resetting settings.");return;}
        int ticket=++generation;setBusy(true,"Resetting preferences…");
        worker.execute(()->{String result;
            try{SettingsBackup.resetPortable(getApplicationContext(),()->!destroyed&&ticket==generation&&!Thread.currentThread().isInterrupted());
                result="Preferences reset. Start Toolkit service when you're ready.";}
            catch(SettingsBackup.Invalid invalid){result=invalid.getMessage();}
            String message=result;main.post(()->{if(!destroyed&&ticket==generation)setBusy(false,message);});
        });
    }
    private void chooseErase(){
        if(busy||destroyed)return;
        if(!SettingsBackup.canRestore(this)){message("Stop Toolkit service before erasing app data.");return;}
        review=ToolkitDialog.builder(this).setTitle("Erase all Toolkit app data?")
                .setMessage("This permanently removes Toolkit's local settings, Shizuku auth key, saved passwords and pairings, widget bindings, calibration and startup setup. Android also revokes Toolkit's runtime permissions. Android battery/background rules and INAIR display settings are outside Toolkit data. Exported backups and screenshots remain. An installed Root boot helper outside the app may remain inert; remove it in Manage root access first if you want it gone. Toolkit stays installed and will close.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Erase app data",(d,w)->applyErase()).create();
        review.show();
    }
    private void applyErase(){
        if(busy||destroyed)return;
        if(!SettingsBackup.canRestore(this)){message("Stop Toolkit service before erasing app data.");return;}
        boolean requested=false;
        try{ActivityManager manager=getSystemService(ActivityManager.class);
            requested=manager!=null&&manager.clearApplicationUserData();}
        catch(RuntimeException unavailable){requested=false;}
        if(!requested)
            message("Android could not erase Toolkit data. Nothing else was changed.");
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        boolean protectedSave=request==SAVE_PROTECTED;
        if (destroyed || (request!=SAVE && request!=OPEN && !protectedSave)) return;
        byte[] encrypted=protectedSave?preparedBackup:null;
        if (protectedSave) preparedBackup=null;
        if (result!=RESULT_OK || data==null || data.getData()==null) {
            setBusy(false,"Cancelled. Settings unchanged.");return;
        }
        Uri uri=data.getData();
        if (!"content".equals(uri.getScheme())) {setBusy(false,"Choose a file from Android’s file picker.");return;}
        if (protectedSave && encrypted==null) {setBusy(false,"Start the protected backup again. No settings were written.");return;}
        if (busy && !protectedSave) return;
        boolean saving=request!=OPEN;
        int ticket=++generation;
        BackupDocumentIo io=new BackupDocumentIo();
        transfer=io;
        setBusy(true,saving?"Saving settings…":"Checking backup…");
        main.postDelayed(timeout,20_000);
        worker.execute(() -> {
            SettingsBackup.Snapshot snapshot=null;
            byte[] locked=null;
            String error=null;
            try {
                if (saving) {
                    byte[] bytes=protectedSave?encrypted:SettingsBackup.encode(SettingsBackup.capture(getApplicationContext()));
                    try {
                        if (!io.isEmptyOrNew(getContentResolver(),uri))
                            throw new SettingsBackup.Invalid("The selected file already contains data. Choose a new filename.");
                        io.write(getContentResolver(),uri,bytes);
                        byte[] readback=null;
                        try {
                            readback=io.read(getContentResolver(),uri);
                            if (!Arrays.equals(bytes,readback)) error="The selected file is incomplete or differs from the backup. Save a new file in another location.";
                        } catch (java.io.IOException unavailable) {
                            error="The file was written, but Toolkit could not verify it. Save a new copy in another location.";
                        } finally {if (readback!=null) Arrays.fill(readback,(byte)0);}
                    }
                    finally { if (!protectedSave) Arrays.fill(bytes,(byte)0); }
                } else {
                    byte[] bytes=io.read(getContentResolver(),uri);
                    if (BackupEnvelope.isProtected(bytes)) locked=bytes;
                    else try { snapshot=SettingsBackup.decode(bytes); } finally { Arrays.fill(bytes,(byte)0); }
                }
            } catch (SettingsBackup.Invalid invalid) {error=invalid.getMessage();}
            catch (Exception failed) {error=saving?"Could not save the backup. Check the selected file before using it.":"Could not read the backup. Nothing was restored.";}
            finally {io.close();}
            SettingsBackup.Snapshot parsed=snapshot;
            String failure=error;
            byte[] protectedFile=locked;
            main.post(() -> {
                if (destroyed || ticket!=generation) return;
                main.removeCallbacks(timeout);
                transfer=null;
                if (failure!=null) {setBusy(false,failure);return;}
                if (saving) {setBusy(false,protectedSave?"Password-protected backup saved.":"Settings backup saved.");return;}
                if (protectedFile!=null) {
                    setBusy(false,"Password required to open this backup.");
                    review=BackupPasswordDialog.show(this,false,password -> unlockProtected(protectedFile,password));
                } else {
                    setBusy(false,"Backup checked. Nothing has been changed.");
                    showReview(parsed,false);
                }
            });
        });
    }
    private void showReview(SettingsBackup.Snapshot snapshot,boolean protectedFile){
        if(destroyed||isFinishing())return;
        if(!SettingsBackup.canRestore(this)){message("Stop Toolkit service before restoring settings.");return;}
        pending=snapshot;
        review=ToolkitDialog.builder(this).setTitle("Restore these settings?").setMessage((protectedFile ? "Password-protected backup verified." : "Unencrypted JSON. Restore only files you trust.")+"\n\n"+reviewText(snapshot))
                .setNegativeButton("Cancel",(d,w)->{pending=null;message("Cancelled. Settings unchanged.");})
                .setPositiveButton("Restore",(d,w)->applyPending()).create();review.setOnCancelListener(d->{pending=null;message("Cancelled. Settings unchanged.");});review.show();
        if(review.getWindow()!=null)review.getWindow().setLayout(Math.max(1,Math.min(PodUi.dp(this,600),getWindow().getDecorView().getWidth()-PodUi.dp(this,32))),android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    static String reviewText(SettingsBackup.Snapshot snapshot){return snapshot.count()+" settings\n\n"+snapshot.summary()+snapshot.warning()+snapshot.fanWarning()+snapshot.shortcutReview()+"\n\nExisting values for these settings will be replaced. Shizuku auth, Android battery/background rules and live INAIR display settings stay untouched. The service will not start.";}
    private void applyPending(){SettingsBackup.Snapshot selected=pending;pending=null;if(selected==null||busy||destroyed)return;
        if(!SettingsBackup.canRestore(this)){message("Stop Toolkit service before restoring settings.");return;}
        int ticket=++generation;setBusy(true,"Restoring settings…");
        worker.execute(()->{String result;try{SettingsBackup.restore(getApplicationContext(),selected,()->!destroyed&&ticket==generation&&!Thread.currentThread().isInterrupted());result="Settings restored. Start Toolkit service when you're ready.";}catch(SettingsBackup.Invalid invalid){result=invalid.getMessage();}
            String message=result;main.post(()->{if(!destroyed&&ticket==generation)setBusy(false,message);});});
    }
    private void setBusy(boolean value,String message){busy=value;if(protectBackup!=null)protectBackup.setEnabled(!value);if(backup!=null)backup.setEnabled(!value);if(restore!=null)restore.setEnabled(!value);if(reset!=null)reset.setEnabled(!value);if(erase!=null)erase.setEnabled(!value);message(message);}
    private void message(String value){if(status!=null){status.setVisibility(View.VISIBLE);status.setText(value);}}
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("protectBackup",protectBackup.isChecked());
    }
    @Override protected void onDestroy(){preparedBackup=null;destroyed=true;generation++;pending=null;main.removeCallbacksAndMessages(null);if(transfer!=null)transfer.close();if(review!=null)review.dismiss();worker.shutdownNow();super.onDestroy();}

    /** Two columns from 720 usable units (bounded by the shared grid maximum); one logical column below. */
    private static final class BackupColumns extends LinearLayout {
        private final View[] cards;
        private final LayoutParams[] positions=new LayoutParams[4];
        private LinearLayout left,right;
        private int columns;
        BackupColumns(android.content.Context c,View backupCard,View resetCard,View contentsCard,View warningCard){
            super(c);
            cards=new View[]{backupCard,resetCard,contentsCard,warningCard};
            for(int i=0;i<positions.length;i++)positions[i]=new LayoutParams(-1,-2);
            setGravity(Gravity.TOP);
        }
        private void stack(boolean split){
            if(split&&left==null){
                left=new LinearLayout(getContext());
                right=new LinearLayout(getContext());
                left.setOrientation(VERTICAL);
                right.setOrientation(VERTICAL);
                left.setLayoutParams(new LayoutParams(0,-2,1));
                right.setLayoutParams(new LayoutParams(0,-2,1));
            }
            int gap=PodUi.dp(getContext(),12);
            for(int i=0;i<cards.length;i++){
                View card=cards[i];
                if(card.getParent() instanceof android.view.ViewGroup parent)parent.removeView(card);
                LinearLayout target=split?(i==1?right:left):this;
                positions[i].topMargin=target.getChildCount()==0?0:gap;
                target.addView(card,positions[i]);
            }
            if(split){
                ((LayoutParams)right.getLayoutParams()).setMarginStart(gap);
                addView(left);
                addView(right);
            }
        }
        @Override protected void onMeasure(int w,int h){
            int width=Math.min(MeasureSpec.getSize(w),PodUi.dp(getContext(),SettingsCardsLayout.MAX_CARD_GRID_WIDTH_DP));
            int next=width>=PodUi.dp(getContext(),720)?2:1;
            if(next!=columns){
                removeAllViews();
                columns=next;
                setOrientation(next==1?VERTICAL:HORIZONTAL);
                stack(next==2);
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),h);
        }
    }

    /** Backup-page buttons only; compact, measured width fallback without stretching text. */
    private static final class BackupActions extends LinearLayout {
        private Boolean lastStacked;
        BackupActions(android.content.Context c,Button backup,Button restore){super(c);addView(backup);addView(restore);}
        @Override protected void onMeasure(int width,int height){
            // Side by side in portrait too; stacked only when narrower than 360 units.
            boolean stacked=MeasureSpec.getSize(width)<PodUi.dp(getContext(),360);setOrientation(stacked?VERTICAL:HORIZONTAL);
            if(lastStacked==null||lastStacked!=stacked)for(int i=0;i<2;i++){
                LayoutParams p=(LayoutParams)getChildAt(i).getLayoutParams();
                p.width=stacked?-1:0;
                p.height=PodUi.dp(getContext(),48);
                p.weight=stacked?0:1;
                if(i==1){
                    p.topMargin=stacked?PodUi.dp(getContext(),8):0;
                    p.setMarginStart(stacked?0:PodUi.dp(getContext(),8));
                }
                getChildAt(i).setLayoutParams(p);
            }
            lastStacked=stacked;
            super.onMeasure(width,height);
        }
    }
}
