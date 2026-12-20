package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.Toast;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** Finds the Google Cast and Samsung YouTube receivers that Media Controls can play, or saves an address for one. */
final class MediaReceiverDialog {
    private final Activity owner;
    private final PairingDialog form;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaReceiverSearch search;

    private MediaReceiverDialog(Activity owner) {
        this.owner = owner;
        form = new PairingDialog(owner, "Media receivers");
        form.dialog.setOnDismissListener(closed -> stop());
    }

    /** Opens the search for one kind of receiver, or the choice of kinds for null. */
    static AlertDialog show(Activity owner, ManualMediaAddress.Kind kind) {
        MediaReceiverDialog page = new MediaReceiverDialog(owner);
        if (!AppPreferences.areRemoteCastControlsEnabled(owner)) page.form.step("Turn on Network media controls first.");
        else if (kind == null) page.kinds();
        else page.search(kind);
        return page.form.dialog;
    }

    private boolean open() {
        return form.dialog.isShowing() && !owner.isFinishing() && AppPreferences.areRemoteCastControlsEnabled(owner);
    }

    private void stop() {
        main.removeCallbacksAndMessages(null);
        if (search != null) { search.close(); search = null; }
    }

    private void kinds() {
        form.step("Media Controls finds playing receivers on your Wi-Fi. If one is missing, search for it or save its address.");
        for (ManualMediaAddress.Kind kind : ManualMediaAddress.Kind.values()) {
            ManualMediaAddress saved = ManualMediaAddress.read(owner, kind);
            form.choice(kind.title, saved == null ? "Search or enter an IP address" : "Saved · " + saved.host(), () -> search(kind));
        }
    }

    private void search(ManualMediaAddress.Kind kind) {
        stop();
        form.step("Searching for " + kind.title + "…");
        addressLink(kind);
        searchWhenReady(kind, 0);
    }

    private void addressLink(ManualMediaAddress.Kind kind) {
        form.link(ManualMediaAddress.read(owner, kind) == null ? "Enter IP address" : "Edit saved address", () -> address(kind));
    }

    private void searchWhenReady(ManualMediaAddress.Kind kind, int attempt) {
        if (!open()) return;
        try { WebOsDiscovery.lan(owner); }
        catch (WebOsDiscovery.SearchFailure failure) {
            if (failure.stage == WebOsDiscovery.Stage.BLOCKED && attempt < 3) {
                main.postDelayed(() -> searchWhenReady(kind, attempt + 1), 300L << attempt);
                return;
            }
        } catch (IOException unavailable) { /* The search reports its status. */ }
        search = new MediaReceiverSearch(owner, (found, status) -> { if (open()) results(kind, found, status); });
        results(kind, List.of(), "");
        search.start(kind);
    }

    private void results(ManualMediaAddress.Kind kind, List<MediaReceiverSearch.Found> found, String status) {
        String none = kind == ManualMediaAddress.Kind.SAMSUNG ? "No TVs found. Open YouTube on the TV, then search again."
                : "No receivers found. Check that yours is on the same Wi-Fi.";
        if (status.isEmpty()) form.searching(search.until);
        else form.step(!found.isEmpty() ? "Choose a receiver for Media Controls." : "Search finished".equals(status) ? none : status);
        for (MediaReceiverSearch.Found receiver : found)
            form.choice(receiver.label(), kind.title, () -> save(kind, receiver.address()));
        if (!status.isEmpty()) form.link("Search again", () -> search(kind));
        addressLink(kind);
    }

    private void save(ManualMediaAddress.Kind kind, ManualMediaAddress address) {
        if (!open()) return;
        ManualMediaAddress.save(owner, kind, address);
        form.dialog.dismiss();
        Toast.makeText(owner, "Receiver saved for Media Controls", Toast.LENGTH_SHORT).show();
    }

    private void address(ManualMediaAddress.Kind kind) {
        stop();
        ManualMediaAddress saved = ManualMediaAddress.read(owner, kind);
        boolean samsung = kind == ManualMediaAddress.Kind.SAMSUNG;
        form.step(samsung ? "Enter the TV’s SSDP port, or its DIAL description path and HTTP port if you know them."
                : "Find the IP address in the Google Cast receiver’s network settings.");
        EditText ip = form.field("Local IP address", saved == null ? "" : saved.host(), 15, PairingDialog.ADDRESS);
        EditText port = form.field("Port", number(saved == null ? kind.defaultPort : saved.port()), 5, PairingDialog.DIGITS);
        EditText path = samsung ? form.field("DIAL description path (optional)", saved == null ? "" : saved.path(), 240, PairingDialog.TEXT) : null;
        if (samsung) path.addTextChangedListener(new TextWatcher() {
            private boolean hadPath;
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { hadPath = text.length() > 0; }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                String current = port.getText().toString();
                if (!hadPath && text.length() > 0 && current.equals(number(kind.defaultPort))) port.setText(number(80));
                else if (hadPath && text.length() == 0 && current.equals(number(80))) port.setText(number(kind.defaultPort));
            }
            @Override public void afterTextChanged(Editable text) { }
        });
        form.link("Search again", () -> search(kind));
        if (saved != null) form.link("Forget this address", () -> {
            ManualMediaAddress.save(owner, kind, null);
            kinds();
        });
        form.main("Save", () -> {
            try {
                save(kind, ManualMediaAddress.parse(kind, ip.getText().toString().trim(), port.getText().toString().trim(),
                        samsung ? path.getText().toString().trim() : ""));
            } catch (IOException invalid) {
                EditText field = invalid.getMessage().contains("port") ? port : invalid.getMessage().contains("path") ? path : ip;
                field.setError(invalid.getMessage());
                field.requestFocus();
            }
        });
    }

    private static String number(int value) { return String.format(Locale.ROOT, "%d", value); }
}
