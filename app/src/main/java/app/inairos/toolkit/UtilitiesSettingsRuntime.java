package app.inairos.toolkit;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Locale;

/** Page-owned live session. Sensors share the Pod model; microphone stays in the foreground app. */
final class UtilitiesSettingsRuntime {
    interface Meter {boolean start();void stop();void resetRange();boolean isRunning();String profile();
        /** A / C / Z weighting for the live reading. */
        default void setWeighting(int weighting){}
        /** Slow / Fast time weighting for the live reading. */
        default void setResponse(int response){}
        /** The high-pitch correction Auto or Off for the live reading. */
        default void setTrebleBoost(boolean on){}}
    interface MeterFactory {Meter create(Context c,SoundMeter.Listener listener,java.util.function.BooleanSupplier visible);}
    interface Sensors {boolean begin(Object owner,int mode);void end(Object owner);PodWidgetDeckActivity.DeckState state(Object owner);boolean action(Object owner,int action);boolean reset(Object owner);}
    private static final Sensors POD_SENSORS=new Sensors(){
        public boolean begin(Object o,int m){return ControlOverlayService.beginUtilitiesPreview(o,m);}public void end(Object o){ControlOverlayService.endUtilitiesPreview(o);}
        public PodWidgetDeckActivity.DeckState state(Object o){return ControlOverlayService.utilitiesPreviewState(o);}public boolean action(Object o,int a){return ControlOverlayService.utilitiesPreviewAction(o,a);}public boolean reset(Object o){return ControlOverlayService.resetUtilitiesMagnet(o);}
    };
    private static final MeterFactory BUILT_IN_MIC=(c,l,v)->{SoundMeter m=SoundMeter.forForegroundPreview(c,l,v);return new Meter(){public boolean start(){return m.start();}public void stop(){m.stop();}public void resetRange(){m.resetRange();}public boolean isRunning(){return m.isRunning();}public String profile(){return m.verifiedCalibrationProfile();}public void setWeighting(int w){m.setWeighting(w);}public void setResponse(int r){m.setResponse(r);}public void setTrebleBoost(boolean b){m.setTrebleBoost(b);}};};
    private final Context context;private final Runnable changed;private final Handler main=new Handler(Looper.getMainLooper());
    private final Sensors sensors;private final MeterFactory meters;
    private final Object owner=new Object();private boolean active,guide,serviceReady,soundRequested;
    private java.util.concurrent.atomic.AtomicBoolean microphoneGate=new java.util.concurrent.atomic.AtomicBoolean();
    private int selected,generation,soundStatus=SoundMeter.STATUS_IDLE,soundReason,soundInput=SoundInputChoice.UNKNOWN;
    private Meter sound;private float db=Float.NaN,min=Float.NaN,max=Float.NaN;private long readingAt;
    UtilitiesSettingsRuntime(Context context,int selected,Runnable changed){this(context,selected,changed,POD_SENSORS,BUILT_IN_MIC);}
    UtilitiesSettingsRuntime(Context context,int selected,Runnable changed,Sensors sensors,MeterFactory meters){this.context=context;this.selected=Math.max(0,Math.min(3,selected));this.changed=changed;this.sensors=sensors;this.meters=meters;}
    int selected(){return selected;}
    void resume(){active=true;acquireSensors();}
    void pause(){active=false;try{stopSound();}finally{try{sensors.end(owner);}finally{serviceReady=false;}}}
    void select(int index){
        if(index<0||index>3||index==selected)return;
        stopSound();sensors.end(owner);selected=index;guide=false;serviceReady=false;acquireSensors();changed.run();
    }
    private void acquireSensors(){if(active&&selected!=1)serviceReady=sensors.begin(owner,selected==0?2:selected==2?(guide?9:1):4);}
    void relativeZero(){if(active&&selected==0)sensors.action(owner,PodWidgetDeckWindowView.ACTION_SENSOR_CALIBRATE);changed.run();}
    void compassGuide(){if(!active||selected!=2)return;guide=!guide;acquireSensors();changed.run();}
    void magneticBaseline(){if(active&&selected==3)sensors.action(owner,PodWidgetDeckWindowView.ACTION_MAGNET_BASELINE);changed.run();}
    void magneticReset(){if(active&&selected==3)sensors.reset(owner);changed.run();}
    // Compass north reference (the Pod's dropdown changes the same setting).
    private boolean locating;
    boolean trueNorth(){return CompassNorthSettings.trueNorth(context);}
    void toggleNorth(){CompassNorthSettings.setTrueNorth(context,!trueNorth());changed.run();}
    void setLocating(boolean value){if(locating!=value){locating=value;changed.run();}}
    boolean locating(){return locating;}
    boolean saveOffset(float degrees,int source){boolean saved=CompassNorthSettings.saveDeclination(context,degrees,source);changed.run();return saved;}
    boolean microphonePermission(){return context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}
    void toggleSound(){if(!active||selected!=1)return;if(soundRequested)stopSound();else startSound();changed.run();}
    private void startSound(){
        if(!active||selected!=1||!microphonePermission())return;
        stopSound();soundRequested=true;final java.util.concurrent.atomic.AtomicBoolean gate=new java.util.concurrent.atomic.AtomicBoolean(true);microphoneGate=gate;final java.util.concurrent.atomic.AtomicInteger failure=new java.util.concurrent.atomic.AtomicInteger();soundReason=0;soundStatus=SoundMeter.STATUS_VALIDATING;final int ticket=++generation;
        try{sound=meters.create(context,new SoundMeter.Listener(){
            private void post(Runnable update){main.post(()->{if(ticket!=generation||!active||selected!=1||!soundRequested)return;update.run();changed.run();});}
            public void onLevel(float value,float minimum,float maximum){post(()->{db=value;min=minimum;max=maximum;readingAt=SystemClock.elapsedRealtime();});}
            public void onStatus(int value){post(()->{soundStatus=value;if(value!=SoundMeter.STATUS_READY&&value!=SoundMeter.STATUS_OVERLOAD)db=Float.NaN;});} // Over range keeps the reading
            public void onInput(int input,int sampleRate){post(()->soundInput=input);}
            public void onUnavailable(int reason){failure.set(reason);post(()->{soundReason=reason;soundStatus=SoundMeter.STATUS_IDLE;db=Float.NaN;gate.set(false);soundRequested=false;Meter old=sound;sound=null;closeMeter(old);});}
        },gate::get);
        if(!sound.start()){gate.set(false);soundRequested=false;soundStatus=SoundMeter.STATUS_IDLE;db=Float.NaN;soundReason=failure.get()==0?SoundMeter.UNAVAILABLE_CAPTURE:failure.get();Meter failed=sound;sound=null;closeMeter(failed);}
        }catch(RuntimeException unavailable){gate.set(false);soundRequested=false;soundStatus=SoundMeter.STATUS_IDLE;soundReason=SoundMeter.UNAVAILABLE_CAPTURE;Meter failed=sound;sound=null;closeMeter(failed);}
    }
    private static void closeMeter(Meter meter){if(meter!=null)try{meter.stop();}catch(RuntimeException ignored){/* The closed capture gate still rejects more reads. */}}
    private void stopSound(){microphoneGate.set(false);soundRequested=false;++generation;Meter old=sound;sound=null;closeMeter(old);db=min=max=Float.NaN;readingAt=0;soundStatus=SoundMeter.STATUS_IDLE;soundReason=0;soundInput=SoundInputChoice.UNKNOWN;}
    /** A -> C -> Z weighting; the live reading switches in place and its min/max start over. */
    void changeSoundWeighting(){
        if(!active||selected!=1)return;
        int next=SoundWeighting.next(AppPreferences.getSoundMeterWeighting(context));
        AppPreferences.setSoundMeterWeighting(context,next);
        if(sound!=null)sound.setWeighting(next);
        min=max=Float.NaN;
        changed.run();
    }
    /** Slow <-> Fast time weighting (the Pod's Meter Settings page changes the same setting). */
    void changeSoundResponse(){
        if(!active||selected!=1)return;
        int next=SoundResponse.next(AppPreferences.getSoundMeterResponse(context));
        AppPreferences.setSoundMeterResponse(context,next);
        if(sound!=null)sound.setResponse(next);
        min=max=Float.NaN;
        changed.run();
    }
    /** High-pitch correction Auto <-> Off (saved for the Pod widget too); the live reading starts its average over. */
    void changeSoundTrebleBoost(){
        if(!active||selected!=1)return;
        boolean next=!AppPreferences.isSoundMeterTrebleBoost(context);
        AppPreferences.setSoundMeterTrebleBoost(context,next);
        if(sound!=null)sound.setTrebleBoost(next);
        db=min=max=Float.NaN;
        changed.run();
    }
    private int shownSoundInput(){return soundInput!=SoundInputChoice.UNKNOWN?soundInput:SoundInputChoice.RAW;}
    boolean canCalibrateSound(){return !verifiedSoundProfile().isEmpty();}
    String verifiedSoundProfile(){
        if(!active||selected!=1||!soundRequested||sound==null||!sound.isRunning()||soundStatus!=SoundMeter.STATUS_READY||!Float.isFinite(db)||SystemClock.elapsedRealtime()-readingAt>750)return "";
        String profile=sound.profile();return profile!=null&&!profile.isEmpty()&&profile.equals(AppPreferences.getSoundMeterCalibrationProfile(context))?profile:"";
    }
    void soundCalibrationSaved(){if(active&&selected==1&&soundRequested){stopSound();startSound();}changed.run();}
    void soundReset(){if(active&&selected==1&&sound!=null){sound.resetRange();min=max=Float.NaN;}changed.run();}
    PodWidgetDeckActivity.DeckState frame(){
        if(soundRequested&&!microphonePermission())stopSound();
        acquireSensors();
        if(selected!=1)return serviceReady?sensors.state(owner):emptyFrame(selected==0?2:selected==2?(guide?9:1):4);
        return new PodWidgetDeckActivity.DeckState(0,0,false,1,3,Float.NaN,Float.NaN,Float.NaN,-1,false,false,0,false,
                db,min,max,soundReason,microphonePermission(),!soundRequested,Float.NaN,Float.NaN,Float.NaN,Float.NaN,-1,Float.NaN,Float.NaN,Float.NaN).withSoundStatus(soundStatus).withSoundInput(shownSoundInput()).withSoundWeighting(AppPreferences.getSoundMeterWeighting(context));
    }
    private static PodWidgetDeckActivity.DeckState emptyFrame(int mode){return new PodWidgetDeckActivity.DeckState(0,0,false,1,mode,
            Float.NaN,Float.NaN,Float.NaN,-1,false,false,0,false,Float.NaN,Float.NaN,Float.NaN,0,false,false,
            Float.NaN,Float.NaN,Float.NaN,Float.NaN,-1,Float.NaN,Float.NaN,Float.NaN);}
    UtilitiesSettingsState state(PodWidgetDeckActivity.DeckState s){
        boolean live;String status,detail,reading,quality="";
        if(selected==1){
            live=soundRequested&&(soundStatus==SoundMeter.STATUS_READY||soundStatus==SoundMeter.STATUS_OVERLOAD)&&Float.isFinite(db)&&SystemClock.elapsedRealtime()-readingAt<=750;
            status=live?"Live estimate":soundRequested?"Checking microphone":soundReason!=0?"Microphone unavailable":"Microphone off";
            reading=live?String.format(Locale.US,"%.1f ",db)+SoundWeighting.unit(AppPreferences.getSoundMeterWeighting(context)):"No live reading";
            detail=!microphonePermission()?"Allow microphone access, then start a live reading.":soundReason==SoundMeter.UNAVAILABLE_BUILT_IN_MIC?"The Pod built-in microphone is unavailable.":soundReason==SoundMeter.UNAVAILABLE_WRONG_ROUTE?"The audio input changed. Try again with the built-in microphone.":soundReason!=0?"The built-in microphone did not provide a valid reading. You can try again.":"Uses the Pod's built-in microphone while this page is active.";
            if(soundStatus==SoundMeter.STATUS_NO_SIGNAL)status="No microphone signal";
            else if(soundStatus==SoundMeter.STATUS_OVERLOAD)status="Over range · may read low"; // Reading continues
            quality=canCalibrateSound()?AppPreferences.getSoundMeterCalibrationProfileLabel(context):"Calibration needs a verified live input";
        }else{
            live=selected==0?Float.isFinite(s.pitch)&&Float.isFinite(s.roll):selected==2?Float.isFinite(s.heading):Float.isFinite(s.magneticStrength);
            status=!serviceReady?"Live preview unavailable":selected==0?s.levelStatus:selected==2?s.compass.status():s.magneticStatus;
            detail=!serviceReady?"Check the Toolkit service on the main page, or close another Utilities page.":"Move the Pod to update the live preview.";
            reading=selected==0?(s.levelRelative?"Relative zero":"Absolute reference"):selected==2?(live?String.format(Locale.US,"%.0f degrees",s.heading)+(s.trueNorth&&CompassNorth.validDeclination(s.declination)?" (true north)":" (magnetic north)"):"No live heading"):(live?String.format(Locale.US,"%.1f µT",s.magneticStrength):"No live field reading");
            quality=selected==0?(s.levelCalibrating?"Keep Pod still while measuring zero":s.levelStability>=100?"Stable":"Keep Pod still")
                    :selected==2?(guide?s.compassGuide.title():"Sensor accuracy: "+CompassReadings.accuracyName(s.compass.accuracy())):"Sensor accuracy: "+CompassReadings.accuracyName(s.magneticAccuracy);
        }
        return new UtilitiesSettingsState(selected,status,detail,reading,quality,serviceReady,live,soundRequested,microphonePermission(),canCalibrateSound(),s.levelRelative,s.levelCalibrating,Float.isFinite(s.magneticBaseline),guide,
                selected==1?SoundWeighting.unit(AppPreferences.getSoundMeterWeighting(context)):"",
                selected==2&&trueNorth(),selected==2?CompassNorthSettings.offsetSummary(context):"",selected==2&&locating,
                selected==1?SoundResponse.label(AppPreferences.getSoundMeterResponse(context)):"",
                selected==3?MagnetLayout.alertValue(AppPreferences.getMagnetAlert(context)):"",
                selected==3?SoundResponse.label(AppPreferences.getMagnetResponse(context)):"",
                selected==1?(AppPreferences.isSoundMeterTrebleBoost(context)?"Auto":"Off"):"");
    }
    /** Magnetometer alert (µT, 0 = off) and response; the same settings as the Pod's Magnetometer Settings. */
    void setMagnetAlert(int alert){
        AppPreferences.setMagnetAlert(context,alert);
        ControlOverlayService.magnetSettingsChanged();
        changed.run();
    }
    void changeMagnetResponse(){
        AppPreferences.setMagnetResponse(context,SoundResponse.next(AppPreferences.getMagnetResponse(context)));
        ControlOverlayService.magnetSettingsChanged();
        changed.run();
    }
}
