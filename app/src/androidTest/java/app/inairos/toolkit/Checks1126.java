package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

final class Checks1126 {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    static String run(Instrumentation test) throws Exception {
        try {
            Class.forName("app.inairos.toolkit.AcCodes$Family");
            throw new AssertionError("AC generator still present");
        } catch (ClassNotFoundException expected) { /* removed */ }
        verify(test);
        return "Manual AC, local TV matching, test and undo, voice, QR, recovery and IR receipts";
    }

    private static void verify(Instrumentation test) throws Exception {
        Context app = test.getTargetContext();
        String reason = "SecurityException: Package app.inairos.toolkit is currently frozen!";
        check(AppServiceRecoveryGate.retryFrozen(1, reason) && !AppServiceRecoveryGate.retryFrozen(2, reason)
                && !AppServiceRecoveryGate.retryFrozen(1, "permission denied")
                && !AppServiceRecoveryGate.retryFrozen(1, "timeout"), "Retry only a definite rejection");
        String key = IrSteps.disconnect();
        check(key.equals(IrSteps.requestKey(key)) && key.equals(IrSteps.requestKey(key+"|10"))
                && IrSteps.requestKey(key+"|0")==null && IrSteps.requestKey(key+"|1|2")==null, "Receipt binding");
        byte[] ack = {-1,-1,-1,-1};
        check(IrBlaster.acknowledged(ack,4) && !IrBlaster.acknowledged(ack,3)
                && !IrBlaster.acknowledged(null,4) && !IrBlaster.acknowledged(new byte[4],4), "USB response");
        check(VoiceCommandSession.confirmation(List.of("yes"), List.of(),false)!=1
                && VoiceCommandSession.confirmation(List.of("yes"),List.of("no"),true)==0
                && VoiceCommandSession.confirmation(List.of("yes"),List.of(),true)==1
                && VoiceCommandSession.confirmation(List.of("cancel"),List.of(),false)==0, "Final confirmation");
        HeardWords words = new HeardWords();
        words.nextPart(); words.update("yes");
        check(!words.finalSegment(), "Still provisional");
        words.segment(List.of("yes"));
        check(words.finalSegment(), "Finished segment");
        words.nextPart(); check(!words.finalSegment(), "New speech invalidates confirmation");
        check(QrCard.payload(AppPreferences.QrType.WIFI,"alpha ","","WPA").isEmpty(), "Empty password");
        check(QrCard.payload(AppPreferences.QrType.WIFI," alpha "," fake ","WPA").contains("S: alpha ;P: fake ;"), "Preserve spaces");
        int qr = AppPreferences.WidgetPage.QR.id;
        Bitmap page = Bitmap.createBitmap(416,416,Bitmap.Config.ARGB_8888);
        check(!WidgetScreenshotFrame.captureAllowed(null,page,qr)
                && WidgetScreenshotFrame.captureAllowed(null,page,WidgetPages.TV_REMOTE), "Unknown QR protected");
        page.setPixel(0,0,WidgetScreenshotFrame.QR_CAPTURE_ALLOWED);
        check(WidgetScreenshotFrame.captureAllowed(null,page,qr), "Safe QR frame");
        page.recycle();
        AtomicReference<Bitmap> safe = new AtomicReference<>();
        test.runOnMainSync(()->safe.set(PodWidgetDeckActivity.renderPageBitmap(app, new String[0],"",
                PodWidgetDeckActivity.DeckState.empty(), qr)));
        check(WidgetScreenshotFrame.captureAllowed(null,safe.get(),qr), "Normal QR page still shareable");
        safe.get().recycle();
        var snapshot = AppPreferences.class.getDeclaredMethod("qrSnapshot",Context.class);
        var restore = AppPreferences.class.getDeclaredMethod("restoreQrSnapshot",Context.class,Map.class);
        snapshot.setAccessible(true);
        restore.setAccessible(true);
        Object previousQr = snapshot.invoke(null,app);
        try {
            check(AppPreferences.setQrCard(app,AppPreferences.QrType.WIFI,"QA","Example","test-only","WPA"), "Synthetic card");
            test.runOnMainSync(()->safe.set(PodWidgetDeckActivity.renderPageBitmap(app, new String[0],"",
                    PodWidgetDeckActivity.DeckState.empty(), qr)));
            check(!WidgetScreenshotFrame.captureAllowed(null,safe.get(),qr), "Protected QR must stay private");
            safe.get().recycle();
        } finally {
            restore.invoke(null,app,previousQr);
            PodWidgetDeckActivity.PodDeckView.clearQrCache();
        }

        var signal = new IrTvMatches.Signal(true, 0x4343, 71);
        var second = new IrTvMatches.Signal(false, 0x36c9, 12);
        check(signal.equals(IrTvMatches.decode(signal.pulses())) && second.equals(IrTvMatches.decode(second.pulses())), "Decoders");
        int[] bad = signal.pulses();
        bad[51] = bad[51]==560 ? 1690 : 560;
        int[] mixed = Arrays.copyOf(signal.pulses(),136);
        System.arraycopy(second.pulses(),0,mixed,68,68);
        check(IrTvMatches.decode(bad)==null && IrTvMatches.decode(new int[26])==null && IrTvMatches.decode(mixed)==null, "Malformed or mixed");
        var profile = new IrTvMatches.Profile(LegacyIrProfiles.SOURCES.get(0),Map.of("power",signal,"up",second,"down",signal));
        check(profile.score(Map.of("power",signal))==1 && profile.score(Map.of("power",signal,"up",signal))==0, "Conflict");
        for (String family:List.of("midea","coolix")) {
            var old = new IrRemotes.Remote("ir:1","AC",IrRemotes.Kind.AC);
            old.codes.put("power",IrCodec.store(signal.pulses()));
            var data = IrRemotes.toJson(List.of(old));
            data.getJSONObject(0).put("family",family);
            var read = IrRemotes.parse(data.toString()).get(0);
            check(read.codes.equals(old.codes) && !IrRemotes.toJson(List.of(read)).getJSONObject(0).has("family"),"Keep recordings only");
        }
        var store = app.getSharedPreferences(IrRemotes.STORE, Context.MODE_PRIVATE);
        String before = store.getString(IrRemotes.KEY,null);
        boolean wasEnabled = AppPreferences.areRemoteCastControlsEnabled(app);
        var c = new AtomicReference<LgRemoteController>();
        try {
            store.edit().remove(IrRemotes.KEY).commit();
            var added = IrRemotes.add(app,"QA TV",IrRemotes.Kind.TV);
            String id=added.id;
            check(IrRemotes.setCode(app,id,"power",signal.pulses()), "Learn Power");
            var r=IrRemotes.find(app,id);
            check(r.hasRecording() && profile.score(r.signals())==1 && r.missing(profile).size()==2,"Missing only");
            File folder = new File(app.getExternalFilesDir(null),"audit/checks1126");
            check(folder.isDirectory() || folder.mkdirs(),"Output");
            AppPreferences.setRemoteCastControlsEnabled(app,true);
            Checks1118.open(test,app,c);
            Checks1118.openRow(test,c.get(),"QA TV");
            LgRemoteController controller=c.get();
            test.runOnMainSync(()->controller.irMatchStart(r));
            Checks1118.shot(test,app,folder,controller.frame(),"consent");
            test.runOnMainSync(()->controller.irMatchList(r,List.of(profile),false));
            Checks1118.shot(test,app,folder,controller.frame(),"matches");
            var unmatched = new IrTvMatches.Profile(profile.source(),Map.of("power",second,"up",second));
            test.runOnMainSync(()->controller.irMatchList(r,List.of(unmatched),false));
            check(controller.frame().title().equals("No match found"), "Never claim a match from a conflict");
            Checks1118.shot(test,app,folder,controller.frame(),"no-match");
            var options=new java.util.ArrayList<IrTvMatches.Profile>();
            for(var source:LegacyIrProfiles.SOURCES)options.add(new IrTvMatches.Profile(source,profile.buttons()));
            test.runOnMainSync(()->controller.irMatchList(r,options,true));
            Checks1118.shot(test,app,folder,controller.frame(),"browse");
            test.runOnMainSync(()->controller.irConfirmMatch(r,profile,()->{}));
            Checks1118.shot(test,app,folder,controller.frame(),"confirm");
            check(IrRemotes.find(app,id).matched.isEmpty(),"No automatic import");
            check(IrRemotes.editMatched(app,r,profile) && !IrRemotes.editMatched(app,r,null),"Stale menu rejected");
            var linked = IrRemotes.find(app,id);
            String json = store.getString(IrRemotes.KEY,"");
            check(IrRemotes.validEncoded(json) && linked.matched.size()==2 && !linked.matched.contains("power")
                    && linked.codes.get("power").equals(r.codes.get("power")) && linked.signals().size()==1
                    && IrRemotes.sameRecording(linked,IrRemotes.parse(json).get(0)),"Backup and provenance");
            check(IrRemotes.setCode(app,id,"up",signal.pulses()),"Record replacement");
            check(!IrRemotes.editMatched(app,linked,null) && IrRemotes.editMatched(app,IrRemotes.find(app,id),null),"Undo");
            var saved=IrRemotes.find(app,id);
            check(saved.has("power") && saved.has("up") && !saved.has("down") && saved.matched.isEmpty(),"Keep new recordings");
        } finally {
            if(c.get()!=null)test.runOnMainSync(()->c.get().visible(false));
            AppPreferences.setRemoteCastControlsEnabled(app,wasEnabled);
            store.edit().putString(IrRemotes.KEY,before).commit();
        }
    }
}
