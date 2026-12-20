package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import java.io.*;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static app.inairos.toolkit.LgRemotePanel.*;

final class Checks1138 {
    private static void check(boolean ok,String why){ if(!ok)throw new AssertionError(why); }
    private static void shot(Instrumentation test,Frame frame,String name){
        Context app=test.getTargetContext();
        File dir=new File(app.getExternalFilesDir(null),"audit/ir1138");
        check(dir.isDirectory() || dir.mkdirs(),"shots");
        Checks1118.shot(test,app,dir,frame,name);
    }
    static String run(Instrumentation test,boolean live) throws Exception{
        Context app=test.getTargetContext();
        File dir=app.getNoBackupFilesDir();
        check(IrExtStore.clear(dir),"fresh QA catalog");
        var tv=IrRemotes.add(app,"QA TV",IrRemotes.Kind.TV);
        check(tv!=null,"TV");
        var ref=new AtomicReference<LgRemoteController>();
        if(live){
            test.startActivitySync(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            test.waitForIdleSync();SystemClock.sleep(1500);
        }
        test.runOnMainSync(()->{
            var c=new LgRemoteController(app,()->{},(w,p,h,n)->{throw new IOException();});
            ref.set(c);c.visible(true);c.open(tv.id);c.irMatchStart(tv);
        });
        var c=ref.get();
        try{
            if(live)return network(test,c,tv);
            File fixture=new File(app.getExternalFilesDir(null),"audit/ir1136/fixture.bin");
            try(DataInputStream in=new DataInputStream(new FileInputStream(fixture))){
                IrExtStore.load(dir,true,(url,start,n,out,keep)->{
                    byte[] part=new byte[n];in.readFully(part);out.write(part);
                },()->true);
            }
            test.runOnMainSync(()->c.irMatchStart(tv));
            check(Arrays.asList(c.frame().rows()).contains("Remove saved catalog"),"Unclear catalog removal");
            shot(test,c.frame(),"catalog");
            Checks1118.act(test,c,THIRD);
            check(c.frame().keys()[0]==GUIDE && c.frame().input().equals("Remove"),"explicit removal");
            shot(test,c.frame(),"remove");
            Checks1118.act(test,c,NAVIGATE);
            check(IrExtStore.cached(dir),"Back must preserve catalog");
            Checks1118.act(test,c,THIRD);
            Checks1118.act(test,c,DEVICE);
            check(!IrExtStore.cached(dir) && IrRemotes.find(app,tv.id)!=null,"remove only catalog");
            test.runOnMainSync(()->c.irMatchStart(tv));
            check(c.frame().input().equals("Download"),"ask before downloading again");
            meter(test,c,dir,fixture);
            return "remove and back, re-download consent, 3 ranges, percent, ETA, stall, verify, update check, cancel, stale frame";
        }finally{
            test.runOnMainSync(()->c.visible(false));
            IrRemotes.delete(app,tv.id);IrExtStore.clear(dir);
        }
    }

    private static void meter(Instrumentation test,LgRemoteController c,File dir,File fixture)throws Exception{
        long[] now={0};
        IrCatalogProgress p=new IrCatalogProgress(true,()->now[0]);
        check(p.read().percent()==0 && p.read().status().contains("Connecting"),"connect");
        var method=LgRemoteController.class.getDeclaredMethod("catalogProgress",boolean.class,Runnable.class);
        method.setAccessible(true);
        var fn=new AtomicReference<IrCatalogProgress>();
        Runnable back=()->c.visible(false);
        test.runOnMainSync(()->{
            try{fn.set((IrCatalogProgress)method.invoke(c,true,back));}catch(Exception ex){throw new AssertionError(ex);}
        });
        Frame start=c.frame();
        int cancel=start.keys()[DEVICE];
        check(cancel!=0 && slot(start.keys(),208,335)==DEVICE,"cancel target");
        try(DataInputStream in=new DataInputStream(new FileInputStream(fixture))){
            int[] at={0};
            IrExtStore.Fetch source=(url,offset,n,out,keep)->{
                int rest=n;
                byte[] buf=new byte[16384];
                while(rest>0){
                    int size=Math.min(rest,buf.length);
                    in.readFully(buf,0,size);
                    now[0]+=50;
                    out.write(buf,0,size);
                    rest-=size;
                    at[0]+=size;
                    check(p.read().percent()==Math.min(99,(long)at[0]*100/IrExtStore.SIZE),"actual cumulative percent");
                    if(at[0]>IrExtStore.SIZE/2 && at[0]-size<=IrExtStore.SIZE/2){
                        check(p.read().status().startsWith("About"),"time estimate");
                        shot(test,start.withProgress(p.read()),"download");
                        now[0]+=3000;
                        check(p.read().status().startsWith("Waiting"),"suppress stale estimate");
                    }
                }
            };
            IrExtStore.load(dir,true,p.counting(fn.get().counting(source)),()->true);
        }
        check(p.read().percent()==99 && p.read().status().startsWith("Verifying"),"no early 100%");
        p.verified();fn.get().verified();
        check(p.read().percent()==100,"completion");
        SystemClock.sleep(550);
        check(c.frame().progress().percent()==100 && c.frame().keys()[DEVICE]==cancel,"stable button");
        shot(test,c.frame(),"verified");
        test.runOnMainSync(()->c.act(cancel));
        SystemClock.sleep(410);
        check(c.frame().progress()==null,"cancel must not revive progress");
        test.runOnMainSync(()->{
            c.visible(true);
            try{fn.set((IrCatalogProgress)method.invoke(c,false,back));}catch(Exception e){throw new AssertionError(e);}
        });
        SystemClock.sleep(1150);
        check(c.frame().progress().percent()<0 && c.frame().progress().status().contains("elapsed"),"update activity");
        shot(test,c.frame(),"checking");
        Checks1118.act(test,c,DEVICE);
    }
    private static IrBrandGroups.Model model(String name,Map<String,IrTvMatches.Signal> buttons){
        return new IrBrandGroups.Model(new IrTvMatches.Profile(new IrTvMatches.Source(
                "Sample "+name,"Sample/"+name,"QA"),buttons),name,0);
    }

    static String matches(Instrumentation test)throws Exception{
        Context app=test.getTargetContext();
        var power=new IrTvMatches.Signal(true,0x707,2);
        var a=new IrTvMatches.Signal(true,0x707,7);
        var b=new IrTvMatches.Signal(true,0x707,8);
        var other=new IrTvMatches.Signal(true,0x707,9);
        var brand=new IrBrandGroups.Brand("Sample",List.of(
            model("Profile A",Map.of("power",power,"vol_up",a,"up",new IrTvMatches.Signal(true,0x707,11),"play_pause",b)),
            model("Profile B",Map.of("power",power,"vol_up",b,"up",new IrTvMatches.Signal(true,0x707,12),"play_pause",a)),
            model("Profile C",Map.of("power",other,"vol_up",b,"down",other))));
        var powerCommand=IrBrandGroups.commands(brand).get(0);
        for(int page:new int[]{CONTROLS,NAV,IR_MEDIA}){
            var temp=IrRemotes.add(app,"QA Television",IrRemotes.Kind.TV);
            check(temp!=null,"add");
            var ref=new AtomicReference<LgRemoteController>();
            try{
                check(IrRemotes.saveCapture(app,temp,"power",IrCapture.recorded(other.pulses(),38500)),"seed power");
                check(IrRemotes.saveCapture(app,IrRemotes.find(app,temp.id),"power.hold",IrCapture.recorded(a.pulses(),38000)),"seed hold");
                var r=IrRemotes.find(app,temp.id);
                var matches=IrBrandGroups.sharing(brand,"power",power,r);
                check(matches.models().size()==2,"only matching power");
                var follow=IrBrandGroups.followUp(matches,r);
                check(follow!=null && follow.key().equals("vol_up") && follow.variants().size()==2,"useful second test");
                test.runOnMainSync(()->{
                    var c=new LgRemoteController(app,()->{},(w,p,h,n)->{throw new IOException();});
                    ref.set(c);c.visible(true);c.open(r.id);
                });
                var c=ref.get();
                if(page!=CONTROLS)Checks1118.act(test,c,page==NAV?NAVIGATE:MEDIA);
                check(c.frame().keys()[0]==page,"starting page "+page);
                Checks1118.act(test,c,IR_LINK);
                Checks1118.act(test,c,SECOND);
                test.runOnMainSync(()->c.irCommand(r,brand,powerCommand,0,false,()->{}));
                check(c.frame().keys()[TRY_SAVE]==0,"untested");
                test.runOnMainSync(()->c.irCommand(r,brand,powerCommand,0,true,()->{}));
                check(c.frame().input().contains("Save options"),"tested power offers choices");
                Checks1118.act(test,c,TRY_SAVE);
                check(c.frame().rows()[0].equals("Save Power only") && c.frame().rows()[1].equals("Add missing buttons"),"both actions");
                if(page==CONTROLS)shot(test,c.frame(),"options");
                Checks1118.act(test,c,SECOND);
                check(c.frame().title().startsWith("2 matching"),"profile choice");
                if(page==CONTROLS)shot(test,c.frame(),"profiles");
                if(page==IR_MEDIA){
                    Checks1118.act(test,c,FIRST);
                    check(c.frame().keys()[0]==IR_TRY && c.frame().keys()[TRY_SAVE]==0,"second test required for that route");
                    test.runOnMainSync(()->c.irCommand(r,matches,follow,1,true,()->{}));
                    Checks1118.act(test,c,TRY_SAVE);
                    Checks1118.act(test,c,SECOND);
                }else{
                    Checks1118.act(test,c,SECOND);
                    check(c.frame().rows().length==2,"no unrelated profile");
                    Checks1118.act(test,c,SECOND);
                }
                check(c.frame().title().equals("Profile B") && c.frame().rows()[0].startsWith("Add 3 "),"accurate count "+Arrays.toString(c.frame().rows()));
                if(page==CONTROLS)shot(test,c.frame(),"confirm");
                check(IrRemotes.sameRecording(r,IrRemotes.find(app,r.id)),"nothing saved early");
                Checks1118.act(test,c,FIRST);
                var saved=IrRemotes.find(app,r.id);
                check(saved.matched.size()==3 && saved.has("up") && saved.has("play_pause") && saved.has("vol_up") && !saved.has("down"),"TV, D-pad, media");
                check(saved.codes.get("power").equals(r.codes.get("power")) && saved.codes.get("power.hold").equals(r.codes.get("power.hold")) && r.carriers.equals(saved.carriers),"tap and hold intact");
                check(IrCodec.store(b.pulses()).equals(saved.codes.get("vol_up")) &&
                        !IrCodec.store(a.pulses()).equals(saved.codes.get("vol_up")),"right profile in 16 us storage");
                check(c.frame().keys()[0]==page && c.frame().ir()!=null && c.frame().ir().note().contains("3 buttons added"),"returned page "+page);
                if(page==IR_MEDIA)shot(test,c.frame(),"returned");
                var single=new IrBrandGroups.Brand("Sample",List.of(brand.models().get(1)));
                var vol=IrBrandGroups.commands(single).stream().filter(cmd->cmd.key().equals("vol_up")).findFirst().orElseThrow();
                test.runOnMainSync(()->c.irCommand(saved,single,vol,0,true,()->{}));
                check(c.frame().input().equals("Already saved") && c.frame().keys()[TRY_SAVE]==0,"same command after storage rounding");
                test.runOnMainSync(()->c.irConfirmMatch(r,brand.models().get(0).profile(),()->{}));
                Checks1118.act(test,c,FIRST);
                check(c.frame().title().equals("Couldn’t add buttons") && IrRemotes.sameRecording(saved,IrRemotes.find(app,r.id)),"stale save rejected");
            }finally{
                if(ref.get()!=null)test.runOnMainSync(()->ref.get().visible(false));
                IrRemotes.delete(app,temp.id);
            }
        }
        return "ambiguous Power, second test or manual choice, existing taps/holds, count, successful TV, navigation and media return and stale changes";
    }

    private static String network(Instrumentation test,LgRemoteController c,IrRemotes.Remote tv)throws Exception{
        Checks1118.act(test,c,DEVICE);
        Frame downloading=c.frame();
        check(downloading.progress()!=null,"started transfer");
        long end=SystemClock.elapsedRealtime()+95000;
        int last=-1,steps=0;
        while(SystemClock.elapsedRealtime()<end){
            Frame f=c.frame();
            if(f.progress()==null)break;
            check(f.keys()==downloading.keys() && f.progress().percent()>=last,"monotonic progress");
            if(f.progress().percent()!=last)steps++;
            last=f.progress().percent();
            SystemClock.sleep(120);
        }
        check(c.frame().title().equals("TV brands"),"download "+c.frame().title());
        test.runOnMainSync(()->c.irMatchStart(tv));
        Checks1118.act(test,c,SECOND);
        end=SystemClock.elapsedRealtime()+21000;
        while(c.frame().progress()!=null && SystemClock.elapsedRealtime()<end)SystemClock.sleep(100);
        String result=c.frame().title();
        check(result.equals("Up to date")||result.equals("Newer data on GitHub"),result);
        Checks1118.act(test,c,FIRST);
        for(int i=0;i<300 && c.frame().title().equals("Searching IRext");i++)SystemClock.sleep(100);
        check(c.frame().title().equals("TV brands"),"offline reopen");
        return "real UI download "+steps+" position(s), "+result+", offline reopening";
    }
}
