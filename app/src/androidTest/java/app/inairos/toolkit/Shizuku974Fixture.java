package app.inairos.toolkit;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The Shizuku auth key guidance follows what the installed build accepts, not its name. Builds Toolkit
 * can start get an amber "Recommended" box with where to copy the key (and one optional step at the end of a first
 * setup); builds it can't start (the original so far, or one with an unknown certificate) get a plain note that Toolkit
 * connects only while Shizuku runs. A custom build the user trusted is started and stopped when it has the intents.
 * Synthetic keys and fingerprints only.
 */
final class Shizuku974Fixture {
    private static final String KEY = "SYNTHETIC_974_FIXTURE_NOT_A_REAL_KEY";
    private static final String SIGNER = "ab".repeat(32), OTHER_SIGNER = "cd".repeat(32);
    private final Instrumentation inst;
    private final Context context;
    private int checks;

    private Shizuku974Fixture(Instrumentation inst) {
        this.inst = inst;
        context = inst.getTargetContext();
    }

    static int run(Instrumentation inst) throws Exception {
        Shizuku974Fixture fixture = new Shizuku974Fixture(inst);
        fixture.model();
        fixture.texts();
        fixture.statusAndNotes();
        fixture.setupSteps();
        fixture.flags();
        fixture.installedBuild();
        fixture.credential();
        fixture.controls();
        fixture.guide();
        fixture.intentsPage(false);
        fixture.podPage();
        fixture.search();
        return fixture.checks;
    }

    /**
     * With the project's fake Shizuku installed in place of a listed build: the standard package name, signed with the
     * Android debug key, with Start and Stop receivers only. Toolkit sends it nothing until that certificate is the
     * custom source's accepted fingerprint.
     */
    static int runCustom(Instrumentation inst) throws Exception {
        Shizuku974Fixture fixture = new Shizuku974Fixture(inst);
        fixture.customInstalled();
        return fixture.checks;
    }

    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static String plain(CharSequence text) {
        return text == null ? "" : text.toString().replace(LastWords.NO_BREAK, ' ');
    }

    private static ShizukuBuildCatalog.Build custom(String fingerprint) {
        return CustomShizukuSource.parse("https://github.com/example/manager", fingerprint);
    }

    private static ShizukuStartSupport next() {
        return ShizukuStartSupport.decide(ShizukuBuildCatalog.NEXT, null, ShizukuBuildCatalog.NEXT.signerSha256(), true);
    }

    private static ShizukuStartSupport original() {
        return ShizukuStartSupport.decide(ShizukuBuildCatalog.RIKKA, null, ShizukuBuildCatalog.RIKKA.signerSha256(), false);
    }

    private static ShizukuStartSupport untrusted() {
        return ShizukuStartSupport.decide(null, null, OTHER_SIGNER, true);
    }

    private static ShizukuStartSupport trustedCustom() {
        return ShizukuStartSupport.decide(null, custom(SIGNER), SIGNER, true);
    }

    // ---- the decision ----------------------------------------------------------------------------------------------
    private void model() {
        check(ShizukuStartSupport.kind(false, true, true) == ShizukuStartSupport.Kind.NONE, "No Shizuku: nothing to say");
        check(ShizukuStartSupport.kind(true, true, true) == ShizukuStartSupport.Kind.KEY,
                "A trusted build with Start and Stop can be started");
        check(ShizukuStartSupport.kind(true, true, false) == ShizukuStartSupport.Kind.NO_INTENTS,
                "A trusted build without Start or Stop can't be started");
        check(ShizukuStartSupport.kind(true, false, true) == ShizukuStartSupport.Kind.UNTRUSTED,
                "An unknown certificate gets nothing, whatever intents it declares");
        ShizukuStartSupport next = next();
        check(next.kind == ShizukuStartSupport.Kind.KEY && next.build == ShizukuBuildCatalog.NEXT && next.canStart()
                && !next.cannotStart() && !next.custom(), "Shizuku-Next can be started");
        ShizukuStartSupport fork = ShizukuStartSupport.decide(ShizukuBuildCatalog.THEDJCHI, null,
                ShizukuBuildCatalog.THEDJCHI.signerSha256(), true);
        check(fork.canStart() && fork.build == ShizukuBuildCatalog.THEDJCHI, "thedjchi's build can be started");
        ShizukuStartSupport original = original();
        check(original.kind == ShizukuStartSupport.Kind.NO_INTENTS && original.cannotStart() && !original.canStart()
                && original.build == ShizukuBuildCatalog.RIKKA, "The original has no Start or Stop: can't be started");
        ShizukuStartSupport later = ShizukuStartSupport.decide(ShizukuBuildCatalog.RIKKA, null,
                ShizukuBuildCatalog.RIKKA.signerSha256(), true);
        check(later.canStart(), "A later original that adds Start and Stop gets the key guidance without an update");
        ShizukuStartSupport lost = ShizukuStartSupport.decide(ShizukuBuildCatalog.NEXT, null,
                ShizukuBuildCatalog.NEXT.signerSha256(), false);
        check(lost.cannotStart(), "A listed build that loses the intents says it can't be started");

        ShizukuBuildCatalog.Build source = custom(SIGNER);
        ShizukuStartSupport trusted = ShizukuStartSupport.decide(null, source, SIGNER, true);
        check(trusted.kind == ShizukuStartSupport.Kind.KEY && trusted.custom() && trusted.build == source,
                "A custom build with the accepted certificate and both intents can be started");
        check(ShizukuStartSupport.decide(null, source, SIGNER, false).kind == ShizukuStartSupport.Kind.NO_INTENTS,
                "A trusted custom build without the intents can't be started");
        ShizukuStartSupport wrong = ShizukuStartSupport.decide(null, source, OTHER_SIGNER, true);
        check(wrong.kind == ShizukuStartSupport.Kind.UNTRUSTED && wrong.build == null,
                "Another certificate than the accepted one is not trusted");
        check(ShizukuStartSupport.decide(null, source, null, true).kind == ShizukuStartSupport.Kind.UNTRUSTED,
                "Several signers never match a custom source");
        ShizukuBuildCatalog.Build unsigned = custom("");
        check(ShizukuStartSupport.decide(null, unsigned, SIGNER, true).kind == ShizukuStartSupport.Kind.UNTRUSTED
                        && ShizukuStartSupport.decide(null, unsigned, "", true).kind == ShizukuStartSupport.Kind.UNTRUSTED,
                "A custom source without an accepted fingerprint is not trusted");
        check(ShizukuStartSupport.decide(null, null, SIGNER, true).kind == ShizukuStartSupport.Kind.UNTRUSTED,
                "No custom source: an unlisted certificate is not trusted");
        check(ShizukuStartSupport.decide(null, ShizukuBuildCatalog.NEXT, ShizukuBuildCatalog.NEXT.signerSha256(), true)
                        .kind == ShizukuStartSupport.Kind.UNTRUSTED,
                "Only a custom source counts as the custom source");
        check(ShizukuStartSupport.decide(ShizukuBuildCatalog.THEDJCHI, source, SIGNER, true).build
                        == ShizukuBuildCatalog.THEDJCHI, "A listed build is never taken for the custom source");
        check(custom("AB:".repeat(31) + "AB").signerSha256().equals(SIGNER),
                "A fingerprint typed with colons and capitals is the same fingerprint");
    }

