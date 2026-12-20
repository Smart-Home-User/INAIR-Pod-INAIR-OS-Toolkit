package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.*;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.lang.reflect.*;
import static app.inairos.toolkit.LgRemotePanel.*;

final class Checks1139 {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static File folder(Instrumentation test){
        var dir=new File(test.getTargetContext().getExternalFilesDir(null),"audit/1139");
        check(dir.isDirectory() || dir.mkdirs(),"preview directory");
        return dir;
    }
    static String ir(Instrumentation test)throws Exception{
        Context app=test.getTargetContext();
        File source=new File(app.getExternalFilesDir(null),"audit/ir1136/fixture.bin");
        byte[] data=java.nio.file.Files.readAllBytes(source.toPath());
        IrExtStore.verify(data);
        var tv=IrRemotes.add(app,"LG test",IrRemotes.Kind.TV);
        var ref=new AtomicReference<LgRemoteController>();
        try {
            var profiles=IrExtCatalog.read(data,2,tv,()->true);
            var lg=profiles.stream().filter(p->p.source().label().equals("LG Profile 11224")).findFirst().orElseThrow();
            check(lg.buttons().get("left").equals(lg.buttons().get("vol_down")) &&
                    lg.buttons().get("right").equals(lg.buttons().get("vol_up")),"original LG aliases");
            var clean=tv.missing(lg);
            check(!clean.containsKey("left") && !clean.containsKey("right"),"LG maps volume to D-pad");
            check(clean.containsKey("vol_up") && clean.containsKey("up"),"non-conflicting keys remain");
            int conflicts=0,lgCount=0;
            for(var p:profiles){
                var missing=tv.missing(p);
                boolean conflict=false;
                for(String k:List.of("left","right","up","down","ok")){
                    var signal=p.buttons().get(k);
                    if(signal!=null && (signal.equals(p.buttons().get("vol_down")) || signal.equals(p.buttons().get("vol_up")))){
                        check(!missing.containsKey(k),"alias imported "+p.source().label());
                        conflict=true;
                    }
                }
                if(conflict){conflicts++;if(p.source().label().startsWith("LG "))lgCount++;}
                for(String k:List.of("play_pause","stop","forward","rewind","next","previous"))
                    check(!missing.containsKey(k),"invented media");
            }
            check(lgCount==16 && conflicts==1273,"catalog count "+lgCount+"/"+conflicts);
            var original=new IrRemotes.Remote("sample","Sample",IrRemotes.Kind.TV);
            original.codes.put("vol_up",IrCodec.store(lg.buttons().get("up").pulses()));
            check(!original.missing(lg).containsKey("up"),"saved volume collision");
            check(IrRemotes.editMatched(app,tv,lg),"new fill");
            for(String key:List.of("left","right")){
                check(IrRemotes.saveOnlineButton(app,IrRemotes.find(app,tv.id),key,lg.buttons().get(key),false),"seed old "+key);
            }
            var saved=IrRemotes.find(app,tv.id);
            check(IrDpad.review(saved).size()==2,"detect both legacy aliases");
            IrExtStore.clear(app.getNoBackupFilesDir());
            try(var stream=new DataInputStream(new ByteArrayInputStream(data))){
                IrExtStore.load(app.getNoBackupFilesDir(),true,(url,start,n,out,live)->{
                    byte[] part=new byte[n];stream.readFully(part);out.write(part);
                },()->true);
            }
            test.runOnMainSync(()->{
                var c=new LgRemoteController(app,()->{},(w,p,h,n)->{throw new IOException();});
                ref.set(c);c.visible(true);c.open(tv.id);c.irReviewDpad(saved);
            });
            var c=ref.get();
            check(c.frame().rows()[0].contains("Left") && c.frame().rows()[1].contains("Right"),"review both");
            Checks1118.shot(test,app,folder(test),c.frame(),"review");
            Checks1118.act(test,c,FIRST);
            for(int i=0;i<300 && c.frame().title().equals("Searching IRext");i++)SystemClock.sleep(60);
            check(c.frame().keys()[0]==IR_TRY && c.frame().keys()[TRY_SAVE]==0,"test before repair "+c.frame().title());
            Checks1118.shot(test,app,folder(test),c.frame(),"alternative");
            var options=IrDpad.alternatives(saved,"left",profiles);
            check(!options.variants().isEmpty(),"alternatives");
            for(var v:options.variants()) check(!v.signal().equals(lg.buttons().get("vol_down"))
                    && !v.signal().equals(lg.buttons().get("vol_up")),"exclude shared codes");
            test.runOnMainSync(()->c.irCommand(saved,new IrBrandGroups.Brand("D-pad",List.of()),options,0,true,()->{}));
            Checks1118.act(test,c,TRY_SAVE);
            check(c.frame().title().equals("Replace Left?") && IrRemotes.sameRecording(saved,IrRemotes.find(app,tv.id)),"confirm first");
            Checks1118.act(test,c,FIRST);
            var fixed=IrRemotes.find(app,tv.id);
            check(IrDpad.review(fixed).keySet().equals(Set.of("right")),"only Left fixed");
            for(String k:saved.codes.keySet()) if(!k.equals("left"))check(saved.codes.get(k).equals(fixed.codes.get(k)),"kept "+k);
            media();
            return profiles.size()+" TV profiles, "+conflicts+" alias profiles, LG review, single replacement, media";
        } finally {
            if(ref.get()!=null)test.runOnMainSync(()->ref.get().visible(false));
            IrRemotes.delete(app,tv.id);
            IrExtStore.clear(app.getNoBackupFilesDir());
        }
    }

