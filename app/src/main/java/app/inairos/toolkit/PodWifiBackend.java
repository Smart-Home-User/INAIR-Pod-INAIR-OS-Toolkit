package app.inairos.toolkit;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.AttributionSource;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Build;
import android.os.Process;
import android.os.Looper;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import java.lang.reflect.Proxy;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Scoped Wi-Fi access, constructed only by PrivilegedUserService, not the app UI.
 * Reads use the helper's shell/root Binder identity and shell attribution below.
 * Android checks that identity's Wi-Fi access; the app's location grant is not
 * the authority for this path. The four read-site lint exceptions reflect that
 * process boundary, not a runtime bypass: denials still invalidate choices below.
 * No command-line credentials, file writes, or logging.
 */
final class PodWifiBackend {
    private final Context base;
    private final Map<String,Entry> choices=new HashMap<>();
    private Context wifiContext;
    private WifiManager manager;
    private long lastScanRequest;
    private static final class Entry {
        final String name; final int security;
        int saved=-1,savedSecurity=-1,level=-100; boolean nearby,connected; long timestamp;
        Entry(String n,int s) {name=n;security=s;}
        String key(){return name+'\u0000'+security;}
    }
    PodWifiBackend(Context context) {base=context;}
    private WifiManager manager() throws Exception {
        if(manager!=null) return manager;
        if(base==null) throw new IllegalStateException();
        // Wi-Fi checks both Binder UID and the attributed package. The regular app
        // package must not be attributed to a shell/root helper.
        Context shell=base.createPackageContext("com.android.shell",0);
        wifiContext=new ContextWrapper(shell){
            @Override public String getPackageName(){return "com.android.shell";}
            @Override public String getOpPackageName(){return "com.android.shell";}
            @Override public AttributionSource getAttributionSource(){
                if(Build.VERSION.SDK_INT<31)return super.getAttributionSource();
                return new AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build();
            }
        };
        // ContextImpl retains the creator's op-package even after createPackageContext.
        // Construct a separate WifiManager with an explicit helper attribution instead.
        Object binder=HiddenApiBypass.invoke(Class.forName("android.os.ServiceManager"),null,"getService","wifi");
        Object service=HiddenApiBypass.invoke(Class.forName("android.net.wifi.IWifiManager$Stub"),null,"asInterface",binder);
        try{manager=(WifiManager)HiddenApiBypass.newInstance(WifiManager.class,wifiContext,service,Looper.getMainLooper());}
        catch(NoSuchMethodException newerPlatform){
            manager=(WifiManager)HiddenApiBypass.newInstance(WifiManager.class,wifiContext,service);
        }
        if(manager==null) throw new IllegalStateException();
        return manager;
    }
    synchronized String networks(boolean scan) {
        long identity=Binder.clearCallingIdentity();
        try {
            WifiManager wifi=manager();
            boolean enabled=wifi.isWifiEnabled();
            String notice="";
            if(scan && enabled) {
                long now=SystemClock.elapsedRealtime();
                if(lastScanRequest>0 && now-lastScanRequest<10_000L) notice="Wait a moment before rescanning";
                else {
                    lastScanRequest=now;
                    CountDownLatch finished=new CountDownLatch(1);
                    boolean[] updated={false};
                    BroadcastReceiver receiver=new BroadcastReceiver(){
                        @Override public void onReceive(Context c,Intent i){
                            updated[0]=i.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED,false);
                            finished.countDown();
                        }
                    };
                    boolean registered=false;
                    try {
                        if(Build.VERSION.SDK_INT>=33) wifiContext.registerReceiver(receiver,
                                new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),Context.RECEIVER_EXPORTED);
                        else wifiContext.registerReceiver(receiver,new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
                        registered=true;
                        if(!wifi.startScan()) notice="Scan unavailable · showing last results";
                        else if(!finished.await(4500,TimeUnit.MILLISECONDS) || !updated[0])
                            notice="Showing last scan results";
                    } finally {if(registered)wifiContext.unregisterReceiver(receiver);}
                }
            }
            LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();
            //noinspection MissingPermission
            if(enabled) for(ScanResult result:wifi.getScanResults()) {
                String name=result.SSID;
                if(name==null || name.isEmpty())continue;
                Entry item=new Entry(name,PodWifiSecurity.fromCapabilities(result.capabilities));
                Entry old=entries.get(item.key());
                if(old!=null && old.level>=result.level)continue;
                item.nearby=true;item.level=result.level;item.timestamp=result.timestamp;
                entries.put(item.key(),item);
            }
            WifiInfo info=wifi.getConnectionInfo();
            int connectedId=info!=null && info.getSupplicantState()==SupplicantState.COMPLETED ? info.getNetworkId() : -1;
            //noinspection MissingPermission
            List<WifiConfiguration> saved=wifi.getConfiguredNetworks();
            if(saved!=null) for(WifiConfiguration config:saved) {
                String name=PodWifiSecurity.unquote(config.SSID);
                if(name.isEmpty() || config.networkId<0)continue;
                Entry item=new Entry(name,security(config));
                Entry old=entries.get(item.key());
                if(old==null && item.security==PodWifiSecurity.SAE)
                    old=entries.get(name+'\u0000'+PodWifiSecurity.PSK);
                if(old!=null)item=old;
                item.saved=config.networkId;
                item.savedSecurity=security(config);
                item.connected=config.networkId==connectedId;
                entries.put(item.key(),item);
            }
            if(connectedId>=0) {
                String name=PodWifiSecurity.unquote(info.getSSID());
                for(Entry e:entries.values())if(e.name.equals(name) && e.saved==connectedId)e.connected=true;
            }
            ArrayList<Entry> sorted=new ArrayList<>(entries.values());
            // Configured transition networks may expose two security variants with
            // the same Android network ID. Show one connected profile, not duplicates.
            Map<Integer,Entry> connectedProfiles=new HashMap<>();
            for(Entry e:sorted)if(e.connected){
                Entry previous=connectedProfiles.get(e.saved);
                if(previous==null || (!previous.nearby && e.nearby))connectedProfiles.put(e.saved,e);
            }
            sorted.removeIf(e->e.connected && connectedProfiles.get(e.saved)!=e);
            sorted.sort((a,b)->{
                if(a.connected!=b.connected)return a.connected?-1:1;
                if((a.saved>=0)!=(b.saved>=0))return a.saved>=0?-1:1;
                if(a.nearby!=b.nearby)return a.nearby?-1:1;
                int signal=Integer.compare(b.level,a.level);
                return signal!=0?signal:a.name.compareToIgnoreCase(b.name);
            });
            Map<String,String> oldTokens=new HashMap<>();
            for(Map.Entry<String,Entry> e:choices.entrySet())oldTokens.put(e.getValue().key(),e.getKey());
            choices.clear();
            JSONArray array=new JSONArray();
            long now=SystemClock.elapsedRealtime();
            for(Entry e:sorted) {
                if(array.length()>=128)break;
                String token=oldTokens.get(e.key());
                if(token==null)token=UUID.randomUUID().toString();
                choices.put(token,e);
                array.put(new JSONObject().put("token",token).put("name",e.name)
                        .put("security",e.security).put("saved",e.saved>=0).put("connected",e.connected)
                        .put("nearby",e.nearby).put("level",e.level)
                        .put("age",e.timestamp>0?Math.max(0,now-e.timestamp/1000):-1));
            }
            return new JSONObject().put("enabled",enabled).put("notice",notice).put("networks",array).toString();
        } catch(InterruptedException failure){Thread.currentThread().interrupt();return failure("Scan interrupted");}
        catch(SecurityException denied){choices.clear();return failure("Wi-Fi permission unavailable · reconnect Toolkit");}
        catch(Exception failure){
            if(permissionDenied(failure)){choices.clear();return failure("Wi-Fi permission unavailable · reconnect Toolkit");}
            return failure("Wi-Fi access unavailable · reconnect Toolkit");
        }
        finally {Binder.restoreCallingIdentity(identity);}
    }
    synchronized String connect(String token,String password) {
        long identity=Binder.clearCallingIdentity();
        try {
            Entry entry=choices.get(token);
            if(entry==null)return "Network list changed · refresh";
            WifiManager wifi=manager();
            if(!wifi.isWifiEnabled())return "Turn Wi-Fi on first";
            Object configuration;
            if(entry.saved>=0)configuration=Integer.valueOf(entry.saved);
            else {
                String error=PodWifiSecurity.passwordError(entry.security,password);
                if(!error.isEmpty())return error;
                if(entry.name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>32)
                    return "Network name is not supported";
                WifiConfiguration config=new WifiConfiguration();
                config.SSID=PodWifiSecurity.quote(entry.name);
                int type=switch(entry.security){case PodWifiSecurity.PSK->2;case PodWifiSecurity.SAE->4;case PodWifiSecurity.OWE->6;default->0;};
                if(Build.VERSION.SDK_INT>=30)config.setSecurityParams(type);
                else config.allowedKeyManagement.set(entry.security==PodWifiSecurity.PSK?WifiConfiguration.KeyMgmt.WPA_PSK:
                        entry.security==PodWifiSecurity.SAE?8:entry.security==PodWifiSecurity.OWE?9:WifiConfiguration.KeyMgmt.NONE);
                if(entry.security==PodWifiSecurity.PSK || entry.security==PodWifiSecurity.SAE)
                    config.preSharedKey=entry.security==PodWifiSecurity.PSK && password.matches("[0-9a-fA-F]{64}")
                            ? password:PodWifiSecurity.quote(password);
                configuration=config;
            }
            if(entry.security==PodWifiSecurity.SAE && !wifi.isWpa3SaeSupported())return "WPA3 is not supported by this Pod";
            if(entry.security==PodWifiSecurity.OWE && !wifi.isEnhancedOpenSupported())return "Enhanced open is not supported by this Pod";
            CountDownLatch complete=new CountDownLatch(1);
            String[] outcome={"Connection request timed out"};
            Class<?> listenerType=Class.forName("android.net.wifi.WifiManager$ActionListener");
            int notAuthorized=authorizationFailure(listenerType);
            boolean[] denied={false};
            Object listener=Proxy.newProxyInstance(listenerType.getClassLoader(),new Class<?>[]{listenerType},(proxy,method,args)->{
                if(method.getName().equals("onSuccess")){outcome[0]="requested";complete.countDown();}
                else if(method.getName().equals("onFailure")){
                    denied[0]=notAuthorized>=0 && args!=null && args.length==1
                            && args[0] instanceof Integer reason && reason==notAuthorized;
                    outcome[0]="Connection request rejected";complete.countDown();
                }
                else if(method.getName().equals("toString"))return "Pod Wi-Fi listener";
                else if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);
                else if(method.getName().equals("equals"))return proxy==args[0];
                return null;
            });
            HiddenApiBypass.invoke(WifiManager.class,wifi,"connect",configuration,listener);
            if(!complete.await(4,TimeUnit.SECONDS)){
                choices.remove(token);return "Connection request timed out · refresh to check";
            }
            if(denied[0]){choices.clear();return "Connection permission unavailable · refresh to check";}
            return outcome[0];
        } catch(InterruptedException failure){Thread.currentThread().interrupt();return "Connection request interrupted";}
        catch(SecurityException denied){choices.clear();return "Connection permission unavailable · refresh to check";}
        catch(Exception failure){
            if(permissionDenied(failure)){choices.clear();return "Connection permission unavailable · refresh to check";}
            return "Connection unavailable · use Android settings";
        }
        finally {Binder.restoreCallingIdentity(identity);}
    }
    private static int security(WifiConfiguration c) {
        if(c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_EAP)
                || c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.IEEE8021X)
                || c.allowedKeyManagement.get(10))return PodWifiSecurity.ENTERPRISE;
        if(c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_PSK))return PodWifiSecurity.PSK;
        if(c.allowedKeyManagement.get(8))return PodWifiSecurity.SAE;
        if(c.allowedKeyManagement.get(9))return PodWifiSecurity.OWE;
        if(c.wepKeys!=null && c.wepKeys.length>0 && c.wepKeys[0]!=null)return PodWifiSecurity.UNSUPPORTED;
        return PodWifiSecurity.OPEN;
    }

    synchronized String forget(String token) {
        long identity=Binder.clearCallingIdentity();
        try {
            Entry entry=choices.get(token);
            if(entry==null)return "Network list changed · refresh";
            if(entry.saved<0)return "This network is not saved";
            WifiManager wifi=manager();
            // Revalidate identity before deleting; an old selection must not remove
            // a different profile if Android has changed its network IDs.
            boolean matches=false;
            //noinspection MissingPermission
            List<WifiConfiguration> saved=wifi.getConfiguredNetworks();
            if(saved!=null)for(WifiConfiguration config:saved)
                if(config.networkId==entry.saved && entry.name.equals(PodWifiSecurity.unquote(config.SSID))
                        && security(config)==entry.savedSecurity){matches=true;break;}
            if(!matches)return "Saved network changed · refresh";
            CountDownLatch complete=new CountDownLatch(1);
            String[] outcome={"Forget request timed out · refresh to check"};
            Class<?> listenerType=Class.forName("android.net.wifi.WifiManager$ActionListener");
            int notAuthorized=authorizationFailure(listenerType);
            boolean[] denied={false};
            Object listener=Proxy.newProxyInstance(listenerType.getClassLoader(),new Class<?>[]{listenerType},(proxy,method,args)->{
                if(method.getName().equals("onSuccess")){outcome[0]="forgotten";complete.countDown();}
                else if(method.getName().equals("onFailure")){
                    denied[0]=notAuthorized>=0 && args!=null && args.length==1
                            && args[0] instanceof Integer reason && reason==notAuthorized;
                    outcome[0]="Forget request rejected";complete.countDown();
                }
                else if(method.getName().equals("toString"))return "Pod Wi-Fi forget listener";
                else if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);
                else if(method.getName().equals("equals"))return proxy==args[0];
                return null;
            });
            // Use Android's privileged Forget operation, not direct credential-file edits.
            HiddenApiBypass.invoke(WifiManager.class,wifi,"forget",entry.saved,listener);
            if(!complete.await(4,TimeUnit.SECONDS)){
                choices.remove(token);return "Forget request timed out · refresh to check";
            }
            if(denied[0]){choices.clear();return "Forget permission unavailable · refresh to check";}
            if(!"forgotten".equals(outcome[0]))return outcome[0];
            //noinspection MissingPermission
            saved=wifi.getConfiguredNetworks();
            if(saved==null)return "Forget status unavailable · refresh to check";
            for(WifiConfiguration config:saved)
                if(config.networkId==entry.saved)return "Forget not confirmed · refresh to check";
            int removedId=entry.saved;
            choices.entrySet().removeIf(choice->choice.getValue().saved==removedId);
            return "forgotten";
        } catch(InterruptedException interrupted){Thread.currentThread().interrupt();return "Forget interrupted · refresh to check";}
        catch(SecurityException denied){choices.clear();return "Forget permission unavailable · refresh to check";}
        catch(Exception unavailable){
            if(permissionDenied(unavailable)){choices.clear();return "Forget permission unavailable · refresh to check";}
            return "Forget unavailable · use Android settings";
        }
        finally {Binder.restoreCallingIdentity(identity);}
    }
    private static boolean permissionDenied(Throwable failure){
        // Reflective framework calls wrap the actual denial; never inspect exception messages.
        for(int depth=0;failure!=null && depth<8;depth++,failure=failure.getCause())
            if(failure instanceof SecurityException)return true;
        return false;
    }
    private static int authorizationFailure(Class<?> listenerType){
        // Some SDKs report denial through ActionListener, not a thrown exception.
        // Read the platform's named constant; an absent/unknown value is not permission proof.
        try{
            for(Field field:HiddenApiBypass.getStaticFields(listenerType))
                if(field.getName().equals("FAILURE_NOT_AUTHORIZED") && field.getType()==int.class){
                    field.setAccessible(true);return field.getInt(null);
                }
        }catch(ReflectiveOperationException | RuntimeException unavailable){}
        return -1;
    }
    private static String failure(String message){
        try{return new JSONObject().put("error",message).toString();}catch(Exception ignored){return "{}";}
    }
}