    // ---- Shizuku labels ----------------------------------------------------------------------------------
    private void texts() {
        check("Toolkit can't start or stop this Shizuku build".equals(ShizukuStartSupport.NOTE_TITLE), "The note's heading");
        check(("Toolkit connects only while Shizuku is running. Start it in the Shizuku app. When it stops, open "
                + "Shizuku and tap Start again.").equals(ShizukuStartSupport.noteBody()), "The note's body");
        check("Shizuku-Next and thedjchi's build can be started from Toolkit.".equals(original().noteLast()),
                "The note's grey last line");
        check(untrusted().noteLast().contains("doesn't recognise") && untrusted().noteLast().contains("custom source"),
                "An unknown certificate's last line says what to do");
        check("See builds".equals(ShizukuStartSupport.NOTE_LINK), "The link to the build list");
        check("Recommended: let Toolkit start Shizuku for you".equals(ShizukuStartSupport.BOX_TITLE), "The box's heading");
        check("Toolkit needs Shizuku's auth key for this. You copy it from the Shizuku app:"
                .equals(ShizukuStartSupport.boxIntro()), "The box says the key is copied from the Shizuku app");
        check(("After that, Toolkit can start, stop and restart Shizuku, including when Shizuku stops by itself.")
                .equals(ShizukuStartSupport.BOX_AFTER), "The box says what the key is for");
        check("✓ Auth key saved. Toolkit uses it to start and stop Shizuku.".equals(ShizukuStartSupport.SAVED_LINE),
                "The saved line");
        check(ShizukuStartSupport.LIMIT_CHECK.contains("checks the key when you save it")
                && ShizukuStartSupport.LIMIT_WINDOW.contains("open Shizuku's window"), "The two limits are stated");
        check("Toolkit hasn't been tested with this build.".equals(ShizukuStartSupport.UNTESTED), "The custom build line");
        check(ShizukuBuildChooser.TRUST_START_NOTE.contains("Start and Stop") && ShizukuBuildChooser.TRUST_START_NOTE
                .contains("auth key"), "Trusting a custom certificate says it is also started and stopped");

        List<String> nextSteps = NumberedSteps.parse(ShizukuStartSupport.steps(ShizukuBuildCatalog.NEXT));
        check(nextSteps.size() == 3 && NumberedSteps.plain(nextSteps.get(0)).contains("Settings → Tools → Intents")
                        && "Copy the Auth token shown there.".equals(NumberedSteps.plain(nextSteps.get(1)))
                        && "Paste it in the box below and tap Save key.".equals(NumberedSteps.plain(nextSteps.get(2))),
                "Shizuku-Next's three steps: " + nextSteps);
        check(!NumberedSteps.boldRanges(nextSteps.get(0)).isEmpty() && !NumberedSteps.boldRanges(nextSteps.get(2)).isEmpty(),
                "Menu and button names are bold");
        check(NumberedSteps.plain(NumberedSteps.parse(ShizukuStartSupport.steps(ShizukuBuildCatalog.THEDJCHI)).get(0))
                .contains("Automation → View intents"), "thedjchi's menu path");
        for (ShizukuBuildCatalog.Build other : new ShizukuBuildCatalog.Build[]{custom(SIGNER), ShizukuBuildCatalog.RIKKA, null}) {
            List<String> general = NumberedSteps.parse(ShizukuStartSupport.steps(other));
            check(general.size() == 3 && NumberedSteps.plain(general.get(0)).contains("usually under Intents or Automation")
                            && !NumberedSteps.plain(general.get(0)).contains("Settings → Tools"),
                    "Another build gets general steps, not Shizuku-Next's menu path");
        }

        ShizukuStartSupport none = new ShizukuStartSupport(ShizukuStartSupport.Kind.NONE, null);
        check(ShizukuStartSupport.TOAST_ADD_KEY.equals(next().blocked(false))
                        && ShizukuStartSupport.TOAST_ADD_KEY.equals(next().blocked(true)),
                "A build Toolkit can start: the message asks for the auth key");
        check(ShizukuStartSupport.toastCannotStart().equals(original().blocked(false))
                        && ShizukuStartSupport.toastCannotStop().equals(original().blocked(true))
                        && ShizukuStartSupport.toastCannotStart().equals(untrusted().blocked(false)),
                "A build Toolkit can't start: the message says to use the Shizuku app");
        check("Install Shizuku first".equals(none.blocked(false)), "No Shizuku: install it first");
        check(!ShizukuStartSupport.TOAST_ADD_KEY.contains("automation") && !ShizukuStartSupport.toastCannotStart()
                .contains("automation"), "Messages say auth key, not automation");
        check("Toolkit can start and stop it.".equals(next().sentence())
                        && original().sentence().startsWith("Toolkit can't start or stop it")
                        && original().sentence().contains("connects while it runs") && none.sentence().isEmpty(),
                "The one-sentence summary");
    }

