package app.inairos.toolkit;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Draft-only appearance editor. Never opens, saves, clears or exports a drawing. */
final class SketchpadSettingsModel {
    interface Store { boolean save(int[] values); void push(); }
    private final Store store;private final Executor io,ui;
    private int[] saved,draft;private boolean saving,closed;private Runnable listener;
    private String notice="";
    SketchpadSettingsModel(Context context,int[] restored){
        this(AppPreferences.getSketchSettings(context),restored,new Store(){
            final Context app=context.getApplicationContext();
            public boolean save(int[] v){return AppPreferences.saveSketchSetupSettings(app,v);}
            public void push(){PrivilegeBridge.get(app).setSketchSettings(AppPreferences.getSketchSettings(app));}
        },Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"sketch-setup-save");t.setDaemon(true);return t;}),
                task->new Handler(Looper.getMainLooper()).post(task));
    }
    SketchpadSettingsModel(int[] current,int[] restored,Store store,Executor io,Executor ui){
        this.store=store;this.io=io;this.ui=ui;saved=normalize(current);draft=normalize(restored==null?current:restored);
    }
    static int[] normalize(int[] values){
        int[] v=AppPreferences.defaultSketchSettings();
        if(values!=null&&values.length==7)v=values.clone();
        v[0]=Math.max(1,Math.min(40,v[0]));v[1]=Math.max(4,Math.min(64,v[1]));
        v[2]|=0xFF000000;v[3]|=0xFF000000;v[4]=Math.max(0,Math.min(5,v[4]));v[5]=v[5]==0?0:1;v[6]=v[6]==0?0:1;return v;
    }
    void listen(Runnable changed){listener=changed;}
    int[] values(){return draft.clone();}
    boolean busy(){return saving;}
    boolean dirty(){for(int i:new int[]{0,1,2,3,6})if(draft[i]!=saved[i])return true;return false;}
    boolean shakeToClear(){return draft[6]!=0;}
    SketchpadSettingsState state(){return new SketchpadSettingsState(draft[0],draft[1],draft[2],draft[3],shakeToClear(),dirty(),saving);}
    void change(int index,int value){if(closed||saving||!(index==0||index==1||index==2||index==3||index==6))return;
        int[] next=draft.clone();next[index]=value;draft=normalize(next);changed();}
    void resetDraft(){if(closed||saving)return;int[] defaults=AppPreferences.defaultSketchSettings();
        for(int i:new int[]{0,1,2,3,6})draft[i]=defaults[i];changed();}
    void apply(){
        if(closed||saving||!dirty())return;
        int[] intended=draft.clone();saving=true;changed();
        try{io.execute(()->{
            boolean result;try{result=store.save(intended.clone());}catch(RuntimeException failure){result=false;}
            final boolean success=result;ui.execute(()->{
                saving=false;if(success){saved=intended;try{store.push();}catch(RuntimeException ignored){}}
                notice=success?"Sketchpad settings saved":"Could not save Sketchpad settings. Please try again.";
                if(!closed)changed();
            });
        });}catch(RuntimeException rejected){saving=false;notice="Could not save Sketchpad settings. Please try again.";changed();}
    }
    String takeNotice(){String text=notice;notice="";return text;}
    void close(){closed=true;listener=null;if(io instanceof ExecutorService service)service.shutdown();}
    private void changed(){if(listener!=null)listener.run();}
}
