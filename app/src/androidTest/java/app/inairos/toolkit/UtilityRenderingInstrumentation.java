package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Real, isolated 416px utility rendering: no activities, sensors, microphone or input. */
public final class UtilityRenderingInstrumentation extends Instrumentation {
    private static final int SIZE=416, PAD=24, SENTINEL=Color.MAGENTA;
    private static final float NAN=Float.NaN;

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    @Override public void onStart() {
        Bundle result=new Bundle();
        if(!"1".equals(systemProperty("ro.kernel.qemu"))){result.putString("result","FAIL: isolated emulator required");finish(0,result);return;}
        List<String> failures=new ArrayList<>();
        StringBuilder report=new StringBuilder();
        File directory=new File(getTargetContext().getExternalFilesDir(null),"utility-rendering-tests");
        runOnMainSync(() -> {
            Locale previous=Locale.getDefault();
            try {
                Locale.setDefault(Locale.US);
                check(directory.isDirectory()||directory.mkdirs(),"Cannot create test image directory");
                compassPipelineTests();
                for(Fixture fixture:fixtures()) {
                    try { render(fixture,directory,report); }
                    catch(Throwable failure) {
                        failures.add(fixture.name+": "+failure);
                        report.append("FAIL ").append(fixture.name).append(": ").append(failure).append('\n');
                    }
                }
                compassBitmapAndScalingTests(directory);
                compassStandingRenderTests(directory);
                compassCalibrateRenderTests(directory);
                guideAndLauncherBitmapAndScalingTests(directory);
                meterBitmapAndScalingTests(directory);
                try(FileOutputStream output=new FileOutputStream(new File(directory,"bounds-report.txt"))) {
                    output.write(report.toString().getBytes(StandardCharsets.UTF_8));
                }
            } catch(Throwable failure) { failures.add(failure.toString()); }
            finally { Locale.setDefault(previous); }
        });
        result.putString("images",directory.getAbsolutePath());
        result.putString("result",failures.isEmpty()
                ? "PASS: "+fixtures().size()+" actual utility frames; finite labels, circle/text bounds, no overlaps or rendering exceptions"
                : "FAIL: "+String.join("; ",failures));
        finish(failures.isEmpty()?-1:0,result);
    }

