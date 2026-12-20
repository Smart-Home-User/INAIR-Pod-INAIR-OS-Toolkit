package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.MotionEvent;
import java.io.File;
import java.io.FileOutputStream;
import java.util.function.Consumer;

/** Actual controller/render/native-contact contract, synthetic ports only. No shared-service operations. */
public final class PodAccessInlineInstrumentation extends Instrumentation {
    private int checks;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&android.os.Build.VERSION.SDK_INT==35,"Owned API35 emulator only");
        check(!ControlOverlayService.isRunning()&&!PodShizukuAction.running(),"No actual backend");
        Throwable[] error={null};runOnMainSync(()->{try{exercise();}catch(Throwable failure){error[0]=failure;}});if(error[0]!=null)throw error[0];
        result.putString("result","PASS: "+checks+" inline controller/render/typed contact/stale session/selection/boot/navigation checks; no Activity launch, credentials or backend operation");finish(-1,result);
    }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));finish(0,result);}}
    private final class Fake implements PodAccessDeckController.Port {
        Object owner=new Object();boolean selectedRoot,busy;int selects,services,boots,queries,closed;Consumer<String> query,write;
        public Object connection(){return owner;}
        public PodAccessState read(boolean root){PodAccessState s=new PodAccessState();s.root=root;s.selected=root==selectedRoot;s.ready=s.selected;s.rootReady=selectedRoot;
            s.widgetsReady=true;s.controllerRequested=true;s.running=true;s.authorized=true;s.keySaved=true;s.busy=busy;s.canDisableBoot=true;s.status=root?"Root access":"Shizuku running";return s;}
        public void credentials(){}public void select(boolean root){selects++;selectedRoot=root;}
        public void service(int op){services++;}public void bootStatus(Consumer<String> reply){queries++;query=reply;}
        public void boot(boolean enable,Consumer<String> reply){boots++;write=reply;}public void close(){closed++;}
    }
    private final class Surface implements PodAccessDeckController.Host {
        boolean available=true,reject;Object owner;long session,revision;int[] targets;byte[] png;int frames,directories,exits,hidden,backs;
        public boolean available(){return available;}
        public void frame(Object owner,long session,long revision,int[] targets,byte[] png){
            if(reject)throw new IllegalStateException("Synthetic rejected frame");
            check(PodAccessFrame.valid(targets),"Valid targets only");var bitmap=BitmapFactory.decodeByteArray(png,0,png.length);
            check(bitmap!=null&&bitmap.getWidth()==416&&bitmap.getHeight()==416,"Actual416 native UI bitmap");
            check(ink(bitmap,86,46,130,90)>3,"Back icon painted on every frame");
            check(ink(bitmap,286,46,330,90)>3,"Close icon painted on every frame");
            check(ink(bitmap,132,46,284,90)>15,"Page title painted on every frame");bitmap.recycle();
            this.owner=owner;this.session=session;this.revision=revision;this.targets=targets;this.png=png;frames++;
        }
        public void directory(Object owner,long session,long revision){directories++;}
        public void exit(){exits++;}public void hidden(){hidden++;}
        public void back(){backs++;}
        void save(String name)throws Exception{try(FileOutputStream file=new FileOutputStream(new File(getTargetContext().getCacheDir(),"controls426-"+name+".png"))){file.write(png);}}
    }
    private int ink(android.graphics.Bitmap b,int left,int top,int right,int bottom){int count=0;for(int y=top;y<bottom;y++)for(int x=left;x<right;x++){int p=b.getPixel(x,y);if(android.graphics.Color.red(p)>90&&android.graphics.Color.green(p)>90&&android.graphics.Color.blue(p)>90)count++;}return count;}
    private void click(PodAccessDeckController controller,Surface s,int id){controller.action(s.owner,s.session,s.revision,id);}
    private void exercise()throws Exception{
        Context c=new android.view.ContextThemeWrapper(getTargetContext(),R.style.Theme_INAIROSToolkit);Fake port=new Fake();Surface s=new Surface();PodAccessDeckController controller=new PodAccessDeckController(c,port,s);
        controller.open(400,100);check(controller.isOpen()&&s.frames==1&&port.selects==0,"Directory opens custom Shizuku page without selecting");s.save("shizuku");
        long old=s.revision;click(controller,s,401);check(port.selects==0,"Root tab is view-only");s.save("root-unselected");
        controller.action(port.owner,100,old,403);check(port.selects==0,"Stale frame cannot select");
        controller.action(new Object(),s.session,s.revision,403);controller.action(port.owner,101,s.revision,403);check(port.selects==0,"Foreign owner/session cannot select");
        port.busy=true;click(controller,s,403);check(port.selects==0,"Fresh disabled operation rejected");port.busy=false;controller.refresh();
        click(controller,s,403);check(port.selects==1&&port.selectedRoot,"Explicit Use selects Root once");s.save("root");
        int frames=s.frames;controller.refresh();check(s.frames==frames,"Identical status does not repaint/invalidate contacts");
        click(controller,s,404);s.save("root-more");click(controller,s,408);check(port.queries==1,"Boot read once per session");
        int beforeDuplicate=s.frames;controller.open(400,s.session);check(s.frames==beforeDuplicate&&port.queries==1,"Repeated automatic entry does not reset Boot controls or switch viewed profile");
        port.query.accept("installed");s.save("boot");click(controller,s,409);check(port.boots==1,"Explicit guarded boot command");
        click(controller,s,409);check(port.boots==1,"No duplicate boot mutation");port.write.accept("installed");
        click(controller,s,411);s.save("help");click(controller,s,405);check(controller.isOpen(),"Help returns without leaving deck");
        click(controller,s,405);click(controller,s,405);click(controller,s,405);check(!controller.isOpen()&&s.directories==1&&s.backs==1,"Home Back returns to previous widget, not a directory");
        controller.open(400,200);click(controller,s,404);click(controller,s,406);check(controller.isOpen(),"Startup help stays on Pod, no fake Open app action");
        long previousRevision=s.revision;controller.open(400,201);check(s.session==201&&s.revision!=previousRevision,"New helper page session replaces stale open panel");
        controller.visibility(false);int selections=port.selects;controller.action(port.owner,s.session,s.revision,403);check(port.selects==selections,"Closed panel cannot mutate");
        controller.open(401,300);port.owner=new Object();controller.refresh();check(!controller.isOpen(),"New helper invalidates old panel");
        controller.open(401,1);check(controller.isOpen(),"New connection accepts a fresh lower page-session value");
        s.available=false;int cleared=s.directories;controller.refresh();check(!controller.isOpen()&&s.directories==cleared+1,"Availability loss clears stale panel");s.available=true;
        s.reject=true;controller.open(401,2);check(!controller.isOpen(),"Failed frame invalidates panel rather than committing unseen state");s.reject=false;
        controller.open(401,3);click(controller,s,412);check(!controller.isOpen()&&s.exits==1,"Close invokes owned deck exit only");controller.close();check(port.closed==1,"Bounded owner cleanup");

        // The real privileged deck contact route consumes the synthesized duplicate gesture.
        int[] actions={0},generic={0};PodWidgetDeckWindowView view=new PodWidgetDeckWindowView(c,new PodWidgetDeckWindowView.Host(){
            public void onExit(){}public void onMediaAction(String token,int a){}public void onVolume(int a){}public void onWidgetAction(int a){generic[0]++;}
            public void onAccessAction(long token,int id){check(token==70,"Native exact displayed revision");actions[0]=id;}
            public void onHaptic(){}public void onPageChanged(){}public void onVisualChanged(){}
            public void onSketchSettingsChanged(int a,int b,int d,int e,int f,boolean g){}
        });
        view.setEnabledPages(new int[]{0,10});view.showPage(10);int[] shape={1,0,1,402,76,244,340,288};view.setAccessPanel(70,shape);
        view.handleRawPointer(MotionEvent.ACTION_DOWN,200,266);view.handleRawPointer(MotionEvent.ACTION_UP,200,266);check(actions[0]==402,"Physical Pod raw tap reaches typed panel action");
        int genericBefore=generic[0];view.handleRawGesture(200,266,200,266,100);check(generic[0]==genericBefore,"No duplicate directory/global action after raw tap");
        actions[0]=0;view.handleRawPointer(0,200,266);view.setAccessPanel(71,shape);view.handleRawPointer(1,200,266);check(actions[0]==0,"Native changed-frame contact rejected");
        view.showPage(0);view.showPage(10);actions[0]=0;view.handleRawPointer(0,200,266);view.handleRawPointer(1,200,266);check(actions[0]==0,"Leaving page clears old custom targets");view.release();

        check(transaction(IPrivilegedService.Stub.class,"updatePodAccessPanel")==transaction(IPrivilegedService.Stub.class,"getHelperVersion")+1,"Append-only helper transaction");
        check(transaction(IGestureEventCallback.Stub.class,"onPodAccessPanelAction")==transaction(IGestureEventCallback.Stub.class,"onGestureModeTextFeedback")+1,"Append-only callback transaction");
        check(!ControlOverlayService.isRunning()&&!PrivilegeBridge.get(getTargetContext()).isConnected(),"All tests remained synthetic");
    }
    private int transaction(Class<?> type,String name)throws Exception{var field=type.getDeclaredField("TRANSACTION_"+name);field.setAccessible(true);return field.getInt(null);}
    private void check(boolean value,String label){checks++;if(!value)throw new AssertionError(label);}
}