    private static void media(){
        int[] keys=new int[LENGTH];keys[0]=IR_MEDIA;
        String[] order={"play_pause","previous","next","rewind","forward","stop"};
        var host=new Checks1116.FakeHost();
        host.remote=new IrRemotes.Remote("sample","remote",IrRemotes.Kind.TV);
        var session=new IrSession(host);
        for(int i=0;i<order.length;i++){
            int slot=IrFace.slotAt(keys,i==5?IrFace.STOP_X:MediaWidgetLayout.x(i+1,0),
                    i==5?IrFace.STOP_Y:MediaWidgetLayout.y(i+1,0));
            check(order[i].equals(IrFace.key(IR_MEDIA,slot)),"media coordinate "+order[i]);
            int[] signal=new IrTvMatches.Signal(true,0x0707,i+1).pulses();
            host.remote.codes.put(order[i],IrCodec.store(signal));
            session.down(order[i]);session.up(order[i]);
            check(host.sent.size()==i+1 && Arrays.equals(host.sent.get(i),host.remote.code(order[i])),"send "+order[i]);
        }
        host.remote.codes.put("play_pause.hold",IrCodec.store(new IrTvMatches.Signal(true,0x0707,19).pulses()));
        session.down("play_pause");session.up("play_pause");
        check(Arrays.equals(host.sent.get(6),host.remote.code("play_pause")),"tap Play");
        session.down("play_pause");host.delayed.get(0).run();session.up("play_pause");
        check(host.sent.size()==8 && Arrays.equals(host.sent.get(7),host.remote.code("play_pause.hold")),"only Pause on hold");
        host.remote.codes.clear();
        session.link();session.down("play_pause");
        check(session.view().line1().contains("Play/Pause"),"toggle prompt");
        host.learning.learned(new IrTvMatches.Signal(true,0x0707,7).pulses());
        check(session.view().line2().contains("Skip") && session.view().line1().contains("Pause"),"pause prompt");
        session.link();
        check(host.remote.has("play_pause") && !host.remote.has("play_pause.hold"),"toggle only");
        session.stop();
    }

