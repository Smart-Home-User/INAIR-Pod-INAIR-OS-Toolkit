package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

/** Detached native artwork, synthetic saved mode only. No actual credentials or access probes. */
public final class WidgetAccessPreviewInstrumentation extends Instrumentation {
    private int checks,reads;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&Build.VERSION.SDK_INT==35&&android.os.Process.myUid()>=10000,"Owned ordinary-UID API35 emulator only");
        check(!ControlOverlayService.isRunning()&&!rikka.shizuku.Shizuku.pingBinder(),"No actual backend/controller");
        Field singleton=PrivilegeBridge.class.getDeclaredField("instance");singleton.setAccessible(true);Object before=singleton.get(null);
        Throwable[] error={null};runOnMainSync(()->{try{exercise();}catch(Throwable failure){error[0]=failure;}});
        if(error[0]!=null)throw error[0];
        check(singleton.get(null)==before&&!ControlOverlayService.isRunning(),"Preview did not create a connection owner or service");
        check(reads>0,"Saved-mode-only guarded reads exercised");
        result.putString("result","PASS: "+checks+" read-only access preview checks; Root/Shizuku/invalid saved modes, native artwork and status, six sizes, no loading placeholder, clicks inert, no key/store writes, launches, broadcasts, backend or service operations");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}}
    private Context context(String mode){return new ContextWrapper(getTargetContext()){
        @Override public Context getApplicationContext(){return this;}
        @Override public SharedPreferences getSharedPreferences(String name,int flags){
            check("inair_os_toolkit".equals(name),"Only ordinary saved-mode store may be read");
            return (SharedPreferences)Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),new Class<?>[]{SharedPreferences.class},(proxy,method,args)->{
                check(method.getName().equals("getString")&&args!=null&&"privilege_mode".equals(args[0]),"No credentials, full reads or writes: "+method.getName());
                reads++;return mode;
            });
        }
        @Override public void startActivity(Intent request){throw new AssertionError("No Activity launch");}
        @Override public ComponentName startService(Intent request){throw new AssertionError("No service start");}
        @Override public ComponentName startForegroundService(Intent request){throw new AssertionError("No foreground service start");}
        @Override public boolean bindService(Intent request,ServiceConnection connection,int flags){throw new AssertionError("No service bind");}
        @Override public void sendBroadcast(Intent request){throw new AssertionError("No broadcast");}
    };}
    private void exercise()throws Exception{
        File directory=new File(getTargetContext().getExternalFilesDir(null),"access-preview-tests");check(directory.isDirectory()||directory.mkdirs(),"Create own render directory");
        for(String mode:new String[]{"SHIZUKU","ROOT","NONE","bad-mode"}){
            Context c=context(mode);PodAccessView view=WidgetPreviewDialog.accessPreview(c);boolean root=mode.equals("ROOT");
            check(has(view,"Shizuku & Root")&&has(view,"Shizuku")&&has(view,"Root"),"Reuse actual controls header and tabs");
            check(has(view,"Selected mode · "+(root?"Root":"Shizuku")),"Saved mode shown without false connection claim");
            check(has(view,"Connection not checked")&&has(view,"Read-only preview"),"Preview status explicit");
            check(!has(view,"Loading controls…")&&!has(view,"Toolkit · Connected")&&!has(view,"Toolkit · Not connected"),"No indefinite loading or invented live status");
            for(int size:new int[]{208,320,360,416,624,832}){
                int spec=View.MeasureSpec.makeMeasureSpec(size,View.MeasureSpec.EXACTLY);view.measure(spec,spec);view.layout(0,0,size,size);
                fit(view);Bitmap b=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
                try{view.draw(new Canvas(b));check(b.getPixel(size/2,size/2)!=android.graphics.Color.BLACK,"Widget background drawn");}finally{b.recycle();}
            }
            inert(view);check(has(view,"Selected mode · "+(root?"Root":"Shizuku")),"Clicks cannot change preview mode or status");
            Bitmap frame=WidgetPreviewDialog.previewFrame(c,WidgetPages.CONTROLS);
            try{check(frame.getWidth()==416&&frame.getHeight()==416,"Actual Activity frame dispatch returns bounded native controls");
                if(mode.equals("ROOT")||mode.equals("SHIZUKU"))try(FileOutputStream output=new FileOutputStream(new File(directory,mode.toLowerCase()+".png"))){check(frame.compress(Bitmap.CompressFormat.PNG,100,output),"Render saved");}
            }finally{frame.recycle();}
        }
        PodAccessState live=new PodAccessState(),preview=new PodAccessState();preview.preview=true;
        check(!PodAccessView.signature(live).equals(PodAccessView.signature(preview)),"Presentation flag participates in redraw signature");
    }
    private boolean has(View view,String text){if(view instanceof TextView label&&label.getText().toString().equals(text))return true;if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)if(has(group.getChildAt(i),text))return true;return false;}
    private void inert(View view){check(!(view instanceof EditText),"No key editor");if(view instanceof Button button)button.performClick();if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)inert(group.getChildAt(i));}
    private void fit(View view){if(view instanceof TextView label&&label.getLayout()!=null){for(int i=0;i<label.getLineCount();i++)check(label.getLayout().getEllipsisCount(i)==0,"No text truncation: "+label.getText());check(label.getLayout().getHeight()<=label.getHeight()+1,"Text stays within height: "+label.getText());}if(view instanceof ViewGroup group)for(int i=0;i<group.getChildCount();i++)fit(group.getChildAt(i));}
    private void check(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
}
