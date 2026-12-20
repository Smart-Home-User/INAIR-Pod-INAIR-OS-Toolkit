package app.inairos.toolkit;

import android.content.Context;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** An open remote for a streaming device. Closing it abandons the key being sent. */
abstract class KeyRemote implements AutoCloseable {
    /** The remote for a saved streaming device. An Apple TV also reports its changes. */
    static KeyRemote forDevice(Context c,String id,BooleanSupplier valid,Runnable changed){
        return id.startsWith(AppleTv.PREFIX)?new AppleTv.Remote(c,id,valid,changed):id.startsWith(FireTv.PREFIX)?new FireTv.Remote(c,id,valid)
                :id.startsWith(RokuTv.PREFIX)?new RokuTv.Remote(c,id,valid):id.startsWith(VizioTv.PREFIX)?new VizioTv.Remote(c,id,valid)
                :new AdbRemote(c,id,valid);
    }
    interface Request<T> { T run(YouTubeTvWire.Call call)throws Exception; }
    private final List<YouTubeTvWire.Call> calls=new ArrayList<>();
    private boolean closed;

    /** Checks that the saved device still answers, and reads its power state if it reports one. */
    abstract LgRemotePanel.PowerState open()throws Exception;
    abstract void press(WebOsWire.NavKey key)throws Exception;
    /** Volume up, volume down or mute, as an Android key code. */
    void volume(int key)throws Exception{throw new UnsupportedOperationException();}
    void power()throws Exception{throw new UnsupportedOperationException();}

    final <T> T request(BooleanSupplier valid,Request<T> request)throws Exception{
        YouTubeTvWire.Call call=new YouTubeTvWire.Call(5000,valid);
        synchronized(calls){
            if(closed){call.close();throw new IOException();}
            calls.add(call);
        }
        try(call){return request.run(call);}
        finally{synchronized(calls){calls.remove(call);}}
    }
    @Override public void close(){
        synchronized(calls){closed=true;for(YouTubeTvWire.Call call:calls)call.close();}
    }
}