    private void render(Fixture fixture,File directory,StringBuilder report) throws Exception {
        Context renderContext=fixture.noSensors?new ContextWrapper(getTargetContext()){
            @Override public Object getSystemService(String name){return Context.SENSOR_SERVICE.equals(name)?null:super.getSystemService(name);}
        }:getTargetContext();
        PodWidgetDeckActivity.PodDeckView view=new PodWidgetDeckActivity.PodDeckView(
                renderContext,new PodWidgetDeckActivity.PodDeckView.Host() {
            @Override public void onExit() { throw new AssertionError("Unexpected exit"); }
            @Override public void onMediaAction(String token,int action) { throw new AssertionError("Unexpected media action"); }
            @Override public void onVolume(int direction) { throw new AssertionError("Unexpected volume action"); }
            @Override public String privilegeStatus() { return "Isolated rendering test"; }
            @Override public String controllerStatus() { return "Stopped"; }
            @Override public PodWifiStatus.Snapshot wifiStatus() { return new PodWifiStatus.Snapshot(PodWifiStatus.DISCONNECTED,-1); }
            @Override public int volumePercent() { return 50; }
        });
        view.setBattery(80);
        view.setDeckState(fixture.state());
        view.setPage(3);
        int spec=View.MeasureSpec.makeMeasureSpec(SIZE,View.MeasureSpec.EXACTLY);
        view.measure(spec,spec); view.layout(0,0,SIZE,SIZE);
        check(view.getMeasuredWidth()==SIZE&&view.getMeasuredHeight()==SIZE,"Wrong view bounds");
        Bitmap padded=Bitmap.createBitmap(SIZE+2*PAD,SIZE+2*PAD,Bitmap.Config.ARGB_8888);
        try {
            padded.eraseColor(SENTINEL);
            TextCanvas canvas=new TextCanvas(padded);
            canvas.translate(PAD,PAD);
            view.draw(canvas);
            // Save before checking, so a failed layout still has a reviewable image.
            Bitmap image=Bitmap.createBitmap(padded,PAD,PAD,SIZE,SIZE);
            try(FileOutputStream output=new FileOutputStream(new File(directory,fixture.name+".png"))) {
                check(image.compress(Bitmap.CompressFormat.PNG,100,output),"PNG compression failed");
            } finally { image.recycle(); }
            report.append(fixture.name).append('\n');
            for(Label label:canvas.labels)report.append("  ").append(label.text).append(" ")
                    .append(label.bounds).append('\n');
            check(canvas.labels.size()>=4,"Utility frame did not draw labels");
            for(String expected:fixture.expected)check(canvas.has(expected),"Missing text: "+expected);
            for(String absent:fixture.absent)check(!canvas.has(absent),"Unexpected text: "+absent);
            check(canvas.problems.isEmpty(),String.join("; ",canvas.problems));
            checkTextOverlap(canvas.labels);
            if(fixture.mode==3&&fixture.soundInput!=SoundInputChoice.UNKNOWN) {
                // Rate-named input labels stay readable inside their half-width button.
                // The right button shows the weighting (one measurement input now).
                Label input=canvas.label("WEIGHTING: A");
                check(input!=null,"Sound weighting button shows WEIGHTING: A");
                check(input.size>=12f,"Input label keeps a readable size: "+input.text+" at "+input.size);
                check(input.bounds.left>=PodWidgetDeckActivity.PodDeckView.SOUND_INPUT_LEFT+6f
                        &&input.bounds.right<=PodWidgetDeckActivity.PodDeckView.SOUND_INPUT_RIGHT-6f,
                        "Input label stays inside its button: "+input.text+" "+input.bounds);
            }
            if(fixture.mode==0) {
                Label awake=canvas.label(UtilitiesAwakeControl.LABEL);
                check(awake!=null&&awake.size==13f&&awake.bounds.top>=323f&&awake.bounds.bottom<364f,
                        "Utilities checkbox caption fits between tools and navigation");
                check(Math.abs(awake.bounds.centerY()-UtilitiesAwakeControl.CENTER_Y)<=1f,
                        "Utilities checkbox and text ink are centred together");
                check(!canvas.centerHub,"Launcher no longer draws a centre hub");
                check(!canvas.has("Accuracy is not") && !canvas.has("guaranteed.")
                        && !canvas.has("Sensor readings"), "Launcher has one direct Accuracy link");
                Label info = canvas.label("Accuracy");
                check(info != null && info.color == PodUi.CYAN && info.size == 16f, "Cyan accuracy link");
                check(info.bounds.left >= 144f && info.bounds.right + 24f <= 272f
                        && info.bounds.top >= 215f && info.bounds.bottom <= 265f,
                        "Accuracy and circled i fit the centre touch target");
                for (int tool : UtilityToolArc.ORDER) {
                    float nearX = Math.max(info.bounds.left, Math.min(info.bounds.right + 24f, UtilityToolArc.x(tool)));
                    float nearY = Math.max(info.bounds.top, Math.min(info.bounds.bottom, UtilityToolArc.y(tool)));
                    check(Math.hypot(nearX - UtilityToolArc.x(tool), nearY - UtilityToolArc.y(tool)) >= 46f,
                            "Accuracy link clears all tool icons");
                }
            } else check(canvas.backChevron,"Utility detail uses a safely inset left chevron");
            if(fixture.mode==1) {
                Label strength=canvas.label("Strength"),strengthReading=canvas.label(fixture.state().compass.strengthValue());
                check(strength!=null&&strengthReading!=null,"Compass strength does not borrow the magnetometer page");
                for(Label label:new Label[]{strength,strengthReading}) {
                    check(label.color==PodUi.SECONDARY&&label.align==Paint.Align.CENTER,"Strength readout stays muted and centred");
                    check(label.bounds.left>=CompassDial.CENTER_X+CompassDial.RADIUS+8f&&label.bounds.right<=390f,
                            "Strength stays outside the dial and clear of the Pod edge");
                }
                check(strength.bounds.centerY()<CompassDial.CENTER_Y&&strengthReading.bounds.centerY()>CompassDial.CENTER_Y
                        &&strengthReading.bounds.top-strength.bounds.bottom>=7f,"Strength label/value balance around dial midpoint with breathing room");
                String bearing="…";
                if(Float.isFinite(fixture.heading)) {
                    int degrees=Math.round(fixture.heading)%360;
                    bearing=degrees+"° "+new String[]{"N","NE","E","SE","S","SW","W","NW"}[Math.round(degrees/45f)%8];
                }
                Label readout=canvas.label(bearing);
                check(readout!=null&&readout.size==24f&&readout.align==Paint.Align.CENTER,"Degrees and direction form one prominent line");
                check(readout.bounds.top>=CompassDial.CENTER_Y+CompassDial.RADIUS+8f&&readout.bounds.bottom<=334f,
                        "Bearing is below the dial, not over the needle, and above accuracy/hint/navigation");
                if(Float.isFinite(fixture.heading))for(int direction=0;direction<4;direction++) {
                    String value=new String[]{"N","E","S","W"}[direction];Label cardinal=null;
                    for(Label label:canvas.labels)if(label.text.equals(value)&&label.size==12f&&label.align==Paint.Align.LEFT)cardinal=label;
                    check(cardinal!=null,"Missing rotating cardinal "+value);
                    check(Math.abs(cardinal.bounds.centerX()-CompassDial.x(direction*90f,fixture.heading,CompassDial.LABEL_RADIUS))<.1f
                            &&Math.abs(cardinal.bounds.centerY()-CompassDial.y(direction*90f,fixture.heading,CompassDial.LABEL_RADIUS))<.1f,"Cardinal follows needle while text stays upright");
                }
            }
            if(fixture.mode==2){
                for(Label label:canvas.labels)
                    check(!label.text.contains("-0.0°"),"Rounded-zero angles never show a misleading minus sign");
                for(Label label:canvas.labels)
                    check(!label.text.startsWith("ABS ·")&&!label.text.startsWith("REL ·"),"Level hints use plain language instead of ABS/REL abbreviations");
                if(fixture.state().levelGeometry==LevelReadoutOrientation.SIDE_POSITIVE){
                    check(canvas.has(LevelReadings.VOLUME_SIDE_WARNING)&&canvas.has("Use the opposite side")
                            &&canvas.has("for leveling.")&&canvas.has("Buttons can affect readings."),"Placement warning has clear instruction");
                    Label title=canvas.label(LevelReadings.VOLUME_SIDE_WARNING);
                    check(title.color==PodUi.WARNING&&title.size==15f&&title.align==Paint.Align.CENTER,
                            "Warning title is amber and centered");
                    for(String line:new String[]{LevelReadings.VOLUME_SIDE_WARNING,"Use the opposite side","for leveling.","Buttons can affect readings."}){
                        Label turned=canvas.label(line);
                        check(turned.bounds.height()>turned.bounds.width(),"Warning turns with the Pod on its side: "+line);
                        check(turned.bounds.top>=86f&&turned.bounds.bottom<=340f&&turned.bounds.left>=90f&&turned.bounds.right<=326f,
                                "Turned warning stays clear of the title, footer and screen edge: "+line);
                    }
                    for(String body:new String[]{"Use the opposite side","for leveling."}){
                        Label label=canvas.label(body);check(label.color==PodUi.TEXT&&label.size==14f
                                &&label.align==Paint.Align.CENTER,"Warning instruction uses centered white14-unit text");
                    }
                    check(canvas.label("Buttons can affect readings.").color==PodUi.SECONDARY,
                            "Placement explanation stays muted");
                    check(Float.isNaN(canvas.levelX)&&Float.isNaN(canvas.vialY),"No static or live bubbles on unsupported side");
                    check(!canvas.has("SET RELATIVE ZERO")&&!canvas.has("RESET ZERO")&&!canvas.has("HOLD STILL…")
                            &&!canvas.has("Side tilt")&&!canvas.has("Pod's side is level."),"Unsupported side never offers zero or a valid gauge");
                    for(Label label:canvas.labels)check(!label.text.contains("°")&&label.color!=PodUi.SUCCESS,
                            "No degrees or misleading success-green measurement");
                    SafeBitmapText font=SafeBitmapText.get(getTargetContext());
                    check(font.width(LevelReadings.VOLUME_SIDE_WARNING,15,true)<=310
                            &&font.width("Buttons can affect readings.",12,false)<=250,"Warning also fits bundled helper font");
                }else if(Float.isFinite(fixture.pitch)&&Float.isFinite(fixture.roll)){
                    boolean upright=LevelReadoutOrientation.upright(fixture.state().levelGeometry);
                    boolean reminder=upright&&fixture.reminder&&!fixture.calibrating;
                    check(canvas.has(LevelPlacementReminder.MESSAGE)==reminder,"Placement guidance appears only in requested upright state, never over zero capture");
                    if(reminder){
                        Label guide=canvas.label(LevelPlacementReminder.MESSAGE);
                        check(guide.color==PodUi.TEXT&&guide.size==13f&&guide.align==Paint.Align.CENTER
                                &&guide.bounds.top>=86f&&guide.bounds.bottom<=108f,"Readable inline guidance fits existing status band");
                        check(SafeBitmapText.get(getTargetContext()).width(LevelPlacementReminder.MESSAGE,13,false)<=340,
                                "Inline guidance fits actual helper font on one line");
                    }
                    boolean wholeLevel=LevelReadings.isLevel(fixture.pitch,fixture.roll,fixture.stable,
                            fixture.calibrating,fixture.state().levelGeometry);
                    ArrayList<Label> axes=new ArrayList<>();
                    for(Label label:canvas.labels)if(label.text.matches("[+-]\\d+\\.\\d+°"))axes.add(label);
                    check(axes.size()==(fixture.horizontal?1:2),"Flat shows both values; side shows only its active slope");
                    if(fixture.horizontal){
                        check(canvas.has("Side tilt")&&!canvas.has("X")&&!canvas.has("Y"),"Side tilt replaces inactive face angle and axis labels");
                        check(SafeBitmapText.get(getTargetContext()).width("Side tilt "+axes.get(0).text,17f,true)<=184f,
                                "Side readout fits existing helper-font band at full17-unit size");
                        check(Math.abs(canvas.levelX-216f)<.01f,"Side bubble remains on measured Y axis");
                        check(Math.abs((canvas.levelY-192f)/54f-(canvas.vialY-192.5f)/56.5f)<.0001f,
                                "Round bubble and vial agree on normalized side slope, despite different travel");
                    }else{
                        check(canvas.has(upright?"Lean":"X")&&canvas.has(upright?"Depth":"Y")
                                &&!canvas.has("Side tilt"),"Flat X/Y or upright Lean/Depth labels");
                        check(axes.get(0).color==(fixture.stable&&!fixture.calibrating&&Math.abs(fixture.roll)<=.5f
                                &&(!upright||wholeLevel)?PodUi.SUCCESS:PodUi.TEXT),
                                "Flat X keeps its own stable/level color");
                        if(fixture.name.equals("level_flat_y_only"))check(Math.abs(canvas.levelX-216f)>1f
                                &&Math.abs(canvas.levelY-192f)<.01f&&Math.abs(canvas.vialY-192.5f)<.01f,
                                "Flat Y-only vial can centre while two-axis bubble still shows X tilt");
                    }
                    check(axes.get(fixture.horizontal?0:1).color==(fixture.stable&&!fixture.calibrating&&Math.abs(fixture.pitch)<=.5f
                            &&(!upright||wholeLevel)?PodUi.SUCCESS:PodUi.TEXT),
                            "Active Y remains stable/level green, never while capturing zero");
                    String[] hints=fixture.calibrating
                            ? fixture.horizontal?new String[]{"Setting zero","Keep Pod still"}
                            :new String[]{"SETTING ZERO · KEEP POD STILL"}
                            :new String[]{fixture.relative?"Relative to your zero"
                            :LevelReadings.isLevel(fixture.pitch,fixture.roll,fixture.stable,false,fixture.state().levelGeometry)
                            ?fixture.horizontal?"Pod's side is level.":upright?"Pod is upright.":"Pod is level."
                            :fixture.horizontal?"Tilt Pod's side to level":upright?"Tilt Pod to upright":"Tilt Pod to level"};
                    RectF hintGroup=new RectF();
                    for(String hint:hints){
                        Label label=canvas.label(hint);
                        check(label!=null&&label.size==(upright?13f:11f)&&label.align==Paint.Align.CENTER,
                                "Level hint uses13-unit upright or established11-unit flat/side text");
                        if(upright)check(label.color==(wholeLevel?PodUi.SUCCESS:PodUi.TEXT),
                                "Upright hint stays high contrast until combined alignment is achieved");
                        if(hintGroup.isEmpty())hintGroup.set(label.bounds);else hintGroup.union(label.bounds);
                        if(fixture.horizontal){
                            check(SafeBitmapText.get(getTargetContext()).width(hint,11f,false)<=155f,
                                    "Side hint fits the isolated helper font atlas as well as native text");
                            check(label.bounds.left>=94f&&label.bounds.right<=130f
                                    &&label.bounds.top>=115f&&label.bounds.bottom<=270f,
                                    "Sideways hint clears vial and dial by8px and stays inside their height");
                            check(label.bounds.height()>label.bounds.width(),"Sideways hint rotates with the Side tilt reading");
                        }else check(label.bounds.top>=272f&&label.bounds.bottom<=294f,
                                "Upright hint remains in its original bottom band");
                    }
                    if(fixture.horizontal)check(Math.abs(hintGroup.centerX()-112f)<=3f
                            &&Math.abs(hintGroup.centerY()-192f)<=3f,"Sideways hint group is centred in the gap");
                }
            }
            if(fixture.mode==9){
                check(!canvas.has("Ready to use")&&!canvas.has("Accuracy improved"),"Guide never labels sensor-quality confirmation as completed calibration");
                Label title=canvas.label(fixture.guide.title()),detail=canvas.label(fixture.guide.detail());
                check(title!=null&&detail!=null&&title.bounds.bottom+7f<=detail.bounds.top,"Guide quality and next-step text have breathing room");
                check(detail.bounds.bottom<=300f,"Guide text keeps space above the Back button");
                check(canvas.label("Sensor rating · not guaranteed accuracy").bounds.top>=357f,"Guide disclaimer clears the button and navigation");
                check(title.color==(fixture.guide.ready()?PodUi.SUCCESS:
                        fixture.guide.status()==CompassCalibrationFeedback.Status.INTERFERENCE?PodUi.ERROR:
                        fixture.guide.status()==CompassCalibrationFeedback.Status.WAITING||fixture.guide.status()==CompassCalibrationFeedback.Status.UNAVAILABLE
                                ||fixture.guide.status()==CompassCalibrationFeedback.Status.UNKNOWN?PodUi.SECONDARY:PodUi.WARNING),
                        "Only reported, sustained High quality gets green feedback");
            }
            if(fixture.mode==4&&Float.isFinite(fixture.magnetic)){
                Label value=canvas.label(String.format(Locale.US,"%.1f",fixture.magnetic));
                check(value!=null,"Magnetic value is present without truncation");
                checkValueInkInsideMagnetArc(value.text,value.size,value.paint,null);
                Label status=canvas.label(fixture.magnetic>=140?"Strong magnetic field":fixture.magnetic>=80?"Elevated magnetic field":"Ambient field · High accuracy");
                check(status!=null&&status.bounds.bottom<=301,"Magnetic status clears the fixed baseline button by8px");
            }
            checkCirclePixels(padded);
            report.append("  PASS\n");
        } finally { padded.recycle(); }
    }

