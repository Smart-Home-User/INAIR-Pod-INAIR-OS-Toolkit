package app.inairos.toolkit;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Device groups card, in Remotes → Paired devices and in Bluetooth Input settings: each group with its devices, and
 * the Edit group popup (name, which devices, Delete group). The Pod's device lists show a group from their group menu.
 */
final class DeviceGroupsCard {
    static final String TITLE = "Device groups";
    static final String NOTE = "Group your TVs, streaming devices, IR remotes and Bluetooth Input devices, like Living Room. "
            + "On the Pod, choose a group at the top of a device list.";
    final LinearLayout view;
    private final Activity owner;
    private final LinearLayout rows;
    private final Button add;

    /** One device the editor lists: its ID here, its name, and what kind it is. */
    record Device(String id, String name, String kind) {}

    DeviceGroupsCard(Activity owner) {
        this.owner = owner;
        view = new LinearLayout(owner);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(16), dp(14), dp(16), dp(14));
        view.setBackground(PodUi.pageCard(18, owner));
        view.setTag("device-groups-card");
        TextView heading = PodUi.readingText(owner, TITLE, 15, PodUi.TEXT);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setAccessibilityHeading(true);
        view.addView(heading);
        view.addView(PodUi.readingText(owner, NOTE, 13, PodUi.SECONDARY), spacing(6));
        rows = new LinearLayout(owner);
        rows.setOrientation(LinearLayout.VERTICAL);
        view.addView(rows);
        add = PodUi.pageButton(owner, "+ New group", false);
        add.setTag("device-groups-add");
        add.setMinimumWidth(dp(168));
        add.setOnClickListener(v -> edit(null));
        LinearLayout.LayoutParams params = spacing(10);
        params.width = -2;
        params.height = dp(48);
        view.addView(add, params);
        render();
    }

    private int dp(int value) { return PodUi.dp(owner, value); }

    private LinearLayout.LayoutParams spacing(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        return p;
    }

    /** Shows the groups as they are now (after an edit, or when the page comes back). */
    void render() {
        if (owner.isFinishing()) return;
        rows.removeAllViews();
        List<DeviceGroups.Group> groups = DeviceGroups.all(owner);
        List<Device> devices = devices(owner);
        for (DeviceGroups.Group g : groups) {
            List<String> names = new ArrayList<>();
            for (Device d : devices) if (g.id().equals(DeviceGroups.groupOf(owner, d.id()))) names.add(d.name());
            String detail = names.isEmpty() ? "No devices" : (names.size() == 1 ? "1 device" : names.size() + " devices")
                    + " · " + String.join(", ", names);
            PairedDeviceRow row = new PairedDeviceRow(owner, g.name(), true, detail);
            row.setMinimumHeight(dp(60));
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            row.setTag("device-group:" + g.id());
            row.setContentDescription(g.name() + ", " + detail + ". Edit group");
            row.setOnClickListener(v -> edit(g.id()));
            rows.addView(row, spacing(8));
        }
        if (groups.isEmpty())
            rows.addView(PodUi.readingText(owner, "No groups yet.", 13, PodUi.SECONDARY), spacing(8));
        add.setEnabled(groups.size() < DeviceGroups.MAX_GROUPS);
        add.setText(groups.size() < DeviceGroups.MAX_GROUPS ? "+ New group" : "Up to " + DeviceGroups.MAX_GROUPS + " groups");
    }

    /** Every device a group can hold, by kind: TVs, streaming devices, IR remotes, Bluetooth Input devices. */
    static List<Device> devices(Context c) {
        TvRemoteDevices.init(c);
        AdbMediaDevices.init(c);
        List<Device> out = new ArrayList<>();
        for (String id : WebOsDevices.keys(c)) out.add(new Device(id, VoiceTv.label(c, id), "LG"));
        for (String id : SamsungTv.keys(c)) out.add(new Device(id, VoiceTv.label(c, id), "Samsung"));
        for (String id : VizioTv.keys(c)) out.add(new Device(id, VoiceTv.label(c, id), "Vizio"));
        for (String id : TvRemoteDevices.keys()) out.add(new Device(id, VoiceTv.label(c, id), "Android TV"));
        for (TvSetup.Brand brand : TvSetup.Brand.values())
            if (brand.streaming()) for (String id : brand.keys(c)) out.add(new Device(id, VoiceTv.label(c, id), brand.title));
        if (!AdbMediaDevices.needsRepair())
            for (String id : AdbMediaDevices.keys())
                if (id.equals(RemoteMedia.remoteFor(c, id))) out.add(new Device(id, VoiceTv.label(c, id), "ADB"));
        for (IrRemotes.Remote r : IrRemotes.all(c)) out.add(new Device(r.id, r.name, "IR · " + r.kind.label));
        for (BluetoothMouseTransport.Host h : BluetoothMouseTransport.pairedReceivers(c))
            out.add(new Device(DeviceGroups.bt(h.address), h.displayName(), "Bluetooth Input"));
        return out;
    }

    /** Which section a device's kind goes under in the editor. */
    private static String section(Device d) {
        if (d.kind().startsWith("IR")) return "IR REMOTES";
        if (d.kind().equals("Bluetooth Input")) return "BLUETOOTH INPUT";
        if (d.kind().equals("LG") || d.kind().equals("Samsung") || d.kind().equals("Vizio")) return "TVS";
        return "STREAMING DEVICES";
    }

    /** Edits a group, or makes one when {@code id} is null. */
    void edit(String id) {
        DeviceGroups.Group group = id == null ? null : DeviceGroups.find(owner, id);
        if (id != null && group == null) { render(); return; }
        PairingDialog form = new PairingDialog(owner, group == null ? "New group" : "Edit group");
        form.step(group == null ? "Name the group, then tick its devices. A device is in one group at a time."
                : "A device is in one group at a time: ticking one here moves it.");
        EditText name = form.field("Name", group == null ? "" : group.name(), DeviceGroups.MAX_NAME, PairingDialog.TEXT);
        name.setTag("device-group-name");
        Map<String, CheckBox> boxes = new LinkedHashMap<>();
        Map<String, List<Device>> sections = new LinkedHashMap<>();
        for (String s : new String[]{"TVS", "STREAMING DEVICES", "IR REMOTES", "BLUETOOTH INPUT"}) sections.put(s, new ArrayList<>());
        for (Device d : devices(owner)) sections.get(section(d)).add(d);
        boolean any = false;
        TextView devicesLabel = PodUi.readingText(owner, "Devices", 13, PodUi.SECONDARY);
        form.add(devicesLabel, 14);
        for (Map.Entry<String, List<Device>> s : sections.entrySet()) {
            if (s.getValue().isEmpty()) continue;
            any = true;
            TextView kind = PodUi.readingText(owner, s.getKey(), 11.5f, PodUi.SECONDARY);
            kind.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            kind.setLetterSpacing(.06f);
            form.add(kind, 10);
            for (Device d : s.getValue()) {
                String in = DeviceGroups.groupOf(owner, d.id());
                boolean mine = group != null && group.id().equals(in);
                String sub = !in.isEmpty() && !mine ? "In " + DeviceGroups.name(owner, in) : d.kind();
                CheckBox box = check(d.name(), sub, mine);
                box.setTag("device-group-device:" + d.id());
                boxes.put(d.id(), box);
                form.add(box, 2);
            }
        }
        if (!any) form.note("No paired devices or IR remotes yet. Pair one in Remotes or Bluetooth Input first.");
        if (group != null) form.dangerLink("Delete group", () -> confirmDelete(form, group));
        form.main("Save", () -> {
            String problem = DeviceGroups.problem(owner, name.getText().toString(), group == null ? "" : group.id());
            if (!problem.isEmpty()) { name.setError(problem); return; }
            DeviceGroups.Group saved = group;
            if (saved == null) {
                saved = DeviceGroups.add(owner, name.getText().toString());
                if (saved == null) { name.setError("Up to " + DeviceGroups.MAX_GROUPS + " groups"); return; }
            } else if (!DeviceGroups.rename(owner, group.id(), name.getText().toString())) {
                name.setError("Couldn’t save the name");
                return;
            }
            for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
                String in = DeviceGroups.groupOf(owner, e.getKey());
                if (e.getValue().isChecked()) DeviceGroups.setGroup(owner, e.getKey(), saved.id());
                else if (saved.id().equals(in)) DeviceGroups.setGroup(owner, e.getKey(), "");
            }
            form.dialog.dismiss();
            render();
        });
        if (group == null) name.requestFocus();
    }

    /** A device's group, from its Manage menu: No group, a group, or a new one. {@code done} runs after a change. */
    static void choose(Activity a, String deviceId, String name, Runnable done) {
        List<DeviceGroups.Group> groups = DeviceGroups.all(a);
        String[] labels = new String[groups.size() + 1];
        labels[0] = DeviceGroups.NONE_NAME;
        String current = DeviceGroups.groupOf(a, deviceId);
        int checked = 0;
        for (int i = 0; i < groups.size(); i++) {
            labels[i + 1] = groups.get(i).name();
            if (groups.get(i).id().equals(current)) checked = i + 1;
        }
        android.app.AlertDialog.Builder b = ToolkitDialog.builder(a).setTitle("Group for " + name)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    DeviceGroups.setGroup(a, deviceId, which == 0 ? "" : groups.get(which - 1).id());
                    done.run();
                })
                .setNegativeButton("Cancel", null);
        if (groups.size() < DeviceGroups.MAX_GROUPS) b.setNeutralButton("New group", (d, w) -> {
            PairingDialog form = new PairingDialog(a, "New group");
            form.step("It holds " + name + " to start with. Add more in Device groups.");
            EditText field = form.field("Name", "", DeviceGroups.MAX_NAME, PairingDialog.TEXT);
            form.main("Save", () -> {
                String problem = DeviceGroups.problem(a, field.getText().toString(), "");
                if (!problem.isEmpty()) { field.setError(problem); return; }
                DeviceGroups.Group g = DeviceGroups.add(a, field.getText().toString());
                if (g == null) { field.setError("Up to " + DeviceGroups.MAX_GROUPS + " groups"); return; }
                DeviceGroups.setGroup(a, deviceId, g.id());
                form.dialog.dismiss();
                done.run();
            });
            field.requestFocus();
        });
        b.show();
    }

    /** The Manage menu label for a device's group. */
    static String label(Context c, String deviceId) {
        String g = DeviceGroups.groupOf(c, deviceId);
        return "Group: " + (g.isEmpty() ? "None" : DeviceGroups.name(c, g));
    }

    private void confirmDelete(PairingDialog form, DeviceGroups.Group group) {
        ToolkitDialog.builder(owner).setTitle("Delete " + group.name() + "?")
                .setMessage("Its devices stay, in no group.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    DeviceGroups.delete(owner, group.id());
                    form.dialog.dismiss();
                    render();
                }).show();
    }

    private CheckBox check(String name, String sub, boolean checked) {
        CheckBox box = new CheckBox(owner);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(name);
        int start = text.length();
        text.append("   ").append(sub);
        text.setSpan(new android.text.style.ForegroundColorSpan(PodUi.SECONDARY), start, text.length(), 0);
        text.setSpan(new android.text.style.RelativeSizeSpan(.85f), start, text.length(), 0);
        box.setText(text);
        box.setChecked(checked);
        box.setTextSize(TypedValue.COMPLEX_UNIT_PX, 14.5f * PodUi.scale(owner));
        box.setTextColor(PodUi.TEXT);
        box.setMinHeight(dp(44));
        box.setGravity(Gravity.CENTER_VERTICAL);
        PodUi.hoverSelf(box);
        box.setButtonTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{PodUi.ACTIVE, PodUi.SECONDARY}));
        return box;
    }
}
