package app.inairos.toolkit;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
/** Existing explicit media/notification operations shared by Widget Deck and Permissions. */
final class MediaSettingsActions {
    interface OwnerScope { Object currentToken(); }
    private static final Object UNSCOPED = new Object();
    private final Activity host;
    private final Runnable changed;
    private final PrivilegeBridge privilege;
    private final OwnerScope scope;
    MediaSettingsActions(Activity host, Runnable changed) {
        this(host, changed, null);
    }
    MediaSettingsActions(Activity host, Runnable changed, OwnerScope scope) {
        this.host=host; this.changed=changed; privilege=PrivilegeBridge.get(host);
        this.scope=scope;
    }
    private Object ownerToken() { return scope == null ? UNSCOPED : scope.currentToken(); }
    private boolean currentOwner(Object owner) {
        return scope == null || owner != null && owner == scope.currentToken();
    }
    void setRemoteCastControlsEnabled(boolean enabled) {
        if (!currentOwner(ownerToken())) return;
        changeNetworkControls(host, enabled);
        changed.run();
        if (!enabled) NetworkCastMedia.visible(host, false);
    }

    /** Same app switch from settings and Remotes. A grant or receiver approval is a separate decision. */
    static void changeNetworkControls(android.content.Context context, boolean enabled) {
        AppPreferences.setRemoteCastControlsEnabled(context, enabled);
        if (enabled && RemoteCastNotificationService.isAccessGranted(context)) {
            RemoteCastNotificationService.requestReconnect(context);
        }
    }

    void showNotificationListenerAccessChoices() {
        Object owner = ownerToken();
        if (!currentOwner(owner)) return;
        boolean granted = RemoteCastNotificationService.isAccessGranted(host);
        if (granted) {
            ToolkitDialog.builder(host)
                    .setTitle("Notification access")
                    .setMessage("INAIR OS Toolkit can detect Google Cast media controls. "
                            + "Access remains opt-in and Remote Cast controls can be turned "
                            + "off independently.")
                    .setPositiveButton("Open Android settings", (dialog, which) ->
                            openNotificationListenerSettings(owner))
                    .setNegativeButton("Keep access", null)
                    .setNeutralButton("Revoke access", (dialog, which) ->
                            confirmNotificationListenerRevoke(owner))
                    .show();
            return;
        }
        AlertDialog.Builder dialog = ToolkitDialog.builder(host)
                .setTitle("Allow Remote Cast controls?")
                .setMessage("Android grants notification-listener access at the app level. "
                        + "INAIR OS Toolkit filters it to Google Play services or Google "
                        + "Home media controls and sends only the actions you choose. "
                        + "It does not make ordinary same-network media discoverable.")
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Android settings", (ignored, which) ->
                        openNotificationListenerSettings(owner));
        if (privilege.isModeReady(AppPreferences.getPrivilegeMode(host))) {
            AppPreferences.PrivilegeMode selected = AppPreferences.getPrivilegeMode(host);
            Object connection = privilege.getConnectionIdentity();
            String backend = selected == AppPreferences.PrivilegeMode.ROOT
                    ? "Root" : "Shizuku";
            dialog.setPositiveButton("Grant with " + backend, (ignored, which) ->
                    applyNotificationListenerAccess(true, connection, selected, owner));
        }
        dialog.show();
    }

    private void confirmNotificationListenerRevoke(Object owner) {
        if (!currentOwner(owner)) return;
        AppPreferences.PrivilegeMode selected = AppPreferences.getPrivilegeMode(host);
        if (!privilege.isModeReady(selected)) {
            openNotificationListenerSettings(owner);
            return;
        }
        Object connection = privilege.getConnectionIdentity();
        ToolkitDialog.builder(host)
                .setTitle("Revoke notification access?")
                .setMessage("Remote Cast controls will stop until access is granted again.")
                .setPositiveButton("Revoke", (dialog, which) ->
                        applyNotificationListenerAccess(false, connection, selected, owner))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private boolean currentConnection(Object expected, AppPreferences.PrivilegeMode selected) {
        return expected != null && expected == privilege.getConnectionIdentity()
                && selected == AppPreferences.getPrivilegeMode(host) && privilege.isModeReady(selected);
    }
    private void applyNotificationListenerAccess(boolean enabled, Object connection, AppPreferences.PrivilegeMode selected, Object owner) {
        if (!currentOwner(owner) || host.isFinishing() || host.isDestroyed()) return;
        if (!currentConnection(connection, selected)) {
            Toast.makeText(host, "Connection changed. Reopen Notification access to try again.", Toast.LENGTH_SHORT).show();
            return;
        }
        privilege.setNotificationListenerAccess(enabled, accepted -> {
            if (!currentOwner(owner) || host.isFinishing() || host.isDestroyed()) return;
            if (!currentConnection(connection, selected)) { showUnconfirmedResult(owner); return; }
            if (!accepted) {
                showUnconfirmedResult(owner);
                openNotificationListenerSettings(owner);
                return;
            }
            if (enabled) RemoteCastNotificationService.requestReconnect(host);
            host.getWindow().getDecorView().postDelayed(() -> {
                if (!currentOwner(owner) || host.isFinishing() || host.isDestroyed()) return;
                if (!currentConnection(connection, selected)) { showUnconfirmedResult(owner); return; }
                boolean verified = RemoteCastNotificationService.isAccessGranted(host);
                Toast.makeText(host,
                        verified == enabled
                                ? enabled ? "Notification access granted"
                                        : "Notification access revoked"
                                : "Android did not confirm the change",
                        Toast.LENGTH_SHORT).show();
                changed.run();
            }, 500L);
        });
    }

    private void showUnconfirmedResult(Object owner) {
        if (!currentOwner(owner)) return;
        changed.run(); // Re-read actual Android state; never retry a possibly completed operation.
        Toast.makeText(host, "Result unconfirmed. Check Notification access before retrying.", Toast.LENGTH_LONG).show();
    }

    private void openNotificationListenerSettings(Object owner) {
        if (!currentOwner(owner)) return;
        ComponentName component = RemoteCastNotificationService.component(host);
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= 30) {
                intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                component.flattenToString());
            } else {
                intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            }
            ExternalUiScaleRecovery.markExternalLaunch();
            host.startActivity(intent);
        } catch (RuntimeException exception) {
            if (!currentOwner(owner)) return;
            try {
                ExternalUiScaleRecovery.markExternalLaunch();
                host.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (RuntimeException unavailable) {
                Toast.makeText(host, "Notification access settings are unavailable",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

}