    private static void set(Object target,String name,Object value)throws Exception{
        Field field=target.getClass().getDeclaredField(name);
        field.setAccessible(true);field.set(target,value);
    }
    private static void shot(Instrumentation test,View v,String name)throws Exception{
        Bitmap b=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);
        v.draw(new Canvas(b));
        try(var out=new FileOutputStream(new File(folder(test),name+".png"))){
            check(b.compress(Bitmap.CompressFormat.PNG,100,out),"preview");
        }finally{b.recycle();}
    }

    static String progress(Instrumentation test)throws Exception{
        var app=test.getTargetContext();
        Activity activity=test.startActivitySync(new Intent(app,SettingsHubActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        var error=new AtomicReference<Throwable>();
        var holder=new AtomicReference<LinearLayout>();
        var owner=ShizukuBuildInstaller.get(activity);
        try{
            test.runOnMainSync(()->{try{
                var chooser=new ShizukuBuildChooser(activity,new ShizukuBuildChooser.Host(){
                    public boolean helperReady(){return false;}
                    public boolean rootHelperReady(){return false;}
                    public boolean shizukuSelected(){return false;}
                    public PrivilegeBridge bridge(){return null;}
                    public Activity activity(){return activity;}
                    public void openPage(String url){throw new AssertionError("external URL");}
                    public int maxDialogHeight(){return 800;}
                });
                LinearLayout layout=new LinearLayout(activity);
                layout.setOrientation(LinearLayout.VERTICAL);
                layout.setBackgroundColor(PodUi.SURFACE_RAISED);layout.setPadding(16,16,16,16);
                holder.set(layout);
                layout.addView(chooser,new LinearLayout.LayoutParams(-1,-2));
                var row=new UpdateActivity.CheckRow(activity);
                layout.addView(row,new LinearLayout.LayoutParams(-1,-2));
                activity.setContentView(layout);
                set(owner,"phase",ShizukuBuildInstaller.Phase.DOWNLOADING);
                set(owner,"jobBuild",chooser.selectedBuild());
                set(owner,"message","Checking saved APK…");
                chooser.changed();
                check(chooser.findViewWithTag("shizuku-download").getVisibility()==View.GONE,"no download for cache check");
                long now=SystemClock.elapsedRealtime();
                var transfer=new ShizukuBuildInstaller.Transfer(8000000,now-13000);
                check(transfer.read(now).time().contains("Connecting"),"connection");
                transfer.written(24000,now);
                check(transfer.read(now).time().contains("Estimating"),"small sample");
                transfer.written(4960000,now);
                check(transfer.read(now).percent()==62 && transfer.read(now).time().contains("8 s"),"ETA");
                check(transfer.read(now+2600).time().contains("Waiting"),"stalled");
                set(owner,"transfer",transfer);set(owner,"message","Downloading");chooser.changed();
                row.begin();
            }catch(Throwable t){error.set(t);}});
            if(error.get()!=null)throw new AssertionError(error.get());
            SystemClock.sleep(1200);
            test.runOnMainSync(()->{try{
                var layout=holder.get();
                var chooser=(ShizukuBuildChooser)layout.getChildAt(0);
                var row=(UpdateActivity.CheckRow)layout.getChildAt(1);
                check(((TextView)row.getChildAt(1)).getText().toString().contains("elapsed"),"metadata clock");
                var meter=(ShizukuDownloadView)chooser.findViewWithTag("shizuku-download");
                TextView action=chooser.findViewWithTag("shizuku-build-primary");
                TextView status=chooser.findViewWithTag("shizuku-build-status");
                check(status.getText().toString().replace('\u00a0',' ').contains("4.96 of 8.00 MB") && action.isEnabled()
                        && action.getText().toString().equals("Cancel"),"bytes and cancel "+status.getText());
                for(int w:new int[]{300,680}){
                    layout.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                    layout.layout(0,0,w,layout.getMeasuredHeight());
                    View pct=meter.getChildAt(1),eta=meter.getChildAt(2);
                    check(meter.getChildAt(0).getWidth()>=128 && pct.getRight()<=meter.getWidth(),"bar fits");
                    check(w==300?eta.getTop()>=pct.getBottom():eta.getLeft()>pct.getRight(),"time placement");
                    shot(test,layout,"progress-"+w);
                }
                row.stop();
                check(row.getVisibility()==View.GONE,"clock stopped");
                layout.removeView(chooser);layout.addView(chooser,0);
                check(status.getText().toString().contains("4.96"),"reopen");
                var transfer=owner.transfer();
                long now=SystemClock.elapsedRealtime();
                transfer.written(8000000,now);
                check(transfer.read(now).percent()==99,"finish before verification");
                var show=ShizukuBuildInstaller.class.getDeclaredMethod("showTransfer",int.class,ShizukuBuildInstaller.Transfer.class);
                show.setAccessible(true);
                var gen=ShizukuBuildInstaller.class.getDeclaredField("generation");gen.setAccessible(true);
                int job=gen.getInt(owner);
                show.invoke(owner,job,null);
                check(meter.getVisibility()==View.GONE && status.getText().toString().contains("Verifying"),"handoff");
                action.performClick();
                show.invoke(owner,job,transfer);
                check(!owner.busy() && owner.transfer()==null && meter.getVisibility()==View.GONE,"cancel retires stale sample");
            }catch(Throwable t){error.set(t);}});
            if(error.get()!=null)throw new AssertionError(error.get());
            return "Shizuku bytes, ETA, waiting, reattach, verification, cancel, stale job, narrow and wide, metadata clock";
        }finally{test.runOnMainSync(activity::finish);}
    }
}
