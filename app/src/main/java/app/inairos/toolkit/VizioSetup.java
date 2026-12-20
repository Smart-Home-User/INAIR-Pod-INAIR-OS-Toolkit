package app.inairos.toolkit;

import android.content.Context;
import java.util.concurrent.Executor;

/** Finds a Vizio TV and pairs with the code it shows. */
final class VizioSetup extends LanSetup {
    VizioSetup(Context c,Executor work,SamsungTvSetup.View view){super(c,work,view);}

    @Override public void search(){
        find((active,found)->VizioTv.discover(app,active,found),(lan,host,call)->VizioTv.read(app,lan,host,call),
                found->found.stream().map(tv->new SamsungTvSetup.Row(tv.name()+" · "+tv.host(),()->request(tv.host(),"",tv)))
                        .collect(java.util.stream.Collectors.toList()),
                "Choose your Vizio TV",refused->"None found · Try the IP address");
    }
    /** An address, or a saved Vizio TV to pair again (which must still have the key it was paired with). */
    @Override public void pair(String target){
        boolean again=VizioTv.saved(app,target);
        String expected=again?VizioTv.pin(app,target):null;
        if(again && expected==null){view.show("Forget this Vizio TV and add it again",java.util.List.of());return;}
        request(again?VizioTv.host(app,target):target,again?target:"",null,expected);
    }
    private void request(String address,String replaces,VizioTv.Found found){request(address,replaces,found,null);}
    private void request(String address,String replaces,VizioTv.Found found,String expected){
        int n=next();
        start("Requesting a code…",address,()->{
            VizioTv.Pairing pairing;
            try(YouTubeTvWire.Call call=call(n,9000)){
                VizioTv.Found tv=found!=null?found:VizioTv.read(app,null,address,expected,call);
                pairing=VizioTv.requestCode(app,tv,replaces,call);
            }
            main.post(()->{if(valid(n))enterCode(pairing,"Enter the code on your TV");});
        });
    }
    private void enterCode(VizioTv.Pairing pairing,String hint){
        int shown=current();
        view.code(hint,VizioTv.CODE_LENGTH,code->{
            if(!valid(shown))return;
            int n=next();
            start("Checking the code…",pairing.host(),()->{
                try(YouTubeTvWire.Call call=call(n,9000)){
                    String id=VizioTv.save(app,pairing,VizioTv.verify(app,pairing,code,call),()->valid(n));
                    main.post(()->{if(valid(n))view.saved(id);});
                }catch(VizioTv.WrongCode wrong){
                    // A new code, since a TV may drop the old one after a wrong try.
                    VizioTv.Pairing again;
                    try(YouTubeTvWire.Call call=call(n,9000)){again=VizioTv.requestAgain(app,pairing,call);}
                    main.post(()->{if(valid(n))enterCode(again,"That didn’t match. Enter the new code.");});
                }
            });
        });
    }
    @Override String explain(Exception failure){
        if("Forget a saved Vizio TV first".equals(failure.getMessage()))return failure.getMessage();
        if(failure instanceof VizioTv.PairAgain)return "The TV’s key changed · Forget it and add it again";
        return failure instanceof VizioTv.Declined?"Vizio TV declined pairing · Try again later"
                :"Couldn’t pair · Check the Vizio TV’s address";
    }
}
