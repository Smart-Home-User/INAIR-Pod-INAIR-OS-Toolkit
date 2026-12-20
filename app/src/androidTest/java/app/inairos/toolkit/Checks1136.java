package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static app.inairos.toolkit.LgRemotePanel.*;

/** Disposable emulator only. No transmissions. Data arrives from a host-verified fixture. */
final class Checks1136 {
    private static void check(boolean ok,String why) { if(!ok) throw new AssertionError(why); }
    private static LgRemoteController start(Instrumentation test,Context app) {
        var ref=new AtomicReference<LgRemoteController>();
        test.runOnMainSync(()->{
            ref.set(new LgRemoteController(app,()->{},(w,c,h,p)->{throw new IOException();}));
            ref.get().visible(true);
        });
        return ref.get();
    }
    private static void shot(Instrumentation test, LgRemoteController c,String name){
        Context app=test.getTargetContext();
        File dir=new File(app.getExternalFilesDir(null),"audit/ir1136");
        check(dir.isDirectory() || dir.mkdirs(),"preview directory");
        Checks1118.shot(test,app,dir,c.frame(),name);
    }
    static String menu(Instrumentation test) throws Exception {
        Context app=test.getTargetContext();
        var c=start(test,app);
        try {
            for(var kind:IrRemotes.Kind.values()){
                var r=IrRemotes.add(app,"QA "+kind,kind);
                check(r!=null,"create "+kind);
                try {
                    test.runOnMainSync(()->c.open(r.id));
                    Checks1118.act(test,c,IR_LINK);
                    check(Arrays.asList(c.frame().rows()).contains("Search online"),"Learn does not offer online search");
                    if(kind==IrRemotes.Kind.TV)shot(test,c,"learn");
                    Checks1118.act(test,c,SECOND);
                    check(c.frame().keys()[0]==GUIDE && String.join(" ",c.frame().rows()).contains("3.61 MB"),"Download size "+kind);
                    if(kind==IrRemotes.Kind.TV)shot(test,c,"download");
                    Checks1118.act(test,c,NAVIGATE);
                    check(IrRemotes.find(app,r.id).codes.isEmpty(),"No writes when backing out");
                    test.runOnMainSync(()->c.open(r.id));
                    Checks1118.act(test,c,IR_LINK);
                    Checks1118.act(test,c,FIRST);
                    check(c.frame().ir()!=null && c.frame().ir().learning(),"Learn "+kind);
                    Checks1118.act(test,c,IR_LINK);
                    check(!c.frame().ir().learning(),"Done "+kind);
                    if(kind.tvPages()){
                        for(int slot:new int[]{MEDIA,NAVIGATE}){
                            test.runOnMainSync(()->c.open(r.id));
                            if(c.frame().keys()[slot]==0) continue;
                            Checks1118.act(test,c,slot);
                            int mode=c.frame().keys()[0];
                            Checks1118.act(test,c,IR_LINK);
                            check(c.frame().rows()[1].equals("Search online"),"subpage");
                            Checks1118.act(test,c,NAVIGATE);
                            check(c.frame().keys()[0]==mode,"return to subpage");
                        }
                    }
                } finally { IrRemotes.delete(app,r.id); }
            }
        } finally { test.runOnMainSync(()->c.visible(false)); }
        return "Learn, download size, manual learning and cancel for all eight remote templates";
    }

    static String live(Instrumentation test) throws Exception {
        // Explicit, separate emulator-only integration case. No account, private data or IR hardware.
        check(android.os.Build.FINGERPRINT.contains("generic") || android.os.Build.MODEL.contains("sdk"),"emulator only");
        File dir = new File(test.getTargetContext().getCacheDir(),"qa-irext");
        check(dir.isDirectory() || dir.mkdirs(),"QA folder");
        try {
            byte[] data = IrExtStore.load(dir,true,IrExtStore::fetch,()->true);
            check(Arrays.equals(data,IrExtStore.load(dir,false,null,()->true)), "read back");
            return "verified GitHub transfer "+data.length+" bytes and offline read, upstream current="+IrExtStore.current(()->true);
        } finally { IrExtStore.clear(dir); }
    }