    private void statusAndNotes() {
        ShizukuControlStatus.Status noKey = ShizukuControlStatus.describe(true, false, false, false, false, "", false,
                "", "", false);
        check(noKey.text.endsWith("Save an authentication key"), "The keyed status is unchanged: " + noKey.text);
        ShizukuControlStatus.Status forOriginal = ShizukuControlStatus.forSupport(noKey, original());
        check(ShizukuStartSupport.statusStartInApp().equals(forOriginal.text) && forOriginal.tone == noKey.tone,
                "A build Toolkit can't start isn't asked for a key: " + forOriginal.text);
        check(ShizukuControlStatus.forSupport(noKey, next()) == noKey && ShizukuControlStatus.forSupport(noKey, null) == noKey
                        && ShizukuControlStatus.forSupport(null, original()) == null,
                "Other builds and missing values are left alone");
        ShizukuControlStatus.Status background = new ShizukuControlStatus.Status(ShizukuControlStatus.noConnectionNoKey(),
                ShizukuControlStatus.Tone.WARNING);
        check(ShizukuStartSupport.statusStartInApp().equals(ShizukuControlStatus.forSupport(background, untrusted()).text),
                "The background status follows too");
        ShizukuControlStatus.Status running = ShizukuControlStatus.describe(true, true, true, true, false, "", false,
                "", "", false);
        check(ShizukuControlStatus.forSupport(running, original()) == running, "A connected status is left alone");
        String stopped = ShizukuControlStatus.withLastStop(forOriginal, "Stopped at 3:12 AM").text;
        check("Stopped at 3:12 AM · Start it in the Shizuku app".equals(stopped), "The stop time still leads: " + stopped);

        String nextNote = ShizukuBuildCatalog.note(ShizukuBuildCatalog.NEXT);
        String forkNote = ShizukuBuildCatalog.note(ShizukuBuildCatalog.THEDJCHI);
        String originalNote = ShizukuBuildCatalog.note(ShizukuBuildCatalog.RIKKA);
        check(nextNote.startsWith("Updated more often than the other builds.") && nextNote.contains("Toolkit can start and stop it."),
                "Shizuku-Next's note says Toolkit can start and stop it");
        check(forkNote.contains("Toolkit can start and stop it with an auth key."), "thedjchi's note names the auth key");
        check(originalNote.contains("no Start or Stop intents") && originalNote.contains("can't start or stop it")
                        && originalNote.contains("connects while it runs"),
                "The original's note says Toolkit can't start or stop it and connects while it runs");
        String dialog = "On INAIR OS, you’ll usually enter the pairing code in Shizuku’s own dialog.";
        check(forkNote.endsWith(dialog) && originalNote.endsWith(dialog), "The pairing sentence stays last");
        String laterNote = ShizukuBuildCatalog.note(ShizukuBuildCatalog.RIKKA, ShizukuStartSupport.decide(
                ShizukuBuildCatalog.RIKKA, null, ShizukuBuildCatalog.RIKKA.signerSha256(), true));
        check(laterNote.contains("Toolkit can start and stop it.") && !laterNote.contains("no Start or Stop intents"),
                "An installed original that has the intents is described by what it accepts");
        check(ShizukuBuildCatalog.note(custom(SIGNER)).contains("uses its Start and Stop intents if it has them")
                        && ShizukuBuildCatalog.note(custom(SIGNER), trustedCustom()).contains("Toolkit can start and stop it."),
                "A custom source's note");
        check(ShizukuBuildCatalog.tokenHint(ShizukuBuildCatalog.NEXT).contains("Settings → Tools → Intents")
                        && ShizukuBuildCatalog.tokenHint(ShizukuBuildCatalog.THEDJCHI).contains("Automation → View intents")
                        && ShizukuBuildCatalog.tokenHint(custom(SIGNER)).contains("usually under Intents or Automation")
                        && !ShizukuBuildCatalog.tokenHint(ShizukuBuildCatalog.RIKKA).contains("no Start or Stop intents"),
                "The key box's hint for a build Toolkit can start");
        check(ShizukuBuildCatalog.keySteps(ShizukuBuildCatalog.RIKKA).contains("no Start or Stop intents")
                        && ShizukuBuildCatalog.keySteps(ShizukuBuildCatalog.THEDJCHI).contains("Automation → View intents"),
                "The older key steps stay as they were");

        check("Actions for automation apps".equals(ShizukuIntentsActivity.subtitle(false))
                        && "The watchdog and actions for automation apps".equals(ShizukuIntentsActivity.subtitle(true)),
                "The intents page promises a watchdog only when there is one");
        for (ShizukuIntents.Action action : ShizukuIntents.ACTIONS) {
            if (action.action().equals(ShizukuIntents.START) || action.action().equals(ShizukuIntents.STOP))
                check(action.detail().contains("Extra: auth"), "Start and Stop name the auth extra: " + action.detail());
        }
        check("Intents for automation apps".equals(ShizukuControlsView.MORE_INTENTS), "The renamed link");

        java.util.List<String> open = java.util.Arrays.asList(ShizukuPairingCodes.SHIZUKU_PACKAGE);
        check(ShizukuPairingCodes.closeText(open, false).contains("copy Shizuku's key first")
                        && !ShizukuPairingCodes.closeText(open, true).contains("key"),
                "The close notification reminds about the key only when told there is one to copy");
    }