    private static void checkTextOverlap(List<Label> labels) {
        for(int i=0;i<labels.size();i++)for(int j=i+1;j<labels.size();j++) {
            Label a=labels.get(i),b=labels.get(j);
            float width=Math.min(a.bounds.right,b.bounds.right)-Math.max(a.bounds.left,b.bounds.left);
            float height=Math.min(a.bounds.bottom,b.bounds.bottom)-Math.max(a.bounds.top,b.bounds.top);
            check(width<=1f||height<=1f,"Text overlap: "+a.text+" / "+b.text);
        }
    }

    private void compassPipelineTests() throws Exception {
        // Unstarted service, fake events only: no live registration, vibration or native input.
        ControlOverlayService service=new ControlOverlayService();
        java.lang.reflect.Method attach=ContextWrapper.class.getDeclaredMethod("attachBaseContext",Context.class);
        attach.setAccessible(true);attach.invoke(service,getTargetContext());
        android.hardware.SensorManager sensors=getTargetContext().getSystemService(android.hardware.SensorManager.class);
        android.hardware.Sensor magnetic=sensors.getDefaultSensor(android.hardware.Sensor.TYPE_MAGNETIC_FIELD);
        android.hardware.Sensor rotation=sensors.getDefaultSensor(android.hardware.Sensor.TYPE_ROTATION_VECTOR);
        check(magnetic!=null&&rotation!=null,"Emulator sensor metadata required for fake pipeline events");
        Object listener=member(service,"podSensorListener");
        setMember(service,"podSensorListening",true);setMember(service,"podSensorMode",1);setMember(service,"podSensorRegisteredMode",1);
        setMember(service,"podSensorSessionStartedNs",android.os.SystemClock.elapsedRealtimeNanos()-100_000_000L);
        setMember(service,"podMagneticRegistered",true);setMember(service,"podRotationRegistered",true);
        android.hardware.SensorEvent field=(android.hardware.SensorEvent)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(android.hardware.SensorEvent.class,3);
        field.sensor=magnetic;field.timestamp=android.os.SystemClock.elapsedRealtimeNanos();field.accuracy=1;field.values[0]=30;field.values[1]=40;
        ((android.hardware.SensorEventListener)listener).onSensorChanged(field);
        android.hardware.SensorEvent orientation=(android.hardware.SensorEvent)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(android.hardware.SensorEvent.class,4);
        orientation.sensor=rotation;orientation.timestamp=android.os.SystemClock.elapsedRealtimeNanos();orientation.accuracy=3;orientation.values[3]=1;
        ((android.hardware.SensorEventListener)listener).onSensorChanged(orientation);
        java.lang.reflect.Method snapshot=ControlOverlayService.class.getDeclaredMethod("snapshotPodDeckState");snapshot.setAccessible(true);
        PodWidgetDeckActivity.DeckState state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
        check(Math.abs(state.compass.fieldStrength()-50)<.01&&state.heading==0&&state.compass.accuracy()==1,"Real compass sample path carries current field, unchanged heading and Low accuracy");
        check(Float.isNaN(state.magneticStrength),"Compass must not fill or borrow the separate magnetometer session");
        field.timestamp=android.os.SystemClock.elapsedRealtimeNanos();field.values[0]=90;field.values[1]=0;
        ((android.hardware.SensorEventListener)listener).onSensorChanged(field);state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
        check(state.compass.possibleInterference()&&(int)member(service,"podMagneticAlertBand")==0&&(long)member(service,"podMagneticLastAlertAt")==0L,
                "Interference reaches the renderer without firing magnetometer vibration");
        java.lang.reflect.Method stop=ControlOverlayService.class.getDeclaredMethod("stopPodSensors");stop.setAccessible(true);stop.invoke(service);
        field.timestamp=android.os.SystemClock.elapsedRealtimeNanos();((android.hardware.SensorEventListener)listener).onSensorChanged(field);
        state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
        check(Float.isNaN(state.compass.fieldStrength())&&Float.isNaN(state.heading),"Stop and late callbacks cannot retain/revive compass evidence");
        setMember(service,"podSensorListening",true);setMember(service,"podSensorMode",9);setMember(service,"podSensorRegisteredMode",9);
        setMember(service,"podSensorSessionStartedNs",android.os.SystemClock.elapsedRealtimeNanos());
        setMember(service,"podMagneticRegistered",true);setMember(service,"podRotationRegistered",true);
        // The old sample must stay rejected after re-entering the guide's new session.
        ((android.hardware.SensorEventListener)listener).onSensorChanged(field);
        check(Float.isNaN(((CompassReadings)member(service,"compassReadings")).snapshot(android.os.SystemClock.elapsedRealtimeNanos(),true,true).fieldStrength()),"Old session event cannot refill a new guide");
        field.timestamp=android.os.SystemClock.elapsedRealtimeNanos();((android.hardware.SensorEventListener)listener).onSensorChanged(field);
        orientation.timestamp=android.os.SystemClock.elapsedRealtimeNanos();((android.hardware.SensorEventListener)listener).onSensorChanged(orientation);
        state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
        check(state.compass.possibleInterference()&&state.compassGuide.status()==CompassCalibrationFeedback.Status.INTERFERENCE,
                "Calibration guide receives the same current warning, not a success label");
        check(state.compassGuide.pose()!=null,"Real guide pipeline supplies a live relative pose");
        orientation.timestamp=android.os.SystemClock.elapsedRealtimeNanos();orientation.values[2]=(float)Math.sin(Math.toRadians(15));orientation.values[3]=(float)Math.cos(Math.toRadians(15));
        ((android.hardware.SensorEventListener)listener).onSensorChanged(orientation);
        state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
        check(state.compassGuide.moving()&&Math.abs(state.compassGuide.pose().xy())>.1f,"Pod illustration responds to actual fake rotation events");
        stop.invoke(service);state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
        check(state.compassGuide.pose()==null&&!state.compassGuide.ready(),"Stop cannot retain a live guide or completion state");
        magneticHeadingTests(service,listener,snapshot,stop,sensors,magnetic,rotation);
    }

