package app.inairos.toolkit;

import android.content.AttributionSource;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.lsposed.hiddenapibypass.HiddenApiBypass;

/** Only debugging flags and Low Power Standby, with the actual helper identity and balanced provider ownership. */
final class WirelessDebuggingSettings {
    static final String ENABLED="adb_wifi_enabled",DEVELOPER="development_settings_enabled";
    /** Android's Low Power Standby switch (it can pause Toolkit's network while Toolkit is in the background). */
    static final String LOW_POWER_STANDBY="low_power_standby_enabled";
    private Object manager;
    private Method acquire,remove,providerCall;

    static String helperPackage(int uid){
        if(uid==Process.SHELL_UID)return "com.android.shell";
        if(uid==0)return "root";
        throw new SecurityException("Privileged helper required");
    }
    int read(String name)throws Exception{
        checkName(name);
        Bundle value=access("GET_global",name,null);
        return flag(value);
    }
    static int flag(Bundle value){
        if(value==null||!value.containsKey("value"))return -1;
        String raw=value.getString("value");
        // Android's two switches default to Off when the successfully-read setting is absent.
        return raw==null||"0".equals(raw)?0:"1".equals(raw)?1:-1;
    }
    void setEnabled(boolean enabled)throws Exception{
        access("PUT_global",ENABLED,enabled?"1":"0");
    }
    void setLowPowerStandby(boolean enabled)throws Exception{
        access("PUT_global",LOW_POWER_STANDBY,enabled?"1":"0");
    }
    private static void checkName(String name){
        if(!ENABLED.equals(name)&&!DEVELOPER.equals(name)&&!LOW_POWER_STANDBY.equals(name))
            throw new IllegalArgumentException("Unsupported debugging flag");
    }
    private static boolean writable(String name){return ENABLED.equals(name)||LOW_POWER_STANDBY.equals(name);}
    private void initialize()throws Exception{
        if(manager!=null)return;
        Object binder=HiddenApiBypass.invoke(Class.forName("android.os.ServiceManager"),null,"getService","activity");
        Object remote=HiddenApiBypass.invoke(Class.forName("android.app.IActivityManager$Stub"),null,"asInterface",binder);
        if(remote==null)throw new IllegalStateException();
        Class<?> api=Class.forName("android.app.IActivityManager");
        Method get=method(api,"getContentProviderExternal"),release=method(api,"removeContentProviderExternal");
        // Resolve/validate cleanup before acquiring any provider reference.
        providerArguments(get,new Binder(),0);providerArguments(release,new Binder(),0);
        Method call=method(Class.forName("android.content.IContentProvider"),"call");
        callArguments(call,Process.myUid(),"GET_global",ENABLED,new Bundle());
        acquire=get;remove=release;providerCall=call;manager=remote;
    }
    private synchronized Bundle access(String command,String name,String value)throws Exception{
        checkName(name);
        int uid=Process.myUid();helperPackage(uid);
        int user=uid/100_000;IBinder token=new Binder();boolean held=false;
        try{
            initialize();Object holder=acquire.invoke(manager,providerArguments(acquire,token,user));held=holder!=null;
            if(holder==null)throw new IllegalStateException();Object provider=null;
            for(Field field:HiddenApiBypass.getInstanceFields(holder.getClass()))if(field.getName().equals("provider")){
                field.setAccessible(true);provider=field.get(holder);break;
            }
            if(provider==null)throw new IllegalStateException();
            Bundle extras=new Bundle();extras.putInt("_user",user);
            if(value!=null)extras.putString("value",value);
            Object reply=providerCall.invoke(provider,callArguments(providerCall,uid,command,name,extras));
            return reply instanceof Bundle bundle?bundle:null;
        }finally{
            if(held)remove.invoke(manager,providerArguments(remove,token,user));
        }
    }
    private static Method method(Class<?> type,String name)throws Exception{
        for(Executable item:HiddenApiBypass.getDeclaredMethods(type))if(item instanceof Method method&&method.getName().equals(name)){
            method.setAccessible(true);return method;
        }
        throw new NoSuchMethodException(name);
    }
    static Object[] providerArguments(Method method,IBinder token,int user){
        Class<?>[] types=method.getParameterTypes();Object[] args=new Object[types.length];int strings=0;
        boolean get=method.getName().equals("getContentProviderExternal")&&types.length==4&&types[0]==String.class
                &&types[1]==int.class&&types[2]==IBinder.class&&types[3]==String.class;
        boolean release=method.getName().equals("removeContentProviderExternal")&&types.length==2&&types[0]==String.class&&types[1]==IBinder.class;
        if(!get&&!release)throw new IllegalArgumentException("Unsupported provider API");
        for(int i=0;i<types.length;i++){
            if(types[i]==String.class)args[i]=strings++==0?"settings":"INAIR debugging settings";
            else if(types[i]==int.class)args[i]=user;
            else if(types[i]==IBinder.class)args[i]=token;
            else throw new IllegalArgumentException("Unsupported provider API");
        }
        if(strings<1)throw new IllegalArgumentException("Unsupported provider API");
        return args;
    }
    static Object[] callArguments(Method method,int uid,String command,String name,Bundle extras){
        checkName(name);String pkg=helperPackage(uid);Class<?>[] types=method.getParameterTypes();
        if(!"GET_global".equals(command)&&(!"PUT_global".equals(command)||!writable(name)||extras==null
                ||!("0".equals(extras.getString("value"))||"1".equals(extras.getString("value")))))
            throw new IllegalArgumentException("Unsupported debugging operation");
        if(types.length==5&&types[0].getName().equals("android.content.AttributionSource")&&types[1]==String.class
                &&types[2]==String.class&&types[3]==String.class&&types[4]==Bundle.class&&Build.VERSION.SDK_INT>=31)
            return new Object[]{Api31.source(uid,pkg),"settings",command,name,extras};
        if(types.length==5&&types[0]==String.class&&types[1]==String.class&&types[2]==String.class&&types[3]==String.class&&types[4]==Bundle.class)
            return new Object[]{pkg,"settings",command,name,extras};
        if(types.length==6&&types[0]==String.class&&types[1]==String.class&&types[2]==String.class&&types[3]==String.class
                &&types[4]==String.class&&types[5]==Bundle.class)return new Object[]{pkg,null,"settings",command,name,extras};
        throw new IllegalArgumentException("Unsupported settings API");
    }
    @androidx.annotation.RequiresApi(31)
    private static final class Api31{
        static AttributionSource source(int uid,String pkg){return new AttributionSource.Builder(uid).setPackageName(pkg).build();}
    }
}
