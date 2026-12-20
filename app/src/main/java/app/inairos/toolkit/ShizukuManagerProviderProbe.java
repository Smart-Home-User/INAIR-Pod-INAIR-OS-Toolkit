package app.inairos.toolkit;

import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.lsposed.hiddenapibypass.HiddenApiBypass;
import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/** Briefly checks the provider used by Shizuku's helper handoff; never sends automation. */
final class ShizukuManagerProviderProbe {
    enum Result { READY, WAITING, UNAVAILABLE, UNKNOWN }
    interface Access {
        IBinder acquire() throws Exception;
        void release() throws Exception;
        default boolean serverReady(IBinder provider) throws Exception { return true; }
    }

    static Result check() {
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission()
                    != PackageManager.PERMISSION_GRANTED) return Result.UNKNOWN;
            return check(new SystemAccess());
        } catch (Exception unavailable) {
            // Optional preflight must not break platforms that lack this hidden API.
            Log.i("INAIRPrivilege", "Shizuku provider preflight unsupported: "
                    + unavailable.getClass().getSimpleName());
            return Result.UNKNOWN;
        }
    }

    static Result check(Access access) {
        Result result;
        try {
            IBinder provider = access.acquire();
            result = provider == null || !provider.pingBinder() ? Result.UNAVAILABLE
                    : access.serverReady(provider) ? Result.READY : Result.WAITING;
        } catch (Exception unavailable) {
            Throwable cause = unavailable.getCause();
            Log.i("INAIRPrivilege", "Shizuku provider check unavailable: "
                    + (cause == null ? unavailable : cause).getClass().getSimpleName());
            result = Result.UNKNOWN;
        } finally {
            try { access.release(); }
            catch (Exception unavailable) {
                Log.w("INAIRPrivilege", "Could not release temporary Shizuku provider check");
            }
        }
        return result;
    }

    private static final class SystemAccess implements Access {
        private static final String AUTHORITY = "moe.shizuku.privileged.api.shizuku";
        private final Object service;
        private final Method acquire, remove;
        private final IBinder source=Shizuku.getBinder();
        private boolean held;

        SystemAccess() throws Exception {
            IBinder activity = SystemServiceHelper.getSystemService("activity");
            if (activity == null) throw new IllegalStateException("Activity service unavailable");
            service = HiddenApiBypass.invoke(Class.forName("android.app.IActivityManager$Stub"),
                    null, "asInterface", new ShizukuBinderWrapper(activity));
            Class<?> manager = Class.forName("android.app.IActivityManager");
            acquire = method(manager, "getContentProviderExternal");
            // Resolve both before acquiring anything, so unsupported cleanup cannot leak a hold.
            remove = method(manager, "removeContentProviderExternal");
        }

        @Override public IBinder acquire() throws Exception {
            Object holder = acquire.invoke(service, arguments(acquire));
            held = holder != null;
            if (holder == null) return null;
            boolean manager=false;
            for(Field field:HiddenApiBypass.getInstanceFields(holder.getClass()))if(field.getName().equals("info")){
                field.setAccessible(true);Object value=field.get(holder);
                manager=value instanceof android.content.pm.ProviderInfo info
                        &&"moe.shizuku.privileged.api".equals(info.packageName)
                        &&"moe.shizuku.manager.ShizukuManagerProvider".equals(info.name);
            }
            if(!manager)return null; // Never deserialize data from an authority-name impostor.
            for (Field field : HiddenApiBypass.getInstanceFields(holder.getClass())) {
                if (!field.getName().equals("provider")) continue;
                field.setAccessible(true);
                Object provider = field.get(holder);
                return provider instanceof IInterface remote ? remote.asBinder() : null;
            }
            throw new NoSuchFieldException("Provider binder unavailable");
        }

        @Override public void release() throws Exception {
            if (!held) return;
            held = false;
            remove.invoke(service, arguments(remove));
        }

        @Override public boolean serverReady(IBinder provider) throws Exception {
            if(source==null || Shizuku.getBinder()!=source || !source.isBinderAlive())return false;
            Object remote=HiddenApiBypass.invoke(Class.forName("android.content.IContentProvider$Stub"),
                    null,"asInterface",new ShizukuBinderWrapper(provider));
            // Standard ShizukuProvider read-only getBinder contract, also inherited by
            // the installed fork. A live provider alone does not mean it has the server.
            Method call=providerCall(Class.forName("android.content.IContentProvider"));
            Bundle reply=(Bundle)call.invoke(remote,callArguments(call,Shizuku.getUid()));
            if(reply==null)return false;
            reply.setClassLoader(Shizuku.class.getClassLoader());
            Object value=reply.getParcelable("moe.shizuku.privileged.api.intent.extra.BINDER");
            // Read the verified single-strong-Binder Parcelable wire contract, not
            // library-internal BinderContainer fields/constructors (@RestrictTo).
            if(!(value instanceof Parcelable parcelable)||!value.getClass().getName().equals("moe.shizuku.api.BinderContainer"))
                throw new UnsupportedOperationException("Manager Binder reply unsupported");
            Parcel wire=Parcel.obtain();
            try{
                parcelable.writeToParcel(wire,0);if(wire.dataSize()>128)throw new UnsupportedOperationException("Manager Binder wire unsupported");
                wire.setDataPosition(0);IBinder reported=wire.readStrongBinder();
                if(wire.dataAvail()!=0||reported==null)throw new UnsupportedOperationException("Manager Binder wire unsupported");
                return reported==source&&source.isBinderAlive()&&Shizuku.getBinder()==source;
            }finally{wire.recycle();}
        }

        private static Method providerCall(Class<?> type) throws Exception {
            for(Executable member:HiddenApiBypass.getDeclaredMethods(type))
                if(member instanceof Method candidate && candidate.getName().equals("call")){
                    callArguments(candidate,2000);candidate.setAccessible(true);return candidate;
                }
            throw new NoSuchMethodException("Provider call unsupported");
        }

        static Object[] callArguments(Method method,int uid) throws Exception {
            if(uid!=0&&uid!=2000)throw new SecurityException("Unsupported source identity");
            Class<?>[] types=method.getParameterTypes();Object[] values=new Object[types.length];
            boolean modern=types.length==5&&types[0].getName().equals("android.content.AttributionSource");
            int prefix=modern?1:types.length==5?1:types.length==6?2:-1;
            if(prefix<0||types[types.length-1]!=Bundle.class)throw new NoSuchMethodException("Provider signature unsupported");
            if(modern){
                Class<?> builder=Class.forName("android.content.AttributionSource$Builder");
                Object attribution=builder.getConstructor(int.class).newInstance(uid);
                builder.getMethod("setPackageName",String.class).invoke(attribution,uid==2000?"com.android.shell":null);
                values[0]=builder.getMethod("build").invoke(attribution);
            }else{
                values[0]=uid==2000?"com.android.shell":null;
                if(prefix==2)values[1]=null;
            }
            for(int i=modern?1:0;i<types.length-1;i++)if(types[i]!=String.class)throw new NoSuchMethodException("Provider argument unsupported");
            values[prefix]=AUTHORITY;values[prefix+1]="getBinder";values[prefix+2]=null;
            values[types.length-1]=new Bundle();return values;
        }

        private static Method method(Class<?> type, String name) throws Exception {
            for (Executable member : HiddenApiBypass.getDeclaredMethods(type)) {
                if (member instanceof Method candidate && candidate.getName().equals(name)) {
                    arguments(candidate); // Reject vendor signatures we cannot safely balance.
                    candidate.setAccessible(true);
                    return candidate;
                }
            }
            throw new NoSuchMethodException(name);
        }

        private static Object[] arguments(Method method) {
            Class<?>[] types = method.getParameterTypes();
            Object[] values = new Object[types.length];
            int strings = 0;
            for (int index = 0; index < types.length; index++) {
                if (types[index] == String.class) values[index] = strings++ == 0
                        ? AUTHORITY : "INAIR OS Toolkit connection check";
                else if (types[index] == int.class) values[index] = 0;
                // The external-provider API balances null-token reference counts. A token
                // proxied through Shizuku can have a different identity on the remove call.
                else if (types[index] == IBinder.class) values[index] = null;
                else throw new IllegalArgumentException("Unsupported provider API");
            }
            return values;
        }
    }
}
