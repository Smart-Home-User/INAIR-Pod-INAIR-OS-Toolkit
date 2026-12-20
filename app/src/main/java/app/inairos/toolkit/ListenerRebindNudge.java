package app.inairos.toolkit;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * A component that does nothing (disabled in the manifest, not exported, no intent filter). Toolkit switches it on
 * and back to its default to make Android send a package-changed broadcast, after which Android's notification service
 * binds Toolkit's allowed notification listener again (see RemoteCastNotificationService.rebindIfUnbound). Switching
 * the listener component itself would make Android drop it from the allowed listeners.
 */
public final class ListenerRebindNudge extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {}
}
