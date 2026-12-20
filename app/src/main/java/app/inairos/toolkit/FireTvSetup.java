package app.inairos.toolkit;

import android.content.Context;
import android.net.Network;
import java.io.IOException;
import java.util.concurrent.Executor;

/** Finds a Fire TV and pairs with the code it shows. */
final class FireTvSetup extends LanSetup {
    FireTvSetup(Context c,Executor work,SamsungTvSetup.View view){super(c,work,view);}

    private record Found(String host,Network lan){}
    @Override public void search(){
        find((active,found)->FireTv.discover(app,active,found),(lan,host,call)->{
            if(!FireTv.answers(app,lan,host,call))throw new IOException();
            return new Found(host,lan);
        },found->found.stream().map(tv->new SamsungTvSetup.Row("Fire TV · "+tv.host(),()->request(tv.host(),tv.lan(),""))).collect(java.util.stream.Collectors.toList()),
                "Choose your Fire TV",refused->"None found · Try the IP address");
    }
    /** An address, or a saved Fire TV to pair again. */
    @Override public void pair(String target){
        boolean again=FireTv.saved(app,target);
        request(again?FireTv.host(app,target):target,null,again?target:"");
    }
    private void request(String address,Network found,String replaces){
        int n=next();
        start("Requesting a code…",address,()->{
            FireTv.Pairing pairing;
            try(YouTubeTvWire.Call call=call(n,9000)){pairing=FireTv.requestCode(app,found,address,replaces,call);}
            main.post(()->{if(valid(n))enterCode(pairing,"Enter the code on your TV");});
        });
    }
    private void enterCode(FireTv.Pairing pairing,String hint){
        int shown=current();
        view.code(hint,FireTv.CODE_LENGTH,code->{
            if(!valid(shown))return;
            int n=next();
            start("Checking the code…",pairing.host(),()->{
                try(YouTubeTvWire.Call call=call(n,6000)){
                    String id=FireTv.save(app,pairing,FireTv.verify(app,pairing,code,call),()->valid(n));
                    main.post(()->{if(valid(n))view.saved(id);});
                }catch(FireTv.WrongCode wrong){
                    main.post(()->{if(valid(n))enterCode(pairing,"Code didn’t match. Try again.");});
                }
            });
        });
    }
    @Override String explain(Exception failure){
        return "Forget a saved Fire TV first".equals(failure.getMessage())?failure.getMessage():"Couldn’t pair · Check the Fire TV’s address";
    }
}
