package app.inairos.toolkit;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/** Exists only while the Pod's Sound Meter or Bluetooth Input's Voice page may use the microphone. */
public final class MicrophoneForegroundService extends Service {
    /**
     * INAIR's SystemUI pops every new notification onto the glasses' notification spot (where Toolkit's own banners
     * show) except this one channel ID, so the microphone notice stays in the list without taking that spot from a
     * voice card each press. The channel's name and settings are Toolkit's own.
     */
    static final String CHANNEL = "drm_download_channel";
    /** The channel before (its notification popped up on the glasses each time the microphone started). */
    private static final String OLD_CHANNEL = "inair_sound_meter";
    private static final int NOTIFICATION_ID = 1002;

    @Override public void onCreate() {
        super.onCreate();
        ensureForeground();
    }

    private void ensureForeground() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Pod microphone",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Shown while Sound Meter or Voice may use the Pod microphone");
        manager.createNotificationChannel(channel);
        try { manager.deleteNotificationChannel(OLD_CHANNEL); } catch (RuntimeException ignored) { }
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("INAIR OS Toolkit")
                .setContentText("Sound Meter or Voice can use the Pod microphone")
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        // A second start can race a pending stop on this Pod firmware without
        // constructing a new Service instance. Reassert foreground state for every
        // accepted start so Android never leaves that request unacknowledged.
        ensureForeground();
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
