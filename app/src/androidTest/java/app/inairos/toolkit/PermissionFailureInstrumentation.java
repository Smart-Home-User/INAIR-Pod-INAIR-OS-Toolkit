package app.inairos.toolkit;

import android.Manifest;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Bundle;
import android.os.Looper;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/** Emulator-only synthetic permission failures: no scans, network mutations or microphone capture. */
public final class PermissionFailureInstrumentation extends Instrumentation {
    private final List<String> failures=new ArrayList<>();
    private int passed;
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        if(!"1".equals(property("ro.kernel.qemu"))){result.putString("result","FAIL: owned emulator required");finish(0,result);return;}
        scenario("wifi_scan_denied",()->wifiDenied("getScanResults",false));
        scenario("wifi_saved_denied",()->wifiDenied("getConfiguredNetworks",false));
        scenario("wifi_forget_denied",()->wifiDenied("getConfiguredNetworks",true));
        scenario("wifi_connect_denied",this::connectDenied);
        scenario("wifi_reflective_connect_denied",()->reflectiveDenied("connect"));
        scenario("wifi_reflective_forget_denied",()->reflectiveDenied("forget"));
        scenario("wifi_connect_busy",()->operationResult("connect",false));
        scenario("wifi_forget_busy",()->operationResult("forget",false));
        scenario("wifi_connect_success",()->operationResult("connect",true));
        scenario("wifi_forget_success",()->operationResult("forget",true));
        scenario("wifi_connect_late_denial",()->lateDenial("connect"));
        scenario("wifi_forget_late_denial",()->lateDenial("forget"));
        scenario("wifi_success",this::wifiSuccess);
        scenario("bounded_permission_causes",this::boundedCauses);
        scenario("wifi_controller_error_idle",this::controllerErrorIdle);
        scenario("mic_start_denied",this::microphoneStartDenied);
        scenario("mic_retry_denied",()->microphoneRetryDenied(false));
        scenario("mic_permission_lost_before_retry",()->microphoneRetryDenied(true));
        result.putString("result",failures.isEmpty()?"PASS: "+passed+" synthetic permission paths; stale Wi-Fi choices invalidated, no mutations/replay, microphone denied before capture/retry"
                :"FAIL: "+String.join("; ",failures));
        finish(failures.isEmpty()?-1:0,result);
    }
    private interface Checked{void run()throws Exception;}
    private void scenario(String name,Checked test){try{test.run();passed++;}catch(Throwable error){failures.add(name+": "+error);}}
    private static final class WifiFixture{
        final PodWifiBackend backend;final int[] calls={0},mutations={0};
        final android.os.Handler lateHandler=new android.os.Handler(Looper.getMainLooper());
        final java.util.concurrent.CountDownLatch lateDelivered=new java.util.concurrent.CountDownLatch(1);
        Runnable lateWork;Throwable lateFailure;
        WifiFixture(Context context,String denied)throws Exception{
            backend=new PodWifiBackend(null);
            Class<?> api=Class.forName("android.net.wifi.IWifiManager");
            Object service=Proxy.newProxyInstance(api.getClassLoader(),new Class<?>[]{api},(proxy,method,args)->{
                String name=method.getName();calls[0]++;
                if(name.equals("connect")||name.equals("forget")||name.equals("startScan")){
                    mutations[0]++;
                    if(name.equals(denied))throw new SecurityException("synthetic private detail must not be returned");
                    if(denied.equals(name+"_busy")||denied.equals(name+"_success")||denied.equals(name+"_late")){
                        Class<?> callback=Class.forName("android.net.wifi.IActionListener");
                        for(Object arg:args)if(callback.isInstance(arg)){
                            if(denied.endsWith("_late")){
                                lateWork=()->{try{HiddenApiBypass.invoke(callback,arg,"onFailure",4);}catch(Throwable failure){lateFailure=failure;}finally{lateDelivered.countDown();}};
                                lateHandler.postDelayed(lateWork,5000);
                            }else if(denied.endsWith("_success"))HiddenApiBypass.invoke(callback,arg,"onSuccess");
                            else HiddenApiBypass.invoke(callback,arg,"onFailure",2);
                            return null;
                        }
                        throw new AssertionError("Synthetic action callback missing");
                    }
                    throw new AssertionError("No real/synthetic network mutation expected");
                }
                if(name.equals(denied))throw new SecurityException("synthetic private detail must not be returned");
                if(name.equals("asBinder"))return new Binder();
                if(name.equals("getWifiEnabledState"))return WifiManager.WIFI_STATE_ENABLED;
                if(name.equals("getScanResults")||name.equals("getConfiguredNetworks")){
                    List<?> values=List.of();
                    if(name.equals("getConfiguredNetworks")&&denied.startsWith("forget")
                            &&!(denied.equals("forget_success")&&mutations[0]>0)){
                        android.net.wifi.WifiConfiguration config=new android.net.wifi.WifiConfiguration();
                        config.networkId=17;config.SSID=PodWifiSecurity.quote("Synthetic network");
                        config.allowedKeyManagement.set(android.net.wifi.WifiConfiguration.KeyMgmt.NONE);values=List.of(config);
                    }
                    if(List.class.isAssignableFrom(method.getReturnType()))return values;
                    return HiddenApiBypass.newInstance(method.getReturnType(),values);
                }
                if(method.getReturnType()==boolean.class)return false;
                if(method.getReturnType()==int.class)return 0;
                if(method.getReturnType()==long.class)return 0L;
                return null;
            });
            Object manager;
            try{manager=HiddenApiBypass.newInstance(WifiManager.class,context,service,Looper.getMainLooper());}
            catch(NoSuchMethodException older){manager=HiddenApiBypass.newInstance(WifiManager.class,context,service);}
            set(backend,"manager",manager);
        }
    }
    @SuppressWarnings("unchecked") private static Map<String,Object> choices(PodWifiBackend b)throws Exception{return (Map<String,Object>)get(b,"choices");}
    private static void seed(PodWifiBackend backend)throws Exception{
        Class<?> entry=Class.forName("app.inairos.toolkit.PodWifiBackend$Entry");
        Constructor<?> constructor=entry.getDeclaredConstructor(String.class,int.class);constructor.setAccessible(true);
        Object value=constructor.newInstance("Synthetic network",PodWifiSecurity.OPEN);set(value,"saved",17);set(value,"savedSecurity",PodWifiSecurity.OPEN);
        choices(backend).put("fixture-token",value);
    }
    private void wifiDenied(String denied,boolean forget)throws Exception{
        WifiFixture f=new WifiFixture(getTargetContext(),denied);seed(f.backend);
        int uid=Binder.getCallingUid();
        String result=forget?f.backend.forget("fixture-token"):f.backend.networks(false);
        check(result.contains("permission"),"Permission denial must have an explicit safe result");
        check(!result.contains("synthetic private")&&!result.contains("Synthetic network"),"Permission errors do not disclose exception/profile text");
        check(choices(f.backend).isEmpty(),"Permission denial must invalidate stale selections");
        int calls=f.calls[0];check(f.backend.connect("fixture-token","").equals("Network list changed · refresh"),"Denied list cannot be used to connect");
        check(f.backend.forget("fixture-token").equals("Network list changed · refresh"),"Denied list cannot be used to forget");
        check(f.calls[0]==calls&&f.mutations[0]==0,"No service calls or mutation replay from invalidated token");
        check(Binder.getCallingUid()==uid,"Calling identity preserved after failure");
    }
    private void connectDenied()throws Exception{
        WifiFixture f=new WifiFixture(getTargetContext(),"getWifiEnabledState");seed(f.backend);
        String result=f.backend.connect("fixture-token","");
        check(result.contains("permission")&&choices(f.backend).isEmpty()&&f.mutations[0]==0,"Denied connect invalidates selection without retry");
    }
    private void wifiSuccess()throws Exception{
        WifiFixture f=new WifiFixture(getTargetContext(),"");seed(f.backend);
        JSONObject result=new JSONObject(f.backend.networks(false));
        check(result.optBoolean("enabled")&&result.getJSONArray("networks").length()==0&&!result.has("error"),"Authorized empty snapshot retains normal response shape");
        check(choices(f.backend).isEmpty()&&f.mutations[0]==0,"Successful snapshot replaces old choices without side effects");
    }
    private void reflectiveDenied(String operation)throws Exception{
        WifiFixture f=new WifiFixture(getTargetContext(),operation);seed(f.backend);
        String result=operation.equals("connect")?f.backend.connect("fixture-token",""):f.backend.forget("fixture-token");
        check(f.mutations[0]==1,"Fixture must reach the actual reflective operation");
        check(result.contains("permission")&&choices(f.backend).isEmpty(),"Reflective denial must invalidate selections with a safe result; got="+result+"; remaining tokens="+choices(f.backend).size());
        int calls=f.calls[0];
        check(f.backend.connect("fixture-token","").equals("Network list changed · refresh")&&f.backend.forget("fixture-token").equals("Network list changed · refresh"),"Reflective denial cannot replay from old token");
        check(f.calls[0]==calls&&f.mutations[0]==1,"No second request after reflected permission denial");
        check(!result.contains("synthetic private"),"Reflected exception text is not exposed");
    }
    private void boundedCauses()throws Exception{
        Method check=PodWifiBackend.class.getDeclaredMethod("permissionDenied",Throwable.class);check.setAccessible(true);
        check(Boolean.TRUE.equals(check.invoke(null,new RuntimeException(new java.lang.reflect.InvocationTargetException(new SecurityException("private detail"))))),"Nested reflected permission cause is recognized by type");
        RuntimeException a=new RuntimeException(),b=new RuntimeException();a.initCause(b);b.initCause(a);
        check(Boolean.FALSE.equals(check.invoke(null,a)),"Cyclic non-permission causes terminate within bound");
        check(Boolean.FALSE.equals(check.invoke(null,new IllegalStateException("SecurityException text is not authority"))),"Classifier never treats exception text as a permission decision");
        Method reason=PodWifiBackend.class.getDeclaredMethod("authorizationFailure",Class.class);reason.setAccessible(true);
        check(Integer.valueOf(4).equals(reason.invoke(null,Class.forName("android.net.wifi.WifiManager$ActionListener"))),"Owned API35 reports its actual named unauthorized reason");
        check(Integer.valueOf(-1).equals(reason.invoke(null,String.class)),"Absent named reason cannot become permission proof");
    }
    private void operationResult(String operation,boolean success)throws Exception{
        WifiFixture f=new WifiFixture(getTargetContext(),operation+(success?"_success":"_busy"));seed(f.backend);
        String result=operation.equals("connect")?f.backend.connect("fixture-token",""):f.backend.forget("fixture-token");
        String expected=success?(operation.equals("connect")?"requested":"forgotten"):(operation.equals("connect")?"Connection request rejected":"Forget request rejected");
        check(result.equals(expected)&&f.mutations[0]==1,"Successful/busy action retains existing result without retry");
        check(choices(f.backend).isEmpty()==(success&&operation.equals("forget")),"Only successful forget or confirmed denial invalidates the corresponding choices");
    }
    private void lateDenial(String operation)throws Exception{
        WifiFixture f=new WifiFixture(getTargetContext(),operation+"_late");seed(f.backend);
        try{
            String result=operation.equals("connect")?f.backend.connect("fixture-token",""):f.backend.forget("fixture-token");
            check(result.contains("timed out")&&!choices(f.backend).containsKey("fixture-token"),"Uncertain timed-out request invalidates its token before callback");
            int calls=f.calls[0];
            check(f.backend.connect("fixture-token","").equals("Network list changed · refresh")&&f.backend.forget("fixture-token").equals("Network list changed · refresh"),"Timeout cannot replay a network mutation");
            check(f.calls[0]==calls&&f.mutations[0]==1,"No second service request after timeout");
            seed(f.backend);Object refreshed=choices(f.backend).remove("fixture-token");choices(f.backend).put("refreshed-token",refreshed);
            check(f.lateDelivered.await(3,java.util.concurrent.TimeUnit.SECONDS)&&f.lateFailure==null,"Delayed synthetic denial was delivered");
            runOnMainSync(()->{});
            check(choices(f.backend).size()==1&&choices(f.backend).containsKey("refreshed-token"),"Late callback cannot invalidate a newer snapshot");
        }finally{if(f.lateWork!=null)f.lateHandler.removeCallbacks(f.lateWork);}
    }
    private void controllerErrorIdle(){
        runOnMainSync(()->{
            Context context=new ContextWrapper(getTargetContext()){
                @Override public Object getSystemService(String name){return Context.WIFI_SERVICE.equals(name)?null:super.getSystemService(name);}
            };
            int[] reads={0};
            PodWifiController controller=new PodWifiController(context,new PodWifiController.Access(){
                public void enable(java.util.function.Consumer<String> callback){throw new AssertionError("No enable expected");}
                public void networks(boolean scan,java.util.function.Consumer<String> callback){reads[0]++;check(!scan,"No radio scan from opening error state");callback.accept("{\"error\":\"Permission unavailable\"}");}
                public void connect(String token,String password,java.util.function.Consumer<String> callback){throw new AssertionError("No connect expected");}
                public void forget(String token,java.util.function.Consumer<String> callback){throw new AssertionError("No forget expected");}
            },()->{});
            try{
                controller.open();PodWifiBrowser.State state=controller.snapshot();
                check(reads[0]==1&&!state.busy&&!state.scanning&&state.message.equals("Permission unavailable"),"Denied snapshot leaves an idle, visible error state");
                android.os.Handler handler=(android.os.Handler)get(controller,"main");
                check(!handler.hasCallbacks((Runnable)get(controller,"poll"))&&!handler.hasCallbacks((Runnable)get(controller,"scanTick")),"No polling/animation retry loop after denied snapshot");
            }catch(Exception e){throw new RuntimeException(e);}finally{controller.close();}
        });
    }
    private static final class MicContext extends ContextWrapper{
        final boolean loseOnRetry;int checks,audioQueries;
        MicContext(Context base,boolean loseOnRetry){super(base);this.loseOnRetry=loseOnRetry;}
        @Override public Context getApplicationContext(){return this;}
        @Override public int checkSelfPermission(String permission){
            if(Manifest.permission.RECORD_AUDIO.equals(permission))return loseOnRetry&&checks++==0?PackageManager.PERMISSION_GRANTED:PackageManager.PERMISSION_DENIED;
            return super.checkSelfPermission(permission);
        }
        @Override public Object getSystemService(String name){
            if(Context.AUDIO_SERVICE.equals(name)){audioQueries++;if(!loseOnRetry)throw new IllegalStateException("Microphone discovery before permission");return null;}
            return super.getSystemService(name);
        }
    }
    private void microphoneStartDenied(){
        MicContext context=new MicContext(getTargetContext(),false);int[] unavailable={0},levels={0};
        SoundMeter meter=new SoundMeter(context,new SoundMeter.Listener(){public void onLevel(float d,float min,float max){levels[0]++;}public void onUnavailable(int reason){unavailable[0]=reason;}});
        check(!meter.start()&&!meter.isRunning(),"Denied start remains stopped");
        check(context.audioQueries==0&&unavailable[0]==SoundMeter.UNAVAILABLE_CAPTURE&&levels[0]==0,"Denied start does not discover/open a microphone or emit readings");
    }
    private void microphoneRetryDenied(boolean loseOnRetry)throws Exception{
        MicContext context=new MicContext(getTargetContext(),loseOnRetry);
        SoundMeter meter=new SoundMeter(context,new SoundMeter.Listener(){public void onLevel(float d,float min,float max){throw new AssertionError("No reading expected");}public void onUnavailable(int reason){}});
        Class<?> type=Class.forName("app.inairos.toolkit.SoundMeter$Capture");Constructor<?> constructor=type.getDeclaredConstructor(long.class,AudioDeviceInfo.class);constructor.setAccessible(true);
        Object capture=constructor.newInstance(1L,null);
        Method open=SoundMeter.class.getDeclaredMethod("openNextRecorder",type);open.setAccessible(true);
        check(Boolean.FALSE.equals(open.invoke(meter,capture)),"Denied retry returns unavailable");
        check((int)get(capture,"inputConfigIndex")==0&&get(capture,"recorder")==null,"Denied retry cannot advance/open an input config");
        check(context.audioQueries==(loseOnRetry?1:0),"Permission loss is rechecked before retry, without capture");
    }
    private static Object get(Object object,String name)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    private static void set(Object object,String name,Object value)throws Exception{Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);f.set(object,value);}
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static String property(String key){try{return (String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,key);}catch(Exception e){return "";}}
}
