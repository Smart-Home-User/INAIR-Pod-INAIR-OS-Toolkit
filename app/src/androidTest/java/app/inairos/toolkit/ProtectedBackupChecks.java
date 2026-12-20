package app.inairos.toolkit;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

final class ProtectedBackupChecks {
    private static void check(boolean ok,String error) { if (!ok) throw new AssertionError(error); }
    private static final String PASSWORD="test-only café passphrase";
    private static final Uri DOC=Uri.parse("content://app.inairos.toolkit.test.backups/synthetic.json");
    private static final String LEGACY_PASSWORD = "twelve words";

    static void writeLegacyFile(Instrumentation test) throws Exception {
        check(LEGACY_PASSWORD.length() == 12, "Fixture must exercise the actual minimum");
        byte[] file = BackupEnvelope.encrypt(SettingsBackup.encode(SettingsBackup.capture(test.getTargetContext())),
                LEGACY_PASSWORD.toCharArray());
        try (BackupDocumentIo io = new BackupDocumentIo()) {
            io.write(test.getContext().getContentResolver(), DOC, file);
        }
    }

    static void passwordForm(Instrumentation test) throws Exception {
        BackupRestoreActivity page = (BackupRestoreActivity) test.startActivitySync(
                new Intent(test.getTargetContext(), BackupRestoreActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            View root = page.getWindow().getDecorView();
            test.runOnMainSync(() -> {
                ((CheckBox)SettingsSearch.findLabel(root,"Password-protect this backup")).performClick();
                SettingsSearch.findLabel(root,"Back up settings").performClick();
            });
            AlertDialog d = dialog(page);
            View form = d.getWindow().getDecorView();
            check(SettingsSearch.findLabel(form, "Use at least 12 characters. Aim for 15") != null,
                    "Backup creation guidance missing");
            EditText input = fields(d).get(0);
            test.runOnMainSync(() -> input.setText("pass"));
            waitFor(test, () -> SettingsSearch.findLabel(form, "Use at least 12 characters.") != null, "Minimum guidance");
            test.runOnMainSync(() -> input.setText("Password123!"));
            waitFor(test, () -> SettingsSearch.findLabel(form, "Weak ·") != null, "Common password feedback");
            test.runOnMainSync(() -> input.setText("thistle monsoon opal kestrel"));
            waitFor(test, () -> SettingsSearch.findLabel(form, "Strong") != null, "Unrelated lowercase words");
            test.runOnMainSync(() -> input.setText("thistle monsoon opal kestrel ".repeat(3)));
            waitFor(test, () -> SettingsSearch.findLabel(form, "Strong (first 48 characters)") != null, "Bounded feedback");
            test.runOnMainSync(() -> {
                input.setText(LEGACY_PASSWORD);
                d.getButton(-1).performClick();
                check(fields(d).get(1).getError() != null, "Mismatch feedback");
                check(input.getTransformationMethod() == CredentialDisplay.MASK, "Masked by default");
                boolean protectedScreen = (d.getWindow().getAttributes().flags
                        & android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0;
                if (protectedScreen) {
                    SecretField secret = (SecretField) input.getParent();
                    secret.setShown(true);
                    check(input.getTransformationMethod() == null, "Protected reveal");
                    secret.setShown(false);
                    check(input.getTransformationMethod() == CredentialDisplay.MASK, "Re-mask");
                } else check(!(input.getParent() instanceof SecretField), "No reveal on unprotected display");
                d.getButton(-2).performClick();
            });
            if (!SettingsBackup.canRestore(page)) {
                test.runOnMainSync(() -> ControlOverlayService.stopController(page));
                waitFor(test, () -> SettingsBackup.canRestore(page), "Stop controller before restore");
            }
            test.runOnMainSync(() -> page.onActivityResult(BackupRestoreActivity.OPEN, Activity.RESULT_OK,
                    new Intent().setData(DOC)));
            waitFor(test, () -> dialog(page) != null && dialog(page).isShowing(), "Legacy file unlock");
            enter(test, page, LEGACY_PASSWORD);
            waitFor(test, () -> dialog(page) != null && dialog(page).isShowing()
                    && SettingsSearch.findLabel(dialog(page).getWindow().getDecorView(),"Password-protected backup verified") != null,
                    "Unlock previous build file with 12 characters");
            test.runOnMainSync(() -> dialog(page).getButton(-2).performClick());
            unavailableMeter(test, page);
            var found = SettingsSearch.search("password strength");
            check(found.stream().anyMatch(e -> "Password-protect this backup".equals(e.title()))
                    && AllSettingsCatalog.rows().stream().anyMatch(r -> "Password-protect this backup".equals(r.name()) && r.foundIn(found)),
                    "Password strength in both searches");
        } finally { test.runOnMainSync(page::finish); }
    }

    private static void unavailableMeter(Instrumentation test, Activity page) throws Exception {
        EditText[] input = new EditText[1];
        android.widget.LinearLayout[] parent = new android.widget.LinearLayout[1];
        BackupPasswordMeter[] instance = new BackupPasswordMeter[1];
        var failing = new com.nulabinc.zxcvbn.Zxcvbn() {
            @Override public com.nulabinc.zxcvbn.Strength measure(CharSequence password, java.util.List<String> inputs) {
                throw new OutOfMemoryError("Synthetic meter failure");
            }
        };
        var estimator = BackupPasswordMeter.class.getDeclaredField("estimator");
        estimator.setAccessible(true);
        test.runOnMainSync(() -> {
            input[0] = new EditText(page);
            parent[0] = new android.widget.LinearLayout(page);
            instance[0] = new BackupPasswordMeter(input[0], parent[0]);
            try { estimator.set(instance[0], failing); }
            catch (IllegalAccessException error) { throw new AssertionError(error); }
            input[0].setText(LEGACY_PASSWORD);
        });
        try {
            waitFor(test, () -> SettingsSearch.findLabel(parent[0], "Strength estimate unavailable.") != null, "Optional meter failure");
            test.runOnMainSync(() -> check(BackupEnvelope.validNewPassword(input[0].getText()), "Optional meter cannot change backup eligibility"));
        } finally { test.runOnMainSync(instance[0]::close); }
    }

    static void run(Instrumentation test) throws Exception {
        check(!BackupEnvelope.validNewPassword("111111111111") && !BackupEnvelope.validNewPassword("😀😀😀😀😀😀")
                && !BackupEnvelope.validNewPassword("😀😃😄😁😆😅")
                && BackupEnvelope.validNewPassword("😀😃😄😁😆😅😂🤣😊😇🙂🙃")
                && !BackupEnvelope.validNewPassword("test-only-pass"+(char)0xd800),
                "Reject trivial, too-short or malformed new passphrases");
        // Known-answer vector from an independent PBKDF2/AES-GCM implementation.
        byte[] known=android.util.Base64.decode("SU5BSVJCSwEAAQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobZG0l2HbSJfe/RbOPtjSil1S6yNkyQfzMRmO4rQaJTvbZBbHEzTrcPgbNCH+5ffRlgjA=",android.util.Base64.NO_WRAP);
        byte[] vectorPlain=BackupEnvelope.decrypt(known,PASSWORD.toCharArray());
        check(new String(vectorPlain,StandardCharsets.UTF_8).equals("{\"format\":\"test-only\",\"version\":1}"),"Portable UTF-8 vector");
        byte[] ceiling=new byte[SettingsBackup.MAX_BYTES];
        byte[] max=BackupEnvelope.encrypt(ceiling,PASSWORD.toCharArray());
        check(max.length==BackupEnvelope.MAX_BYTES,"Maximum envelope overhead");
        check(Arrays.equals(max,BackupDocumentIo.readBounded(new java.io.ByteArrayInputStream(max))),"Maximum protected stream");
        check(Arrays.equals(ceiling,BackupEnvelope.decrypt(max,PASSWORD.toCharArray())),"Maximum protected round trip");
        byte[] another=BackupEnvelope.encrypt(ceiling,PASSWORD.toCharArray());
        check(!Arrays.equals(Arrays.copyOfRange(max,8,24),Arrays.copyOfRange(another,8,24))
                && !Arrays.equals(Arrays.copyOfRange(max,24,36),Arrays.copyOfRange(another,24,36)),"Fresh salt and nonce");
        reject(Arrays.copyOf(known,known.length-1),PASSWORD);
        reject(known,"wrong test-only passphrase");
        reject(known,java.text.Normalizer.normalize(PASSWORD,java.text.Normalizer.Form.NFD));
        for (int i:new int[]{0,7,8,24,36,known.length-1}) {
            byte[] changed=known.clone();changed[i]^=1;reject(changed,PASSWORD);
        }
        credentialKeySizes();
        actualPage(test);
    }

    private static void credentialKeySizes() throws Exception {
        java.security.KeyStore store=java.security.KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        for (int bits : new int[]{128,256}) {
            String alias="test-only-backup1065-"+java.util.UUID.randomUUID();
            try {
                if (bits==128) {
                    javax.crypto.KeyGenerator generator=javax.crypto.KeyGenerator.getInstance("AES","AndroidKeyStore");
                    generator.init(new android.security.keystore.KeyGenParameterSpec.Builder(alias,
                            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT | android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                            .setKeySize(128).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
                    generator.generateKey();
                }
                var envelope=TvPairingSecret.seal(alias,"fixture","fixture","test-pin","test-value");
                var key=(javax.crypto.SecretKey)store.getKey(alias,null);
                var info=(android.security.keystore.KeyInfo)javax.crypto.SecretKeyFactory.getInstance("AES","AndroidKeyStore")
                        .getKeySpec(key,android.security.keystore.KeyInfo.class);
                check(info.getKeySize()==bits && "test-value".equals(TvPairingSecret.decrypt(alias,"fixture",envelope)),
                        "Existing 128-bit key remains usable and a fresh alias uses 256 bits");
            } finally {store.deleteEntry(alias);}
        }
    }

    private static void reject(byte[] data,String pass) throws Exception {
        try { BackupEnvelope.decrypt(data,pass.toCharArray()); }
        catch (java.security.GeneralSecurityException expected) {return;}
        throw new AssertionError("Damaged backup or wrong password accepted");
    }

    private static void actualPage(Instrumentation test) throws Exception {
        BackupRestoreActivity page=(BackupRestoreActivity)test.startActivitySync(
                new Intent(test.getTargetContext(),BackupRestoreActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        IntentFilter create=new IntentFilter(Intent.ACTION_CREATE_DOCUMENT);
        create.addCategory(Intent.CATEGORY_OPENABLE);create.addDataType("application/octet-stream");
        var picker=test.addMonitor(create,null,true);
        try {
            test.waitForIdleSync();
            try(BackupDocumentIo io=new BackupDocumentIo()) {
                io.write(test.getContext().getContentResolver(),DOC,new byte[0]);
                check(io.isEmptyOrNew(test.getContext().getContentResolver(),DOC),"Empty synthetic picker target");
            }
            View root=page.getWindow().getDecorView();
            // The owned emulator snapshot can start with the controller enabled. Exercise the
            // restore flow with the same stopped-service prerequisite shown on the page.
            if (!SettingsBackup.canRestore(page)) {
                test.runOnMainSync(()->ControlOverlayService.stopController(page));
                waitFor(test,()->SettingsBackup.canRestore(page),"Controller must be stopped for the restore fixture");
            }
            test.runOnMainSync(()->{
                CheckBox box=(CheckBox)SettingsSearch.findLabel(root,"Password-protect this backup");
                check(box!=null && !box.isChecked(),"Plain JSON available by default");
                box.performClick();
                SettingsSearch.findLabel(root,"Back up settings").performClick();
            });
            AlertDialog protect=dialog(page);
            test.runOnMainSync(()->{
                ArrayList<EditText> fields=fields(protect);
                check(fields.size()==2 && !fields.get(0).isSaveEnabled(),"Private creation fields");
                fields.get(0).setText("short");fields.get(1).setText("short");
                protect.getButton(-1).performClick();check(protect.isShowing(),"Short password accepted");
                fields.get(0).setText(PASSWORD);protect.getButton(-1).performClick();
                check(protect.isShowing(),"Password mismatch accepted");
                fields.get(1).setText(PASSWORD);protect.getButton(-1).performClick();
            });
            waitFor(test,()->picker.getHits()==1,"Encrypted file picker");
            test.runOnMainSync(()->page.onActivityResult(BackupRestoreActivity.SAVE_PROTECTED,Activity.RESULT_OK,new Intent().setData(DOC)));
            waitFor(test,()->SettingsSearch.findLabel(root,"Password-protected backup saved")!=null,"Encrypted save");
            byte[] saved;
            try(BackupDocumentIo io=new BackupDocumentIo()){saved=io.read(test.getContext().getContentResolver(),DOC);}
            check(BackupEnvelope.isProtected(saved) && SettingsBackup.decode(BackupEnvelope.decrypt(saved,PASSWORD.toCharArray()))!=null,
                    "Actual protected export");

            test.runOnMainSync(()->page.onActivityResult(BackupRestoreActivity.SAVE,Activity.RESULT_OK,new Intent().setData(DOC)));
            waitFor(test,()->SettingsSearch.findLabel(root,"The selected file already contains data")!=null,"Nonempty document preserved");
            // A recreated activity receiving an old protected picker result must leave the document alone.
            test.runOnMainSync(()->page.onActivityResult(BackupRestoreActivity.SAVE_PROTECTED,Activity.RESULT_OK,new Intent().setData(DOC)));
            try(BackupDocumentIo io=new BackupDocumentIo()){check(Arrays.equals(saved,io.read(test.getContext().getContentResolver(),DOC)),"Missing ciphertext downgraded export");}

            test.runOnMainSync(()->page.onActivityResult(BackupRestoreActivity.OPEN,Activity.RESULT_OK,new Intent().setData(DOC)));
            waitFor(test,()->dialog(page)!=null && dialog(page).isShowing(),"Unlock prompt");
            enter(test,page,"incorrect test password");
            waitFor(test,()->SettingsSearch.findLabel(root,"Could not unlock this backup")!=null,"Wrong password feedback");
            test.runOnMainSync(()->page.onActivityResult(BackupRestoreActivity.OPEN,Activity.RESULT_OK,new Intent().setData(DOC)));
            waitFor(test,()->dialog(page)!=null && dialog(page).isShowing(),"Second unlock prompt");
            enter(test,page,PASSWORD);
            waitFor(test,()->dialog(page)!=null && dialog(page).isShowing()
                    && SettingsSearch.findLabel(dialog(page).getWindow().getDecorView(),"Password-protected backup verified")!=null,"Authenticated restore review");
            test.runOnMainSync(()->dialog(page).getButton(AlertDialog.BUTTON_NEGATIVE).performClick());
            waitFor(test,()->SettingsSearch.findLabel(root,"Cancelled. Settings unchanged")!=null,"Restore cancel");
            byte[] plain=BackupEnvelope.decrypt(saved,PASSWORD.toCharArray());
            try(BackupDocumentIo io=new BackupDocumentIo()){io.write(test.getContext().getContentResolver(),DOC,plain);}
            test.runOnMainSync(()->page.onActivityResult(BackupRestoreActivity.OPEN,Activity.RESULT_OK,new Intent().setData(DOC)));
            waitFor(test,()->dialog(page)!=null && dialog(page).isShowing()
                    && SettingsSearch.findLabel(dialog(page).getWindow().getDecorView(),"Unencrypted JSON")!=null,"Plain JSON explicitly identified");
            test.runOnMainSync(()->dialog(page).getButton(AlertDialog.BUTTON_NEGATIVE).performClick());
        } finally {
            test.removeMonitor(picker);test.runOnMainSync(page::finish);
        }
    }

    private static void enter(Instrumentation test,BackupRestoreActivity page,String pass){
        test.runOnMainSync(()->{
            AlertDialog d=dialog(page);ArrayList<EditText> fields=fields(d);
            check(fields.size()==1,"Single unlock field");fields.get(0).setText(pass);
            d.getButton(-1).performClick();
        });
    }
    private static AlertDialog dialog(BackupRestoreActivity page) {
        try {var field=BackupRestoreActivity.class.getDeclaredField("review");field.setAccessible(true);return (AlertDialog)field.get(page);}
        catch (ReflectiveOperationException e) {throw new AssertionError(e);}
    }
    private static ArrayList<EditText> fields(AlertDialog dialog) {
        ArrayList<EditText> result=new ArrayList<>();collect(dialog.getWindow().getDecorView(),result);return result;
    }
    private static void collect(View v,ArrayList<EditText> out) {
        if (v instanceof EditText field) out.add(field);
        if (v instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) collect(group.getChildAt(i),out);
    }
    private static void waitFor(Instrumentation test,BooleanSupplier condition,String why) {
        long until=SystemClock.uptimeMillis()+30_000;
        boolean[] ok={false};
        while(SystemClock.uptimeMillis()<until) {
            test.runOnMainSync(()->ok[0]=condition.getAsBoolean());
            if(ok[0])return;
            SystemClock.sleep(50);
        }
        throw new AssertionError(why);
    }
}
