package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;

import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static app.inairos.toolkit.LgRemotePanel.*;

/** All signals are synthetic. No IR output, internet access or privileged calls. */
final class Checks1128 {
    static void check(boolean ok,String why){ if(!ok)throw new AssertionError(why); }

    static String run(Instrumentation test) throws Exception {
        Context app=test.getTargetContext();
        var dummy=new IrRemotes.Remote("ir:7","Room",IrRemotes.Kind.TV);
        dummy.flip=IrRemotes.FLIP_ALWAYS;
        boolean[] over={false};
        var flip=new IrPageFlip(app,value->over[0]=value);
        test.runOnMainSync(()->flip.update(dummy));
        check(over[0],"Always ignored without USB");
        test.runOnMainSync(()->flip.update(null));
        check(!over[0],"Clear when leaving");
        return verify(test,app);
    }

    static String verify(Instrumentation test,Context app) throws Exception {
        var dir=new File(app.getExternalFilesDir(null),"audit/checks1128");
        check(dir.isDirectory() || dir.mkdirs(),"Preview folder");
        int[] sample=new int[60];
        Arrays.fill(sample,480);
        for(int i=0;i<3;i++){sample[i*20]=1280; sample[i*20+1]=1120; sample[i*20+19]=24000;}
        sample[0]=480;sample[7]=1728;sample[47]=2432;
        var cap=IrCapture.recorded(sample,38500);
        check(cap.questionable(),"Clipped leader");
        var one=cap.oneBurst();
        check(one!=null && one.frequency()==38500 && Arrays.equals(one.pulses(),Arrays.copyOfRange(sample,20,40)),"One unchanged inner burst");
        check(one.oneBurst()==null && IrCapture.recorded(Arrays.copyOf(sample,40),38000).oneBurst()==null,"No single or pair");
        sample[42]=3000;
        check(IrCapture.recorded(sample,38000).oneBurst()==null,"Reject different third burst");
        check(!IrBlaster.acknowledged(null,0),"No USB reply is never a receipt");

        var sig=new IrTvMatches.Signal(true,0x1414,76);
        var alt=new IrTvMatches.Signal(false,0x0212,29);
        var profiles=new ArrayList<IrTvMatches.Profile>();
        for(var source:LegacyIrProfiles.SOURCES)profiles.add(new IrTvMatches.Profile(source,Map.of("power",sig,"up",alt)));
        var example=new IrTvMatches.Source("New Brand R 2026","NewBrand/R.ir","unused");
        var plus=new ArrayList<>(profiles);
        plus.add(new IrTvMatches.Profile(example,Map.of("power",alt)));
        plus.add(new IrTvMatches.Profile(new IrTvMatches.Source("NEW BRAND R 2027","NEW_BRAND/R2.ir","unused"),Map.of("power",sig)));
        var all=IrBrandGroups.group(plus,Map.of("power",sig),true);
        var match=IrBrandGroups.group(plus,Map.of("power",sig),false);
        check(all.size()==13 && match.size()==13,"New brand appears once");
        var brand=all.stream().filter(g->g.name().equals("New Brand")).findFirst().orElseThrow();
        check(brand.models().size()==2 && brand.models().get(1).name().equals("R 2026"),"Multiword brand and model");
        check(match.stream().filter(g->g.name().equals("NEW BRAND")).findFirst().orElseThrow().models().size()==1,"Exclude conflicting model");
        check(all.stream().anyMatch(g->g.name().equals("Continental Edison")),"Multiword label from folder");
        boolean on=AppPreferences.areRemoteCastControlsEnabled(app);
        var store=app.getSharedPreferences(IrRemotes.STORE,Context.MODE_PRIVATE);
        String original=store.getString(IrRemotes.KEY,null), last=store.getString(IrRemotes.LAST,null);
        var ref=new AtomicReference<LgRemoteController>();
        try {
            store.edit().remove(IrRemotes.KEY).remove(IrRemotes.LAST).commit();
            AppPreferences.setRemoteCastControlsEnabled(app,false);
            test.runOnMainSync(()->{
                ref.set(new LgRemoteController(app,()->{},(w,ctx,host,pin)->{throw new java.io.IOException();}));
                ref.get().visible(true);
            });
            var c=ref.get();
            for(var kind:IrRemotes.Kind.values()){
                var row=IrRemotes.add(app,"Check "+kind.label,kind);
                check(row!=null && IrRemotes.update(app,row.id,x->x.flip=IrRemotes.FLIP_ALWAYS),"Create "+kind);
                var r=IrRemotes.find(app,row.id);
                test.runOnMainSync(()->c.open(r.id));
                check(c.flipRemote()!=null && c.flipRemote().flip==IrRemotes.FLIP_ALWAYS,"Controls "+kind);
                var face=c.frame().keys();
                check(slot(face,208,65)==IR_LINK && slot(face,340,110)!=IR_LINK && slot(face,305,144)!=IR_LINK,"Learn target "+kind);
                if(kind==IrRemotes.Kind.TV){
                    var host=new Checks1116.FakeHost();
                    host.remote=r;
                    var learning=new IrSession(host);
                    learning.link();
                    learning.down(IrRemotes.VOL_UP);
                    check("Cancel".equals(learning.view().link()),"Waiting to learn");
                    Checks1118.shot(test,app,dir,c.frame().withIr(learning.view()),"cancel");
                    Checks1118.act(test,c,NAVIGATE);
                    check(slot(c.frame().keys(),208,65)==IR_LINK && slot(c.frame().keys(),340,128)!=IR_LINK,"D-pad learning target");
                    Checks1118.shot(test,app,dir,c.frame(),"nav");
                    Checks1118.act(test,c,NAVIGATE);
                    Checks1118.act(test,c,MEDIA);
                    check(slot(c.frame().keys(),208,65)==IR_LINK && slot(c.frame().keys(),340,128)!=IR_LINK,"Media learning target");
                    Checks1118.shot(test,app,dir,c.frame(),"media");
                    Checks1118.act(test,c,NAVIGATE);
                }
                var picked=new AtomicReference<IrCapture>();
                test.runOnMainSync(()->c.irReview(r,"power",cap,true,picked::set));
                check(c.flipRemote()!=null && c.frame().ir()==null && c.flipRemote().id.equals(r.id),"Review "+kind);
                Checks1118.act(test,c,THIRD);
                check(c.flipRemote()!=null && picked.get()==null,"Confirm only "+kind);
                Checks1118.act(test,c,FIRST);
                check(picked.get()==cap,"Explicit save "+kind);
                Checks1118.act(test,c,DEVICE);
                check(c.flipRemote()==null,"Reset at picker "+kind);
                IrRemotes.delete(app,row.id);
            }
            var row=IrRemotes.add(app,"Living room",IrRemotes.Kind.TV);
            check(IrRemotes.saveCapture(app,row,"power",cap),"Saved synthetic signal");
            var r=IrRemotes.find(app,row.id);
            test.runOnMainSync(()->{c.open(r.id);c.irTestSaved(r,"power");});
            check(Arrays.asList(c.frame().rows()).contains("Test one burst"),"Retest saved recording");
            Checks1118.shot(test,app,dir,c.frame(),"saved");
            var picked=new AtomicReference<IrCapture>();
            test.runOnMainSync(()->c.irReview(r,"power",cap,true,picked::set));
            Checks1118.shot(test,app,dir,c.frame(),"replace");
            int stale=c.frame().keys()[THIRD];
            Checks1118.act(test,c,THIRD);
            Checks1118.shot(test,app,dir,c.frame(),"warning");
            check(c.frame().title().equals("Replace saved button?"),"Destructive warning");
            test.runOnMainSync(()->c.act(stale));
            Checks1118.act(test,c,SECOND);
            check(picked.get()==null && c.flipRemote()!=null,"Back without save");
            int[] again={0};
            test.runOnMainSync(()->c.irRecordingWorked("Yes · replace button","One burst · Power",()->picked.set(one),()->again[0]++,()->{}));
            Checks1118.shot(test,app,dir,c.frame(),"retry");
            Checks1118.act(test,c,SECOND);
            check(again[0]==1 && picked.get()==null,"Retry without save");
            test.runOnMainSync(()->c.irMatchList(r,profiles,true));
            Checks1118.shot(test,app,dir,c.frame(),"brands");
            check(c.frame().rows().length==12,"Two Samsung models under one brand");
            var sams=profiles.stream().filter(p->p.source().label().startsWith("Samsung ")).collect(java.util.stream.Collectors.toList());
            test.runOnMainSync(()->c.irMatchList(r,sams,true));
            Checks1118.act(test,c,FIRST);
            check(c.frame().title().equals("Samsung profiles") && c.frame().rows().length==3,"Samsung submenu");
            Checks1118.shot(test,app,dir,c.frame(),"models");
            Checks1118.act(test,c,FIRST);
            check(c.frame().rows()[0].equals("Power"),"Brand buttons first");
            Checks1118.act(test,c,FIRST);
            check(c.frame().keys()[0]==IR_TRY && c.frame().pages()==1,"One shared command");
            Checks1118.act(test,c,NAVIGATE);
            Checks1118.act(test,c,NAVIGATE);
            Checks1118.act(test,c,SECOND);
            check(c.frame().rows()[0].equals("Test Up"),"Manual test required");
            Checks1118.act(test,c,NAVIGATE);
            check(c.frame().title().equals("Samsung profiles"),"Back to models");
            Checks1118.act(test,c,NAVIGATE);
            check(c.frame().title().equals("TV brands"),"Back to brands");
            var other=new IrTvMatches.Signal(true,0x1414,71);
            var group=IrBrandGroups.group(List.of(sams.get(0),new IrTvMatches.Profile(sams.get(1).source(),
                    Map.of("power",other,"up",alt,"vol_up",sig,"vol_down",alt))),Map.of(),true).get(0);
            var commands=IrBrandGroups.commands(group);
            var power=commands.get(0);
            check(power.variants().size()==2 && commands.size()==4 && commands.get(3).variants().size()==1,"Shared and distinct signals");
            var hubOnly=new IrRemotes.Remote("ir:98","Check hub",IrRemotes.Kind.TV);
            hubOnly.via=IrBlaster.VIA_HUB;
            test.runOnMainSync(()->c.irCommand(hubOnly,group,power,0,false,()->{}));
            check("Test via IR hub".equals(c.frame().volume()),"Explicit hub test label");
            Checks1118.shot(test,app,dir,c.frame(),"hub-command");
            test.runOnMainSync(()->c.irCommand(r,group,power,0,false,()->{}));
            check("Test via USB IR".equals(c.frame().volume()),"USB IR test label");
            int[] controls=c.frame().keys();
            check(valid(controls) && controls[TRY_NEXT]!=0 && controls[TRY_PREVIOUS]==0 && controls[TRY_SAVE]==0,"Test gate");
            check(slot(controls,140,150)==TRY_PREVIOUS && slot(controls,276,150)==TRY_NEXT && slot(controls,208,150)==0
                    && slot(controls,208,215)==TRY_SIGNAL && slot(controls,208,245)==TRY_SAVE,"Distinct touch areas");
            Checks1118.shot(test,app,dir,c.frame(),"previous-next");
            Checks1118.act(test,c,TRY_NEXT);
            check(c.frame().page()==2 && c.frame().keys()[TRY_NEXT]==0 && c.frame().keys()[TRY_SAVE]==0,"Only browse");
            test.runOnMainSync(()->c.act(controls[TRY_SIGNAL]));
            check(c.frame().keys()[0]==IR_TRY,"Ignore stale test");
            Checks1118.act(test,c,TRY_PREVIOUS);
            test.runOnMainSync(()->c.irCommand(r,group,power,1,true,()->{}));
            check(c.frame().keys()[TRY_SAVE]!=0,"Save only after test");
            Checks1118.shot(test,app,dir,c.frame(),"tested");
            Checks1118.act(test,c,TRY_SAVE);
            check(c.frame().rows()[0].equals("Save Power only"),"Profile or button choice");
            Checks1118.act(test,c,FIRST);
            check(c.frame().title().equals("Replace Power?"),"Manual overwrite must be explicit");
            Checks1118.act(test,c,SECOND);
            check(IrRemotes.sameRecording(r,IrRemotes.find(app,r.id)),"Cancel protected recording");
            test.runOnMainSync(()->c.irCheckGuide(r,cap,"Power",()->{}));
            Checks1118.shot(test,app,dir,c.frame(),"hub-check");
            check(cap.matchesOutput(cap.pulses()) && !cap.matchesOutput(one.pulses()) && !cap.matchesOutput(null),"Output comparison");
            check(IrRemotes.saveCapture(app,r,"power.hold",one),"Seed hold");
            var pair=IrRemotes.find(app,r.id);
            check(!IrRemotes.saveOnlineButton(app,pair,"power",sig,false),"No implicit replacement");
            check(IrRemotes.saveOnlineButton(app,pair,"power",sig,true),"Explicit one-key replacement");
            check(!IrRemotes.saveOnlineButton(app,pair,"power",alt,true),"Reject changed remote");
            var changed=IrRemotes.find(app,r.id);
            check(changed.matched.contains("power") && changed.signal("power").frequency()==38000
                    && changed.signal("power.hold").frequency()==38500 && Arrays.equals(one.pulses(),changed.code("power.hold")),"Hold retained");
            check(IrRemotes.saveCapture(app,changed,"power",IrCapture.recorded(sig.pulses(),0)),"Learn again");
            r.codes.put("power",IrCodec.store(sig.pulses()));
            test.runOnMainSync(()->c.irMatchList(r,sams,false));
            check(c.frame().rows()[0].equals("Samsung"),"Possible match brand");
            Checks1118.shot(test,app,dir,c.frame(),"match-brands");
        }finally{
            if(ref.get()!=null)test.runOnMainSync(()->ref.get().visible(false));
            AppPreferences.setRemoteCastControlsEnabled(app,on);
            store.edit().putString(IrRemotes.KEY,original).putString(IrRemotes.LAST,last).commit();
        }
        return "8 IR templates, hub flip, exact burst, test and save, brand grouping, conflicts, Back";
    }
}
