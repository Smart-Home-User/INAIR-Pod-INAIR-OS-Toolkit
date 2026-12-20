package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.ParcelFileDescriptor;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

/** Guard before any power action: only an isolated emulator; all widget/status/pairing data synthetic. */
public final class PodDebuggingAwakeInstrumentation extends Instrumentation {
    static final class FakePower implements PodDebuggingAwakeLease.Power {
        boolean interactive=true,fail;
        int creates,acquires,releases,lastFlags;long timeout;boolean held;
        public boolean interactive(){return interactive;}
        public PodDebuggingAwakeLease.Lock create(int flags){
            if(fail)throw new IllegalStateException("Synthetic failure");creates++;lastFlags=flags;
            return new PodDebuggingAwakeLease.Lock(){
                public boolean held(){return held;}
                public void acquire(long value){held=true;acquires++;timeout=value;}
                public void release(){held=false;releases++;}
            };
        }
    }
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required before fixtures/power");
        main(this::policies);main(this::powerInterruption);artwork();realLease();
        result.putString("result","PASS: visible-page-only bounded INAIR/ordinary flags, renew without extra acquisitions, lifecycle/option/page/stop/privilege/manual sleep/error cleanup, real emulator lock/manual sleep without auto-wake, balanced checkbox and non-overlapping footer at scaled layouts");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}}
    private void policies(){
        Handler handler=new Handler(Looper.getMainLooper());long[] now={100};FakePower power=new FakePower();
        int flags=PodDebuggingAwakeFlags.select("INAIR","Pod",0x10000);
        PodDebuggingAwakeLease lease=new PodDebuggingAwakeLease(handler,()->now[0],power,flags);
        try{
            lease.update(false);check(power.creates==0&&!scheduled(handler,lease),"No idle work");
            lease.update(true);check(lease.active()&&power.timeout==60000&&power.lastFlags==flags,"Exact bounded owned flags");
            for(int i=0;i<12;i++){now[0]+=2500;lease.update(true);}
            check(power.acquires==2,"Health ticks only renew once per thirty seconds");
            power.held=false;lease.update(true);check(power.acquires==3,"Expired lease reconciled while eligible");
            power.interactive=false;lease.update(true);check(!lease.active()&&!power.held&&!scheduled(handler,lease),"Manual sleep releases, no callback");
            int created=power.creates;lease.update(true);check(power.creates==created,"Sleeping page never wakes or reacquires");
            power.interactive=true;lease.update(true);check(lease.active(),"Genuine awake page may resume");
            lease.update(false);check(!lease.active()&&!scheduled(handler,lease),"Leaving removes lease and timer");
            for(int gate=0;gate<7;gate++){
                lease.update(true);boolean enabled=gate!=0,visible=gate!=1,external=gate==3,awake=gate!=4,controller=gate!=5,destroyed=gate==6;
                int page=gate==2?0:9;
                lease.update(WidgetScreenAwakeSettings.shouldHold(enabled,visible,page,external,awake,controller,destroyed));
                check(!lease.active()&&!scheduled(handler,lease),"Every owner gate releases");
            }
            power.fail=true;lease.update(true);check(!lease.active()&&!scheduled(handler,lease),"Failure releases without timer");
            power.fail=false;lease.update(true);lease.close();created=power.creates;lease.update(true);
            check(!lease.active()&&!scheduled(handler,lease)&&power.creates==created,"Closed lease cannot restart");
        }finally{lease.close();}
    }
    private static boolean scheduled(Handler h,PodDebuggingAwakeLease l){try{
        Field f=PodDebuggingAwakeLease.class.getDeclaredField("renew");f.setAccessible(true);return h.hasCallbacks((Runnable)f.get(l));
    }catch(Exception failure){throw new AssertionError(failure);}}
    private void powerInterruption(){
        Handler handler=new Handler(Looper.getMainLooper());long[] now={100};FakePower power=new FakePower();
        PodPowerMenuAwakePolicy policy=new PodPowerMenuAwakePolicy();
        PodDebuggingAwakeLease lease=new PodDebuggingAwakeLease(handler,()->now[0],power,10);
        try{
            lease.update(policy.hold(true,false,false,false,now[0]));
            check(power.acquires==1&&power.releases==0,"Initial page lease");
            for(int i=0;i<35;i++){
                now[0]+=1000;policy.confirmed(now[0]);
                lease.update(policy.hold(true,true,true,true,now[0]));
            }
            check(lease.active()&&power.creates==1&&power.releases==0&&power.acquires==2,
                    "Menu interruption retains same lease beyond old twenty-second timeout, renews normally");
            now[0]+=1500;lease.update(policy.hold(true,true,true,true,now[0]));
            lease.update(policy.hold(true,false,false,false,now[0]));
            check(lease.active()&&power.creates==1&&power.releases==0,"Confirmed dismissal/return does not release/reacquire");
            policy.confirmed(now[0]);now[0]+=PodPowerMenuAwakePolicy.FRESH_MS+1;
            lease.update(policy.hold(true,true,true,true,now[0]));
            check(!lease.active()&&!scheduled(handler,lease),"Uncertain stale menu releases, no renew loop");
            policy.confirmed(now[0]);lease.update(policy.hold(true,true,true,true,now[0]));
            policy.invalidate();lease.update(policy.hold(true,true,true,true,now[0]));
            check(!lease.active(),"Park/cancel invalidation releases");
            for(int gate=0;gate<3;gate++){
                policy.confirmed(now[0]);lease.update(true);
                lease.update(policy.hold(gate!=0,true,gate!=1,gate!=2,now[0]));
                check(!lease.active()&&!scheduled(handler,lease),"Option/page/owner/sleep-lock-shutdown gates release");
            }
        }finally{lease.close();}
    }
    private void artwork(){
        Context fixture=new ContextWrapper(getTargetContext()){
            @Override public SharedPreferences getSharedPreferences(String name,int mode){return getBaseContext().getSharedPreferences("awake_layout_fixture_"+name,mode);}
        };
        PodDebuggingWidget.State state=new PodDebuggingWidget.State();state.message="";state.available=true;state.enabled=1;
        state.ip="198.51.100.42";state.port=45678;state.portKnown=true;state.clientsKnown=true;
        PodWidgetDeckActivity.DeckState snapshot=PodWidgetDeckActivity.DeckState.empty();snapshot.debugging=state;
        AtomicReference<Bitmap> image=new AtomicReference<>();
        main(()->image.set(PodWidgetDeckActivity.renderPageBitmap(fixture,new String[0],"",snapshot,9)));
        Bitmap b=image.get();
        try{
            float center=(291+SketchNavigation.Y-SketchNavigation.CHEVRON_HALF_HEIGHT)/2;
            check(center<350&&Math.abs((center-9-291)-(394-(center+9)))<.01f,"Raised row has equal free-band gaps");
            SafeBitmapText text=SafeBitmapText.get(fixture);RectF label=text.bounds("Keep screen awake on this page",PodDebuggingWidget.AWAKE_TEXT_SIZE,false);
            check(28+text.width("Keep screen awake on this page",PodDebuggingWidget.AWAKE_TEXT_SIZE,false)<=244,"Enlarged single-line label fits its tap row");
            float baseline=center-label.centerY();check(Math.abs((baseline+label.centerY())-center)<.01f,"Text ink centered with checkbox");
            check(baseline+label.bottom<364,"Caption clears footer contact region");
            check(PodDebuggingWidget.at(state.shape(),208,center)==310&&PodDebuggingWidget.at(state.shape(),208,380)==0,"Target follows raised row, not footer");
            check(SketchNavigation.directionAt(174,400,10)==-1,"Footer still navigates");
            for(int[] size:new int[][]{{416,416},{1080,1920},{1920,1080},{2560,1080},{3840,1080},{3840,2160},{960,1080},{1920,2160}}){
                Bitmap scaled=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);Canvas c=new Canvas(scaled);float scale=Math.min(size[0],size[1])/416f;
                c.translate((size[0]-416*scale)/2,(size[1]-416*scale)/2);c.scale(scale,scale);c.drawBitmap(b,0,0,null);scaled.recycle();
            }
            File directory=new File(getTargetContext().getExternalFilesDir(null),"debugging-awake-364");if(!directory.isDirectory()&&!directory.mkdirs())throw new AssertionError("Synthetic image directory");
            try(FileOutputStream out=new FileOutputStream(new File(directory,"raised-checkbox.png"))){check(b.compress(Bitmap.CompressFormat.PNG,100,out),"Synthetic image export");}
            catch(Exception failure){throw new AssertionError(failure);}
        }finally{b.recycle();}
    }
    private void realLease()throws Exception{
        PowerManager power=getTargetContext().getSystemService(PowerManager.class);
        AtomicReference<PodDebuggingAwakeLease> ref=new AtomicReference<>();
        shell("input keyevent 224");await(()->power.isInteractive(),"Emulator awake");
        try{
            main(()->{PodDebuggingAwakeLease l=new PodDebuggingAwakeLease(getTargetContext(),new Handler(Looper.getMainLooper()));ref.set(l);l.update(true);check(l.active(),"Real Android lock acquired");
                check((l.flags&0x10000)==0,"Ordinary emulator never receives INAIR flag");});
            shell("input keyevent 223");await(()->!power.isInteractive(),"Explicit emulator sleep remains possible");
            main(()->{ref.get().update(true);check(!ref.get().active(),"Release after manual sleep");});
            SystemClock.sleep(200);check(!power.isInteractive(),"Release hook cannot automatically wake");
        }finally{main(()->{if(ref.get()!=null)ref.get().close();});shell("input keyevent 224");await(()->power.isInteractive(),"Restore emulator after test");}
    }
    private void shell(String command)throws Exception{try(ParcelFileDescriptor p=getUiAutomation().executeShellCommand(command);java.io.InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(p)){while(in.read()!=-1){}}}
    private static void await(java.util.function.BooleanSupplier ready,String label){long end=SystemClock.uptimeMillis()+5000;while(!ready.getAsBoolean()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(100);check(ready.getAsBoolean(),label);}
    private void main(Runnable work){AtomicReference<Throwable> error=new AtomicReference<>();runOnMainSync(()->{try{work.run();}catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());}
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
}