    private void setupSteps() {
        check("Step 2 of 3".equals(ShizukuSetupSteps.stepCount(1)), "The step counter");
        check(ShizukuSetupSteps.keyCardOwed(100L, 0L, 100L) && !ShizukuSetupSteps.keyCardOwed(100L, 100L, 100L)
                        && !ShizukuSetupSteps.keyCardOwed(100L, 0L, 200L) && !ShizukuSetupSteps.keyCardOwed(0L, 0L, 0L)
                        && ShizukuSetupSteps.keyCardOwed(200L, 100L, 200L),
                "The card is owed once per install of Shizuku");
        check(ShizukuSetupSteps.keyCardDue(true, true, true, true, true, false),
                "Owed, connected, a build Toolkit can start, no key: the card shows");
        check(!ShizukuSetupSteps.keyCardDue(true, true, true, false, true, false), "Not connected yet: nothing");
        check(!ShizukuSetupSteps.keyCardDue(false, true, true, true, true, false), "Not owed: nothing");
        check(!ShizukuSetupSteps.keyCardDue(true, false, true, true, true, false), "Root selected: nothing");
        check(!ShizukuSetupSteps.keyCardDue(true, true, false, true, true, false), "Shizuku not running: nothing");
        check(!ShizukuSetupSteps.keyCardDue(true, true, true, true, false, false), "A build Toolkit can't start: no card");
        check(!ShizukuSetupSteps.keyCardDue(true, true, true, true, true, true), "A key is saved: nothing to ask");
        check(ShizukuSetupSteps.keyCardMoot(true, true, true, true, false, false)
                        && ShizukuSetupSteps.keyCardMoot(true, true, true, true, true, true)
                        && !ShizukuSetupSteps.keyCardMoot(true, true, true, true, true, false)
                        && !ShizukuSetupSteps.keyCardMoot(true, true, true, false, false, false)
                        && !ShizukuSetupSteps.keyCardMoot(false, true, true, true, false, false),
                "Connected with nothing to offer closes the card; while connecting it stays owed");
    }

    /** The saved flags, with the emulator's own values put back afterwards. */
    private void flags() {
        SharedPreferences store = context.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        long owedBefore = store.getLong("auth_step_install", 0L), doneBefore = store.getLong("auth_step_done_install", 0L);
        try {
            store.edit().remove("auth_step_install").remove("auth_step_done_install").commit();
            check(!ShizukuKeyCard.owed(context), "Nothing is owed before a first setup");
            ShizukuKeyCard.note(context, 0L);
            check(!ShizukuKeyCard.owed(context) && !store.contains("auth_step_install"),
                    "No Shizuku installed: nothing is noted");
            ShizukuKeyCard.finish(context);
            check(!store.contains("auth_step_done_install"), "Finishing without a noted step saves nothing");
            long install = ShizukuSetupGuide.shizukuInstallTime(context);
            if (install > 0) {
                ShizukuKeyCard.note(context, install);
                check(ShizukuKeyCard.owed(context), "A first setup notes the step for this install");
                ShizukuKeyCard.finish(context);
                check(!ShizukuKeyCard.owed(context), "Saving, choosing no key or skipping finishes it");
                ShizukuKeyCard.note(context, install);
                check(!ShizukuKeyCard.owed(context), "It isn't owed again for the same install");
                ShizukuKeyCard.note(context, install + 1L);
                check(!ShizukuKeyCard.owed(context), "A note for another install of Shizuku doesn't count");
            }
        } finally {
            SharedPreferences.Editor editor = store.edit();
            if (owedBefore > 0) editor.putLong("auth_step_install", owedBefore); else editor.remove("auth_step_install");
            if (doneBefore > 0) editor.putLong("auth_step_done_install", doneBefore); else editor.remove("auth_step_done_install");
            editor.commit();
        }
    }

    // ---- the installed Shizuku -----------------------------------------------------------------------------------------
    private void installedBuild() {
        PackageInfo info = ShizukuSigners.installed(context.getPackageManager());
        ShizukuStartSupport support = ShizukuStartSupport.of(context);
        if (info == null) {
            check(support.kind == ShizukuStartSupport.Kind.NONE && support.build == null, "No Shizuku installed");
            return;
        }
        ShizukuBuildCatalog.Build listed = ShizukuSigners.buildOf(info);
        boolean both = ShizukuIntents.declares(context.getPackageManager(), ShizukuIntents.START)
                && ShizukuIntents.declares(context.getPackageManager(), ShizukuIntents.STOP);
        if (listed != null) {
            check(support.build == listed && support.kind == (both ? ShizukuStartSupport.Kind.KEY
                    : ShizukuStartSupport.Kind.NO_INTENTS), "The installed " + listed.fullName() + " is read by what it accepts");
        }
        if (listed == ShizukuBuildCatalog.NEXT)
            check(support.canStart(), "The installed Shizuku-Next accepts Start and Stop, so Toolkit can start it");
    }

    /** Toolkit's Start command for the installed build, with a synthetic key; the emulator's own values are put back. */
    private void credential() {
        String keyBefore = AppPreferences.getShizukuAutomationAuthKey(context);
        long keylessBefore = AppPreferences.getShizukuKeylessInstall(context);
        try {
            check(AppPreferences.setShizukuKeylessInstall(context, 0L)
                    && AppPreferences.setShizukuAutomationAuthKey(context, ""), "Start from no key");
            check(!ShizukuAutomationAuth.ready(context) && ShizukuAutomationAuth.command(context, true) == null,
                    "Without a key nothing can be sent");
            check(AppPreferences.setShizukuAutomationAuthKey(context, KEY), "Save a synthetic key");
            ShizukuStartSupport support = ShizukuStartSupport.of(context);
            check(ShizukuAutomationAuth.ready(context) == support.canStart(),
                    "The key is used exactly when the installed build can be started: " + support.kind);
            Intent start = ShizukuAutomationAuth.command(context, true), stop = ShizukuAutomationAuth.command(context, false);
            if (support.canStart()) {
                check(start != null && ShizukuIntents.START.equals(start.getAction())
                                && ShizukuIntents.PACKAGE.equals(start.getPackage()) && KEY.equals(start.getStringExtra("auth"))
                                && start.getComponent() == null,
                        "Start goes to the Shizuku package only, with the key as the auth extra");
                check(stop != null && ShizukuIntents.STOP.equals(stop.getAction())
                        && ShizukuIntents.PACKAGE.equals(stop.getPackage()), "Stop goes to the Shizuku package only");
            } else {
                check(start == null && stop == null, "A build Toolkit can't start is sent nothing, key or not");
            }
        } finally {
            AppPreferences.setShizukuAutomationAuthKey(context, keyBefore);
            AppPreferences.setShizukuKeylessInstall(context, keylessBefore);
        }
    }

