package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.Arrays;
import java.util.function.Consumer;

final class BackupPasswordDialog {
    private BackupPasswordDialog() {}

    static AlertDialog show(Activity owner, boolean creating, Consumer<char[]> accept) {
        LinearLayout fields = new LinearLayout(owner);
        fields.setOrientation(LinearLayout.VERTICAL);
        int pad = PodUi.dp(owner, 20);
        fields.setPadding(pad, 0, pad, 0);
        ScrollView scroll = new ScrollView(owner);
        scroll.addView(fields);
        AlertDialog dialog = ToolkitDialog.builder(owner)
                .setTitle(creating ? "Protect this backup" : "Unlock this backup")
                .setView(scroll).setPositiveButton(creating ? "Choose file location" : "Unlock", null)
                .setNegativeButton("Cancel", null).create();
        CredentialDisplay capture = new CredentialDisplay();
        boolean protectedDisplay = capture.protect(dialog.getWindow());
        fields.addView(PodUi.readingText(owner, creating
                ? "Use at least 12 characters. Aim for 15 or more, and choose a password you don’t use for any of your accounts."
                : "Enter the password used to create this backup.", 14, PodUi.SECONDARY));
        if (!protectedDisplay) {
            fields.addView(PodUi.readingText(owner,
                    "This display cannot block screen capture. Use a trusted display and keyboard.", 13, PodUi.WARNING));
        }
        EditText password = field(owner, fields, "Password", protectedDisplay, dialog);
        BackupPasswordMeter meter = creating ? new BackupPasswordMeter(password, fields) : null;
        EditText confirm = creating ? field(owner, fields, "Confirm password", protectedDisplay, dialog) : null;
        if (creating) fields.addView(PodUi.readingText(owner,
                "Keep your password somewhere safe. Toolkit can’t recover it.", 13, PodUi.SECONDARY));
        dialog.setOnDismissListener(ignored -> {
            if (meter != null) meter.close();
            password.getText().clear();
            if (confirm != null) confirm.getText().clear();
            capture.release();
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int length = password.length();
            if (length > BackupEnvelope.MAX_PASSWORD) {
                password.setError(creating ? "This password is too long." : "This entry is too long. Check the original password.");
                return;
            }
            if (length == 0) {
                password.setError(creating ? "Use at least 12 characters." : "Enter your backup password.");
                return;
            }
            if (creating && !BackupEnvelope.validNewPassword(password.getText())) {
                password.setError("Use at least 12 characters. A single repeated character is too easy to guess.");
                return;
            }
            if (confirm != null && !android.text.TextUtils.equals(password.getText(), confirm.getText())) {
                confirm.setError("Passwords don’t match.");
                return;
            }
            char[] value = new char[length];
            password.getText().getChars(0, length, value, 0);
            dialog.dismiss();
            try { accept.accept(value); } catch (RuntimeException e) { Arrays.fill(value, (char) 0); throw e; }
        });
        return dialog;
    }

    private static EditText field(Activity owner, LinearLayout fields, String label, boolean protectedDisplay, AlertDialog dialog) {
        EditText field = new EditText(owner);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setTransformationMethod(CredentialDisplay.MASK);
        CredentialDisplay.privateEntry(field);
        field.setSaveFromParentEnabled(false);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(BackupEnvelope.MAX_PASSWORD + 1)});
        field.setHint(label);
        if (protectedDisplay) {
            SecretField secret = new SecretField(field);
            secret.protectWith(dialog.getWindow());
            fields.addView(secret, new LinearLayout.LayoutParams(-1, -2));
        } else {
            fields.addView(field, new LinearLayout.LayoutParams(-1, -2));
        }
        return field;
    }
}
