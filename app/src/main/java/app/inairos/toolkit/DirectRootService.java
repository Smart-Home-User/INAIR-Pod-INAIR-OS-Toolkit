package app.inairos.toolkit;

import android.content.Intent;
import android.os.IBinder;

import com.topjohnwu.superuser.ipc.RootService;

public final class DirectRootService extends RootService {
    private PrivilegedUserService binder;

    @Override
    public void onCreate() {
        super.onCreate();
        binder = new PrivilegedUserService(this, true);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        if (binder != null) binder.destroyOwned();
        binder = null;
        super.onDestroy();
    }
}
