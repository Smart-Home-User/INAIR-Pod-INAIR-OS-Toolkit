package app.inairos.toolkit;

import android.Manifest;
import android.app.KeyguardManager;
import android.os.PowerManager;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.AttributionSource;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;

import java.lang.reflect.Executable;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import java.util.List;

/**
 * Android-only boundary. No grant, service publication or discovery. Bond removal, declining a
 * stray pairing request and turning the radio on or off, and a device's Pod audio on or off only
 * run as the user's actions (or Toolkit's own pairing). Reading a device's identity address changes nothing.
 */
final class BluetoothPairingPlatform implements BluetoothPairingHelper.Platform {
    private static final Object FRAMEWORK_INIT_LOCK=new Object();
    private static boolean frameworkInitAttempted;
    private static final String DIAGNOSTIC_TAG="INAIRBtPairing";
    private static final String PRIVILEGED="android.permission.BLUETOOTH_PRIVILEGED";
    private static final int ANDROID_UID_USER_RANGE=100_000;
    private final Context supplied;
    private int expectedOwnerUser=-1;
    private Context bluetoothContext;
    private BluetoothAdapter adapter;
    private volatile boolean closed;
    /** Bound on Android's own Bluetooth command, the root fallback in {@link #setRadio}. */
    private static final long RADIO_COMMAND_MS=5000L;

    BluetoothPairingPlatform(Context context){supplied=context;}

