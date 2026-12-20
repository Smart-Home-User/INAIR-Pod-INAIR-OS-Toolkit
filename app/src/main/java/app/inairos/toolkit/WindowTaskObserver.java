package app.inairos.toolkit;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Hidden API bridge used only by the privileged helper. No transaction IDs assumed. */
final class WindowTaskObserver {
    private final Object service;
    private final Object listener;
    private final Method unregister;
    WindowTaskObserver(Runnable changed) throws ReflectiveOperationException {
        Class<?> type = Class.forName("android.app.ITaskStackListener");
        Binder binder = new Binder() {
            @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                    throws RemoteException {
                if (code == IBinder.INTERFACE_TRANSACTION) {
                    if (reply != null) reply.writeString("android.app.ITaskStackListener");
                    return true;
                }
                if (code >= IBinder.FIRST_CALL_TRANSACTION && code <= IBinder.LAST_CALL_TRANSACTION) {
                    data.enforceInterface("android.app.ITaskStackListener");
                    // All callbacks are notifications. Query fresh task state rather
                    // than interpreting firmware-dependent argument parcels.
                    changed.run();
                    if (reply != null) reply.writeNoException();
                    return true;
                }
                return super.onTransact(code, data, reply, flags);
            }
        };
        listener = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "asBinder": return binder;
                        case "hashCode": return System.identityHashCode(proxy);
                        case "equals": return proxy == args[0];
                        case "toString": return "Toolkit launch layout observer";
                        default: return null;
                    }
                });
        service = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
        Method register = service.getClass().getMethod("registerTaskStackListener", type);
        register.setAccessible(true);
        unregister = service.getClass().getMethod("unregisterTaskStackListener", type);
        unregister.setAccessible(true);
        register.invoke(service, listener);
    }
    void close() throws ReflectiveOperationException { unregister.invoke(service, listener); }
}
