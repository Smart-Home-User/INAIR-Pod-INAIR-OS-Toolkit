package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Protected system boot events only; never launch on APK replacement or arbitrary requests. */
public final class WidgetStartupReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context,Intent intent){
        if(intent!=null&&(Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                ||Intent.ACTION_USER_UNLOCKED.equals(intent.getAction())))WidgetStartup.onBoot(context);
    }
}
