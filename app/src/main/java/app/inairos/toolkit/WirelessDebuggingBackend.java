package app.inairos.toolkit;

import android.content.Context;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;
import java.util.Locale;
import java.security.SecureRandom;

/** Native encrypted wireless ADB only. No key files, legacy TCP, credentials or logging. */
final class WirelessDebuggingBackend {
    static final int READ=0, ENABLE=1, DISABLE=2, PAIR=3, CANCEL=4, RELEASE=5, FORGET=6;
    interface Access{
        boolean supported()throws Exception;
        int enabled()throws Exception;
        int developer()throws Exception;
        int port()throws Exception;
        JSONArray clients()throws Exception;
        void setEnabled(boolean value)throws Exception;
        void pair(String serviceName,String code)throws Exception;
        void cancel()throws Exception;
        void forget(String id)throws Exception;
    }
    private final Access access;
    // Android queues unpair, then persists it. Even a list read can open the same
    // AtomicFile during the write. Cover manual refresh and page re-entry too.
    // A staged write at 2.5 s was disturbed by the old 1.5 s guard. This bounds
    // our own reads only. Expiry is not proof that Android saved anything.
    static final long SAVE_GRACE_MS=3000;
    private long deferListUntil;
    // Only an opaque generation leaves this helper. Pairing keys and GUIDs never do.
    private final String listSession=UUID.randomUUID().toString();
    private final Handler main=new Handler(Looper.getMainLooper());
    private String owner="";
    private String pairCode="";
    private final SecureRandom random=new SecureRandom();
    private final Runnable expiry=this::close;
    WirelessDebuggingBackend(Context context){this(new NativeAccess());}
    WirelessDebuggingBackend(Access access){this.access=access;}
    synchronized String request(int action,String token){
        long identity=Binder.clearCallingIdentity();
        try {
            if(action==CANCEL){if(owner.equals(token)&&!owner.isEmpty())close();return "{}";}
            if(action==RELEASE){if(owner.equals(token)){clearPair();}return "{}";}
            String message="";boolean accepted=true;
            try{
                if(action==PAIR){
                    if(!validToken(token)){message="Pairing request unavailable";accepted=false;}
                    else if(!owner.isEmpty()&&!owner.equals(token)){message="Another Toolkit pairing is open";accepted=false;}
                    else if(access.enabled()!=1){message="Enable wireless debugging first";accepted=false;}
                    else if(owner.isEmpty()){
                        String code=String.format(Locale.ROOT,"%06d",random.nextInt(1_000_000));
                        access.pair(serviceName(token),code);owner=token;pairCode=code;
                        main.removeCallbacks(expiry);main.postDelayed(expiry,120_000L);
                    }
                }else if(action==FORGET){
                    if(!validToken(token)){message="Device selection expired · refresh";accepted=false;}
                    else if(listDeferred()){message="Forget pending";accepted=false;}
                    else{
                        try{
                            access.forget(token);
                            message="Forget requested";
                        }catch(IllegalArgumentException expired){
                            return snapshot("Device selection expired · refresh",false,token);
                        }catch(Exception uncertain){
                            // A lost Binder reply does not prove the write was rejected.
                            deferListUntil=SystemClock.elapsedRealtime()+SAVE_GRACE_MS;
                            throw uncertain;
                        }
                        deferListUntil=SystemClock.elapsedRealtime()+SAVE_GRACE_MS;
                    }
                }else if(action==ENABLE||action==DISABLE){
                    int developer=action==ENABLE?access.developer():1;
                    if(developer!=1){message=developer==0?"Enable Developer options first":"Developer options status unavailable";accepted=false;}
                    else{if(action==DISABLE)close();access.setEnabled(action==ENABLE);
                        message=action==ENABLE?"Requested · approval may be needed":"Disable requested";}
                }else if(action!=READ){message="Unsupported debugging action";accepted=false;}
            }catch(Exception failure){accepted=false;message=denied(failure)?"Android denied the debugging action":"Debugging action unavailable";}
            return snapshot(message,accepted,token);
        }
        finally{Binder.restoreCallingIdentity(identity);}
    }
    private boolean listDeferred(){return SystemClock.elapsedRealtime()<deferListUntil;}
    private String snapshot(String notice,boolean accepted,String token){
        boolean deferred=listDeferred();
        Boolean supported=null;int enabled=-1,port=0;boolean clientsKnown=false,portKnown=false;JSONArray clients=new JSONArray();
        String issue="";
        try{supported=access.supported();}catch(Exception failure){issue=denied(failure)?"Android denied debugging access":"Debugging API unavailable";}
        try{int flag=access.enabled();if(flag==0||flag==1)enabled=flag;}catch(Exception ignored){}
        try{int actual=access.port();portKnown=actual>=-1&&actual<=65535;if(actual>0&&actual<=65535)port=actual;}catch(Exception ignored){}
        // A fresh active native port proves On, but a missing port alone does not prove Off.
        if(enabled<0&&port>0)enabled=1;
        if(!deferred)try{JSONArray values=access.clients();if(values!=null){clients=values;clientsKnown=true;}}catch(Exception ignored){}
        if(issue.isEmpty()){
            if(Boolean.FALSE.equals(supported))issue="Wireless debugging not supported";
            else if(enabled<0)issue="Debugging switch status unavailable";
            else if(enabled==1&&!portKnown)issue="Connection port unavailable";
            else if(!clientsKnown)issue=deferred?"Checking paired devices…":"Device list unavailable";
        }
        boolean available=(supported==null?port>0:supported)&&enabled>=0;
        try{JSONObject result=new JSONObject().put("available",available).put("enabled",enabled).put("port",enabled==0?0:port)
                .put("portKnown",portKnown).put("clients",clients).put("clientsKnown",clientsKnown).put("message",notice.isEmpty()?issue:notice)
                .put("actionOk",accepted).put("listSession",listSession).put("listDeferred",deferred)
                .put("completeList",clientsKnown && (!(access instanceof NativeAccess nativeAccess) || nativeAccess.completeList));
            // Only the owning Toolkit request receives transient pairing credentials.
            if(!owner.isEmpty()&&owner.equals(token))result.put("pairingCode",pairCode).put("pairingService",serviceName(owner));
            return result.toString();}
        catch(Exception impossible){return error("Debugging status unavailable");}
    }
    private static boolean denied(Throwable failure){
        while(failure instanceof java.lang.reflect.InvocationTargetException&&failure.getCause()!=null)failure=failure.getCause();
        return failure instanceof SecurityException;
    }
    private static final class NativeAccess implements Access{
        private final WirelessDebuggingSettings settings=new WirelessDebuggingSettings();
        private Object service;
        private boolean completeList;
        private final HashMap<String,String> clientIds=new HashMap<>();
        private Object call(String method,Object... arguments)throws Exception{
            try{
                if(service==null){Object binder=HiddenApiBypass.invoke(Class.forName("android.os.ServiceManager"),null,"getService","adb");
                    service=HiddenApiBypass.invoke(Class.forName("android.debug.IAdbManager$Stub"),null,"asInterface",binder);}
                if(service==null)throw new IllegalStateException();
                return HiddenApiBypass.invoke(Class.forName("android.debug.IAdbManager"),service,method,arguments);
            }catch(Exception failure){service=null;throw failure;}
        }
        public boolean supported()throws Exception{return Boolean.TRUE.equals(call("isAdbWifiSupported"));}
        public int enabled()throws Exception{return settings.read(WirelessDebuggingSettings.ENABLED);}
        public int developer()throws Exception{return settings.read(WirelessDebuggingSettings.DEVELOPER);}
        public int port()throws Exception{return ((Number)call("getAdbWirelessPort")).intValue();}
        public void setEnabled(boolean enabled)throws Exception{settings.setEnabled(enabled);}
        // This native API uses the same TLS/SPAKE2 pairing server as Android's code UI.
        // Supplying its password lets the owner display it without a system-only broadcast.
        public void pair(String serviceName,String code)throws Exception{call("enablePairingByQrCode",serviceName,code);}
        public void cancel()throws Exception{call("disablePairing");}
        public void forget(String id)throws Exception{
            clients(); // Revalidate against fresh native identities, never a name or list index.
            String fingerprint=null;for(Map.Entry<String,String> entry:clientIds.entrySet())if(entry.getValue().equals(id)){fingerprint=entry.getKey();break;}
            if(fingerprint==null || !completeList)throw new IllegalArgumentException();
            call("unpairDevice",fingerprint);
        }
        public JSONArray clients()throws Exception{
            ArrayList<JSONObject> rows=new ArrayList<>();HashSet<String> present=new HashSet<>();Object paired=call("getPairedDevices");
            // Old Map keys can contain public keys. Read only the PairDevice values/guid.
            if(paired instanceof Map<?,?> map)for(Object device:map.values())addClient(rows,device,present);
            else if(paired!=null&&paired.getClass().isArray())for(int i=0;i<Array.getLength(paired);i++)addClient(rows,field(Array.get(paired,i),"device"),present);
            else throw new IllegalStateException();
            int total=paired instanceof Map<?,?> map ? map.size() : Array.getLength(paired);
            completeList=total<=32 && rows.size()==total && present.size()==total;
            clientIds.keySet().retainAll(present);
            rows.sort((a,b)->{int active=Boolean.compare(b.optBoolean("connected"),a.optBoolean("connected"));
                return active!=0?active:a.optString("name").compareToIgnoreCase(b.optString("name"));});
            JSONArray result=new JSONArray();for(int i=0;i<Math.min(32,rows.size());i++)result.put(rows.get(i));return result;
        }
        private void addClient(ArrayList<JSONObject> rows,Object device,HashSet<String> present)throws Exception {
            if(device==null)return;
            Object name=field(device,"name"),connected=field(device,"connected"),guid=field(device,"guid");
            String id="";
            if(guid instanceof String fingerprint&&fingerprint.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){15,31}")){
                present.add(fingerprint);id=clientIds.computeIfAbsent(fingerprint,ignored->UUID.randomUUID().toString());
            }
            if(rows.size()<32)rows.add(new JSONObject().put("id",id).put("name",safe(name instanceof String s?s:"Paired device"))
                    .put("connected",Boolean.TRUE.equals(connected)).put("connectionKnown",connected instanceof Boolean));
        }
    }
    private static Object field(Object object,String name)throws Exception {
        if(object==null)return null;
        for(Field field:HiddenApiBypass.getInstanceFields(object.getClass()))if(field.getName().equals(name)){
            field.setAccessible(true);return field.get(object);
        }
        return null;
    }
    static String safe(String name){
        String clean=name==null?"":name.replaceAll("[\\p{Cntrl}\\p{Cf}]","").trim();
        return clean.isEmpty()?"Paired device":clean.substring(0,Math.min(256,clean.length()));
    }
    synchronized void close(){
        if(owner.isEmpty())return;clearPair();
        long identity=Binder.clearCallingIdentity();
        try{access.cancel();}catch(Exception ignored){}
        finally{Binder.restoreCallingIdentity(identity);}
    }
    private void clearPair(){owner="";pairCode="";main.removeCallbacks(expiry);}
    static boolean validToken(String token){return token!=null&&token.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}");}
    static String serviceName(String token){return "inair-pair-"+token;}
    static String error(String message){try{return new JSONObject().put("error",message).toString();}
        catch(Exception impossible){return "{}";}}
}