    // ---- Shizuku controls ----------------------------------------------------------------------------------------------
    private void controls() throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        inst.runOnMainSync(() -> {
            try {
                controlsOnMain();
            } catch (Throwable error) {
                failure.set(error);
            }
        });
        if (failure.get() instanceof AssertionError assertion) throw assertion;
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private void controlsOnMain() throws Exception {
        int width = dp(360), tall = dp(3000);
        ShizukuControlStatus.Status noKey = ShizukuControlStatus.describe(true, false, false, false, false, "", false,
                "", "", false);
        ShizukuControlStatus.Status ready = ShizukuControlStatus.describe(true, false, false, false, false, "", false,
                "", "", true);

        // A build Toolkit can start, no key yet: the amber Recommended box.
        ShizukuControlsView view = new ShizukuControlsView(context, false);
        view.scroll.setMaximumHeight(tall);
        view.setAutomationAuthMode(true, false, true);
        view.setStartSupport(next());
        view.setMoreIntents(true);
        view.render(true, false, false, false, false, false, false, false, false, noKey);
        layout(view, width, tall);
        View group = view.findViewWithTag("shizuku-auth-recommended-group");
        Callout box = view.findViewWithTag("shizuku-auth-recommended");
        View explainer = view.findViewWithTag("shizuku-auth-explainer");
        TextView saved = view.findViewWithTag("shizuku-auth-saved");
        View cannot = view.findViewWithTag("shizuku-auth-cannot");
        NumberedSteps steps = view.findViewWithTag("shizuku-auth-steps");
        View untested = view.findViewWithTag("shizuku-auth-untested");
        View options = view.findViewWithTag("shizuku-auth-mode-group");
        View editor = (View) view.secret.getParent();
        check(group != null && box != null && saved != null && cannot != null && steps != null && untested != null,
                "The new parts exist");
        check(view.expanded() && group.getVisibility() == View.VISIBLE && explainer.getVisibility() == View.GONE
                        && saved.getVisibility() == View.GONE && cannot.getVisibility() == View.GONE,
                "No key yet on a build Toolkit can start: the Recommended box shows, opened");
        check(ShizukuStartSupport.BOX_TITLE.equals(plain(box.title.getText()))
                        && box.title.getCurrentTextColor() == PodUi.WARNING, "The box's heading is amber");
        check(steps.getChildCount() == 3 && untested.getVisibility() == View.GONE, "Three steps, no untested line");
        check(view.keyHint.getVisibility() == View.GONE, "The box already says where the token is");
        android.graphics.Rect groupRect = rect(view, group), optionsRect = rect(view, options), editorRect = rect(view, editor);
        check(groupRect.bottom <= optionsRect.top && optionsRect.bottom <= editorRect.top,
                "Order: Recommended box, Auth Key | No Auth Key, the key box");
        check(view.findViewWithTag("shizuku-auth-limit-check").getVisibility() == View.VISIBLE
                && view.findViewWithTag("shizuku-auth-limit-window").getVisibility() == View.VISIBLE, "Both limits show");
        check("Intents for automation apps".equals(plain(view.moreIntents.getText()))
                && view.moreIntents.getHeight() >= dp(48), "The intents row's new name, still a 48 dp row");
        check(view.start.getVisibility() != View.VISIBLE, "No Start button without a key");
        fit(view);
        save(view, "shizuku-974-recommended");

        // The key is saved: the green line, the box gone, the grey hint keeps naming the token's place.
        view.keySaved(true);
        view.render(true, false, false, false, true, true, false, false, false, ready);
        view.setExpanded(true);
        layout(view, width, tall);
        check(saved.getVisibility() == View.VISIBLE && group.getVisibility() == View.GONE
                        && ShizukuStartSupport.SAVED_LINE.equals(plain(saved.getText()))
                        && saved.getCurrentTextColor() == PodUi.SUCCESS,
                "With the key saved the green line replaces the box");
        check(view.keyHint.getVisibility() == View.VISIBLE
                        && plain(view.keyHint.getText()).contains("Settings → Tools → Intents"),
                "The hint under the key box still names Shizuku-Next's menu");
        check(view.start.getVisibility() == View.VISIBLE && view.start.isEnabled(), "Start shows with a key");
        fit(view);
        save(view, "shizuku-974-saved");
        view.render(true, false, false, false, true, false, false, false, false, noKey);
        check(saved.getVisibility() == View.GONE, "A saved key Toolkit can't use right now isn't called ready");
        view.setAutomationAuthMode(true, true, true);
        view.render(true, false, false, false, true, true, false, false, false, ready);
        check(group.getVisibility() == View.GONE && saved.getVisibility() == View.GONE && editor.getVisibility() == View.GONE,
                "No Auth Key: no box, no key line, no key box");
        view.dispose();

        // A build Toolkit can't start: the note, no key box.
        ShizukuControlsView original = new ShizukuControlsView(context, false);
        original.scroll.setMaximumHeight(tall);
        original.setAutomationAuthMode(false, false, true);
        ShizukuControlStatus.Status start = ShizukuControlStatus.forSupport(noKey, original());
        original.setStartSupport(original());
        original.setMoreIntents(false);
        original.render(true, false, false, false, false, false, false, false, false, start);
        layout(original, width, tall);
        View note = original.findViewWithTag("shizuku-auth-cannot");
        TextView title = original.findViewWithTag("shizuku-auth-cannot-title");
        TextView body = original.findViewWithTag("shizuku-auth-cannot-body");
        TextView last = original.findViewWithTag("shizuku-auth-cannot-last");
        TextView summary = original.findViewWithTag("shizuku-key-summary");
        check(original.expanded() && note.getVisibility() == View.VISIBLE
                        && original.findViewWithTag("shizuku-auth-recommended-group").getVisibility() == View.GONE
                        && original.findViewWithTag("shizuku-auth-explainer").getVisibility() == View.GONE
                        && original.findViewWithTag("shizuku-auth-saved").getVisibility() == View.GONE,
                "A build Toolkit can't start shows the note, opened");
        check(ShizukuStartSupport.NOTE_TITLE.equals(plain(title.getText())) && title.getCurrentTextColor() == PodUi.WARNING
                        && title.getTypeface() != null && title.getTypeface().isBold(), "The heading is amber and bold");
        check(ShizukuStartSupport.noteBody().equals(plain(body.getText())) && body.getCurrentTextColor() == PodUi.TEXT,
                "The body is white: Toolkit connects only while Shizuku is running");
        check("Shizuku-Next and thedjchi's build can be started from Toolkit.".equals(plain(last.getText()))
                && last.getCurrentTextColor() == PodUi.SECONDARY, "The last line is grey");
        check(note.getBackground() == null, "The note has no box around it");
        check(original.seeBuilds.getVisibility() == View.VISIBLE && original.seeBuilds.getHeight() >= dp(40)
                        && original.seeBuilds.isClickable() && "See builds".equals(plain(original.seeBuilds.getText())),
                "See builds is a 40 dp link");
        check(((View) original.secret.getParent()).getVisibility() == View.GONE
                        && original.findViewWithTag("shizuku-auth-mode-group").getVisibility() == View.GONE,
                "No key box and no auth choice for a build without Start or Stop");
        check("Not available".contentEquals(summary.getText()) && summary.getCurrentTextColor() == PodUi.SECONDARY,
                "The folded row says Not available, in grey");
        check(original.start.getVisibility() != View.VISIBLE, "No Start button for a build Toolkit can't start");
        ShizukuControlStatus.Status runningStatus = ShizukuControlStatus.describe(true, true, true, true, false, "", false,
                "", "", false);
        original.render(true, true, true, true, false, false, false, false, false, runningStatus);
        check(((View) original.stop.getParent()).getVisibility() == View.GONE,
                "While it runs there is no dead Restart or Stop for a build Toolkit can't control");
        original.render(true, false, false, false, false, false, false, false, false, start);
        fit(original);
        save(original, "shizuku-974-cannot");
        original.setStartSupport(untrusted());
        layout(original, width, tall);
        check(plain(last.getText()).contains("doesn't recognise"), "An unknown certificate gets its own last line");
        fit(original);
        save(original, "shizuku-974-untrusted");
        original.dispose();

        // A custom build the user trusted, with both intents: general steps and the untested line.
        ShizukuControlsView custom = new ShizukuControlsView(context, false);
        custom.scroll.setMaximumHeight(tall);
        custom.setAutomationAuthMode(false, false, true);
        custom.setStartSupport(trustedCustom());
        custom.render(true, false, false, false, false, false, false, false, false, noKey);
        layout(custom, width, tall);
        NumberedSteps customSteps = custom.findViewWithTag("shizuku-auth-steps");
        check(custom.findViewWithTag("shizuku-auth-recommended-group").getVisibility() == View.VISIBLE
                        && custom.findViewWithTag("shizuku-auth-untested").getVisibility() == View.VISIBLE
                        && customSteps.getChildCount() == 3
                        && ((View) custom.secret.getParent()).getVisibility() == View.VISIBLE
                        && custom.findViewWithTag("shizuku-auth-mode-group").getVisibility() == View.GONE,
                "A trusted custom build gets the box, the untested line and the key box, without No Auth Key");
        fit(custom);
        save(custom, "shizuku-974-custom");
        custom.dispose();

        // Without the capability (older callers) the general explainer stays.
        ShizukuControlsView legacy = new ShizukuControlsView(context, false);
        legacy.render(true, false, false, false, false, false, false, false, false, noKey);
        check(legacy.findViewWithTag("shizuku-auth-explainer").getVisibility() == View.VISIBLE
                        && legacy.findViewWithTag("shizuku-auth-recommended-group").getVisibility() == View.GONE
                        && legacy.findViewWithTag("shizuku-auth-cannot").getVisibility() == View.GONE,
                "Without a known build the general explainer stays");
        legacy.setStartSupport(new ShizukuStartSupport(ShizukuStartSupport.Kind.NONE, null));
        check(legacy.findViewWithTag("shizuku-auth-explainer").getVisibility() == View.VISIBLE, "Not installed: the same");
        legacy.dispose();
    }

