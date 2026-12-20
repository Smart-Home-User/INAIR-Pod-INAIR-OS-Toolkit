package app.inairos.toolkit;

import android.content.Context;
import java.util.List;
import java.util.concurrent.Executor;

/** Finds a Roku and saves it. There is no pairing code, so the owner confirms the device by its name. */
final class RokuSetup extends LanSetup {
    static final String CONTROL_OFF="Turn on Control by mobile apps";
    private record Found(String host,RokuTv.Info info){}
    RokuSetup(Context c,Executor work,SamsungTvSetup.View view){super(c,work,view);}

    @Override public void search(){
        find((active,found)->RokuTv.discover(app,active,found),(lan,host,call)->new Found(host,RokuTv.read(app,lan,host,call)),
                found->found.stream().map(roku->{
                    boolean same=found.stream().filter(other->other.info().name().equals(roku.info().name())).count()>1;
                    return new SamsungTvSetup.Row(same?roku.host():roku.info().name(),()->confirm(roku));
                }).collect(java.util.stream.Collectors.toList()),"Choose your Roku",
                refused->refused.stream().anyMatch(reason->reason instanceof RokuTv.ControlOff)?CONTROL_OFF:"None found · Try the IP address");
    }
    @Override public void pair(String address){
        int n=next();
        start("Checking the address…",address,()->{
            Found roku;
            try(YouTubeTvWire.Call call=call(n,5000)){roku=new Found(address,RokuTv.read(app,WebOsDiscovery.lan(app),address,call));}
            main.post(()->{if(valid(n))confirm(roku);});
        });
    }
    private void confirm(Found roku){
        int n=endSearch();
        view.show("No pairing code · Not encrypted",List.of(new SamsungTvSetup.Row("Save "+roku.info().name(),()->{
            if(!valid(n))return;
            try{view.saved(RokuTv.save(app,roku.host(),roku.info()));}
            catch(Exception failure){view.show("Forget a saved Roku first".equals(failure.getMessage())?failure.getMessage():"Couldn’t save this Roku",List.of());}
        })));
    }
    @Override String explain(Exception failure){
        return failure instanceof RokuTv.ControlOff?CONTROL_OFF:"No Roku at this address";
    }
}