    @Override public int prepare(BluetoothPairingHelper.Observer observer) {
        return prepareFor(observer,true);
    }
    /** {@code requireRadio} false lets the Bluetooth button turn a switched-off radio back on. */
    private int prepareFor(BluetoothPairingHelper.Observer observer,boolean requireRadio) {
        String stage="SDK_CONTEXT";trace(stage);
        if(supplied==null||Build.VERSION.SDK_INT!=34)return report(stage,BluetoothPairingEvent.CAPABILITY,null);
        try {
            stage="UID";trace(stage);
            int uid=Process.myUid();
            if(uid!=0&&uid!=2000)return report(stage,BluetoothPairingEvent.ATTRIBUTION,null);
            stage="FRAMEWORK_MANAGER";trace(stage);
            if(!ensureFrameworkManager())
                return report(stage,closed?BluetoothPairingEvent.CANCELLED:BluetoothPairingEvent.UNINITIALIZED,null);
            stage="CONTEXT";trace(stage);
            Context context=uid==2000?createShellContext():supplied;
            if(context==null)return report(stage,BluetoothPairingEvent.ATTRIBUTION,null);
            bluetoothContext=context;
            stage="FRAMEWORK_ATTRIBUTION";trace(stage);
            AttributionSource framework=uid==0?(AttributionSource)AttributionSource.class
                    .getMethod("myAttributionSource").invoke(null):context.getAttributionSource();
            if(!validSource(context,framework,uid,framework)) {
                if(uid==2000)traceShellSource("FRAMEWORK_ATTRIBUTION",framework);
                else traceRootSource("FRAMEWORK_ATTRIBUTION",framework);
                return report(stage,BluetoothPairingEvent.ATTRIBUTION,null);
            }
            stage="PERMISSION";trace(stage);
            if(context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED
                    ||context.checkSelfPermission(PRIVILEGED)!=PackageManager.PERMISSION_GRANTED)
                return report(stage,BluetoothPairingEvent.PERMISSION,null);
            stage="ADAPTER";trace(stage);
            if(uid==2000) {
                BluetoothManager manager=context.getSystemService(BluetoothManager.class);
                adapter=manager==null?null:manager.getAdapter();
            } else {
                // Uses the framework's own source, including its documented root fallback.
                // No AttributionSource is constructed or rewritten here.
                adapter=BluetoothAdapter.getDefaultAdapter();
            }
            if(adapter==null)return report(stage,BluetoothPairingEvent.UNINITIALIZED,null);
            stage="ADAPTER_ATTRIBUTION";trace(stage);
            AttributionSource actual=(AttributionSource)BluetoothAdapter.class
                    .getMethod("getAttributionSource").invoke(adapter);
            if(!validSource(context,actual,uid,framework)) {
                if(uid==2000)traceShellSource("ADAPTER_ATTRIBUTION",actual);
                else traceRootSource("ADAPTER_ATTRIBUTION",actual);
                return report(stage,BluetoothPairingEvent.ATTRIBUTION,null);
            }
            stage="RADIO";trace(stage);
            if(requireRadio&&adapter.getState()!=BluetoothAdapter.STATE_ON)return report(stage,BluetoothPairingEvent.RADIO_OFF,null);
            stage="PROTECTED_ACTIONS";trace(stage);
            if(!protectedAction(BluetoothDevice.ACTION_PAIRING_REQUEST)
                    ||!protectedAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                    ||!protectedAction("android.bluetooth.device.action.PAIRING_CANCEL")
                    ||!protectedAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                    ||!protectedAction(Intent.ACTION_SCREEN_OFF))return report(stage,BluetoothPairingEvent.TRUST,null);
            stage="VARIANTS";trace(stage);
            if(BluetoothDevice.class.getField("PAIRING_VARIANT_PASSKEY_CONFIRMATION").getInt(null)!=2
                    ||BluetoothDevice.class.getField("PAIRING_VARIANT_CONSENT").getInt(null)!=3)
                return report(stage,BluetoothPairingEvent.UNSUPPORTED,null);
            // Matched Pod Binder enforces CONNECT attribution and PRIVILEGED for this read.
            stage="PROFILES";trace(stage);
            if(requireRadio) {
                Object profiles=BluetoothAdapter.class.getMethod("getSupportedProfiles").invoke(adapter);
                if(!(profiles instanceof List<?> list)||list.isEmpty()||list.size()>64)
                    return report(stage,BluetoothPairingEvent.CAPABILITY,null);
                for(Object profile:list)if(!(profile instanceof Integer))return report(stage,BluetoothPairingEvent.CAPABILITY,null);
            }
            stage="OWNER_ENVIRONMENT";trace(stage);
            ApplicationInfo owner=supplied.getApplicationInfo();
            if(owner==null||owner.uid<0)return report(stage,BluetoothPairingEvent.OWNER_LOST,null);
            expectedOwnerUser=owner.uid/ANDROID_UID_USER_RANGE;
            if(!interactionAllowed())return report(stage,BluetoothPairingEvent.OWNER_LOST,null);
            return report("READY",BluetoothPairingEvent.NONE,null);
        } catch(Exception|LinkageError unavailable) {
            Throwable cause=unavailable instanceof InvocationTargetException?unavailable.getCause():unavailable;
            close();
            return report(stage,cause instanceof SecurityException?BluetoothPairingEvent.PERMISSION:BluetoothPairingEvent.CAPABILITY,cause);
        }
    }
    /** Also used by BluetoothInputStandby (the helper's own Bluetooth identity). */
    Context createShellContext() throws ReflectiveOperationException,
            PackageManager.NameNotFoundException {
        final String shellPackage = "com.android.shell";
        trace("SHELL_PACKAGE");
        ApplicationInfo installed = supplied.getPackageManager().getApplicationInfo(shellPackage, 0);
        int uid = Process.myUid();
        boolean installedOwner = uid == 2000 && installed != null && installed.uid == uid
                && shellPackage.equals(installed.packageName);
        traceCheck("SHELL_PACKAGE", installedOwner);
        if (!installedOwner) return null;

        trace("SHELL_THREAD");
        Class<?> threadType = Class.forName("android.app.ActivityThread", true, null);
        Object thread = threadType.getMethod("currentActivityThread").invoke(null);
        traceCheck("SHELL_THREAD", thread != null);
        if (thread == null) return null;

        trace("SHELL_LOADED_PACKAGE");
        Class<?> compatibilityType = Class.forName("android.content.res.CompatibilityInfo", true, null);
        Object compatibility = compatibilityType.getField("DEFAULT_COMPATIBILITY_INFO").get(null);
        Class<?> loadedType = Class.forName("android.app.LoadedApk", true, null);
        Object loaded = threadType.getMethod("getPackageInfo", ApplicationInfo.class,
                compatibilityType, int.class).invoke(thread, installed, compatibility, 0);
        boolean loadedPackage = loadedType.isInstance(loaded);
        traceCheck("SHELL_LOADED_PACKAGE", loadedPackage);
        if (!loadedPackage) return null;

        trace("SHELL_APP_CONTEXT");
        Class<?> contextType = Class.forName("android.app.ContextImpl", true, null);
        java.lang.reflect.Method factory = contextType.getDeclaredMethod("createAppContext", threadType, loadedType);
        factory.setAccessible(true);
        Object created = factory.invoke(null, thread, loaded);
        traceCheck("SHELL_APP_CONTEXT", created instanceof Context);
        if (!(created instanceof Context context)) return null;

        trace("SHELL_CONTEXT_IDENTITY");
        ApplicationInfo actual = context.getApplicationInfo();
        boolean contextOwner = shellPackage.equals(context.getPackageName()) && actual != null
                && actual.uid == uid && shellPackage.equals(actual.packageName);
        traceCheck("SHELL_CONTEXT_IDENTITY", contextOwner);
        return contextOwner ? context : null;
    }
    boolean ensureFrameworkManager()throws ReflectiveOperationException {
        synchronized(FRAMEWORK_INIT_LOCK) {
            if(closed)return false;
            Class<?> initializer=Class.forName("android.bluetooth.BluetoothFrameworkInitializer",true,null);
            java.lang.reflect.Method getter=initializer.getMethod("getBluetoothServiceManager");
            if(getter.invoke(null)!=null)return !closed;
            if(frameworkInitAttempted)return false;
            Class<?> type=Class.forName("android.os.BluetoothServiceManager",true,null);
            Object manager=type.getConstructor().newInstance();
            java.lang.reflect.Method setter=initializer.getMethod("setBluetoothServiceManager",type);
            if(closed)return false;
            // Our lock serializes our callers, not unrelated framework initialization.
            if(getter.invoke(null)!=null)return !closed;
            if(closed)return false;
            frameworkInitAttempted=true; // Never repeat an admitted or uncertain setter invocation.
            setter.invoke(null,manager);
            Object installed=getter.invoke(null);
            return !closed&&installed==manager;
        }
    }
    private static void trace(String stage) {
        if(BuildConfig.DIAGNOSTICS)try{android.util.Log.i(DIAGNOSTIC_TAG,"prepare stage="+stage);}
        catch(RuntimeException ignored){} // Diagnostics must not alter capability results.
    }
    private static void traceCheck(String stage, boolean accepted) {
        if (BuildConfig.DIAGNOSTICS) try {
            android.util.Log.i(DIAGNOSTIC_TAG, "prepare check=" + stage + " accepted=" + accepted);
        } catch (RuntimeException ignored) {} // Fixed stage and boolean only, never identity data.
    }
    private static void traceShellSource(String stage, AttributionSource source) {
        if (Build.VERSION.SDK_INT >= 31 && BuildConfig.DIAGNOSTICS) try {
            android.util.Log.i(DIAGNOSTIC_TAG, "prepare source=" + stage
                    + " present=" + (source != null)
                    + " unchained=" + (source != null && source.getNext() == null)
                    + " shellUid=" + (source != null && source.getUid() == 2000)
                    + " shellPackage=" + (source != null && "com.android.shell".equals(source.getPackageName())));
        } catch (RuntimeException ignored) {} // No names, UIDs, keys or other identity values.
    }
    /** Root helpers: which kind of identity the framework gave, as fixed words (no names or other values). */
    private static void traceRootSource(String stage, AttributionSource source) {
        if (Build.VERSION.SDK_INT >= 31 && BuildConfig.DIAGNOSTICS) try {
            String kind = source == null ? "none" : source.getUid() == 0 ? "root" : source.getUid() == 1000 ? "system" : "other";
            String pkg = source == null ? "none" : "android".equals(source.getPackageName()) ? "system"
                    : BuildConfig.APPLICATION_ID.equals(source.getPackageName()) ? "toolkit" : "other";
            android.util.Log.i(DIAGNOSTIC_TAG, "prepare source=" + stage + " uid=" + kind + " package=" + pkg
                    + " unchained=" + (source != null && source.getNext() == null));
        } catch (RuntimeException ignored) {}
    }
    private static int report(String stage,int reason,Throwable failure) {
        if(BuildConfig.DIAGNOSTICS)try{android.util.Log.i(DIAGNOSTIC_TAG,"prepare result="+stage+" reason="+reason
                +(failure==null?"":" exception="+failure.getClass().getName()));}
        catch(RuntimeException ignored){} // Never pass a Throwable or its message to the logger.
        return reason;
    }
    private static boolean validSource(Context context,AttributionSource source,int uid,AttributionSource framework)
            throws PackageManager.NameNotFoundException {
        if(Build.VERSION.SDK_INT<31)return false;
        if(source==null||source.getNext()!=null||source.getPackageName()==null)return false;
        String name=source.getPackageName();
        int owner=context.getPackageManager().getApplicationInfo(name,0).uid;
        if(uid==2000)return owner==2000&&source.getUid()==2000&&"com.android.shell".equals(name);
        if(uid!=0||framework==null||source.getUid()!=framework.getUid()||!name.equals(framework.getPackageName()))return false;
        // Root has no package of its own. The framework's root identity is the system package, either as the
        // system UID (its documented root fallback) or as root itself (a root process on the system thread, as
        // libsu's root service and Sui or a root-started Shizuku run). Root under Toolkit's own package is refused.
        if(source.getUid()==1000)return owner==1000;
        return source.getUid()==0&&owner==1000&&"android".equals(name);
    }
    private static boolean protectedAction(String action) {
        try {
            Object manager=Class.forName("android.app.AppGlobals").getMethod("getPackageManager").invoke(null);
            Object result=Class.forName("android.content.pm.IPackageManager")
                    .getMethod("isProtectedBroadcast",String.class).invoke(manager,action);
            return Boolean.TRUE.equals(result);
        } catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            return false;
        }
    }
    /** Independent live reads. Unknown state denies confirmation and retires the session. */
    @Override public boolean interactionAllowed() {
        if(Build.VERSION.SDK_INT!=34||closed||supplied==null||expectedOwnerUser<0)return false;
        try {
            Class<?> manager=Class.forName("android.app.ActivityManager",true,null);
            Object user=manager.getMethod("getCurrentUser").invoke(null);
            if(!(user instanceof Integer)||((Integer)user)!=expectedOwnerUser)return false;
            PowerManager power=supplied.getSystemService(PowerManager.class);
            KeyguardManager keyguard=supplied.getSystemService(KeyguardManager.class);
            return power!=null&&keyguard!=null&&power.isInteractive()
                    &&!keyguard.isKeyguardLocked()&&!keyguard.isDeviceLocked();
        } catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            return false;
        }
    }
    @Override public boolean bonding(String address) {
        if(Build.VERSION.SDK_INT!=34||closed||adapter==null||!permissions()||!BluetoothPairingEvent.validAddress(address))return false;
        try{return adapter.getRemoteDevice(address).getBondState()==BluetoothDevice.BOND_BONDING;}
        catch(SecurityException denied){return false;}
    }
    // This runs as the validated helper UID, not the ordinary APK UID. The app must
    // not declare BLUETOOTH_PRIVILEGED. Recheck both actual helper permissions here.
    @SuppressLint("MissingPermission")
    @Override public boolean confirm(String address,boolean accept) {
        if(Build.VERSION.SDK_INT!=34||closed||adapter==null||!permissions()||!BluetoothPairingEvent.validAddress(address))return false;
        if(!interactionAllowed()||!bonding(address))return false;
        try{return adapter.getRemoteDevice(address).setPairingConfirmation(accept);}
        catch(SecurityException denied){return false;}
    }
    private boolean permissions() {
        Context context=bluetoothContext;
        return context!=null&&context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED
                &&context.checkSelfPermission(PRIVILEGED)==PackageManager.PERMISSION_GRANTED;
    }
    /**
     * Remove the Pod's pairing with one device (Remove device). Same validated helper UID,
     * shell context, CONNECT + PRIVILEGED, radio and unlocked-screen checks as pairing (prepare); nothing
     * else changes. 0 removed, 1 not paired, 2 unavailable.
     */
    @SuppressLint("MissingPermission")
    int removeBond(String address) {
        try {
            if(!BluetoothPairingEvent.validAddress(address))return 2;
            int prepared=prepare(new BluetoothPairingHelper.Observer(){
                @Override public void request(String a,String l,int v,int k){}
                @Override public void ended(String a,int r){}
            });
            if(prepared!=BluetoothPairingEvent.NONE||adapter==null||!permissions())return 2;
            BluetoothDevice device=adapter.getRemoteDevice(address);
            if(device.getBondState()==BluetoothDevice.BOND_NONE)return 1;
            Method remove=null;
            for(Executable member:HiddenApiBypass.getDeclaredMethods(BluetoothDevice.class))
                if(member instanceof Method method&&method.getName().equals("removeBond")
                        &&method.getParameterCount()==0&&method.getReturnType()==boolean.class){remove=method;break;}
            if(remove==null)return 2;
            remove.setAccessible(true);
            return Boolean.TRUE.equals(remove.invoke(device))?0:2;
        } catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            return 2;
        } finally { close(); }
    }
    private static final BluetoothPairingHelper.Observer NO_OBSERVER=new BluetoothPairingHelper.Observer(){
        @Override public void request(String a,String l,int v,int k){}
        @Override public void ended(String a,int r){}
    };
    /**
     * Decline one device's pending pairing request that nothing in Toolkit will answer (it asked while
     * Toolkit was not in Pair, or Pair ended first). Left pending, it kept the Pod's Bluetooth "mid-pairing".
     * Same checks as pairing (prepare). 0 declined, 1 not pairing, 2 unavailable.
     */
    @SuppressLint("MissingPermission")
    int declinePairing(String address) {
        try {
            if(!BluetoothPairingEvent.validAddress(address))return 2;
            if(prepareFor(NO_OBSERVER,true)!=BluetoothPairingEvent.NONE||adapter==null||!permissions())return 2;
            BluetoothDevice device=adapter.getRemoteDevice(address);
            if(device.getBondState()!=BluetoothDevice.BOND_BONDING)return 1;
            if(device.setPairingConfirmation(false))return 0;
            for(Executable member:HiddenApiBypass.getDeclaredMethods(BluetoothDevice.class))
                if(member instanceof Method method&&method.getName().equals("cancelBondProcess")
                        &&method.getParameterCount()==0&&method.getReturnType()==boolean.class) {
                    method.setAccessible(true);
                    return Boolean.TRUE.equals(method.invoke(device))?0:2;
                }
            return 2;
        } catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            return 2;
        } finally { close(); }
    }
    /**
     * Read only. A phone that pairs under a private address (Galaxy phones) reconnects under its identity address.
     * Returns the identity address Android holds for {@code address} (BluetoothDevice.getIdentityAddress, which needs
     * BLUETOOTH_PRIVILEGED), the address itself when it has none, or null when unavailable. Same checks as pairing.
     */
    @SuppressLint("MissingPermission")
    String identityAddress(String address) {
        try {
            if(!BluetoothPairingEvent.validAddress(address))return null;
            if(prepareFor(NO_OBSERVER,true)!=BluetoothPairingEvent.NONE||adapter==null||!permissions())return null;
            BluetoothDevice device=adapter.getRemoteDevice(address);
            for(Executable member:HiddenApiBypass.getDeclaredMethods(BluetoothDevice.class))
                if(member instanceof Method method&&method.getName().equals("getIdentityAddress")
                        &&method.getParameterCount()==0&&method.getReturnType()==String.class) {
                    method.setAccessible(true);
                    Object identity=method.invoke(device);
                    String value=identity instanceof String text?text.toUpperCase(java.util.Locale.ROOT):null;
                    return BluetoothPairingEvent.validAddress(value)?value:null;
                }
            return null;
        } catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable) {
            return null;
        } finally { close(); }
    }
    /**
     * The Bluetooth button. Turns the Pod's Bluetooth radio on or off, as the system Bluetooth
     * switch does; the helper UID's BLUETOOTH_PRIVILEGED permits it. Same identity, permission and
     * unlocked-screen checks as pairing, except that the radio may be off.
     * 0 requested, 1 already in (or moving to) that state, 2 unavailable.
     */
    @SuppressLint("MissingPermission")
    @SuppressWarnings("deprecation")
    int setRadio(boolean enabled) {
        try {
            if(prepareFor(NO_OBSERVER,false)!=BluetoothPairingEvent.NONE||adapter==null||!permissions())return 2;
            int state=adapter.getState();
            if(enabled?state==BluetoothAdapter.STATE_ON||state==BluetoothAdapter.STATE_TURNING_ON
                    :state==BluetoothAdapter.STATE_OFF||state==BluetoothAdapter.STATE_TURNING_OFF)return 1;
            boolean done;
            try { done=enabled?adapter.enable():adapter.disable(); }
            catch(RuntimeException refused) { done=false; }
            // Root's own identity has no package, and Android's Bluetooth switch refuses it (seen on the Pod:
            // "Couldn't turn Bluetooth off"). Android's own Bluetooth command accepts root, as it does the shell.
            if(!done&&Process.myUid()==0)
                done=BoundedCommand.run(RADIO_COMMAND_MS,"/system/bin/cmd","bluetooth_manager",enabled?"enable":"disable")!=null;
            return done?0:2;
        } catch(RuntimeException|LinkageError unavailable) {
            return 2;
        } finally { close(); }
    }
    /** One bonded device and one audio profile. Returns 1 for a verified change, 0 for no change, or -1 on failure. */
    @SuppressLint("MissingPermission")
    int changeAudioProfile(String address,int profile,boolean restore) {
        if(profile!=BluetoothProfile.A2DP && profile!=BluetoothProfile.HEADSET)return -1;
        try {
            if(!BluetoothPairingEvent.validAddress(address) || prepareFor(NO_OBSERVER,true)!=BluetoothPairingEvent.NONE
                    || adapter==null || !permissions())return -1;
            BluetoothDevice device=adapter.getRemoteDevice(address);
            if(device.getBondState()!=BluetoothDevice.BOND_BONDED)return -1;
            BluetoothProfile proxy=profileProxy(profile);
            if(proxy==null)return -1;
            try {
                Method get=null,set=null;
                for(Executable member:HiddenApiBypass.getDeclaredMethods(proxy.getClass())){
                    if(!(member instanceof Method method))continue;
                    if(method.getName().equals("getConnectionPolicy") && method.getReturnType()==int.class
                            && java.util.Arrays.equals(method.getParameterTypes(),new Class<?>[]{BluetoothDevice.class}))get=method;
                    if(method.getName().equals("setConnectionPolicy") && method.getReturnType()==boolean.class
                            && java.util.Arrays.equals(method.getParameterTypes(),new Class<?>[]{BluetoothDevice.class,int.class}))set=method;
                }
                if(get==null || set==null)return -1;
                get.setAccessible(true);set.setAccessible(true);
                int before=(int)get.invoke(proxy,device);
                int desired=restore?100:0;
                if(before==desired)return 0;
                if(before!=(restore?0:100) || device.getBondState()!=BluetoothDevice.BOND_BONDED)return -1;
                return Boolean.TRUE.equals(set.invoke(proxy,device,desired)) && (int)get.invoke(proxy,device)==desired?1:-1;
            } finally {adapter.closeProfileProxy(profile,proxy);}
        } catch(ReflectiveOperationException|RuntimeException|LinkageError unavailable){return -1;}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();return -1;}
        finally{close();}
    }
    /** One profile proxy, waiting at most 3 s for the stack to hand it over (callback on the main looper). */
    private BluetoothProfile profileProxy(int profile) throws InterruptedException {
        java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<BluetoothProfile> proxy=new java.util.concurrent.atomic.AtomicReference<>();
        BluetoothProfile.ServiceListener listener=new BluetoothProfile.ServiceListener(){
            @Override public void onServiceConnected(int which,BluetoothProfile given){proxy.set(given);ready.countDown();}
            @Override public void onServiceDisconnected(int which){}
        };
        if(!adapter.getProfileProxy(bluetoothContext,listener,profile))return null;
        if(!ready.await(3,java.util.concurrent.TimeUnit.SECONDS)) {
            BluetoothProfile late=proxy.get();
            if(late!=null)adapter.closeProfileProxy(profile,late);
            return null;
        }
        return proxy.get();
    }
    @Override public void close() { closed=true; }
    /**
     * Classic Bluetooth Input (ClassicMouseHost): the same identity, permission and unlocked-screen checks as pairing.
     * With {@code requireRadio} false the radio may be off (turning the Classic profile on or off restarts it).
     * NONE when ready; then {@link #adapter()} is the checked helper identity's adapter.
     */
    int prepareClassic(boolean requireRadio){return prepareFor(NO_OBSERVER,requireRadio);}
    BluetoothAdapter adapter(){return adapter;}
}
