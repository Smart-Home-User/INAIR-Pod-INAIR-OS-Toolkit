package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import static app.inairos.toolkit.LgRemotePanel.*;

final class Checks1127 {
    private static void check(boolean ok,String reason) { if (!ok) throw new AssertionError(reason); }

    static String run(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        boolean on = AppPreferences.areRemoteCastControlsEnabled(app);
        boolean access = RemoteCastNotificationService.isAccessGranted(app);
        var store = app.getSharedPreferences(IrRemotes.STORE,Context.MODE_PRIVATE);
        String original = store.getString(IrRemotes.KEY,null);
        File folder = new File(app.getExternalFilesDir(null),"audit/checks1127");
        check(folder.isDirectory() || folder.mkdirs(),"Folder");
        var c = new AtomicReference<LgRemoteController>();
        try {
            AppPreferences.setRemoteCastControlsEnabled(app,false);
            store.edit().remove(IrRemotes.KEY).commit();
            var r = IrRemotes.add(app,"Test TV",IrRemotes.Kind.TV);
            test.runOnMainSync(()->{
                c.set(new LgRemoteController(app,()->{},(wire,ctx,host,pin)->{throw new java.io.IOException();}));
                c.get().visible(true);
            });
            var remote=c.get();
            check(remote.frame().keys()[0]==PAIRED && remote.frame().keys()[IR_TAB]!=0,
                    "IR blocked by network switch");
            verify(test,app,r,remote,folder,access);
        } finally {
            if(c.get()!=null)test.runOnMainSync(()->c.get().visible(false));
            AppPreferences.setRemoteCastControlsEnabled(app,on);
            store.edit().putString(IrRemotes.KEY,original).commit();
        }
        return "IR independent of network switch, one-tap opt-in, unchanged notification access, carrier and capture review";
    }