    // ---- the setup guide ------------------------------------------------------------------------------------------------
    private static final class GuideHost implements ShizukuSetupGuide.Host {
        ShizukuStartSupport support;
        @Override public void openShizukuControls() { }
        @Override public boolean shizukuInstalled() { return true; }
        @Override public boolean shizukuRunning() { return true; }
        @Override public ShizukuBuildChooser newBuildChooser() { return null; }
        @Override public void openPage(String url) { }
        @Override public ShizukuStartSupport startSupport() { return support; }
    }

    private void guide() throws Exception {
        // The guide notes what it sees (Shizuku ran, the step finished); the emulator's own notes are put back after.
        SharedPreferences store = context.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE);
        java.util.Map<String, Object> before = new java.util.HashMap<>(store.getAll());
        Activity activity = inst.startActivitySync(new Intent(context, SettingsHubActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        inst.runOnMainSync(() -> {
            try {
                guideOnMain(activity);
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                activity.finish();
            }
        });
        inst.waitForIdleSync();
        SharedPreferences.Editor editor = store.edit().clear();
        for (java.util.Map.Entry<String, Object> entry : before.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean flag) editor.putBoolean(entry.getKey(), flag);
            else if (value instanceof Long number) editor.putLong(entry.getKey(), number);
            else if (value instanceof Integer number) editor.putInt(entry.getKey(), number);
            else if (value instanceof Float number) editor.putFloat(entry.getKey(), number);
            else if (value instanceof String text) editor.putString(entry.getKey(), text);
        }
        editor.commit();
        if (failure.get() instanceof AssertionError assertion) throw assertion;
        if (failure.get() != null) throw new AssertionError(failure.get());
    }

