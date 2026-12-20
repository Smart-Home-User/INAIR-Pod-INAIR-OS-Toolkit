package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** Isolated emulator fixture. Synthetic receiver responses; no helper bind, power change, pairing or LAN probe. */
final class SamsungDiscovery1049Checks {
    private final Instrumentation test;
    private final Context app;
    private final ExecutorService work=Executors.newSingleThreadExecutor();
    private final AtomicInteger scans=new AtomicInteger();
    private volatile String message="";
    private volatile List<SamsungTvSetup.Row> rows=List.of();
    private volatile WebOsDiscovery.Stage stage=WebOsDiscovery.Stage.BLOCKED;
    private volatile boolean sameRoute=true;
    private volatile String backend="Shizuku";
    private volatile boolean connected=true,waitOnPipe,observedClose;
    private volatile String[] replies={"192.168.10.2","192.168.10.2"};
    private SamsungTvSetup flow;

    SamsungDiscovery1049Checks(Instrumentation test){this.test=test;app=test.getTargetContext();}
    private static void check(boolean ok,String reason){if(!ok)throw new AssertionError(reason);}
    private void await(BooleanSupplier condition,String reason){
        long end=SystemClock.uptimeMillis()+4500;
        while(!condition.getAsBoolean() && SystemClock.uptimeMillis()<end)SystemClock.sleep(20);
        check(condition.getAsBoolean(),reason);
    }
    private void search() {
        test.runOnMainSync(()->flow.search());
        await(()->!message.startsWith("Searching"),"Normal search finishes");
    }
    private SamsungTvSetup.Helper helper(){
        if(!connected)return null;
        String selected=backend;
        return new SamsungTvSetup.Helper(){
            public String label(){return selected;}
            public boolean current(){return connected && selected.equals(backend);}
            public String[] search(long lan,ParcelFileDescriptor lease)throws Exception{
                check(lan==314L && DrawerLaunchLease.isReader(lease) && DrawerLaunchLease.active(lease),"Narrow network and active pipe");
                try(ParcelFileDescriptor copy=ParcelFileDescriptor.dup(lease.getFileDescriptor())){
                    scans.incrementAndGet();
                    if(waitOnPipe){
                        long end=SystemClock.elapsedRealtime()+3500;
                        while(DrawerLaunchLease.active(copy) && SystemClock.elapsedRealtime()<end)SystemClock.sleep(15);
                        observedClose=!DrawerLaunchLease.active(copy);
                    }
                }
                return replies;
            }
        };
    }
    void podRetry()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"Isolated emulator required");
        check(java.util.Arrays.equals(WidgetSetupPolicy.podTvCommand(32),new String[]{"/system/bin/am","start",
                "--user","0","--display","0","-f","0x18110000","-n",WidgetSetupPolicy.POD_TV_COMPONENT,"-a",WidgetSetupPolicy.POD_TV_ACTION,"--el",WidgetSetupPolicy.POD_TV_EXTRA,"32"}),"Fixed Pod route");
        try{WidgetSetupPolicy.podTvCommand(0);throw new AssertionError("Zero ticket");}catch(IllegalArgumentException expected){}
        android.content.pm.ActivityInfo entry=app.getPackageManager().getActivityInfo(
                new android.content.ComponentName(app,PodTvSetupActivity.class),0);
        check(entry.exported && "android.permission.DUMP".equals(entry.permission),"Protected entry");
        check(!app.getPackageManager().getActivityInfo(new android.content.ComponentName(app,PodWidgetDeckActivity.class),0).exported,"Private deck");
        check(!ControlOverlayService.ownsPodTvRequest(32) && ControlOverlayService.takeForegroundSearch(32)==null,"Cold or stale request rejected");
    }
    void run()throws Exception{
        check(android.os.Build.MODEL.startsWith("sdk_gphone"),"Isolated emulator required");
        boolean enabled=AppPreferences.areRemoteCastControlsEnabled(app);
        try{
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            SamsungTvSetup.Discovery fake=new SamsungTvSetup.Discovery(){
                public List<String> search(Context c,BooleanSupplier active)throws Exception{
                    if(stage!=null)throw new WebOsDiscovery.SearchFailure(stage,null);
                    return List.of("192.168.10.7");
                }
                public long pausedLan(Context c){return 314L;}
                public boolean sameLan(Context c,long expected){return expected==314L && sameRoute;}
            };
            flow=new SamsungTvSetup(app,work,new SamsungTvSetup.View(){
                public void show(String status,List<SamsungTvSetup.Row> actions){rows=actions;message=status;}
                public void searching(long until,List<SamsungTvSetup.Row> found){rows=found;message="Searching";}
                public void saved(String id){throw new AssertionError("Discovery cannot save a pairing");}
            },fake,this::helper);
            stage=null;search();
            check(message.equals("Choose your TV") && scans.get()==0,"Normal Wi-Fi path first");
            stage=WebOsDiscovery.Stage.VPN;search();check(rows.isEmpty(),"VPN cannot offer fallback");
            connected=false;stage=WebOsDiscovery.Stage.BLOCKED;search();check(rows.isEmpty(),"No helper offer when disconnected");
            connected=true;search();
            Runnable stale=rows.get(0).select();
            stage=null;search();test.runOnMainSync(stale);
            check(scans.get()==0 && message.equals("Choose your TV"),"Superseded offer inert");
            stage=WebOsDiscovery.Stage.BLOCKED;
            for(String choice:List.of("Shizuku","root")){
                backend=choice;search();int before=scans.get();
                check(rows.size()==1 && rows.get(0).title().equals("Search with "+choice),"Selected backend only");
                Runnable selected=rows.get(0).select();
                test.runOnMainSync(()->{selected.run();selected.run();});
                await(()->message.startsWith("Found with"),"Discovery returned");
                check(scans.get()==before+1 && rows.size()==1 && rows.get(0).title().endsWith("192.168.10.2"),"One explicit scan, deduplicated validated result");
            }
            Runnable staleTv=rows.get(0).select();
            connected=false;test.runOnMainSync(staleTv);
            check(message.startsWith("Helper disconnected") && rows.isEmpty(),"Result cannot outlive its helper");
            connected=true;
            replies=new String[]{"8.8.8.8"};search();test.runOnMainSync(rows.get(0).select());
            await(()->message.startsWith("Couldn’t verify the TV search results"),"Reject a non-local helper result");
            check(rows.isEmpty(),"Invalid address not selectable");
            check(flow.searchAgainLabel().equals("Retry with root"),"Retry retains selected backend");
            replies=new String[]{"stage:VPN"};test.runOnMainSync(flow::searchAgain);
            await(()->message.equals("root · "+WebOsDiscovery.Stage.VPN.title),"Helper reports its network stage");
            sameRoute=false;replies=new String[]{"192.168.10.2"};test.runOnMainSync(flow::searchAgain);
            await(()->message.equals(WebOsDiscovery.Stage.CHANGED.title),"Changed route discards the discovered address");
            check(rows.isEmpty(),"Changed-LAN result is never offered");
            sameRoute=true;
            replies=null;test.runOnMainSync(flow::searchAgain);
            await(()->message.equals("root couldn’t start the search"),"Unavailable helper is distinct from no TVs");
            replies=new String[0];test.runOnMainSync(flow::searchAgain);
            await(()->message.startsWith("None found"),"Empty helper response is distinct from a failure");
            waitOnPipe=true;search();int before=scans.get();
            test.runOnMainSync(rows.get(0).select());await(()->scans.get()==before+1,"Pending helper request");
            backend="Shizuku";await(()->observedClose && message.startsWith("Helper search stopped"),"Mode change closes pipe and discards result");
            observedClose=false;search();int pending=scans.get();test.runOnMainSync(rows.get(0).select());
            await(()->scans.get()==pending+1,"Second pending helper request");
            test.runOnMainSync(flow::close);
            await(()->observedClose,"Closing screen cancels a running helper");
            try{SamsungTv.discoverWithHelper(app,0L,()->true);throw new AssertionError("Zero LAN accepted");}
            catch(IOException expected){}
            try{SamsungTv.discoverWithHelper(app,Long.MAX_VALUE,()->true);throw new AssertionError("Wrong LAN accepted");}
            catch(IOException expected){}
        }finally{
            if(flow!=null)test.runOnMainSync(flow::close);
            AppPreferences.setRemoteCastControlsEnabled(app,enabled);
            work.shutdownNow();
        }
    }
}