    static String catalog(Instrumentation test) throws Exception {
        Context app=test.getTargetContext();
        var c=start(test,app);
        File dir=app.getNoBackupFilesDir();
        File source=new File(app.getExternalFilesDir(null),"audit/ir1136/fixture.bin");
        int[] calls={0};
        int total=0;
        try {
            IrExtStore.clear(dir);
            byte[] data;
            try(var in=new DataInputStream(new FileInputStream(source))){
                data=IrExtStore.load(dir,true,(url,start,n,out,live)->{
                    byte[] part=new byte[n];in.readFully(part);out.write(part);calls[0]++;
                },()->true);
            }
            check(calls[0]==3 && IrExtStore.cached(dir),"one snapshot");
            try{
                IrExtStore.load(dir,true,(url,start,n,out,live)->out.write(0),()->true);
                throw new AssertionError("accepted wrong snapshot");
            }catch(IOException expected){}
            try{
                IrExtStore.load(dir,true,(url,start,n,out,live)->{throw new AssertionError("cancelled fetch");},()->false);
                throw new AssertionError("ignored cancellation");
            }catch(InterruptedIOException expected){}
            check(Arrays.equals(data,IrExtStore.load(dir,false,null,()->true)),"offline after failed replacement");
            for(var kind:IrRemotes.Kind.values()){
                var r=IrRemotes.add(app,"QA "+kind,kind);
                check(r!=null,"create");
                try {
                    var profiles=IrExtCatalog.read(data,kind==IrRemotes.Kind.CUSTOM?6:IrExtCatalog.category(kind),r,()->true);
                    check(!profiles.isEmpty(),"profiles "+kind);
                    total+=profiles.size();
                    var brands=IrBrandGroups.group(profiles,Map.of(),true);
                    var first=brands.get(0);
                    if (kind==IrRemotes.Kind.TV){
                        check(brands.stream().filter(g->g.name().equalsIgnoreCase("Samsung")).count()==1,"one folder");
                        first=brands.stream().filter(g->g.name().equals("Samsung")).findFirst().orElseThrow();
                        check(first.models().size()==60,"Samsung profile count");
                        var cmds=IrBrandGroups.commands(first);
                        var power=cmds.stream().filter(x->"power".equals(x.key())).findFirst().orElseThrow();
                        check(power.variants().size()>1 && power.variants().size()<60,"power deduplication");
                        var actual=power.variants().stream().filter(x->x.signal().samsung() && x.signal().address()==0x0707
                                && x.signal().command()==2).findFirst().orElseThrow();
                        var learned=IrTvMatches.decode(IrCapture.recorded(actual.signal().pulses(),0).pulses());
                        check(!IrBrandGroups.group(profiles,Map.of("power",learned),false).isEmpty(),"Samsung matches locally");
                        test.runOnMainSync(()->{c.open(r.id);c.irMatchStart(r);});
                        shot(test,c,"cache");
                        Checks1118.act(test,c,FIRST);
                        for(int i=0;i<300 && c.frame().title().equals("Searching IRext");i++) Thread.sleep(100);
                        check(c.frame().title().equals("TV brands"),"offline folder page "+c.frame().title());
                        shot(test,c,"folders");
                        var sam=first;
                        test.runOnMainSync(()->c.irMatchList(r,sam.models().stream().map(IrBrandGroups.Model::profile)
                                .collect(java.util.stream.Collectors.toList()),true));
                        Checks1118.act(test,c,FIRST);
                        shot(test,c,"samsung");
                        Checks1118.act(test,c,FIRST);
                        Checks1118.act(test,c,FIRST);
                        check(c.frame().keys()[TRY_SAVE]==0 && c.frame().keys()[TRY_NEXT]!=0,"No untested save");
                        shot(test,c,"variants");
                        Checks1118.act(test,c,TRY_NEXT);
                        check(c.frame().keys()[TRY_PREVIOUS]!=0 && c.frame().keys()[TRY_SAVE]==0,"No delivery from cycling");
                        var bulk=sam.models().get(0).profile();
                        check(IrRemotes.editMatched(app,r,bulk),"missing only");
                        var added=IrRemotes.find(app,r.id);
                        check(!added.matched.isEmpty()&&!added.has("@Settings"),"allowed keys");
                        check(IrRemotes.editMatched(app,added,null),"undo");
                    }
                    var pick=first.models().get(0).profile().buttons().entrySet().iterator().next();
                    String key=kind==IrRemotes.Kind.CUSTOM?IrRemotes.custom(0):
                            IrRemotes.onlineKey(r,pick.getKey())?pick.getKey():"power";
                    check(!IrRemotes.saveOnlineButton(app,r,"bad",pick.getValue(),false),"invalid key");
                    check(IrRemotes.saveOnlineButton(app,r,key,pick.getValue(),false),"store "+kind);
                    var saved=IrRemotes.find(app,r.id);
                    check(saved.matched.contains(key) && saved.has(key),"provenance "+kind);
                    check(IrRemotes.sameRecording(saved,IrRemotes.parse(IrRemotes.toJson(List.of(saved)).toString()).get(0)),"roundtrip");
                    check(!IrRemotes.saveOnlineButton(app,r,key,pick.getValue(),false),"stale "+kind);
                    if(kind==IrRemotes.Kind.CUSTOM){
                        check(IrExtStore.clear(dir) && !IrExtStore.cached(dir) && IrRemotes.find(app,r.id).has(key),"clear preserves buttons");
                    }
                    check(IrRemotes.editMatched(app,saved,null) && !IrRemotes.find(app,r.id).has(key),"undo "+kind);
                } finally {IrRemotes.delete(app,r.id);}
            }
        } finally {IrExtStore.clear(dir);test.runOnMainSync(()->c.visible(false));}
        return "IRext offline, tamper, cancel, "+total+" category profiles, 8 templates, Samsung Power and backup";
    }
}
