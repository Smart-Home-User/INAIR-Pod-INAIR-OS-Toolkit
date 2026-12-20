package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Selection only. Neither opening a picker nor staging a command transmits it. */
final class RemoteShortcutPicker {
    private RemoteShortcutPicker() {}
    static void settings(Context context) {
        context.startActivity(new Intent(context, TvRemoteSetupActivity.class));
    }
    static void pick(Activity owner, String title, String current, Consumer<String> chosen) {
        var labels = new ArrayList<String>();
        var actions = new ArrayList<Runnable>();
        int checked = -1;
        var binding = RemoteShortcut.get(owner,current);
        for (IrRemotes.Remote r : IrRemotes.all(owner)) if (r.learned() > 0) {
            if (r.id.equals(IrSend.id(current))) checked = labels.size();
            labels.add(r.name + " · IR");
            actions.add(() -> IrSend.pickButton(owner,r,current,chosen));
        }
        for (var d : RemoteShortcut.devices(owner)) {
            if (binding != null && d.id().equals(binding.id())) checked = labels.size();
            labels.add(d.label() + " · " + d.type());
            actions.add(() -> commands(owner,d,binding,chosen));
        }
        var dialog = ToolkitDialog.builder(owner).setTitle(title)
                .setNeutralButton("Paired devices", (p,i) -> settings(owner))
                .setNegativeButton("Cancel",null);
        if (labels.isEmpty()) {
            String hint = AppPreferences.areRemoteCastControlsEnabled(owner)
                    ? "Add a TV, streaming device or IR remote in Paired devices."
                    : "Turn on Remote Controls in Widget Deck for network remotes. You can still add an IR remote in Paired devices.";
            dialog.setMessage(hint + " To learn IR buttons on the Pod, open Remotes → Paired devices → IR, choose your remote and tap Learn.");
        } else {
            dialog.setSingleChoiceItems(labels.toArray(new String[0]),checked,(p,i) -> {
                p.dismiss();
                actions.get(i).run();
            });
        }
        dialog.show();
    }

    private static void commands(Activity owner, RemoteShortcut.Device d, RemoteShortcut.Binding current,
                                 Consumer<String> chosen) {
        List<RemoteShortcut.Option> options = RemoteShortcut.options(owner,d);
        boolean same = current != null && d.id().equals(current.id());
        String[] labels = new String[options.size()];
        int checked = -1;
        for (int i=0;i<labels.length;i++) {
            RemoteShortcut.Option o = options.get(i);
            labels[i] = o.text();
            if (same && current.command().equals(o.command())) {
                checked = i;
                if (!current.channel().isEmpty()) labels[i] += " · " + current.channel();
            }
        }
        var dialog = ToolkitDialog.builder(owner).setTitle(d.label() + " · " + d.type())
                .setNegativeButton("Cancel",null);
        if (labels.length == 0) dialog.setMessage("Check this remote in Paired devices.");
        else dialog.setSingleChoiceItems(labels,checked,(p,i) -> {
            p.dismiss();
            String command = options.get(i).command();
            Consumer<String> finish = channel -> {
                String target = RemoteShortcut.bind(owner,new RemoteShortcut.Binding(d.id(),command,channel));
                if (!target.isEmpty()) chosen.accept(target);
                else ToolkitDialog.builder(owner).setTitle("Remote unavailable")
                        .setMessage("Check Remote Controls and choose a saved device again.")
                        .setPositiveButton("OK",null).show();
            };
            if (command.equals("tv_channel")) channel(owner,same ? current.channel() : "",finish);
            else finish.accept("");
        });
        dialog.show();
    }

    private static void channel(Activity owner, String number, Consumer<String> chosen) {
        EditText field = new EditText(owner);
        field.setSingleLine();
        field.setHint("For example, 7 or 11-1");
        field.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789-"));
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(8)});
        field.setText(number);
        field.setSelection(number.length());
        AlertDialog dialog = ToolkitDialog.builder(owner).setTitle("Channel number").setView(field)
                .setPositiveButton("Choose",null).setNegativeButton("Cancel",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = field.getText().toString();
            if (!VoiceText.validChannel(value)) {
                field.setError("Use a channel such as 7 or 11-1");
                return;
            }
            dialog.dismiss();
            chosen.accept(value);
        });
    }
}
