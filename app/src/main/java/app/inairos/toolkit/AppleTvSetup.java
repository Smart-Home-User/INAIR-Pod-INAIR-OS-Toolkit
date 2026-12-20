package app.inairos.toolkit;

import android.content.Context;
import java.util.concurrent.Executor;

/** Finds an Apple TV and pairs with the code it shows. The connection that shows the code also takes it. */
final class AppleTvSetup extends LanSetup {
    private AppleTv.Pairing pairing;
    AppleTvSetup(Context c,Executor work,SamsungTvSetup.View view){super(c,work,view);}

    private record Found(String host,AppleTv.Info info){}
    @Override public void search(){
        drop();
        find((active,found)->AppleTv.discover(app,active,found),(lan,host,call)->new Found(host,AppleTv.read(app,lan,host,call)),
                found->found.stream().map(tv->new SamsungTvSetup.Row(tv.info().name(),()->request(tv.host(),"","Enter the code on your TV")))
                        .collect(java.util.stream.Collectors.toList()),
                "Choose your Apple TV",refused->"None found · Try the IP address");
    }
    /** An address, or a saved Apple TV to pair again. */
    @Override public void pair(String target){
        boolean again=AppleTv.saved(app,target);
        request(again?AppleTv.host(app,target):target,again?target:"","Enter the code on your TV");
    }
    private void request(String address,String replaces,String hint){
        drop();
        AppleTv.Pairing next=pairing=new AppleTv.Pairing(address,replaces);
        int n=next();
        start("Requesting a code…",address,()->{
            try(YouTubeTvWire.Call call=call(n,9000)){next.requestCode(app,call);}
            main.post(()->{if(valid(n))enterCode(next,hint);});
        });
    }
    private void enterCode(AppleTv.Pairing shown,String hint){
        int now=current();
        view.code(hint,AppleTv.CODE_LENGTH,code->{
            if(!valid(now))return;
            int n=next();
            start("Checking the code…",shown.host,()->{
                try{
                    String id=shown.finish(app,code,()->valid(n));
                    main.post(()->{if(valid(n))view.saved(id);});
                }catch(CompanionWire.WrongCode wrong){
                    // The Apple TV shows a new code for every try.
                    main.post(()->{if(valid(n))request(shown.host,shown.replaces,"That didn’t match. Enter the new code.");});
                }
            });
        });
    }
    private void drop(){
        if(pairing!=null)pairing.close();
        pairing=null;
    }
    @Override public void close(){super.close();drop();}
    @Override String explain(Exception failure){
        if(failure instanceof AppleTv.PairingOff)return "Allow access in "+AppleTv.ACCESS;
        return failure instanceof CompanionWire.Refused || "Forget a saved Apple TV first".equals(failure.getMessage())?failure.getMessage()
                :"Couldn’t pair · Check the Apple TV’s address";
    }
}
