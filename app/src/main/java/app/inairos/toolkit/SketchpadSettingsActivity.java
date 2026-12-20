package app.inairos.toolkit;

import android.app.AlertDialog;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Widget Deck's shared sketch editor. Appearance settings still require Save. */
public final class SketchpadSettingsActivity extends ToolkitActivity {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService reader=Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"sketch-preview-read");t.setDaemon(true);return t;});
    private SketchpadSettingsModel model;private SketchpadSettingsView content;private SketchpadLivePreview preview;
    private SketchpadPracticeInput drawing;
    private int practiceTool;
    private record Retained(SketchpadSettingsModel model, SketchpadSettingsView.ToolState tools) {}
    private SketchDocumentStore.Snapshot document;
    private FileObserver observer;private AlertDialog resetDialog,guideDialog,clearDialog;private boolean resumed;private int generation;
    private final Runnable readDocument=this::loadDocument;
    private final SketchShakeDetector shakeDetector = new SketchShakeDetector();
    private SensorManager shakeSensors;
    private boolean shakeListening;
    private final SensorEventListener shakeListener = new SensorEventListener() {
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
        @Override public void onSensorChanged(SensorEvent event) {
            if (!shakeListening || event.values.length < 3) return;
            float x = event.values[0], y = event.values[1], z = event.values[2];
            float gravity = (float) Math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH;
            onSketchAcceleration(gravity, SystemClock.uptimeMillis());
        }
    };
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);getWindow().setStatusBarColor(PodUi.BG);getWindow().setNavigationBarColor(PodUi.BG);
        Retained retained=getLastNonConfigurationInstance() instanceof Retained previous?previous:null;
        model=retained==null
                ? new SketchpadSettingsModel(getApplicationContext(),state==null?null:state.getIntArray("sketch_setup_draft"))
                : retained.model();
        practiceTool=retained==null?0:retained.tools().selected();
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackground(PodUi.pageBackground(this));
        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        Button back=PodUi.backButton(this);back.setOnClickListener(v->onBackPressed());header.addView(back,PodUi.backLayout(this));
        TextView title=PodUi.text(this,"Sketchpad",20,PodUi.TEXT);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        header.addView(title,new LinearLayout.LayoutParams(0,PodUi.dp(this,44),1f));
        preview=new SketchpadLivePreview(this);
        drawing=new SketchpadPracticeInput(this,new SketchpadPracticeInput.Listener(){
            @Override public void practiceStateChanged(){refreshPractice();}
            @Override public void practicePath(float[] points,boolean finished){
                shakeDetector.resetPeaks();
                if (finished) editSketch(() -> preview.path(points, practiceTool, true));
                else preview.path(points, practiceTool, false);
            }
        });
        content=new SketchpadSettingsView(this,preview,new SketchpadSettingsView.Actions(){
            public void brushSize(int v){model.change(0,v);}public void eraserSize(int v){model.change(1,v);}
            public void brushColor(int v){model.change(2,v);}public void backgroundColor(int v){model.change(3,v);}
            public void shake(boolean v){model.change(6,v?1:0);}public void apply(){model.apply();}
            public void reset(){confirmReset();}public void guide(){showGuide();}
            public void practiceToggle(){
                if (!resumed || model.busy()) return;
                content.closeMenus();
                if (!drawing.active()) showDocument(SketchDocumentStore.snapshot(SketchpadSettingsActivity.this));
                drawing.toggle();
            }
            public void practiceTool(int tool){if(!drawing.active()&&tool>=0&&tool<=SketchpadSettingsView.LAST_TOOL){
                practiceTool=tool;
                // A drawing tool lets go of the selected shape, as on the Pod.
                if(tool<2||tool>SketchpadSettingsView.TOOL_SELECT)preview.clearSelection();
                refresh();}}
            public void shapeStyle(SketchShape next){if(!drawing.active()&&next!=null)editSketch(()->preview.setSelectedShape(next));}
            public void shapeAction(int action){
                if(drawing.active())return;
                if(action==PodWidgetDeckWindowView.PRACTICE_DONE){preview.shapeAction(action);refreshPractice();}
                else editSketch(()->preview.shapeAction(action));
            }
            public void saveImage(boolean transparent){
                if(!drawing.active())SketchImageExport.saveAsync(SketchpadSettingsActivity.this,transparent,model.values()[3],true);
            }
            public void practiceUndo(){history(false);}
            public void practiceRedo(){history(true);}
            public void practiceClear(){confirmClear();}
        });
        View guide=content.guideButton();
        content.setGuideCompact(getResources().getConfiguration().screenWidthDp < 400);
        header.addView(guide,new LinearLayout.LayoutParams(-2,PodUi.dp(this,44)));
        header.addView(content.saveButton(),PodUi.headerSaveLayout(this));
        root.addView(PodUi.pageHeader(this,header,back,title,"Shared Pod sketch"));
        PodUi.addFixedSectionGap(root);
        if(retained!=null)content.restoreToolState(retained.tools());
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);refresh();PodUi.immersive(root);
    }
    private void refresh(){if(content==null)return;content.setState(model.state());preview.style(model.values(),practiceTool);refreshPractice();
        if(resumed){String notice=model.takeNotice();if(!notice.isEmpty())Toast.makeText(this,notice,Toast.LENGTH_SHORT).show();}}
    private void refreshPractice(){if(content!=null)content.setSelectedShape(preview.selectedShape(),preview.selectedIndex(),preview.shapeCount(),
            preview.canBringFront(),preview.canSendBack());
        if(content!=null)content.setRecentColors(preview.recentColors());
        if(content!=null)content.setPracticeState(drawing.active(),drawing.ready(),
            preview.hasContent(),preview.canUndo(),preview.canRedo(),drawing.status());
        updateShakeListening();}
    private boolean shakeEnabledForSession() {
        return resumed && drawing.ready() && model.shakeToClear();
    }
    private void updateShakeListening() {
        boolean enabled = shakeEnabledForSession();
        if (enabled == shakeListening) return;
        if (!enabled) {
            shakeListening = false;
            shakeDetector.resetPeaks();
            shakeSensors.unregisterListener(shakeListener);
            return;
        }
        if (shakeSensors == null) shakeSensors = getSystemService(SensorManager.class);
        Sensor sensor = shakeSensors == null ? null : shakeSensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (sensor != null) shakeListening = shakeSensors.registerListener(
                shakeListener, sensor, SensorManager.SENSOR_DELAY_UI, main);
    }
    private void onSketchAcceleration(float gravity, long now) {
        if (!shakeEnabledForSession() || drawing.contactInProgress() || !preview.hasContent() || clearDialog != null) return;
        if (shakeDetector.sample(gravity, now, true)) {
            // Return the Pod to cursor controls so either confirmation action can be selected.
            drawing.stop();
            confirmClear();
        }
    }
    private void showDocument(SketchDocumentStore.Snapshot latest) {
        if (document == latest) return;
        document = latest;
        preview.document(latest.image());
    }
    private void editSketch(Runnable edit) {
        showDocument(SketchDocumentStore.snapshot(this));
        edit.run();
        SketchDocumentStore.Snapshot saved = SketchDocumentStore.saveEdit(this, document, preview.export());
        if (saved == null) {
            document = null;
            showDocument(SketchDocumentStore.snapshot(this));
            Toast.makeText(this,"Sketch changed. Try that edit again.",Toast.LENGTH_SHORT).show();
        } else if (saved != document) {
            document = saved;
            PrivilegeBridge.get(this).setSketchDocument(saved.image());
        }
        refreshPractice();
    }
    private void history(boolean redo) {
        if (drawing.active()) return;
        showDocument(SketchDocumentStore.snapshot(this));
        if (redo ? preview.canRedo() : preview.canUndo()) editSketch(() -> preview.history(redo));
        else refreshPractice();
    }
    private void confirmClear() {
        if (drawing.active() || clearDialog != null) return;
        clearDialog=ToolkitDialog.builder(this).setTitle("Clear the Pod sketch?")
                .setMessage("This clears the sketch in both places. You can undo it here.")
                .setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->editSketch(preview::clear)).create();
        clearDialog.setOnDismissListener(d->clearDialog=null);
        clearDialog.show();
    }
    private void confirmReset(){if(model.busy()||resetDialog!=null)return;
        resetDialog=ToolkitDialog.builder(this).setTitle("Reset Sketchpad settings?")
                .setMessage("Restore the default brush, eraser, canvas background and shake setting. Your drawing is kept. Tap Save to keep it.")
                .setNegativeButton("Cancel",null).setPositiveButton("Reset settings",(d,w)->model.resetDraft()).create();
        resetDialog.setOnDismissListener(d->resetDialog=null);resetDialog.show();}
    static final String GUIDE = "Pick a tool, tap Start drawing, then draw on the Pod.\n\n"
            + "**Brush:** tap for a dot. Hold still while drawing to make the line straight.\n"
            + "**Highlighter:** a wide, see-through stroke in the brush color.\n"
            + "**Fill:** tap an area to fill it with the brush color.\n"
            + "**Shapes:** drag from corner to corner. Choose Select to move, resize, turn or restyle a shape.\n"
            + "**Eraser:** also cuts through shapes.\n\n"
            + "**Change tools:** tap the Pod once with two fingers, pick a tool, then tap Start drawing again.\n\n"
            + "Both screens show the same sketch, and it saves by itself. Tap Save to keep your brush and canvas settings.";
    private void showGuide(){if(guideDialog!=null||drawing.active())return;
        guideDialog=ToolkitDialog.builder(this).setTitle("Sketchpad guide")
                .setMessage(HelpText.of(this,GUIDE))
                .setPositiveButton("Done",null).create();guideDialog.setOnDismissListener(d->guideDialog=null);guideDialog.show();}
    @Override protected boolean hasUnsavedChanges(){return model!=null&&model.dirty();}
    // The Unsaved changes prompt offers Save.
    @Override protected boolean canSaveFromPrompt(){return model!=null;}
    @Override protected boolean saveFromPrompt(){model.apply();return true;}
    @Override protected boolean navigationBusy(){return model!=null&&model.busy();}
    @Override protected boolean closeNavigationMenus(){return content!=null&&content.closeMenus();}
    @Override protected void onResume(){super.onResume();resumed=true;model.listen(this::refresh);refresh();
        observer=new FileObserver(getFilesDir(),FileObserver.CLOSE_WRITE|FileObserver.MOVED_TO|FileObserver.CREATE|FileObserver.DELETE){
            @Override public void onEvent(int event,String path){if(SketchDocumentStore.FILE_NAME.equals(path))main.post(()->{
                if(resumed){main.removeCallbacks(readDocument);main.postDelayed(readDocument,100);}
            });}
        };observer.startWatching();loadDocument();}
    private void loadDocument(){if(!resumed)return;int token=++generation;android.content.Context app=getApplicationContext();
        reader.execute(()->{SketchDocumentStore.Snapshot latest=SketchDocumentStore.snapshot(app);main.post(()->{
            if(resumed&&token==generation&&!isDestroyed()&&!drawing.active()
                    &&latest==SketchDocumentStore.snapshot(app)){showDocument(latest);refreshPractice();}
        });});}
    @Override protected void onPause(){resumed=false;generation++;model.listen(null);if(observer!=null)observer.stopWatching();observer=null;
        drawing.stop();main.removeCallbacks(readDocument);if(content!=null)content.closeMenus();if(resetDialog!=null)resetDialog.dismiss();if(guideDialog!=null)guideDialog.dismiss();if(clearDialog!=null)clearDialog.dismiss();super.onPause();}
    @Override public Object onRetainNonConfigurationInstance(){return new Retained(model,content.toolState());}
    @Override protected void onSaveInstanceState(Bundle state){state.putIntArray("sketch_setup_draft",model.values());super.onSaveInstanceState(state);}
    @Override protected void onDestroy(){generation++;main.removeCallbacksAndMessages(null);reader.shutdown();
        if(observer!=null)observer.stopWatching();observer=null;
        if(content!=null)content.release();if(preview!=null)preview.release();if(model!=null&&!isChangingConfigurations())model.close();super.onDestroy();}
}
