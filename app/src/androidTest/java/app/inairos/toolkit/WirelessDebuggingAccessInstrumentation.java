package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.AttributionSource;
import android.content.Context;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

/** Emulator-only fake mutations and identity/partial-read regressions. Never alters real debugging. */
public final class WirelessDebuggingAccessInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){Bundle result=new Bundle();try{
        String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
        check("1".equals(qemu)&&(Build.MODEL.contains("sdk")||Build.FINGERPRINT.contains("generic")),"Isolated emulator required");
        AtomicReference<Throwable> failure=new AtomicReference<>();runOnMainSync(()->{try{identityTests();statusTests();controllerTests();}catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
        result.putString("result","PASS: shell/root caller attribution, narrow settings whitelist/signature guards, independent status/port/client failures, truthful action errors, developer-options gate, owned pairing cleanup and app-process IP recovery");finish(-1,result);
    }catch(Throwable error){result.putString("result","FAIL: "+error);finish(0,result);}}
    public static final class Protocol{
        public static void getContentProviderExternal(String name,int user,IBinder token,String tag){}
        public static void removeContentProviderExternal(String name,IBinder token){}
        public static void unknownProvider(String name,int user,IBinder token,long flags){}
        public static Bundle attributed(AttributionSource source,String authority,String method,String name,Bundle data){return null;}
        public static Bundle old(String pkg,String authority,String method,String name,Bundle data){return null;}
        public static Bundle tagged(String pkg,String tag,String authority,String method,String name,Bundle data){return null;}
        public static Bundle unknown(String pkg,String name,Bundle data){return null;}
    }
    private void identityTests()throws Exception{
        Bundle extras=new Bundle();Method method=Protocol.class.getMethod("attributed",AttributionSource.class,String.class,String.class,String.class,Bundle.class);
        for(int uid:new int[]{0,2000}){Object[] args=WirelessDebuggingSettings.callArguments(method,uid,"GET_global",WirelessDebuggingSettings.ENABLED,extras);
            AttributionSource source=(AttributionSource)args[0];check(source.getUid()==uid&&WirelessDebuggingSettings.helperPackage(uid).equals(source.getPackageName()),"Actual helper UID/package identity, not Toolkit attribution");
            check("settings".equals(args[1])&&"GET_global".equals(args[2])&&args[4]==extras,"Only requested global read is packed");}
        Method old=Protocol.class.getMethod("old",String.class,String.class,String.class,String.class,Bundle.class);
        check("com.android.shell".equals(WirelessDebuggingSettings.callArguments(old,2000,"GET_global",WirelessDebuggingSettings.DEVELOPER,extras)[0]),"Legacy caller package matches shell");
        Method tagged=Protocol.class.getMethod("tagged",String.class,String.class,String.class,String.class,String.class,Bundle.class);
        check(WirelessDebuggingSettings.callArguments(tagged,0,"GET_global",WirelessDebuggingSettings.ENABLED,extras)[1]==null,"Legacy attribution tag remains absent");
        expectDenied(()->WirelessDebuggingSettings.callArguments(method,10001,"GET_global",WirelessDebuggingSettings.ENABLED,extras));
        expectDenied(()->WirelessDebuggingSettings.callArguments(method,2000,"GET_global","unrelated_private_setting",extras));
        expectDenied(()->WirelessDebuggingSettings.callArguments(method,2000,"DELETE_global",WirelessDebuggingSettings.ENABLED,extras));
        extras.putString("value","1");expectDenied(()->WirelessDebuggingSettings.callArguments(method,2000,"PUT_global",WirelessDebuggingSettings.DEVELOPER,extras));
        extras.putString("value","unexpected");expectDenied(()->WirelessDebuggingSettings.callArguments(method,2000,"PUT_global",WirelessDebuggingSettings.ENABLED,extras));
        Bundle flag=new Bundle();check(WirelessDebuggingSettings.flag(flag)==-1&&WirelessDebuggingSettings.flag(null)==-1,"Missing provider result is unknown, not Off");
        flag.putString("value",null);check(WirelessDebuggingSettings.flag(flag)==0,"Successfully read absent switch uses Android's Off default");
        flag.putString("value","1");check(WirelessDebuggingSettings.flag(flag)==1,"On flag is retained");
        flag.putString("value","unexpected");check(WirelessDebuggingSettings.flag(flag)==-1,"Malformed switch is not presented as Off");
        Method unknown=Protocol.class.getMethod("unknown",String.class,String.class,Bundle.class);
        expectDenied(()->WirelessDebuggingSettings.callArguments(unknown,2000,"GET_global",WirelessDebuggingSettings.ENABLED,extras));
        IBinder token=new Binder();Object[] get=WirelessDebuggingSettings.providerArguments(Protocol.class.getMethod("getContentProviderExternal",String.class,int.class,IBinder.class,String.class),token,0);
        Object[] release=WirelessDebuggingSettings.providerArguments(Protocol.class.getMethod("removeContentProviderExternal",String.class,IBinder.class),token,0);
        check("settings".equals(get[0])&&get[2]==token&&release[1]==token,"Provider acquisition/release retain exact owned token");
        Method invalid=Protocol.class.getMethod("unknownProvider",String.class,int.class,IBinder.class,long.class);
        expectDenied(()->WirelessDebuggingSettings.providerArguments(invalid,token,0));
    }
    private static final class Fake implements WirelessDebuggingBackend.Access{
        int flag=1,developer=1,port=45678,writes,pairs,cancels,forgets;boolean failFlags,failPort,failClients,failWrite,failPair,failSupport;
        String code="",service="";
        public boolean supported(){if(failSupport)throw new SecurityException();return true;}
        public int enabled(){if(failFlags)throw new SecurityException();return flag;}
        public int developer(){return developer;}
        public int port(){if(failPort)throw new IllegalStateException();return port;}
        public JSONArray clients()throws Exception{if(failClients)throw new SecurityException();return new JSONArray().put(new JSONObject().put("id","00000000-0000-0000-0000-000000000002").put("name","Test workstation").put("connected",true).put("connectionKnown",true));}
        public void setEnabled(boolean value)throws Exception{if(failWrite)throw new java.lang.reflect.InvocationTargetException(new SecurityException("Synthetic denial"));writes++;flag=value?1:0;port=value?45678:0;}
        public void pair(String serviceName,String password){if(failPair)throw new SecurityException();pairs++;service=serviceName;code=password;}
        public void cancel(){cancels++;}
        public void forget(String id){if(!"00000000-0000-0000-0000-000000000002".equals(id))throw new IllegalArgumentException();forgets++;}
    }
    private void statusTests()throws Exception{
        Fake access=new Fake();WirelessDebuggingBackend backend=new WirelessDebuggingBackend(access);
        try{
            JSONObject healthy=json(backend.request(WirelessDebuggingBackend.READ,""));
            check(healthy.getBoolean("available")&&healthy.getInt("enabled")==1&&healthy.getInt("port")==45678&&healthy.getBoolean("clientsKnown"),"Independent healthy status with no mutation");
            check(access.writes==0&&access.pairs==0&&access.cancels==0,"READ never changes debugging/pairing");
            access.failClients=true;JSONObject partial=json(backend.request(WirelessDebuggingBackend.READ,""));
            check(partial.getBoolean("available")&&partial.getInt("enabled")==1&&partial.getInt("port")==45678&&!partial.getBoolean("clientsKnown"),"Optional list failure leaves controls and port available");
            check(!partial.getString("message").contains("required"),"Optional failure never claims missing privilege");
            access.failFlags=true;partial=json(backend.request(WirelessDebuggingBackend.READ,""));
            check(partial.getInt("enabled")==1&&partial.getBoolean("available"),"Fresh positive native port proves On despite flag-read failure");
            access.failPort=true;partial=json(backend.request(WirelessDebuggingBackend.READ,""));
            check(partial.getInt("enabled")==-1&&!partial.getBoolean("available"),"Missing flag/port is unknown, not Off");
            access.failFlags=false;partial=json(backend.request(WirelessDebuggingBackend.READ,""));
            check(partial.getInt("enabled")==1&&partial.getBoolean("available")&&!partial.getBoolean("portKnown")&&"Connection port unavailable".equals(partial.getString("message")),"Port failure preserves enabled status and has truthful explanation");
            access.failClients=false;access.failPort=false;access.failSupport=true;partial=json(backend.request(WirelessDebuggingBackend.READ,""));
            check(partial.getInt("port")==45678&&partial.getJSONArray("clients").length()==1,"Capability failure does not erase other native fields");
            access.failSupport=false;access.flag=0;access.port=0;access.developer=0;
            partial=json(backend.request(WirelessDebuggingBackend.ENABLE,""));
            check(!partial.getBoolean("actionOk")&&partial.getBoolean("available")&&partial.getInt("enabled")==0&&access.writes==0,"Developer options gate preserves actual Off/readiness, never enables automatically");
            access.developer=-1;partial=json(backend.request(WirelessDebuggingBackend.ENABLE,""));check(!partial.getBoolean("actionOk")&&access.writes==0,"Unknown Developer options cannot authorize a write");
            access.developer=1;access.failWrite=true;partial=json(backend.request(WirelessDebuggingBackend.ENABLE,""));
            check(!partial.getBoolean("actionOk")&&partial.getBoolean("available")&&partial.getString("message").contains("denied")&&access.writes==0,"Write denial reports action failure, not privilege loss or successful On");
            access.failWrite=false;backend.request(WirelessDebuggingBackend.ENABLE,"");check(access.writes==1&&access.flag==1,"Only explicit permitted enable writes in fake access");
            backend.request(WirelessDebuggingBackend.PAIR,"invalid");check(access.pairs==0,"Invalid owner cannot start pairing");
            String token="00000000-0000-0000-0000-000000000001";
            access.failPair=true;partial=json(backend.request(WirelessDebuggingBackend.PAIR,token));check(!partial.getBoolean("actionOk")&&partial.getInt("port")==45678,"Pairing failure preserves live status");
            access.failPair=false;JSONObject pairing=json(backend.request(WirelessDebuggingBackend.PAIR,token));check(access.pairs==1,"Owned fake pairing starts once");
            check(access.code.matches("[0-9]{6}")&&pairing.getString("pairingCode").equals(access.code)&&access.service.equals(WirelessDebuggingBackend.serviceName(token)),"Native password/server credentials belong to the exact owner");
            backend.request(WirelessDebuggingBackend.PAIR,token);check(access.pairs==1,"Repeated owned request does not create another server");
            check(!json(backend.request(WirelessDebuggingBackend.READ,"")).has("pairingCode")&&!json(backend.request(WirelessDebuggingBackend.READ,"other")).has("pairingCode"),"Other READ requests cannot see credentials");
            check(json(backend.request(WirelessDebuggingBackend.READ,token)).getString("pairingCode").equals(access.code),"Owner READ retains code without a broadcast");
            backend.request(WirelessDebuggingBackend.CANCEL,"other");check(access.cancels==0,"Other owner cannot cancel pairing");
            backend.request(WirelessDebuggingBackend.CANCEL,token);check(access.cancels==1,"Matching owner cancels once");
            check(!json(backend.request(WirelessDebuggingBackend.READ,token)).has("pairingCode"),"Cancelled pairing leaves no credential");
            backend.request(WirelessDebuggingBackend.FORGET,"invalid");check(access.forgets==0,"Invalid device ID cannot forget anything");
            check(!json(backend.request(WirelessDebuggingBackend.FORGET,"00000000-0000-0000-0000-000000000003")).getBoolean("actionOk")&&access.forgets==0,"Expired unknown device fails closed");
            backend.request(WirelessDebuggingBackend.FORGET,"00000000-0000-0000-0000-000000000002");check(access.forgets==1,"Only exact selected fake device can be forgotten");
            backend.request(WirelessDebuggingBackend.DISABLE,"");check(access.writes==2&&access.flag==0,"Only explicit disable changes fake flag");
        }finally{backend.close();}
    }
    private void controllerTests()throws Exception{
        Context context=getTargetContext();Fake access=new Fake();WirelessDebuggingBackend backend=new WirelessDebuggingBackend(access);
        PodDebuggingController controller=new PodDebuggingController(context,(action,owner,reply)->reply.accept(backend.request(action,owner)),()->{},()->"198.51.100.42",new WirelessDebuggingInstrumentation.FakeDiscovery());
        try{

            controller.visible(true);check(controller.state.available&&controller.state.ip.equals("198.51.100.42")&&controller.state.port==45678,"App IP combines with helper metadata");
            access.failClients=true;controller.query();check(controller.state.available&&!controller.state.clientsKnown&&controller.state.ip.equals("198.51.100.42")&&controller.state.port==45678,"Client failure cannot hide IP/port or disable the switch");
            check(PodDebuggingWidget.at(controller.state.shape(),208,136)==PodDebuggingWidget.TOGGLE,"Partial reads retain control target");
            access.failPair=true;controller.action(PodDebuggingWidget.START_PAIR);check(controller.state.mode==0&&controller.state.code.isEmpty()&&controller.state.available,"Rejected pair leaves no phantom modal/private state");
            access.failFlags=true;access.failPort=true;controller.query();check(!controller.state.available&&controller.state.enabled==-1&&controller.state.ip.equals("198.51.100.42"),"IP remains available when native status is unknown");
            access.failFlags=false;access.failPort=false;access.failClients=false;controller.query();check(controller.state.available&&controller.state.message.isEmpty()&&controller.state.clientsKnown,"Fresh successful read clears stale failure text");
        }finally{controller.close();backend.close();}
        PodDebuggingController missing=new PodDebuggingController(context,(action,owner,reply)->reply.accept(WirelessDebuggingBackend.error("Shizuku or Root required")),()->{},()->"198.51.100.42");
        try{missing.visible(true);check(!missing.state.available&&missing.state.ip.equals("198.51.100.42"),"Actual missing helper does not erase public Wi-Fi IP");}finally{missing.close();}
    }
    private interface Throwing{void run()throws Exception;}
    private static void expectDenied(Throwing call)throws Exception{boolean denied=false;try{call.run();}catch(SecurityException|IllegalArgumentException expected){denied=true;}check(denied,"Unsafe identity/key/signature rejected before access");}
    private static JSONObject json(String data)throws Exception{return new JSONObject(data);}
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
