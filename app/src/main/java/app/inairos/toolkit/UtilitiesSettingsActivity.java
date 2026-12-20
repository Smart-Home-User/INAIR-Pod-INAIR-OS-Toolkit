package app.inairos.toolkit;
import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class UtilitiesSettingsActivity extends ToolkitActivity {
    private final Handler main=new Handler(Looper.getMainLooper());private boolean resumed;
    private boolean microphoneGrantBusy;private int microphoneGrantEpoch;
    private UtilitiesSettingsRuntime runtime;private UtilitiesSettingsView content;private UtilitiesLivePreview preview;private AlertDialog calibration;
    private CancellationSignal locationRequest; // One location search for the true-north offset
    // Android answers a permission request before onResume; the answer waits here until the screen resumes.
    private boolean locationResultPending, askedPrecise;
    private final Runnable tick=new Runnable(){public void run(){if(!resumed)return;refresh();main.postDelayed(this,160);}};
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);getWindow().setStatusBarColor(PodUi.BG);getWindow().setNavigationBarColor(PodUi.BG);
        Intent opened=getIntent();
        runtime=new UtilitiesSettingsRuntime(this,state!=null?state.getInt("utility_selection",0)
                :UtilitiesSettingsView.toolForSearch(opened==null?null:opened.getStringExtra(SettingsSearch.EXTRA_FIND)),()->{if(resumed)refresh();});
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackground(PodUi.pageBackground(this));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);Button back=PodUi.backButton(this);back.setOnClickListener(v->onBackPressed());header.addView(back,PodUi.backLayout(this));
        TextView title=PodUi.text(this,"Utilities",20,PodUi.TEXT);header.addView(title);root.addView(PodUi.pageHeader(this,header,back,title,"Live readings and setup for Pod utilities"));PodUi.addFixedSectionGap(root);
        preview=new UtilitiesLivePreview(this);
        content=new UtilitiesSettingsView(this,preview,new UtilitiesSettingsView.Actions(){
            public void select(int selected){runtime.select(selected);}
            public void relativeZero(){runtime.relativeZero();}
            public void soundToggle(){if(!runtime.microphonePermission())allowMicrophone();else runtime.toggleSound();}
            public void soundCalibration(){if(!runtime.canCalibrateSound())return;if(calibration!=null&&calibration.isShowing())return;String profile=runtime.verifiedSoundProfile();if(profile.isEmpty())return;calibration=SoundMeterSettings.showForLiveInput(UtilitiesSettingsActivity.this,profile,()->runtime.canCalibrateSound()&&profile.equals(runtime.verifiedSoundProfile()),runtime::soundCalibrationSaved);}
            public void soundReset(){runtime.soundReset();}
            public void compassGuide(){runtime.compassGuide();}
            public void magneticBaseline(){runtime.magneticBaseline();}
            public void magneticReset(){runtime.magneticReset();}
            public void openMain(){startActivity(new Intent(UtilitiesSettingsActivity.this,MainActivity.class));}
            public void soundWeighting(){runtime.changeSoundWeighting();}
            public void soundResponse(){runtime.changeSoundResponse();}
            public void soundTrebleBoost(){runtime.changeSoundTrebleBoost();}
            public void northToggle(){
                runtime.toggleNorth();
                // A location Android already has gives the offset at once; asking for a new fix stays a tap.
                if(runtime.trueNorth()&&!Float.isFinite(CompassNorthSettings.declination(UtilitiesSettingsActivity.this))){
                    float known=CompassNorthSettings.fromLastKnown(UtilitiesSettingsActivity.this);
                    if(Float.isFinite(known))runtime.saveOffset(known,CompassNorthSettings.SOURCE_LOCATION);
                }
            }
            public void offsetFromLocation(){getOffsetFromLocation();}
            public void offsetManual(){enterOffset();}
            public void magnetAlert(){chooseMagnetAlert();}
            public void magnetResponse(){runtime.changeMagnetResponse();}
        });root.addView(content,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);PodUi.immersive(root);
    }
    /** The Magnetometer's alert threshold (the Pod's Magnetometer Settings change the same setting). */
    static final int[] MAGNET_ALERT_CHOICES={MagnetLayout.ALERT_OFF,5,10,15,20,30,40,50,75,100};
    private void chooseMagnetAlert(){
        if(!resumed)return;
        int current=AppPreferences.getMagnetAlert(this);
        String[] labels=new String[MAGNET_ALERT_CHOICES.length];int checked=-1;
        for(int i=0;i<labels.length;i++){
            labels[i]=MagnetLayout.alertValue(MAGNET_ALERT_CHOICES[i])+(MAGNET_ALERT_CHOICES[i]==MagnetLayout.ALERT_DEFAULT?" (default)":"");
            if(MAGNET_ALERT_CHOICES[i]==current)checked=i;
        }
        ToolkitDialog.builder(this).setTitle("Vibrate when the field changes by")
                .setSingleChoiceItems(labels,checked,(d,which)->{runtime.setMagnetAlert(MAGNET_ALERT_CHOICES[which]);d.dismiss();})
                .setNegativeButton("Cancel",null).show();
    }
    private void allowMicrophone(){
        if(!resumed||microphoneGrantBusy)return;
        PrivilegeBridge bridge=PrivilegeBridge.get(this);
        if(!bridge.isConnected()){requestMicrophoneFromAndroid();return;}
        microphoneGrantBusy=true;int ticket=++microphoneGrantEpoch;
        Runnable timeout=()->{
            if(ticket!=microphoneGrantEpoch||!microphoneGrantBusy)return;
            microphoneGrantBusy=false;microphoneGrantEpoch++;
            if(resumed&&!isFinishing()&&!isDestroyed())showMicrophoneFallback();
        };
        main.postDelayed(timeout,15_000L);
        bridge.setToolkitRuntimePermission(Manifest.permission.RECORD_AUDIO,true,accepted->{
            if(ticket!=microphoneGrantEpoch)return;
            main.removeCallbacks(timeout);microphoneGrantBusy=false;
            if(!resumed||isFinishing()||isDestroyed())return;
            // A helper response is not permission or capture readiness; observe the app's permission.
            if(runtime.microphonePermission())refresh();else showMicrophoneFallback();
        });
    }
    private void showMicrophoneFallback(){
        ToolkitDialog.builder(this).setTitle("Microphone permission")
                .setMessage("Microphone access was not confirmed. You can use Android's permission prompt instead. Sound recording starts only when you tap Start.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Android permission",(dialog,which)->requestMicrophoneFromAndroid()).show();
    }
    private void requestMicrophoneFromAndroid(){
        if(resumed&&!isFinishing()&&!isDestroyed()&&!runtime.microphonePermission())
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},592);
    }
    /** One location search; only the computed declination is kept. Tapping again stops a search. */
    private void getOffsetFromLocation(){
        if(!resumed)return;
        if(runtime.locating()){stopLocating();return;}
        // Approximate is accurate enough for the offset; precise only lets GPS run at full power. Android lets the
        // user pick either in the same dialog, and asks again (once per visit) to upgrade approximate to precise.
        if(!CompassNorthSettings.locationPermitted(this)||(!CompassNorthSettings.precisePermitted(this)&&!askedPrecise)){
            askedPrecise=true;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},593);
            return;
        }
        beginLocationSearch();
    }
    private void beginLocationSearch(){
        if(!resumed||isFinishing()||isDestroyed()||runtime.locating())return;
        if(!CompassNorthSettings.locationPermitted(this)){showLocationNotAllowed();return;}
        float known=CompassNorthSettings.fromLastKnown(this);
        if(Float.isFinite(known)){runtime.saveOffset(known,CompassNorthSettings.SOURCE_LOCATION);return;}
        runtime.setLocating(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); // the search can take minutes
        locationRequest=CompassNorthSettings.requestCurrent(this,value->{
            locationRequest=null;locatingDone();
            if(!resumed||isFinishing()||isDestroyed())return;
            if(Float.isFinite(value))runtime.saveOffset(value,CompassNorthSettings.SOURCE_LOCATION);else showNoLocation();
        });
    }
    private void stopLocating(){
        if(locationRequest!=null){locationRequest.cancel();locationRequest=null;}
        locatingDone();
    }
    private void locatingDone(){
        if(runtime!=null)runtime.setLocating(false);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private void showNoLocation(){
        boolean wifi=CompassNorthSettings.wifiLocationOn(this),precise=CompassNorthSettings.precisePermitted(this);
        StringBuilder message=new StringBuilder("The Pod could not find where it is within 3 minutes.");
        if(!wifi)message.append("\n\nWi-Fi location is off. It is the quickest way indoors: tap Wi-Fi location below, turn on Google Location Accuracy, then try again.");
        if(!precise){
            askedPrecise=false; // the next try offers precise location again
            message.append("\n\nToolkit has approximate location only, so Android runs GPS in low-power mode. Allow precise location when you try again for a better GPS search.");
        }
        message.append("\n\nFor GPS, take the Pod outdoors with a clear view of the sky. You can also enter the offset yourself.");
        AlertDialog.Builder builder=ToolkitDialog.builder(this).setTitle("No location yet").setMessage(message.toString())
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Enter manually",(dialog,which)->enterOffset());
        if(!wifi)builder.setNeutralButton("Wi-Fi location",(dialog,which)->openLocationSettings());
        builder.show();
    }
    /** Google's Location Accuracy screen (the Wi-Fi location switch) when present, else Android's Location
     *  settings. The user flips the switch; Toolkit never changes it. */
    private void openLocationSettings(){
        Intent accuracy=new Intent("com.google.android.gms.location.settings.LOCATION_ACCURACY").setPackage("com.google.android.gms");
        try{startActivity(accuracy);return;}catch(android.content.ActivityNotFoundException|SecurityException unavailable){/* fall back */}
        try{startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS));}
        catch(android.content.ActivityNotFoundException|SecurityException unavailable){
            ToolkitDialog.builder(this).setTitle("Location settings")
                    .setMessage("Android's Location settings could not be opened here. Open Settings > Location on the Pod.")
                    .setPositiveButton("OK",null).show();
        }
    }
    private void showLocationNotAllowed(){
        ToolkitDialog.builder(this).setTitle("Location not allowed")
                .setMessage("Toolkit needs your location once to work out the offset. Approximate is accurate enough; precise only helps GPS find it. You can enter the offset yourself instead.")
                .setNegativeButton("Cancel",null)
                .setPositiveButton("Enter manually",(dialog,which)->enterOffset()).show();
    }
    private void enterOffset(){
        if(!resumed||isFinishing()||isDestroyed())return;
        EditText input=new EditText(this);input.setSingleLine(true);input.setTag("utility-compass-offset-input");
        input.setHint("For example 12.3 E or 4.0 W");input.setTextColor(PodUi.TEXT);input.setHintTextColor(PodUi.SECONDARY);
        float current=CompassNorthSettings.declination(this);
        if(Float.isFinite(current))input.setText(CompassNorth.offsetLabel(current));
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        int side=PodUi.dp(this,20);box.setPadding(side,PodUi.dp(this,4),side,0);
        box.addView(PodUi.text(this,"Your area's magnetic declination; look it up for your city. East is positive, west negative.",13,PodUi.SECONDARY));
        box.addView(input);
        AlertDialog dialog=ToolkitDialog.builder(this).setTitle("Magnetic offset").setView(box)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            float value=CompassNorth.parseOffset(input.getText().toString());
            if(!Float.isFinite(value)){input.setError("Enter 0 to 90, with E or W");return;}
            runtime.saveOffset(value,CompassNorthSettings.SOURCE_MANUAL);dialog.dismiss();
        });
    }
    private void refresh(){if(content==null||runtime==null||!resumed)return;PodWidgetDeckActivity.DeckState state=runtime.frame();preview.show(state);content.setState(runtime.state(state));}
    @Override protected boolean closeNavigationMenus(){return content!=null&&content.closeMenus();}
    @Override protected void onResume(){super.onResume();resumed=true;runtime.resume();main.post(tick);
        if(locationResultPending){locationResultPending=false;beginLocationSearch();}}
    @Override protected void onPause(){resumed=false;microphoneGrantEpoch++;microphoneGrantBusy=false;
        if(locationRequest!=null)stopLocating();
        main.removeCallbacks(tick);try{if(calibration!=null)calibration.dismiss();}finally{calibration=null;try{if(runtime!=null)runtime.pause();}finally{if(content!=null)content.closeMenus();super.onPause();}}}
    @Override protected void onStop(){if(runtime!=null)runtime.pause();super.onStop();}
    @Override protected void finishToolkitNavigation(){if(runtime!=null)runtime.pause();super.finishToolkitNavigation();}
    @Override protected void onSaveInstanceState(Bundle state){state.putInt("utility_selection",runtime.selected());super.onSaveInstanceState(state);}
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){super.onRequestPermissionsResult(request,permissions,grants);if(request==592&&resumed)refresh();
        if(request==593){locationResultPending=false;if(resumed)beginLocationSearch();else locationResultPending=true;}}
    @Override protected void onDestroy(){main.removeCallbacks(tick);if(runtime!=null)runtime.pause();if(calibration!=null)calibration.dismiss();if(preview!=null)preview.release();super.onDestroy();}
}
