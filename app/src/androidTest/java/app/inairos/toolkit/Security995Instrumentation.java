package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class Security995Instrumentation {
    private final Instrumentation runner;
    Security995Instrumentation(Instrumentation runner){this.runner=runner;}
    void run(boolean previousSavedControl){
        Bundle result=new Bundle();
        try{
            String qemu=(String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu) && android.os.Build.VERSION.SDK_INT==35,"Requires the owned API 35 emulator");
            if (previousSavedControl) {
                new SavedApk995Checks(runner).run(true);
                throw new AssertionError("Unexpected saved APK control on the previous build");
            }
            java.util.concurrent.atomic.AtomicReference<Throwable> problem=new java.util.concurrent.atomic.AtomicReference<>();
            runner.runOnMainSync(()->{try{receiver();}catch(Throwable error){problem.set(error);}});
            if(problem.get()!=null)throw new AssertionError(problem.get().getMessage(),problem.get());
            installer();
            new SavedApk995Checks(runner).run(false);
            result.putString("result","PASS: TV consent and revocation, sealed APK verification and cross-signer recovery, saved APK link and colors, cancel and selected-only deletion");
            runner.finish(-1,result);
        }catch(Throwable failure){result.putString("result","FAIL: "+android.util.Log.getStackTraceString(failure));runner.finish(0,result);}
    }
    void screenConsentOnly() {
        Bundle result = new Bundle();
        try {
            String qemu = (String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,"ro.kernel.qemu");
            check("1".equals(qemu) && android.os.Build.VERSION.SDK_INT == 35, "Requires the owned emulator");
            java.util.concurrent.atomic.AtomicReference<Throwable> error = new java.util.concurrent.atomic.AtomicReference<>();
            runner.runOnMainSync(() -> { try { receiver(); } catch (Throwable e) { error.set(e); } });
            if (error.get() != null) throw error.get();
            result.putString("result","PASS: Samsung screen binding, stable reconnect, changed ID, stale Allow, repeated changes, refusal and revocation");
            runner.finish(-1,result);
        } catch (Throwable error) {
            result.putString("result","FAIL: " + android.util.Log.getStackTraceString(error));runner.finish(0,result);
        }
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static Field field(Class<?> owner,String name)throws Exception{Field f=owner.getDeclaredField(name);f.setAccessible(true);return f;}
    @SuppressWarnings("unchecked")
    private void receiver()throws Exception{
        Context c=runner.getTargetContext(); Class<?> yt=YouTubeTvMedia.class, svc=RemoteCastNotificationService.class;
        YouTubeTvWire.Device a=new YouTubeTvWire.Device("TV A","192.168.1.100","M","uuid:a","http://192.168.1.100/a","http://192.168.1.100/apps/");
        YouTubeTvWire.Device b=new YouTubeTvWire.Device("TV B","192.168.1.101","M","uuid:b","http://192.168.1.101/a","http://192.168.1.101/apps/");
        ThreadPoolExecutor workers=(ThreadPoolExecutor)field(yt,"CONNECTION").get(null);
        CountDownLatch parked=new CountDownLatch(2), release=new CountDownLatch(1);
        Runnable hold=()->{parked.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}};
        workers.execute(hold);workers.execute(hold);
        check(parked.await(5,TimeUnit.SECONDS),"Parked wire workers");
        try{
            Map<String,YouTubeTvWire.Device> devices=(Map<String,YouTubeTvWire.Device>)field(yt,"DEVICES").get(null);
            Set<String> fresh=(Set<String>)field(yt,"FRESH").get(null);
            devices.put(a.key,a);devices.put(b.key,b);fresh.add(a.key);fresh.add(b.key);
            field(svc,"mediaVisible").setBoolean(null,true);field(svc,"remoteEnabled").setBoolean(null,true);
            field(svc,"appContext").set(null,c);field(svc,"choiceLoaded").setBoolean(null,true);
            AppPreferences.setRemoteCastControlsEnabled(c,true);
            String original=RemoteCastNotificationService.selectedSourceKey();
            pick(a);
            check(RemoteCastNotificationService.pickerOpen && original.equals(RemoteCastNotificationService.selectedSourceKey()),
                    "First TV selection must pause for consent");
            check(RemoteCastNotificationService.consentRequest()==a,"Request labels the selected TV");
            int old=RemoteCastNotificationService.displayedConsent();
            RemoteCastNotificationService.pickerAction(MediaSourcePicker.DECLINE);
            check(!YouTubeTvMedia.allowed(a) && original.equals(RemoteCastNotificationService.selectedSourceKey()),"Decline preserves local route");
            field(yt,"active").setBoolean(null,true);
            field(yt,"autoEnabled").setBoolean(null,true);field(yt,"autoSearching").setBoolean(null,true);
            java.lang.reflect.Method probe=yt.getDeclaredMethod("startObserver");probe.setAccessible(true);probe.invoke(null);
            check(workers.getQueue().isEmpty() && field(yt,"observer").get(null)==null,"No cloud work from Auto");
            pick(b);RemoteCastNotificationService.pickerAction(old);
            check(!YouTubeTvMedia.allowed(b) && RemoteCastNotificationService.consentRequest()==b,"Stale Allow is ignored");
            fresh.remove(b.key);RemoteCastNotificationService.pickerAction(RemoteCastNotificationService.displayedConsent());
            check(!YouTubeTvMedia.allowed(b),"A stale discovery cannot authorize");
            pick(a);RemoteCastNotificationService.pickerAction(RemoteCastNotificationService.displayedConsent());
            check(YouTubeTvMedia.allowed(a) && !YouTubeTvMedia.allowed(b) && a.key.equals(RemoteCastNotificationService.selectedSourceKey()),"Only the accepted TV connects");
            check(MediaSourcePicker.consentAction(280,290,0,0)<0 && MediaSourcePicker.consentAction(280,336,0,0)==MediaSourcePicker.ALLOW,"Allow has a separate hit region");
            Object initial = field(yt,"running").get(null);
            workers.getQueue().clear(); // Fixture owns both parked workers; keep the next manual selection offline.
            check(initial != null, "Manual source has a worker");
            java.lang.reflect.Method guard;
            try { guard = initial.getClass().getDeclaredMethod("permitsScreen",String.class); }
            catch (NoSuchMethodException missing) { throw new AssertionError("No pre-cloud screen consent check on reconnect"); }
            guard.setAccessible(true);
            check((boolean)guard.invoke(initial,"fixture-a") && (boolean)guard.invoke(initial,"fixture-a"),
                    "Approved screen and repeat lookup pass");
            check(!(boolean)guard.invoke(initial,"fixture-b") && !YouTubeTvMedia.allowed(a), "New screen stops before disclosure");
            RemoteCastNotificationService.requestChangedScreenConsent(a);
            int changedToken = RemoteCastNotificationService.displayedConsent();
            check(changedToken != 0 && RemoteCastNotificationService.consentRequest()==a, "Selected TV requests fresh consent");
            RemoteCastNotificationService.pickerAction(old);
            check(!YouTubeTvMedia.allowed(a), "Old Allow cannot confirm the new screen");
            RemoteCastNotificationService.pickerAction(MediaSourcePicker.DECLINE);
            check(!YouTubeTvMedia.allowed(a) && !(boolean)guard.invoke(initial,"fixture-b"), "Decline keeps changed screen blocked");
            pick(a);
            RemoteCastNotificationService.pickerAction(RemoteCastNotificationService.displayedConsent());
            Object renewed = field(yt,"running").get(null);
            workers.getQueue().clear(); // Fixture owns both parked workers; keep the next manual selection offline.
            check(renewed != initial && !(boolean)guard.invoke(initial,"fixture-b"), "Renewal cannot revive stale work");
            check((boolean)guard.invoke(renewed,"fixture-b"), "Explicit fresh consent permits the shown screen");
            check(!(boolean)guard.invoke(renewed,"fixture-c"), "A second change requires a second decision");
            pick(a);
            RemoteCastNotificationService.pickerAction(RemoteCastNotificationService.displayedConsent());
            Object third = field(yt,"running").get(null);
            workers.getQueue().clear();
            check(!(boolean)guard.invoke(third,"fixture-d"), "Change between approval and lookup stays blocked");
            // An Auto probe must not interrupt the currently selected source or reconnect a changed screen.
            field(svc,"autoMode").setBoolean(null,true);
            RemoteCastNotificationService.requestChangedScreenConsent(a);
            check(RemoteCastNotificationService.consentRequest()==null && !YouTubeTvMedia.allowed(a),"Auto leaves the changed TV paused");
            var entries = SettingsSearch.search("samsung youtube");
            check(entries.stream().anyMatch(e -> e.title().equals("Network media controls"))
                    && AllSettingsCatalog.rows().stream().anyMatch(r -> r.name().equals("Network media controls") && r.foundIn(entries)),
                    "Both settings searches surface the existing Network media control");
            check(YouTubeTvMedia.presence(a.key) == MediaAutoPolicy.Presence.ABSENT, "Unapproved selected TV releases Auto handover");
            pick(a);
            RemoteCastNotificationService.pickerAction(RemoteCastNotificationService.displayedConsent());
            workers.getQueue().clear();
            YouTubeTvMedia.select("");
            field(yt,"autoEnabled").setBoolean(null,true);
            field(yt,"autoSearching").setBoolean(null,true);
            probe.invoke(null);
            Object observer = field(yt,"observer").get(null);
            check(observer != null && (boolean)guard.invoke(observer,"fixture-d"), "Auto can observe a previously approved screen");
            check(!(boolean)guard.invoke(observer,"fixture-e") && RemoteCastNotificationService.consentRequest()==null
                    && !YouTubeTvMedia.allowed(a), "Auto blocks a changed screen and leaves the picker closed");
            workers.getQueue().clear();
            String localXml = "<service><name>YouTube</name><state>running</state><additionalData>"
                    + "<screenId>syntheticScreen42</screenId></additionalData></service>";
            var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            var document = factory.newDocumentBuilder()
                    .parse(new org.xml.sax.InputSource(new java.io.StringReader(localXml))).getDocumentElement();
            boolean refused = false;
            try { YouTubeTvWire.approvedScreen(document, id -> false); } catch (java.io.IOException expected) { refused = true; }
            check(refused && "syntheticScreen42".equals(YouTubeTvWire.approvedScreen(document,"syntheticScreen42"::equals)),
                    "Transport only returns a locally read screen ID for an approved request");
            AppPreferences.setRemoteCastControlsEnabled(c,false);NetworkCastMedia.visible(c,false);
            check(!YouTubeTvMedia.allowed(a),"Network media off revokes consent");
        }finally{
            field(yt,"active").setBoolean(null,false);
            workers.getQueue().clear();release.countDown();
        }
    }
    @SuppressWarnings("unchecked")
    private static void pick(YouTubeTvWire.Device d)throws Exception{
        Class<?> s=RemoteCastNotificationService.class;
        field(s,"pickerOpen").setBoolean(null,true);field(s,"pickerOffset").setInt(null,0);
        field(s,"pickerKeys").set(null,new ArrayList<>(List.of(d.key)));
        ((Map<String,String>)field(s,"pickerYouTubeIdentities").get(null)).put(d.key,d.endpointIdentity);
        RemoteCastNotificationService.pickerAction(84);
    }
    private void installer()throws Exception{
        Context c=runner.getTargetContext();
        File known=File.createTempFile("manager-signature",".apk",c.getCacheDir());
        try(java.io.InputStream fixture=new ParcelFileDescriptor.AutoCloseInputStream(runner.getUiAutomation()
                .executeShellCommand("cat /data/local/tmp/toolkit-shizuku-next-fixture.apk"))){
            java.nio.file.Files.copy(fixture,known.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            try(ParcelFileDescriptor input=ParcelFileDescriptor.open(known,ParcelFileDescriptor.MODE_READ_ONLY);
                    ParcelFileDescriptor sealed=ShizukuPackageInstall.sealedCopy(input,known.length())){
                ShizukuPackageInstall.VerifiedApk manager=ShizukuPackageInstall.verify(sealed);
                check(manager!=null && ShizukuBuildCatalog.PACKAGE.equals(manager.packageName())
                        && manager.build()==ShizukuBuildCatalog.NEXT && manager.version()>0,"Matches the signed manager fixture");
            }
        }finally{java.nio.file.Files.deleteIfExists(known.toPath());}
        File apk=new File(c.getApplicationInfo().sourceDir);
        try(ParcelFileDescriptor input=ParcelFileDescriptor.open(apk,ParcelFileDescriptor.MODE_READ_ONLY);
                ParcelFileDescriptor sealed=ShizukuPackageInstall.sealedCopy(input,apk.length())){
            check(sealed!=null,"Sealed descriptor exists");
            ShizukuPackageInstall.VerifiedApk parsed=ShizukuPackageInstall.verify(sealed);
            PackageInfo archive=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
            check(parsed!=null && c.getPackageName().equals(parsed.packageName()) && parsed.version()==archive.getLongVersionCode(),
                    "Signature and manifest verified from the sealed descriptor");
            boolean refused=false;
            try{Os.write(sealed.getFileDescriptor(),new byte[]{1},0,1);}catch(android.system.ErrnoException expected){refused=expected.errno==android.system.OsConstants.EPERM;}
            check(refused,"Sealed APK rejects writes");
            String hash=ShizukuPackageInstall.digest(sealed);
            try(ParcelFileDescriptor again=ParcelFileDescriptor.open(apk,ParcelFileDescriptor.MODE_READ_ONLY)){
                check("wrong-package".equals(ShizukuPackageInstall.install(c,again,apk.length(),hash,false,false)),"Verified bytes still require the pinned package");
            }
            try(ParcelFileDescriptor again=ParcelFileDescriptor.open(apk,ParcelFileDescriptor.MODE_READ_ONLY)){
                check("digest-mismatch".equals(ShizukuPackageInstall.install(c,again,apk.length(),"0".repeat(64),false,false)),"Digest mismatch rejected before package mutation");
            }
            ParcelFileDescriptor source=sealed;
            for(String failure:List.of("install-write","uninstall","install-commit","deadline","none")){
                PackageInfo[] installed={archive};List<String> calls=new ArrayList<>();
                String result=ShizukuPackageInstall.replace(source,apk.length(),archive,()->installed[0],(in,seconds,args)->{
                    String verb=args[0];calls.add(verb);
                    if(verb.equals("install-create"))return "Success: created install session [12]";
                    if(verb.equals("install-write"))check(source.equals(in),"Only sealed input reaches package staging");
                    if(verb.equals(failure))throw new java.io.IOException();
                    if(verb.equals("uninstall"))installed[0]=null;
                    return "Success";
                },()->failure.equals("deadline")?1000L:120000L);
                if(failure.equals("install-write") || failure.equals("deadline"))check(!calls.contains("uninstall") && installed[0]==archive,"Failed or late staging preserves old manager");
                if(failure.equals("install-commit"))check(result.equals("removed-not-installed"),"Failed replacement reported for recovery");
                if(failure.equals("none"))check(result.equals("installed") && calls.equals(List.of("install-create","install-write","uninstall","install-commit")),"Replacement ordering");
                else check(calls.contains("install-abandon") && !result.equals("installed"),"Only interrupted session is abandoned");
            }
        }
    }
}