    /** With gravity and magnetometer registered, they give the heading; the fused yaw is ignored. */
    private void magneticHeadingTests(ControlOverlayService service,Object listener,java.lang.reflect.Method snapshot,
            java.lang.reflect.Method stop,android.hardware.SensorManager sensors,android.hardware.Sensor magnetic,android.hardware.Sensor rotation)throws Exception{
        android.hardware.Sensor gravity=sensors.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY);
        check(gravity!=null,"Emulator gravity sensor metadata required");
        android.hardware.SensorEventListener events=(android.hardware.SensorEventListener)listener;
        setMember(service,"podSensorListening",true);setMember(service,"podSensorMode",1);setMember(service,"podSensorRegisteredMode",1);
        setMember(service,"podSensorSessionStartedNs",android.os.SystemClock.elapsedRealtimeNanos()-100_000_000L);
        setMember(service,"podMagneticRegistered",true);setMember(service,"podRotationRegistered",true);setMember(service,"podGravityRegistered",true);
        android.hardware.SensorEvent down=(android.hardware.SensorEvent)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(android.hardware.SensorEvent.class,3);
        down.sensor=gravity;down.values[2]=9.81f;
        android.hardware.SensorEvent field=(android.hardware.SensorEvent)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(android.hardware.SensorEvent.class,3);
        field.sensor=magnetic;field.accuracy=3;
        android.hardware.SensorEvent turned=(android.hardware.SensorEvent)org.lsposed.hiddenapibypass.HiddenApiBypass.newInstance(android.hardware.SensorEvent.class,4);
        turned.sensor=rotation;turned.accuracy=3;turned.values[2]=(float)Math.sin(Math.toRadians(40));turned.values[3]=(float)Math.cos(Math.toRadians(40));
        float[][] samples={{0,30,-40},{30,0,-40},{-21,21,-40}};
        for(float[] sample:samples){
            float[] matrix=new float[9],angles=new float[3];
            check(android.hardware.SensorManager.getRotationMatrix(matrix,null,down.values,sample),"Reference heading computable");
            android.hardware.SensorManager.getOrientation(matrix,angles);
            float expected=((float)Math.toDegrees(angles[0])%360f+360f)%360f;
            for(int i=0;i<40;i++){
                long now=android.os.SystemClock.elapsedRealtimeNanos();
                down.timestamp=now;events.onSensorChanged(down);
                turned.timestamp=now;events.onSensorChanged(turned);
                field.timestamp=now+1;System.arraycopy(sample,0,field.values,0,3);events.onSensorChanged(field);
            }
            PodWidgetDeckActivity.DeckState state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
            float gap=Math.abs(((state.heading-expected+540f)%360f)-180f);
            check(gap<1f,"Heading follows gravity + magnetometer, not the fused yaw: "+state.heading+" vs "+expected);
        }
        // Standing on any edge, the heading is the direction the viewer faces (out of the
        // back), and the drawing turns to read upright. Flat keeps the top-edge heading above.
        int[] placements={LevelReadoutOrientation.SIDE_POSITIVE,LevelReadoutOrientation.SIDE_NEGATIVE,
                LevelReadoutOrientation.UPRIGHT_POSITIVE,LevelReadoutOrientation.UPRIGHT_NEGATIVE};
        int[] turns={90,-90,0,180};
        for(int p=0;p<placements.length;p++)for(float facing:new float[]{0f,25f,137f,295f}){
            float[][] axes=standingAxes(placements[p],facing);
            float[] world={0f,30f,-40f};
            for(int i=0;i<3;i++){down.values[i]=axes[i][2]*9.81f;}
            float[] sample=new float[3];for(int i=0;i<3;i++)sample[i]=axes[i][0]*world[0]+axes[i][1]*world[1]+axes[i][2]*world[2];
            for(int i=0;i<40;i++){
                long now=android.os.SystemClock.elapsedRealtimeNanos();
                down.timestamp=now;events.onSensorChanged(down);
                field.timestamp=now+1;System.arraycopy(sample,0,field.values,0,3);events.onSensorChanged(field);
            }
            PodWidgetDeckActivity.DeckState state=(PodWidgetDeckActivity.DeckState)snapshot.invoke(service);
            float gap=Math.abs(((state.heading-facing+540f)%360f)-180f);
            check(gap<1f,"Standing placement "+placements[p]+" reports the facing direction: "+state.heading+" vs "+facing);
            check(state.compassView==placements[p]&&CompassView.rotation(state.compassView)==turns[p],
                    "Standing placement "+placements[p]+" turns the compass "+turns[p]);
        }
        // A brief diagonal between placements keeps the last one rather than flipping the layout.
        down.values[0]=9.81f*0.7f;down.values[1]=9.81f*0.7f;down.values[2]=0f;
        field.values[0]=20f;field.values[1]=20f;field.values[2]=-40f;
        long between=android.os.SystemClock.elapsedRealtimeNanos();
        down.timestamp=between;events.onSensorChanged(down);field.timestamp=between+1;events.onSensorChanged(field);
        check(((PodWidgetDeckActivity.DeckState)snapshot.invoke(service)).compassView==LevelReadoutOrientation.UPRIGHT_NEGATIVE,
                "Diagonal keeps the previous placement");
        down.values[0]=0f;down.values[1]=0f;down.values[2]=9.81f;
        // Stale gravity (over half a second old) cannot tilt-correct a new magnetic sample.
        stop.invoke(service);
        setMember(service,"podSensorListening",true);setMember(service,"podSensorMode",1);setMember(service,"podSensorRegisteredMode",1);
        setMember(service,"podSensorSessionStartedNs",android.os.SystemClock.elapsedRealtimeNanos()-2_000_000_000L);
        setMember(service,"podMagneticRegistered",true);setMember(service,"podGravityRegistered",true);
        down.timestamp=android.os.SystemClock.elapsedRealtimeNanos()-900_000_000L;events.onSensorChanged(down);
        field.timestamp=android.os.SystemClock.elapsedRealtimeNanos();events.onSensorChanged(field);
        check(Float.isNaN(((PodWidgetDeckActivity.DeckState)snapshot.invoke(service)).heading),"Old gravity gives no heading");
        stop.invoke(service);
    }
    /** Device X, Y, Z axes in world east/north/up for a Pod standing on an edge, viewer facing an azimuth. */
    private static float[][] standingAxes(int placement,float facing){
        double r=Math.toRadians(facing);
        float[] z={-(float)Math.sin(r),-(float)Math.cos(r),0f};
        float[] up={0f,0f,1f},down={0f,0f,-1f};
        float[] x,y;
        switch(placement){
            case LevelReadoutOrientation.SIDE_POSITIVE -> {x=up;y=cross(z,x);}
            case LevelReadoutOrientation.SIDE_NEGATIVE -> {x=down;y=cross(z,x);}
            case LevelReadoutOrientation.UPRIGHT_POSITIVE -> {y=up;x=cross(y,z);}
            default -> {y=down;x=cross(y,z);}
        }
        return new float[][]{x,y,z};
    }
    private static float[] cross(float[] a,float[] b){
        return new float[]{a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]};
    }
    private static Object member(Object object,String name)throws Exception{java.lang.reflect.Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(object);}
    private static void setMember(Object object,String name,Object value)throws Exception{java.lang.reflect.Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);field.set(object,value);}

    /** Turned compass text reads upright, stays on the round screen and clear of the fixed title and footer. */
    private void compassStandingRenderTests(File directory)throws Exception {
        Context bitmapContext=new ContextWrapper(getTargetContext()){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=2000;return info;}
        };
        int[] placements={LevelReadoutOrientation.FACE_UP,LevelReadoutOrientation.SIDE_POSITIVE,LevelReadoutOrientation.SIDE_NEGATIVE,
                LevelReadoutOrientation.UPRIGHT_POSITIVE,LevelReadoutOrientation.UPRIGHT_NEGATIVE};
        for(boolean bitmap:new boolean[]{false,true}){
            Context context=bitmap?bitmapContext:getTargetContext();
            Bitmap[] frames=new Bitmap[placements.length];
            for(int i=0;i<placements.length;i++){
                Fixture fixture=new Fixture("compass_standing_"+bitmap+"_"+placements[i],1);fixture.heading=295;fixture.compassField=48;
                frames[i]=PodWidgetDeckActivity.renderPageBitmap(context,new String[0],"",fixture.state().withCompassView(placements[i]),3);
            }
            Bitmap flat=frames[0];
            for(int i=1;i<placements.length;i++){
                Bitmap frame=frames[i];
                // Title, back and close stay exactly as drawn flat; nothing turned lands on them or the footer strip.
                for(int y=24;y<=92;y++)for(int x=70;x<=346;x++)
                    check(frame.getPixel(x,y)==flat.getPixel(x,y),"Placement "+placements[i]+" keeps the title band clear ("+x+","+y+")");
                for(int y=380;y<416;y++)for(int x=0;x<416;x++)
                    check(frame.getPixel(x,y)==flat.getPixel(x,y),"Placement "+placements[i]+" keeps the footer strip clear ("+x+","+y+")");
                // Turned bearing readout: TEXT ink inside the frame box (150..266, 36..60) after rotation about the dial centre.
                int turn=CompassView.rotation(placements[i]);
                RectF box=turned(turn,150f,36f,266f,60f);
                int ink=textInk(frame,box);
                check(ink>40,"Placement "+placements[i]+" draws the bearing in its turned position ("+ink+")");
                // Ink stays well inside the round screen.
                for(int y=0;y<416;y++)for(int x=0;x<416;x++){
                    if(Math.hypot(x-208,y-208)<200)continue;
                    check(frame.getPixel(x,y)==flat.getPixel(x,y),"Placement "+placements[i]+" draws nothing near the circle edge");
                }
            }
            check(textInk(frames[3],new RectF(130,306,286,334))>40,"Upright with the top edge up keeps the normal layout");
            Bitmap grid=Bitmap.createBitmap(416*placements.length,416,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(grid);
            for(int i=0;i<placements.length;i++)canvas.drawBitmap(frames[i],416*i,0,null);
            try(FileOutputStream output=new FileOutputStream(new File(directory,"compass_standing_"+(bitmap?"helper":"native")+".png"))){
                check(grid.compress(Bitmap.CompressFormat.PNG,100,output),"Standing compass export");
            }
            grid.recycle();for(Bitmap frame:frames)frame.recycle();
        }
    }
    /**
     * The fixed lower-right Calibrate button. In every placement (flat and the four standing turns), with the
     * longest status and offset lines, its area is pixel-identical (nothing turned lands on it), a 6 px ring around it
     * stays background, and it is cyan normally and amber for Low/Unreliable accuracy. Both font paths.
     */
    private void compassCalibrateRenderTests(File directory)throws Exception {
        Context bitmapContext=new ContextWrapper(getTargetContext()){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=2000;return info;}
        };
        int[] placements={LevelReadoutOrientation.FACE_UP,LevelReadoutOrientation.SIDE_POSITIVE,LevelReadoutOrientation.SIDE_NEGATIVE,
                LevelReadoutOrientation.UPRIGHT_POSITIVE,LevelReadoutOrientation.UPRIGHT_NEGATIVE};
        // {status, accuracy, field, true north without an offset}
        Object[][] states={{"Magnetic accuracy: Unreliable",0,48f,true},{"Possible magnetic interference",3,19.7f,false},
                {"Magnetic accuracy: High",3,48f,false},{"Compass sensor unavailable",-1,48f,false}};
        int l=(int)CompassCalibrate.LEFT,t=(int)CompassCalibrate.TOP,r=(int)CompassCalibrate.RIGHT,b=(int)CompassCalibrate.BOTTOM;
        for(boolean bitmap:new boolean[]{false,true}){
            Context context=bitmap?bitmapContext:getTargetContext();
            Bitmap grid=Bitmap.createBitmap(416*placements.length,416*states.length,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(grid);
            for(int s=0;s<states.length;s++){
                String status=(String)states[s][0];int accuracy=(Integer)states[s][1];float field=(Float)states[s][2];boolean noOffset=(Boolean)states[s][3];
                Bitmap flat=null;
                for(int p=0;p<placements.length;p++){
                    Fixture fixture=new Fixture("compass_calibrate_"+bitmap+"_"+s+"_"+placements[p],1);fixture.heading=295;fixture.compassField=field;
                    PodWidgetDeckActivity.DeckState state=fixture.state()
                            .withCompass(new CompassReadings.Reading(accuracy<0?Float.NaN:295f,status,accuracy,field))
                            .withCompassNorth(noOffset,Float.NaN,false).withCompassView(placements[p]);
                    Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(context,new String[0],"",state,3);
                    canvas.drawBitmap(frame,416*p,416*s,null);
                    String where="state "+s+" placement "+placements[p]+(bitmap?" helper font":" native font");
                    for(int y=t-6;y<=b+6;y++)for(int x=l-6;x<=r+6;x++){
                        boolean inside=x>=l&&x<=r&&y>=t&&y<=b;
                        int c=frame.getPixel(x,y);
                        if(!inside)check(Math.max(Color.red(c),Math.max(Color.green(c),Color.blue(c)))<60,
                                "Nothing drawn next to the Calibrate button ("+x+","+y+") "+where);
                    }
                    if(flat==null){
                        flat=frame;
                        int want=CompassCalibrate.needsAttention(accuracy)?PodUi.WARNING:PodUi.CYAN,ink=0;
                        for(int y=t;y<=b;y++)for(int x=l;x<=r;x++){int c=frame.getPixel(x,y);
                            if(Math.abs(Color.red(c)-Color.red(want))<16&&Math.abs(Color.green(c)-Color.green(want))<16
                                    &&Math.abs(Color.blue(c)-Color.blue(want))<16)ink++;}
                        check(ink>60,"Calibrate button drawn in its colour ("+ink+") "+where);
                    }else{
                        for(int y=t;y<=b;y++)for(int x=l;x<=r;x++)
                            check(frame.getPixel(x,y)==flat.getPixel(x,y),"Calibrate button area unchanged when turned ("+x+","+y+") "+where);
                        frame.recycle();
                    }
                }
                if(flat!=null)flat.recycle();
            }
            try(FileOutputStream output=new FileOutputStream(new File(directory,"compass_calibrate_"+(bitmap?"helper":"native")+".png"))){
                check(grid.compress(Bitmap.CompressFormat.PNG,100,output),"Calibrate render export");
            }
            grid.recycle();
        }
    }
    private static RectF turned(int degrees,float left,float top,float right,float bottom){
        android.graphics.Matrix matrix=new android.graphics.Matrix();matrix.setRotate(degrees,CompassDial.CENTER_X,CompassDial.CENTER_Y);
        RectF box=new RectF(left,top,right,bottom);matrix.mapRect(box);return box;
    }
    private static int textInk(Bitmap frame,RectF box){
        int ink=0;
        for(int y=Math.max(0,(int)box.top);y<=Math.min(415,(int)box.bottom);y++)for(int x=Math.max(0,(int)box.left);x<=Math.min(415,(int)box.right);x++){
            int color=frame.getPixel(x,y);
            if(Math.abs(Color.red(color)-Color.red(PodUi.TEXT))<10&&Math.abs(Color.green(color)-Color.green(PodUi.TEXT))<10
                    &&Math.abs(Color.blue(color)-Color.blue(PodUi.TEXT))<10)ink++;
        }
        return ink;
    }
    private void compassBitmapAndScalingTests(File directory)throws Exception {
        Context bitmapContext=new ContextWrapper(getTargetContext()){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=2000;return info;}
        };
        check(SafeBitmapText.required(bitmapContext)&&SafeBitmapText.get(bitmapContext).available(),"Headless renderer's bundled font is exercised");
        for(boolean bitmap:new boolean[]{false,true})for(int heading:new int[]{0,90,109,127,180,270,359}) {
            Fixture fixture=new Fixture("compass_font_"+bitmap+"_"+heading,1);fixture.heading=heading;fixture.compassField=heading==127?19.7f:48;
            Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(bitmap?bitmapContext:getTargetContext(),new String[0],"",fixture.state(),3);
            try{
                int ink=0;for(int y=185;y<=226;y++)for(int x=308;x<=390;x++){int color=frame.getPixel(x,y);
                    if(Math.abs(Color.red(color)-Color.red(PodUi.SECONDARY))<10&&Math.abs(Color.green(color)-Color.green(PodUi.SECONDARY))<10
                            &&Math.abs(Color.blue(color)-Color.blue(PodUi.SECONDARY))<10)ink++;
                }
                check(ink>12,"Fresh strength is drawn beside the dial with both fonts");
                int bearingInk=0;for(int y=306;y<=334;y++)for(int x=130;x<=286;x++){int color=frame.getPixel(x,y);
                    if(Math.abs(Color.red(color)-Color.red(PodUi.TEXT))<10&&Math.abs(Color.green(color)-Color.green(PodUi.TEXT))<10
                            &&Math.abs(Color.blue(color)-Color.blue(PodUi.TEXT))<10)bearingInk++;
                }
                check(bearingInk>30,"Combined bearing is drawn below the dial with both fonts");
                if(bitmap&&(heading==109||heading==127))try(FileOutputStream output=new FileOutputStream(new File(directory,fixture.name+".png"))){frame.compress(Bitmap.CompressFormat.PNG,100,output);}
                for(int[] size:new int[][]{{416,416},{320,480},{840,480},{1280,480},{960,1080},{1920,1080},{1920,2160},{3840,1080},{3840,2160}}){
                    Bitmap target=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                    try{Canvas canvas=new Canvas(target);float scale=Math.min(size[0],size[1])/416f;
                        float left=(size[0]-416*scale)/2f,top=(size[1]-416*scale)/2f;
                        canvas.drawBitmap(frame,null,new RectF(left,top,left+416*scale,top+416*scale),null);
                        check(Color.alpha(target.getPixel(size[0]/2,size[1]/2))>0,"Circular compass renders in portrait/landscape/wide/SBS logical bounds");
                        if(left>=2)check(Color.alpha(target.getPixel(0,size[1]/2))==0,"Wide side gutter stays untouched");
                        if(top>=2)check(Color.alpha(target.getPixel(size[0]/2,0))==0,"Portrait top gutter stays untouched");
                    }finally{target.recycle();}
                }
            }finally{frame.recycle();}
        }
    }

    private static void checkCirclePixels(Bitmap bitmap) {
        int width=bitmap.getWidth(); int[] pixels=new int[width*bitmap.getHeight()];
        bitmap.getPixels(pixels,0,width,0,0,width,bitmap.getHeight());
        for(int y=0;y<bitmap.getHeight();y++)for(int x=0;x<width;x++) {
            int color=pixels[y*width+x];
            if(x<PAD||y<PAD||x>=PAD+SIZE||y>=PAD+SIZE) {
                check(color==SENTINEL,"Drawing outside view at "+x+","+y);
            } else {
                float dx=x-PAD+.5f-SIZE/2f,dy=y-PAD+.5f-SIZE/2f;
                if(dx*dx+dy*dy>210f*210f)
                    check(color==Color.BLACK,"Drawing outside circle at "+(x-PAD)+","+(y-PAD));
            }
        }
    }

    private void guideAndLauncherBitmapAndScalingTests(File directory)throws Exception {
        Context bitmapContext=new ContextWrapper(getTargetContext()){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=2000;return info;}
        };
        for(boolean bitmap:new boolean[]{false,true})for(Fixture fixture:fixtures())if(fixture.mode==9||fixture.mode==0){
            Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(bitmap?bitmapContext:getTargetContext(),new String[0],"",fixture.state(),3);
            try{
                if(bitmap&&(fixture.mode==0||fixture.guide.ready()||fixture.guide.status()==CompassCalibrationFeedback.Status.LOW))
                    try(FileOutputStream output=new FileOutputStream(new File(directory,fixture.name+"_bitmap.png"))){frame.compress(Bitmap.CompressFormat.PNG,100,output);}
                for(int[] size:new int[][]{{416,416},{320,480},{840,480},{1280,480},{960,1080},{1920,1080},{1920,2160},{3840,1080},{3840,2160}}){
                    Bitmap target=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                    try{Canvas canvas=new Canvas(target);float scale=Math.min(size[0],size[1])/416f;
                        float left=(size[0]-416*scale)/2f,top=(size[1]-416*scale)/2f;
                        canvas.drawBitmap(frame,null,new RectF(left,top,left+416*scale,top+416*scale),null);
                        check(Color.alpha(target.getPixel(size[0]/2,size[1]/2))>0,"Guide and launcher render in all logical layouts");
                        if(left>=2)check(Color.alpha(target.getPixel(0,size[1]/2))==0,"Guide leaves wide gutters untouched");
                        if(top>=2)check(Color.alpha(target.getPixel(size[0]/2,0))==0,"Guide leaves portrait gutters untouched");
                    }finally{target.recycle();}
                }
            }finally{frame.recycle();}
        }
        Fixture fixture=new Fixture("live_pose",9);
        fixture.guide=new CompassCalibrationFeedback.Reading(CompassCalibrationFeedback.Pose.IDENTITY,false,
                CompassCalibrationFeedback.Status.LOW,"Keep turning and tilting","Sensor accuracy: Low");
        Bitmap neutral=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),new String[0],"",fixture.state(),3);
        float c=(float)Math.cos(Math.toRadians(30)),s=(float)Math.sin(Math.toRadians(30));
        fixture.guide=new CompassCalibrationFeedback.Reading(new CompassCalibrationFeedback.Pose(c,-s,0,s,c,0),false,
                CompassCalibrationFeedback.Status.LOW,"Keep turning and tilting","Sensor accuracy: Low");
        Bitmap moved=PodWidgetDeckActivity.renderPageBitmap(getTargetContext(),new String[0],"",fixture.state(),3);
        try{
            int different=0;for(int y=150;y<225;y++)for(int x=235;x<330;x++)if(neutral.getPixel(x,y)!=moved.getPixel(x,y))different++;
            check(different>50,"Live illustration changes with real relative rotation, separately from the timed figure-eight example");
        }finally{neutral.recycle();moved.recycle();}
    }

    private void meterBitmapAndScalingTests(File directory)throws Exception {
        Context bitmapContext=new ContextWrapper(getTargetContext()){
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(super.getApplicationInfo());info.uid=2000;return info;}
        };
        check(SafeBitmapText.required(bitmapContext)&&SafeBitmapText.get(bitmapContext).available(),"Meters exercise the real bundled font");
        Bitmap glyph=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);
        try{
            int[] shapes={0},rects={0},texts={0};
            Canvas glyphCanvas=new Canvas(glyph){
                @Override public void drawPath(Path p,Paint paint){shapes[0]++;super.drawPath(p,paint);}
                @Override public void drawBitmap(Bitmap b,android.graphics.Rect src,RectF dst,Paint paint){shapes[0]++;super.drawBitmap(b,src,dst,paint);}
                @Override public void drawRect(RectF rect,Paint paint){rects[0]++;super.drawRect(rect,paint);}
                @Override public void drawText(String text,float x,float y,Paint paint){texts[0]++;}
            };
            // The system-font image carries the font's own Delta; a font without one falls back to a drawn triangle.
            SafeBitmapText.get(bitmapContext).draw(glyphCanvas,new Paint(),"Δ",32,48,40,PodUi.CYAN,Paint.Align.CENTER,true);
            check(shapes[0]==1&&rects[0]==0&&texts[0]==0,"Delta is the font's glyph or its outlined triangle, not the unknown-glyph box or native fonts");
            check(Color.alpha(glyph.getPixel(32,32))==0,"Delta outline leaves its interior clear");
            int ink=0;for(int y=0;y<64;y++)for(int x=0;x<64;x++)if(Color.alpha(glyph.getPixel(x,y))>0)ink++;
            check(ink>40,"Delta glyph is visibly drawn");
        }finally{glyph.recycle();}
        for(boolean bitmap:new boolean[]{false,true})for(Fixture fixture:fixtures())if(fixture.mode==3||fixture.mode==4
                ||fixture.mode==2&&(fixture.name.equals("level_stable")||fixture.name.equals("level_opposite_side")
                ||fixture.name.startsWith("level_volume_side")
                ||fixture.name.startsWith("level_upright_")||fixture.name.equals("level_transition"))){
            Bitmap frame=PodWidgetDeckActivity.renderPageBitmap(bitmap?bitmapContext:getTargetContext(),new String[0],"",fixture.state(),3);
            try{
                if(bitmap)try(FileOutputStream output=new FileOutputStream(new File(directory,fixture.name+"_bitmap.png"))){
                    check(frame.compress(Bitmap.CompressFormat.PNG,100,output),"Meter bitmap export");
                }
                // Same renderer, not a second layout: check logical circular sizing without changing display settings.
                for(int[] size:new int[][]{{320,480},{840,480},{1280,480},{1920,1080},{3840,1080},{3840,2160}}){
                    Bitmap target=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                    try{
                        Canvas canvas=new Canvas(target);float scale=Math.min(size[0],size[1])/416f;
                        float left=(size[0]-416*scale)/2f,top=(size[1]-416*scale)/2f;
                        canvas.drawBitmap(frame,null,new RectF(left,top,left+416*scale,top+416*scale),null);
                        check(Color.alpha(target.getPixel(size[0]/2,size[1]/2))>0,"Meter renders at all logical sizes");
                        if(left>=2)check(Color.alpha(target.getPixel(0,size[1]/2))==0,"Meter leaves wide gutters untouched");
                        if(top>=2)check(Color.alpha(target.getPixel(size[0]/2,0))==0,"Meter leaves portrait gutters untouched");
                    }finally{target.recycle();}
                }
                if(bitmap&&fixture.mode==4&&Float.isFinite(fixture.magnetic)){
                    SafeBitmapText font=SafeBitmapText.get(bitmapContext);
                    String[] lines={String.format(Locale.US,"%.1f",fixture.magnetic),
                            fixture.paused?"PAUSED · tap to resume":"µT · tap to pause",
                            Float.isNaN(fixture.baseline)?"Set a baseline for relative change":String.format(Locale.US,"Δ %+.1f µT from baseline",fixture.magnetic-fixture.baseline),
                            String.format(Locale.US,"X %+.1f   Y %+.1f   Z %+.1f µT",fixture.mx,fixture.my,fixture.mz)};
                    float valueSize=58*Math.min(1,138/font.width(lines[0],58,true));
                    if(fixture.magnetic==50)check(valueSize==58,"Normal field readout remains58");
                    float[] sizes={valueSize,12,11,10.5f},baselines={208,233,254,274};
                    boolean[] bold={true,fixture.paused,!Float.isNaN(fixture.baseline),false};
                    float bottom=100;
                    for(int i=0;i<lines.length;i++){
                        RectF bounds=font.bounds(lines[i],sizes[i],bold[i]);
                        bounds.offset(208-font.width(lines[i],sizes[i],bold[i])/2,baselines[i]);
                        check(bounds.top>=bottom+3,"Bundled meter text has vertical breathing room");
                        check(bounds.left>=70&&bounds.right<=346,"Bundled meter text fits inside gauge/safe area");
                        if(i==0)checkValueInkInsideMagnetArc(lines[0],sizes[0],null,font);
                        bottom=bounds.bottom;
                    }
                }
            }finally{frame.recycle();}
        }
    }

    private static void checkValueInkInsideMagnetArc(String text,float size,Paint nativePaint,SafeBitmapText font){
        // Check actual ink, not empty corners of a text rectangle (rounded digits don't fill those).
        Bitmap ink=Bitmap.createBitmap(SIZE,SIZE,Bitmap.Config.ARGB_8888);
        try{
            Canvas canvas=new Canvas(ink);
            if(font!=null)font.draw(canvas,new Paint(),text,208,208,size,Color.WHITE,Paint.Align.CENTER,true);
            else canvas.drawText(text,208,208,nativePaint);
            for(int y=0;y<SIZE;y++)for(int x=0;x<SIZE;x++)if(Color.alpha(ink.getPixel(x,y))>12)
                check(Math.hypot(x+.5-208,y+.5-236)<=116-6.5-8,"Magnetic value needs8px inner-arc ink clearance: "+text+" @"+x+","+y);
        }finally{ink.recycle();}
    }

    private static final class TextCanvas extends Canvas {
        final List<Label> labels=new ArrayList<>();
        final List<String> problems=new ArrayList<>();
        boolean centerHub,backChevron;
        float levelX=Float.NaN,levelY=Float.NaN,vialY=Float.NaN;
        TextCanvas(Bitmap bitmap) { super(bitmap); }
        @Override public void drawCircle(float x,float y,float radius,Paint paint) {
            if(x==208f&&y==240f&&radius==37f)centerHub=true;
            if(radius==17f){levelX=x;levelY=y;}
            if(radius==15f&&x==63f)vialY=y;
            super.drawCircle(x,y,radius,paint);
        }
        @Override public void drawPath(Path path,Paint paint) {
            RectF bounds=new RectF();path.computeBounds(bounds,true);
            Matrix matrix=new Matrix();getMatrix(matrix);matrix.mapRect(bounds);bounds.offset(-PAD,-PAD);
            if(Math.abs(bounds.left-92f)<.1f&&Math.abs(bounds.right-100f)<.1f
                    &&Math.abs(bounds.top-46f)<.1f&&Math.abs(bounds.bottom-62f)<.1f
                    &&paint.getColor()==PodUi.SECONDARY)backChevron=true;
            super.drawPath(path,paint);
        }
        @Override public void drawText(String text,float x,float y,Paint paint) {
            if(text!=null&&!text.isEmpty()) {
                Rect ink=new Rect(); paint.getTextBounds(text,0,text.length(),ink);
                float left=x-(paint.getTextAlign()==Paint.Align.CENTER?paint.measureText(text)/2f
                        :paint.getTextAlign()==Paint.Align.RIGHT?paint.measureText(text):0f);
                RectF bounds=new RectF(left+ink.left,y+ink.top,left+ink.right,y+ink.bottom);
                Matrix matrix=new Matrix(); getMatrix(matrix); matrix.mapRect(bounds);
                bounds.offset(-PAD,-PAD);
                labels.add(new Label(text,bounds,paint.getColor(),paint.getTextSize(),paint.getTextAlign(),new Paint(paint)));
                if(text.contains("NaN")||text.contains("Infinity"))problems.add("Non-finite label: "+text);
                for(float px:new float[]{bounds.left,bounds.right})
                    for(float py:new float[]{bounds.top,bounds.bottom})
                        if(!Float.isFinite(px)||!Float.isFinite(py)
                                ||Math.hypot(px-208f,py-208f)>208f)
                            problems.add("Text outside circle: "+text+" "+bounds);
            }
            super.drawText(text,x,y,paint);
        }
        boolean has(String text) { for(Label label:labels)if(label.text.equals(text))return true; return false; }
        Label label(String text) { for(Label label:labels)if(label.text.equals(text))return label;return null; }
    }
    private record Label(String text,RectF bounds,int color,float size,Paint.Align align,Paint paint) { }

    private static List<Fixture> fixtures() {
        List<Fixture> cases=new ArrayList<>();
        Fixture hub=new Fixture("utility_arc_ready",0);hub.heading=35f;hub.magnetic=50f;
        cases.add(hub.expect("Utilities","Bubble Level","Magnetometer","Compass","Sound Meter",
                "Accuracy").without("Choose a tool","Tap an icon to open","Sensor readings","are estimates."));
        hub=new Fixture("utility_arc_missing",0);hub.microphonePermission=false;hub.noSensors=true;
        cases.add(hub.expect("Accuracy","Sound Meter","Magnetometer","Compass")
                .without("Choose a tool","Tap an icon to open","Sensor readings","are estimates."));
        Fixture compass=new Fixture("compass_ready",1);compass.heading=35f;compass.compassField=48f;compass.magnetic=140f;
        cases.add(compass.expect("Calibrate","Strength","48.0 µT","Magnetic accuracy: High").without("Possible magnetic interference","Tap compass for calibration guide"));
        for(int heading=0;heading<360;heading+=15){compass=new Fixture("compass_bearing_"+heading,1);compass.heading=heading;compass.compassField=48f;cases.add(compass.expect("Strength","48.0 µT"));}
        compass=new Fixture("compass_low_field",1);compass.heading=109;compass.compassField=19.7f;compass.magnetic=48;
        cases.add(compass.expect("Strength","19.7 µT","109° E","Possible magnetic interference"));
        compass=new Fixture("compass_high_field",1);compass.heading=127;compass.compassField=90f;compass.magnetic=48;
        cases.add(compass.expect("Strength","90.0 µT","127° SE","Possible magnetic interference"));
        compass=new Fixture("compass_field_missing",1);compass.heading=109;compass.magnetic=140;
        cases.add(compass.expect("Strength","— µT").without("Possible magnetic interference"));
        compass=new Fixture("compass_heading_stale",1);compass.compassField=48;
        cases.add(compass.expect("Strength","48.0 µT","…","Sensor readings are stale").without("Possible magnetic interference"));
        compass=new Fixture("compass_extreme_field",1);compass.heading=127;compass.compassField=Float.MAX_VALUE;
        cases.add(compass.expect("Strength","3.4e+38 µT","Possible magnetic interference"));
        compass=new Fixture("compass_guide",9);compass.heading=35f;
        cases.add(compass.expect("Compass calibration","Example","Your rotation","Illustration only","Waiting for sensor data","Back to compass"));
        for(CompassCalibrationFeedback.Status status:CompassCalibrationFeedback.Status.values()){
            CompassCalibrationFeedback feedback=new CompassCalibrationFeedback();
            int report=switch(status){case UNKNOWN->-1;case UNRELIABLE->0;case LOW,IMPROVED->1;case MEDIUM->2;default->3;};
            float field=status==CompassCalibrationFeedback.Status.INTERFERENCE?90:48;
            long time=10_000_000_000L;
            if(status!=CompassCalibrationFeedback.Status.WAITING){
                for(int i=0;i<=25;i++){
                    if(status==CompassCalibrationFeedback.Status.IMPROVED&&i>0)report=3;
                    float angle=(float)Math.toRadians(i);float c=(float)Math.cos(angle),s=(float)Math.sin(angle);
                    feedback.rotation(new float[]{c,-s,0,s,c,0,0,0,1},3,time+i*100_000_000L);
                    feedback.field(field,0,0,report,time+i*100_000_000L);
                    if(status==CompassCalibrationFeedback.Status.CONFIRMING)break;
                }
            }
            long now=time+(status==CompassCalibrationFeedback.Status.CONFIRMING?0:2_500_000_000L);
            compass=new Fixture("compass_guide_"+status,9);compass.heading=35;compass.compassField=field;
            compass.guide=feedback.snapshot(now,status!=CompassCalibrationFeedback.Status.UNAVAILABLE,true,new CompassReadings.Reading(35,"test",report,field));
            check(compass.guide.status()==status,"Synthetic guide fixture represents "+status);
            cases.add(compass.expect(compass.guide.title(),compass.guide.detail(),"Back to compass","Sensor rating · not guaranteed accuracy")
                    .without("Calibrated successfully","Calibration complete"));
        }
        CompassCalibrationFeedback persistent=new CompassCalibrationFeedback();
        long guideTime=10_000_000_000L;
        for(int i=0;i<=210;i++){
            persistent.rotation(new float[]{1,0,0,0,1,0,0,0,1},3,guideTime+i*100_000_000L);
            persistent.field(48,0,0,1,guideTime+i*100_000_000L);
        }
        compass=new Fixture("compass_guide_persistent_low",9);compass.heading=35;compass.compassField=48;
        compass.guide=persistent.snapshot(guideTime+21_000_000_000L,true,true,new CompassReadings.Reading(35,"test",1,48));
        cases.add(compass.expect("Accuracy still Low","Try away from magnets and metal","Back to compass"));
        compass=new Fixture("compass_guide_orientation_low",9);compass.heading=35;compass.compassField=48;
        persistent.reset();persistent.rotation(new float[]{1,0,0,0,1,0,0,0,1},1,guideTime);persistent.field(48,0,0,3,guideTime);
        compass.guide=persistent.snapshot(guideTime,true,true,new CompassReadings.Reading(35,"test",3,48));
        cases.add(compass.expect("Checking orientation quality","Orientation accuracy: Low","Back to compass"));
        Fixture f=level("level_stable",0,0,"Stable"); f.stable=true;
        cases.add(f.expect("Pod is level.","SET RELATIVE ZERO"));
        for(boolean horizontal:new boolean[]{false,true}){
            Fixture mixed=level("level_color_mixed_"+horizontal,1.2f,-.1f,"Stable");
            mixed.stable=true;mixed.horizontal=horizontal;
            cases.add(horizontal?mixed.expect("Side tilt","+1.2°").without("+0.1°"):mixed.expect("+0.1°","+1.2°"));
            for(float angle:new float[]{0f,-0f,-.049f,.049f,-.05f,.05f,-.051f,.051f}){
                Fixture zero=level("level_display_zero_"+horizontal+"_"+Float.floatToIntBits(angle),angle,-angle,"Stable");
                zero.stable=true;zero.horizontal=horizontal;
                String expected=Math.abs(angle)<.05f?"+0.0°":angle<0?"-0.1°":"+0.1°";
                cases.add(zero.expect(expected,"SET RELATIVE ZERO"));
            }
        }
        cases.add(level("level_tilt",2.4f,-6.2f,"Moving / settling").expect("Tilt Pod to level"));
        f=level("level_flat_y_only",0,-2,"Stable");f.stable=true;
        cases.add(f.expect("Tilt Pod to level","X","Y","+2.0°","+0.0°").without("Pod is level."));
        cases.add(level("level_missing",NAN,NAN,"Waiting for level readings")
                .expect("Waiting for level readings").without("SET RELATIVE ZERO","Pod is level."));
        cases.add(level("level_stale",NAN,NAN,"Level readings expired")
                .expect("Level readings expired").without("SET RELATIVE ZERO","Pod is level."));
        f=level("level_zero_pending",.25f,-.15f,"Hold still to set zero"); f.calibrating=true;
        cases.add(f.expect("HOLD STILL…","SETTING ZERO · KEEP POD STILL"));
        f=level("level_zero_saved",.05f,-.1f,"Stable"); f.relative=true; f.stable=true;
        cases.add(f.expect("RESET ZERO","Relative to your zero"));
        f=level("level_horizontal_extreme",-179.9f,179.9f,"Moving / settling");
        f.relative=true; f.horizontal=true;
        cases.add(f.expect("RESET ZERO","-179.9°"));
        f=level("level_sideways_stable",0,-90,"Stable");f.horizontal=true;f.stable=true;
        cases.add(f.expect("Pod's side is level.","Side · Stable","Side tilt","+0.0°","SET RELATIVE ZERO").without("+90.0°"));
        f=level("level_sideways_tilt",2.4f,-87.6f,"Stable");f.horizontal=true;f.stable=true;
        cases.add(f.expect("Tilt Pod's side to level","SET RELATIVE ZERO").without("Pod's side is level."));
        f=level("level_sideways_relative",.05f,-85,"Stable");f.horizontal=true;f.relative=true;f.stable=true;
        cases.add(f.expect("Relative to your zero","RESET ZERO"));
        f=level("level_sideways_zero_pending",.25f,-85,"Hold still to set zero");f.horizontal=true;f.calibrating=true;
        cases.add(f.expect("Setting zero","Keep Pod still","HOLD STILL…").without("SETTING ZERO · KEEP POD STILL"));
        f=level("level_opposite_side",1.2f,88,"Stable");f.horizontal=true;f.stable=true;
        f.geometry=LevelReadoutOrientation.SIDE_POSITIVE;
        cases.add(f.expect(LevelReadings.VOLUME_SIDE_WARNING,"Use the opposite side","for leveling.")
                .without("Side · Stable","Side tilt","+1.2°","+88.0°"));
        f=level("level_volume_side",NAN,NAN,LevelReadings.VOLUME_SIDE_WARNING);
        f.geometry=LevelReadoutOrientation.SIDE_POSITIVE;
        cases.add(f.expect(LevelReadings.VOLUME_SIDE_WARNING,"Buttons can affect readings.")
                .without("SET RELATIVE ZERO","RESET ZERO"));
        f=level("level_volume_side_injected_state",0,0,"Hold still to set zero");
        f.geometry=LevelReadoutOrientation.SIDE_POSITIVE;f.stable=true;f.relative=true;f.calibrating=true;
        cases.add(f.expect(LevelReadings.VOLUME_SIDE_WARNING).without("+0.0°","HOLD STILL…","RESET ZERO"));
        f=level("level_face_down",0,0,"Stable");f.stable=true;f.geometry=LevelReadoutOrientation.FACE_DOWN;
        cases.add(f.expect("Flat · Stable","X","Y","Pod is level."));
        for(int geometry:new int[]{LevelReadoutOrientation.UPRIGHT_POSITIVE,LevelReadoutOrientation.UPRIGHT_NEGATIVE}){
            f=level("level_upright_reminder_"+geometry,.4f,.4f,"Stable");f.stable=true;f.geometry=geometry;f.reminder=true;
            cases.add(f.expect(LevelPlacementReminder.MESSAGE,"Lean","Depth","Tilt Pod to upright","SET RELATIVE ZERO").without("Upright · Adjust"));
            f=level("level_upright_reminder_relative_"+geometry,0,0,"Stable");f.stable=true;f.relative=true;f.geometry=geometry;f.reminder=true;
            cases.add(f.expect(LevelPlacementReminder.MESSAGE,"RESET ZERO","Relative to your zero"));
            f=level("level_upright_reminder_calibrating_"+geometry,.2f,.3f,"Hold still to set zero");f.calibrating=true;f.geometry=geometry;f.reminder=true;
            cases.add(f.expect("Upright · Hold still to set zero","HOLD STILL…").without(LevelPlacementReminder.MESSAGE));
            f=level("level_upright_"+geometry,0,0,"Stable");f.stable=true;f.geometry=geometry;
            cases.add(f.expect("Upright · Stable","Lean","Depth","Pod is upright.").without("X","Y"));
            f=level("level_upright_diagonal_"+geometry,.4f,.4f,"Stable");f.stable=true;f.geometry=geometry;
            cases.add(f.expect("Upright · Adjust","Lean","Depth","Tilt Pod to upright").without("Pod is upright.","Upright · Stable"));
            f=level("level_upright_lean_"+geometry,0,2,"Stable");f.stable=true;f.geometry=geometry;
            cases.add(f.expect("-2.0°","+0.0°","Tilt Pod to upright"));
            f=level("level_upright_depth_"+geometry,-2,0,"Stable");f.stable=true;f.geometry=geometry;
            cases.add(f.expect("+0.0°","-2.0°","Tilt Pod to upright"));
            f=level("level_upright_relative_"+geometry,0,0,"Stable");f.stable=true;f.relative=true;f.geometry=geometry;
            cases.add(f.expect("RESET ZERO","Relative to your zero").without("Pod is upright."));
            f=level("level_upright_pending_"+geometry,.2f,.3f,"Hold still to set zero");f.calibrating=true;f.geometry=geometry;
            cases.add(f.expect("HOLD STILL…","SETTING ZERO · KEEP POD STILL").without("Pod is upright."));
        }
        f=level("level_transition",NAN,NAN,"Place flat, on side or upright");f.geometry=LevelReadoutOrientation.TILTED;
        cases.add(f.expect("Place flat, on side or upright").without("SET RELATIVE ZERO","Pod is level.","Flat · Stable"));
        cases.add(sound("sound_ready",63,SoundMeter.STATUS_READY).expect("Estimated dB(A) · tap to pause","RESET RANGE"));
        f=sound("sound_range_reset",63,SoundMeter.STATUS_READY); f.soundMin=NAN; f.soundMax=NAN;
        cases.add(f.expect("MIN —     MAX —","RESET RANGE"));
        cases.add(sound("sound_no_signal",NAN,SoundMeter.STATUS_NO_SIGNAL)
                .expect("No usable microphone signal").without("RESET RANGE"));
        cases.add(sound("sound_overload",NAN,SoundMeter.STATUS_OVERLOAD)
                .expect("Microphone overloaded").without("RESET RANGE"));
        cases.add(sound("sound_feedback_suppressed",63,SoundMeter.STATUS_FEEDBACK_SUPPRESSED)
                .expect("Feedback · reading held briefly","RESET RANGE"));
        f=sound("sound_paused",63,SoundMeter.STATUS_READY); f.paused=true;
        cases.add(f.expect("PAUSED · Tap to resume"));
        f=sound("sound_permission",NAN,SoundMeter.STATUS_IDLE);f.microphonePermission=false;
        cases.add(f.expect("MICROPHONE ACCESS REQUIRED","FIX ACCESS").without("RESET RANGE"));
        for(float db:new float[]{29,70,85,120})cases.add(sound("sound_value_"+(int)db,db,SoundMeter.STATUS_READY).expect("RESET RANGE"));
        for(int input:new int[]{SoundInputChoice.VOICE,SoundInputChoice.MIC,SoundInputChoice.RAW}) {
            f=sound("sound_input_"+input,63,SoundMeter.STATUS_READY); f.soundInput=input;
            cases.add(f.expect("RESET RANGE","WEIGHTING: A")); // The input no longer shows on the Pod
        }
        cases.add(magnetic("magnetic_ready",50,"Live field").expect("µT · tap to pause","SET BASELINE"));
        cases.add(magnetic("magnetic_missing",NAN,"Waiting for magnetic readings")
                .expect("Waiting for magnetic readings").without("SET BASELINE"));
        cases.add(magnetic("magnetic_stale",NAN,"Magnetic readings expired")
                .expect("Magnetic readings expired").without("SET BASELINE"));
        f=magnetic("magnetic_paused",50,"Paused"); f.paused=true; f.baseline=45;
        cases.add(f.expect("PAUSED · tap to resume","RESET BASELINE","Δ +5.0 µT from baseline"));
        for(float strength:new float[]{79.9f,80,139.9f,140,200,2000}){
            f=magnetic("magnetic_value_"+(int)(strength*10),strength,"Live field");
            f.mx=-strength;f.my=0;f.mz=0;f.baseline=2500;
            cases.add(f.expect("RESET BASELINE",strength>=140?"Strong magnetic field":strength>=80?"Elevated magnetic field":"Ambient field · High accuracy"));
        }
        return cases;
    }
    private static Fixture level(String name,float pitch,float roll,String status) {
        Fixture f=new Fixture(name,2); f.pitch=pitch; f.roll=roll; f.levelStatus=status; return f;
    }
    private static Fixture sound(String name,float value,int status) {
        Fixture f=new Fixture(name,3); f.sound=value; f.soundStatus=status;
        if(Float.isFinite(value)) { f.soundMin=58; f.soundMax=72; } return f;
    }
    private static Fixture magnetic(String name,float value,String status) {
        Fixture f=new Fixture(name,4); f.magnetic=value; f.magneticStatus=status;
        if(Float.isFinite(value)) { f.mx=30; f.my=40; f.mz=0; } return f;
    }
    private static final class Fixture {
        final String name; final int mode;
        float heading=NAN,pitch=NAN,roll=NAN,sound=NAN,soundMin=NAN,soundMax=NAN;
        float magnetic=NAN,mx=NAN,my=NAN,mz=NAN,baseline=NAN,compassField=NAN;
        boolean relative,calibrating,stable,horizontal,paused,reminder;
        int geometry=-1;
        boolean microphonePermission=true;
        boolean noSensors;
        int soundStatus=SoundMeter.STATUS_IDLE;
        int soundInput=SoundInputChoice.UNKNOWN;
        CompassCalibrationFeedback.Reading guide=CompassCalibrationFeedback.Reading.empty();
        String levelStatus="Waiting for level readings",magneticStatus="Waiting for magnetic readings";
        String[] expected={},absent={};
        Fixture(String name,int mode) { this.name=name; this.mode=mode; }
        Fixture expect(String... text) { expected=text; return this; }
        Fixture without(String... text) { absent=text; return this; }
        PodWidgetDeckActivity.DeckState state() {
            return new PodWidgetDeckActivity.DeckState(0,0,false,1,mode,
                    heading,pitch,roll,3,relative,calibrating,stable?100:0,horizontal,
                    sound,soundMin,soundMax,0,microphonePermission,paused,
                    magnetic,mx,my,mz,3,baseline,magnetic,magnetic)
                    .withLevelGeometry(geometry>=0?geometry:horizontal?LevelReadoutOrientation.SIDE_NEGATIVE:LevelReadoutOrientation.FACE_UP)
                    .withLevelPlacementReminder(reminder)
                    .withUtilityStatus(levelStatus,magneticStatus).withSoundStatus(soundStatus)
                    .withSoundInput(soundInput)
                    .withCompass(new CompassReadings.Reading(heading,Float.isFinite(heading)?"Magnetic accuracy: High":"Sensor readings are stale",3,compassField))
                    .withCompassGuide(guide);
        }
    }
    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
    private static String systemProperty(String key){try{return (String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,key);}catch(Exception ignored){return "";}}
}