    private static void verify(Instrumentation test,Context app,IrRemotes.Remote r,LgRemoteController c,
            File folder,boolean access) throws Exception {
        Checks1118.act(test,c,IR_TAB);
        check(c.frame().keys()[NETWORK_ENABLE]==0,"No network switch on IR");
        Checks1118.shot(test,app,folder,c.frame(),"ir-offline");
        Checks1118.openRow(test,c,"Test TV");
        check(c.frame().ir()!=null && !c.enabled() && r.id.equals(VoiceTv.last(app)),"Offline IR and voice");
        Checks1118.act(test,c,IR_LINK);
        Checks1118.act(test,c,FIRST);
        check(c.frame().ir().learning() && !c.enabled(),"Learn offline");
        Checks1118.shot(test,app,folder,c.frame(),"learn");
        Checks1118.act(test,c,DEVICE);
        Checks1118.act(test,c,TVS);
        int[] keys=c.frame().keys();
        check(keys[0]==PAIRED && keys[NETWORK_ENABLE]!=0 && keys[ADD]==0 && slot(keys,208,276)==NETWORK_ENABLE,"TV opt-in");
        check(slot(keys,125,277)!=NETWORK_ENABLE && slot(keys,205,235)!=NETWORK_ENABLE
                && slot(keys,208,304)!=NETWORK_ENABLE && valid(keys),"Opt-in bounds");
        int stale=keys[NETWORK_ENABLE];
        Checks1118.shot(test,app,folder,c.frame(),"tv-off");
        Checks1118.act(test,c,STREAMING);
        test.runOnMainSync(()->c.act(stale));
        check(!c.enabled() && c.frame().keys()[NETWORK_ENABLE]!=0,"Ignore stale tap");
        Checks1118.shot(test,app,folder,c.frame(),"streaming-off");
        Checks1118.act(test,c,NETWORK_ENABLE);
        check(c.enabled() && c.frame().keys()[0]==PAIRED && c.frame().keys()[NETWORK_ENABLE]==0
                && c.frame().keys()[STREAMING]==0 && c.frame().keys()[ADD]!=0,"Enable once, stay on tab");
        check(access==RemoteCastNotificationService.isAccessGranted(app),"No listener grant");
        test.runOnMainSync(()->AppPreferences.setRemoteCastControlsEnabled(app,false));
        test.runOnMainSync(()->c.act(stale));
        check(!c.enabled(),"Never re-enable on stale event");
        test.runOnMainSync(()->c.open(r.id));
        check(c.frame().ir()!=null,"IR opens directly");

        var data=new IrTvMatches.Signal(true,0x4141,33).pulses();
        var old=IrCapture.recorded(data,36000);
        var fresh=IrCapture.recorded(data,40000);
        check(old!=null && !old.questionable() && fresh!=null,"Clean capture");
        check(IrRemotes.saveCapture(app,r,"power",old),"Save measured");
        var saved=IrRemotes.find(app,r.id);
        check(saved.signal("power").frequency()==36000,"Carrier kept");
        check(!IrRemotes.saveCapture(app,r,"power",fresh),"Changed recording wins");
        check(IrRemotes.saveCapture(app,saved,"power.hold",fresh),"Independent hold");
        var paired=IrRemotes.find(app,r.id);
        String json=app.getSharedPreferences(IrRemotes.STORE,Context.MODE_PRIVATE).getString(IrRemotes.KEY,"");
        check(IrRemotes.validEncoded(json) && IrRemotes.sameRecording(paired, IrRemotes.parse(json).get(0))
                && paired.signal("power.hold").frequency()==40000,"Backup round trip");
        var modified=IrRemotes.toJson(List.of(paired));
        modified.getJSONObject(0).getJSONObject("carrierHz").put("power",123).put("up",36000);
        var cleaned=IrRemotes.parse(modified.toString()).get(0);
        check(cleaned.signal("power").frequency()==38000 && !cleaned.carriers.containsKey("up"),"Bad metadata ignored");
        modified.getJSONObject(0).remove("carrierHz");
        check(IrRemotes.parse(modified.toString()).get(0).signal("power.hold").frequency()==38000,"Legacy fallback");
        check(IrRemotes.setCode(app,r.id,"power",data),"USB replacement");
        var usb=IrRemotes.find(app,r.id);
        check(usb.signal("power").frequency()==38000 && usb.signal("power.hold").frequency()==40000,"Carrier per button");
        check(IrRemotes.clearCode(app,r.id,"power") && IrRemotes.find(app,r.id).carriers.isEmpty(),"Clear both keys");

        for(int hz:new int[]{36000,38000,38500,40000,42000,56000}){
            byte[] hub=HubCodes.fromMicros(data,hz);
            check(HubCodes.parse(hub).carrier()*250==hz,"Hub carrier "+hz);
            check(HubCodes.toMicros(Arrays.copyOf(hub,hub.length-2))==null,"Missing terminator");
            check(!Arrays.equals(IrCodec.message(data,hz,IrCodec.D552),IrCodec.message(data,hz+250,IrCodec.D552)),
                    "USB header frequency "+hz);
        }
        check(IrCodec.parseLearn(new byte[]{12,34,55,11,-1},5).length==0,"Dangling USB extension");
        int[] over=new int[IrCodec.MAX_DURATIONS+1];Arrays.fill(over,500);
        check(IrCodec.normalize(over).length==0,"No clipping");
        int[] shortCode=Arrays.copyOf(data,24);
        check(IrCapture.recorded(shortCode,0).questionable(),"Truncated frame");
        int[] partial=new int[16+26*3];Arrays.fill(partial,600);
        for(int end:new int[]{15,41,67,93})partial[end]=40000;
        check(IrCapture.recorded(partial,0).questionable(),"Short lead burst");
        check(!IrCapture.recorded(Arrays.copyOfRange(partial,16,94),0).questionable(),"Complete unknown protocol");

        Host h=new Host();
        IrSession session=new IrSession(h);
        h.remote.codes.put("up",IrCodec.store(data));
        h.remote.carriers.put("up",36000);
        session.link();session.down("up");h.learning.learned(data,40000);
        check(h.writes==0 && h.sent==null && session.reviewing(),"No automatic write or test");
        h.choice.accept(null);
        check(h.writes==0 && h.remote.signal("up").frequency()==36000,"Decline keeps old");
        session.down("up");h.learning.learned(data,40000);
        var expired=h.choice;
        session.stop();expired.accept(fresh);
        check(h.writes==0,"Close protects old");
        session.link();session.down("up");h.learning.learned(data,40000);
        h.choice.accept(fresh);h.choice.accept(fresh);
        check(h.writes==1 && h.remote.signal("up").frequency()==40000,"Replace once");
        session.down("down");h.learning.learned(shortCode);
        check(h.writes==1 && session.reviewing() && h.suspect,"Short first recording needs review");
        h.choice.accept(null);session.link();session.down("up");session.up("up");
        check(h.sent!=null && h.sent.frequency()==40000,"Manual output uses carrier");

        test.runOnMainSync(()->c.irReview(paired,"power",fresh,false,ok->{}));
        Checks1118.shot(test,app,folder,c.frame(),"replace");
        test.runOnMainSync(()->c.irReview(paired,"power.hold",fresh,true,ok->{}));
        Checks1118.shot(test,app,folder,c.frame(),"short");
        test.runOnMainSync(()->c.irRecordingWorked("Yes · replace button","Power",()->{},()->{},()->{}));
        Checks1118.shot(test,app,folder,c.frame(),"confirm");
    }

    private static final class Host implements IrSession.Host {
        final IrRemotes.Remote remote=new IrRemotes.Remote("ir:9","Test",IrRemotes.Kind.TV);
        IrBlaster.LearnResult learning;
        Consumer<IrCapture> choice;
        IrCapture sent;
        int writes;
        boolean suspect;
        public IrRemotes.Remote remote(){return remote;}
        public void learn(IrBlaster.LearnResult l){learning=l;}
        public void cancelLearn(){}
        public void send(IrCapture c){sent=c;}
        public boolean save(IrRemotes.Remote r,String key,IrCapture capture){
            writes++;remote.codes.put(key,IrCodec.store(capture.pulses()));remote.carriers.put(key,capture.carrierHz());return true;
        }
        public void review(IrRemotes.Remote r,String key,IrCapture c,boolean suspect,Consumer<IrCapture> choice){
            this.suspect=suspect;this.choice=choice;
        }
        public void redraw(){}
        public void postDelayed(Runnable r,long ms){}
        public void cancel(Runnable r){}
        public long now(){return 1;}
        public String blasterStatus(){return "";}
        public boolean blasterReady(){return true;}
    }
}