    private void guideOnMain(Activity activity) throws Exception {
        GuideHost host = new GuideHost();
        host.support = next();
        ShizukuSetupGuide guide = new ShizukuSetupGuide(activity, host);
        TextView counter = guide.findViewWithTag("main-shizuku-guide-step-count");
        TextView why = guide.findViewWithTag("main-shizuku-guide-start-why");
        check(guide.findViewWithTag("main-shizuku-guide-step:3") == null && guide.findViewWithTag("main-shizuku-guide-page:3") == null
                        && "Step 3 of 3".contentEquals(counter.getText()),
                "Three steps; the auth key waits on the main page: " + counter.getText());
        check(plain(why.getText()).endsWith(ShizukuSetupGuide.START_THEN_KEY),
                "Step 3 says Toolkit can start it once a key is saved");
        host.support = original();
        guide.render();
        check(plain(why.getText()).endsWith(ShizukuSetupGuide.START_NO_KEY),
                "Step 3 says Toolkit can't start or stop a build without the intents");
        host.support = null;
        guide.render();
        check(plain(why.getText()).endsWith(ShizukuSetupGuide.START_GENERAL), "Without that knowledge the sentence stays");

    }

    // ---- other places ------------------------------------------------------------------------------------------------------
    /** The intents page for the installed Shizuku ({@code customBuild}: the fake one with Start and Stop only). */
    private void intentsPage(boolean customBuild) throws Exception {
        boolean watchdog = ShizukuIntents.watchdogAvailable(context.getPackageManager());
        ShizukuStartSupport support = ShizukuStartSupport.of(context);
        if (support.kind == ShizukuStartSupport.Kind.NONE) return;
        Activity activity = inst.startActivitySync(new Intent(context, ShizukuIntentsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            inst.waitForIdleSync();
            String[] found = new String[3];
            int[] counts = new int[2];
            inst.runOnMainSync(() -> {
                View root = activity.getWindow().getDecorView();
                View other = root.findViewWithTag("shizuku-intents-other-note");
                found[0] = other == null ? "missing" : other.getVisibility() == View.VISIBLE ? "shown" : "hidden";
                found[1] = hasText(root, ShizukuIntentsActivity.subtitle(watchdog)) ? "yes" : "no";
                found[2] = hasText(root, ShizukuIntentsActivity.subtitle(!watchdog)) ? "yes" : "no";
                ViewGroup grid = root.findViewWithTag("shizuku-intents-action-grid");
                counts[0] = grid == null ? -1 : grid.getChildCount();
                counts[1] = hasTextContaining(root, "Extra: auth") ? 1 : 0;
            });
            boolean expectOther = support.custom() || support.kind == ShizukuStartSupport.Kind.UNTRUSTED;
            check((expectOther ? "shown" : "hidden").equals(found[0]),
                    "The other-intents line shows only for a custom or unrecognised build: " + found[0]);
            check("yes".equals(found[1]) && "no".equals(found[2]),
                    "The subtitle follows whether the build has a watchdog (" + watchdog + ")");
            check(counts[0] == ShizukuIntents.available(context.getPackageManager()).size(),
                    "Only the actions the installed build declares are listed: " + counts[0]);
            if (ShizukuIntents.declares(context.getPackageManager(), ShizukuIntents.START))
                check(counts[1] == 1, "Start names its auth extra on the page");
            if (customBuild) check(counts[0] == 2 && !watchdog, "The fake build lists Start and Stop only");
        } finally {
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
        }
    }

    private void podPage() {
        PodAccessState state = new PodAccessState();
        check("Add the auth key in Toolkit".equals(state.startBlocked())
                && "Add the auth key in the Toolkit app".equals(state.startLine()), "The Pod page asks for the auth key");
        state.keySaved = true;
        check("Start and Stop are set up in the app".equals(state.startLine()), "With a key it says so");
        state.keySaved = false;
        state.cannotStart = true;
        check("Start Shizuku in the Shizuku app".equals(state.startBlocked())
                        && "This Shizuku build can't be started from Toolkit".equals(state.startLine())
                        && !state.actionEnabled(PodAccessState.SERVICE) && !state.actionEnabled(PodAccessState.RESTART),
                "For a build Toolkit can't start the Pod page says where to start it, with no Start to tap");
        check(PodAccessState.cannotStartHelp().contains("connects while Shizuku runs")
                && !PodAccessState.cannotStartHelp().contains("automation key"), "Its help says the same");
    }

    private void search() {
        boolean found = false;
        for (SettingsSearch.Entry entry : SettingsSearch.ENTRIES) found |= "Shizuku auth key".equals(entry.title());
        check(found, "Search has a Shizuku auth key entry");
        check(!AllSettingsCatalog.DESCRIPTIONS.getOrDefault("Shizuku auth key", "").isEmpty()
                        && "Manage Shizuku".equals(AllSettingsCatalog.PART_OF.get("Shizuku auth key")),
                "All settings lists it inside the Shizuku controls row");
        for (String query : new String[]{"auth key", "authentication", "token", "no auth key"}) {
            boolean hit = false;
            for (SettingsSearch.Entry entry : SettingsSearch.search(query)) hit |= "Shizuku auth key".equals(entry.title());
            check(hit, "Searching '" + query + "' finds it");
        }
        boolean intents = false;
        for (SettingsSearch.Entry entry : SettingsSearch.search("intents")) intents |= ShizukuIntentsActivity.TITLE.equals(entry.title());
        check(intents, "Searching intents still finds the intents page");
    }

    // ---- the fake custom-signed Shizuku ------------------------------------------------------------------------------------
    private void customInstalled() throws Exception {
        PackageInfo info = ShizukuSigners.installed(context.getPackageManager());
        check(info != null && ShizukuSigners.buildOf(info) == null, "The fake Shizuku is installed and is no listed build");
        String signer = ShizukuSigners.signer(info);
        check(signer != null && signer.length() == 64, "It has one signing certificate");
        check(ShizukuIntents.declares(context.getPackageManager(), ShizukuIntents.START)
                && ShizukuIntents.declares(context.getPackageManager(), ShizukuIntents.STOP)
                && !ShizukuIntents.watchdogAvailable(context.getPackageManager()), "It declares Start and Stop only");
        ShizukuBuildCatalog.Build sourceBefore = CustomShizukuSource.load(context);
        String keyBefore = AppPreferences.getShizukuAutomationAuthKey(context);
        long keylessBefore = AppPreferences.getShizukuKeylessInstall(context);
        try {
            AppPreferences.setShizukuKeylessInstall(context, 0L);
            check(AppPreferences.setShizukuAutomationAuthKey(context, KEY), "Save a synthetic key");

            CustomShizukuSource.save(context, null);
            ShizukuStartSupport unknown = ShizukuStartSupport.of(context);
            check(unknown.kind == ShizukuStartSupport.Kind.UNTRUSTED && unknown.build == null && unknown.cannotStart(),
                    "No custom source: the unlisted certificate is not trusted");
            check(!ShizukuAutomationAuth.ready(context) && ShizukuAutomationAuth.command(context, true) == null
                    && ShizukuAutomationAuth.command(context, false) == null, "Toolkit sends it nothing, saved key or not");
            check(ShizukuAutomationAuth.compatibleInstall(context) == 0L && !ShizukuAutomationAuth.select(context, true),
                    "No Auth Key can't be chosen for it");

            CustomShizukuSource.save(context, custom(OTHER_SIGNER));
            check(ShizukuStartSupport.of(context).kind == ShizukuStartSupport.Kind.UNTRUSTED
                    && ShizukuAutomationAuth.command(context, true) == null,
                    "A custom source with another fingerprint doesn't make it trusted");
            CustomShizukuSource.save(context, custom(""));
            check(ShizukuStartSupport.of(context).kind == ShizukuStartSupport.Kind.UNTRUSTED
                    && ShizukuAutomationAuth.command(context, true) == null,
                    "A custom source without an accepted fingerprint doesn't either");

            CustomShizukuSource.save(context, custom(signer));
            ShizukuStartSupport trusted = ShizukuStartSupport.of(context);
            check(trusted.kind == ShizukuStartSupport.Kind.KEY && trusted.custom() && trusted.canStart(),
                    "With its certificate accepted as the custom source it can be started: " + trusted.kind);
            Intent start = ShizukuAutomationAuth.command(context, true), stop = ShizukuAutomationAuth.command(context, false);
            check(ShizukuAutomationAuth.ready(context) && start != null && ShizukuIntents.START.equals(start.getAction())
                            && ShizukuIntents.PACKAGE.equals(start.getPackage()) && KEY.equals(start.getStringExtra("auth"))
                            && stop != null && ShizukuIntents.STOP.equals(stop.getAction())
                            && ShizukuIntents.PACKAGE.equals(stop.getPackage()),
                    "Start and Stop go to the Shizuku package with the saved key");
            check(ShizukuAutomationAuth.compatibleInstall(context) == 0L && !ShizukuAutomationAuth.select(context, true)
                    && AppPreferences.getShizukuKeylessInstall(context) == 0L, "No Auth Key stays for Shizuku-Next");
            check(ShizukuBuildCatalog.note(trusted.build, trusted).contains("Toolkit can start and stop it."),
                    "Its note in the build list says so");
            intentsPage(true);

            check(AppPreferences.setShizukuAutomationAuthKey(context, ""), "Clear the synthetic key");
            check(!ShizukuAutomationAuth.ready(context) && ShizukuAutomationAuth.command(context, true) == null,
                    "Without a key a trusted custom build is sent nothing");
        } finally {
            CustomShizukuSource.save(context, sourceBefore);
            AppPreferences.setShizukuAutomationAuthKey(context, keyBefore);
            AppPreferences.setShizukuKeylessInstall(context, keylessBefore);
        }
    }

    // ---- helpers --------------------------------------------------------------------------------------------------------------
    private static boolean hasText(View root, String text) {
        if (root instanceof TextView view && text.equals(plain(view.getText()))) return true;
        if (root instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasText(group.getChildAt(i), text)) return true;
        return false;
    }

    private static boolean hasTextContaining(View root, String text) {
        if (root instanceof TextView view && plain(view.getText()).contains(text)) return true;
        if (root instanceof ViewGroup group)
            for (int i = 0; i < group.getChildCount(); i++) if (hasTextContaining(group.getChildAt(i), text)) return true;
        return false;
    }

    private static android.graphics.Rect rect(ViewGroup root, View child) {
        android.graphics.Rect bounds = new android.graphics.Rect();
        child.getDrawingRect(bounds);
        root.offsetDescendantRectToMyCoords(child, bounds);
        return bounds;
    }

    private void fit(View root) {
        if (root.getVisibility() != View.VISIBLE) return;
        if (root instanceof TextView text && !(text instanceof EditText) && text.getLayout() != null) {
            int room = text.getHeight() - text.getCompoundPaddingTop() - text.getCompoundPaddingBottom() + 2;
            if (text.getLayout().getHeight() > room)
                throw new AssertionError("Text clipped: " + text.getText() + " needed " + text.getLayout().getHeight()
                        + " room " + room + " width " + text.getWidth());
            for (int i = 0; i < text.getLineCount(); i++)
                if (text.getLayout().getEllipsisCount(i) != 0) throw new AssertionError("Text cut short: " + text.getText());
        }
        if (root instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) fit(group.getChildAt(i));
    }

    private static void layout(View root, int width, int maxHeight) {
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST));
        root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
    }

    /** Saves the view on the page's near-black as "name-<window width>.png" for review. */
    private void save(View view, String name) throws Exception {
        int window = context.getResources().getDisplayMetrics().widthPixels;
        int pad = dp(16);
        Bitmap picture = Bitmap.createBitmap(view.getWidth() + 2 * pad, view.getHeight() + 2 * pad, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(picture);
            canvas.drawColor(PodUi.BG);
            canvas.translate(pad, pad);
            view.draw(canvas);
            try (FileOutputStream out = new FileOutputStream(new File(context.getExternalFilesDir(null), name + "-" + window + ".png"))) {
                if (!picture.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new AssertionError("Could not save " + name);
            }
        } finally {
            picture.recycle();
        }
    }

    private int dp(float value) { return PodUi.dp(context, value); }
}
