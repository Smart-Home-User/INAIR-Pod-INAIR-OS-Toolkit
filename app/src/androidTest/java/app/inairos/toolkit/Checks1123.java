package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** No physical devices or privileged calls. Fake helpers exercise the same background handshake. */
final class Checks1123 {
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    static String run(Instrumentation test) throws Exception {
        try {
            ShizukuRootStart.class.getDeclaredMethod("policyError", boolean.class, List.class, long.class);
        } catch (NoSuchMethodException old) {
            throw new AssertionError("No verified Magisk allow check");
        }
        long now = 1800000000L;
        for (String invalid : List.of("", "policy=0|until=0", "policy=1|until=0", "policy=1|until=1900000000",
                "policy=2", "until=0", "policy=2|until=1800000000", "policy=2|until=1700000000",
                "policy=2|until=-1", "policy=2|until=bad", "policy=2|until=0|policy=1",
                "policy=2|until=9999999999999999999", "xpolicy=2|until=0")) {
            check(ShizukuRootStart.policyError(true,List.of(invalid),now)!=null,"Rejected invalid approval");
        }
        String allow = "policy=2|until=0";
        check(ShizukuRootStart.policyError(false,List.of(allow),now)!=null,"Command failed");
        check(ShizukuRootStart.policyError(true,List.of(),now)!=null,"No row");
        check(ShizukuRootStart.policyError(true,List.of(allow,allow),now)!=null,"Multiple rows");
        check(ShizukuRootStart.policyError(true,List.of(allow),now)==null,"Permanent allow");
        check(ShizukuRootStart.policyError(true,List.of("until=1900000000 | policy=2"),now)==null,"Timed allow");
        for (int scenario=0;scenario<=4;scenario++) handshake(test, scenario);
        irWaits(test);
        hubLoss();
        check(WidgetDisconnectPolicy.relayDeadline(-1,5000,false)==0,"No startup edge");
        check(WidgetDisconnectPolicy.relayDeadline(100,2599,false)==0,"Brief display mode change");
        check(WidgetDisconnectPolicy.relayDeadline(100,2600,false)==6600,"Fresh deadline");
        check(WidgetDisconnectPolicy.relayDeadline(100,5400,false)==6600,"Late readiness cannot extend the drop");
        check(WidgetDisconnectPolicy.relayDeadline(100,5850,false)==0,"No time left to settle");
        check(WidgetDisconnectPolicy.relayDeadline(100,3300,true)==0,"Reconnected");
        var context = test.getTargetContext();
        var prior = DisconnectAutomation.load(context);
        try {
            check(DisconnectAutomation.save(context,prior.withOn(false)), "Pause disconnect");
            check(!PrivilegeBridge.irStepEnabled(context,IrSteps.disconnect()),"Paused during the wait");
            check(DisconnectAutomation.save(context,prior.withOn(true).withShow(DisconnectAutomation.SHOW_NOTHING)),"Enable");
            check(PrivilegeBridge.irStepEnabled(context,IrSteps.disconnect()),"Widget and IR choices are independent");
            check(DisconnectAutomation.load(context).effectiveShow()==DisconnectAutomation.SHOW_NOTHING,"Nothing honored");
        } finally { DisconnectAutomation.save(context,prior); }
        return "18 policy decisions, 5 root handshakes, 6 disconnect timing checks, IR queue cancellation, hub loss, stale replies, bounded recording, pause and widget choices";
    }

    private static void hubLoss() throws Exception {
        var link = new IrHub.Link();
        var id = new java.util.UUID(1, 2);
        check(link.startLearning(), "Live link starts recording");
        var pending = link.begin(IrHub.Kind.WRITE, id);
        var started = new CountDownLatch(1);
        var waiting = new java.util.concurrent.FutureTask<byte[]>(() -> {
            started.countDown();
            return link.poll(IrHub.LEARN_MS);
        });
        Thread reader = new Thread(waiting, "TestHubRecording");
        reader.setDaemon(true);
        reader.start();
        check(started.await(2, TimeUnit.SECONDS), "Hub recording started");
        link.end();
        byte[] end = waiting.get(1, TimeUnit.SECONDS);
        check(end != null && end.length == 0 && link.ended && !link.startLearning(), "Lost link stops recording immediately");
        check(link.connected.getCount() == 0 && link.discovered.getCount() == 0 && pending.done.getCount() == 0
                && pending.status != 0 && link.begin(IrHub.Kind.READ, id) == null, "No waits or false success on link loss");
        var next = new IrHub.Link();
        var write = next.begin(IrHub.Kind.WRITE, id);
        link.complete(IrHub.Kind.WRITE, id, 0, null);
        next.complete(IrHub.Kind.READ, id, 0, new byte[]{1});
        next.complete(IrHub.Kind.WRITE, new java.util.UUID(2, 1), 0, null);
        check(write.done.getCount() == 1 && pending.status != 0, "Stale and unrelated replies ignored");
        next.complete(IrHub.Kind.WRITE, id, 0, null);
        next.complete(IrHub.Kind.WRITE, id, 5, null);
        check(write.done.getCount() == 0 && write.status == 0, "Only first matching reply counts");
        check(next.startLearning(), "Reconnected");
        link.note(new byte[]{99});
        byte[] packet = new byte[]{42};
        next.note(packet);
        packet[0] = 0;
        check(java.util.Arrays.equals(next.poll(20), new byte[]{42}), "New recording independent of old callbacks");
        next.note(new byte[IrHub.Link.MAX_CODE_BYTES]);
        check(next.poll(20).length == 0, "Oversized recording rejected");
        next.end();
    }

    private static void irWaits(Instrumentation test) throws Exception {
        var main = new Handler(Looper.getMainLooper());
        var waits = new IrSteps.Pending(main);
        var sent = new java.util.ArrayList<String>();
        var drained = new CountDownLatch(1);
        String pkg = "app.test.one", other = "app.test.two";
        int single = PerAppAutomationSettings.SINGLE;
        String one = IrSteps.close(pkg, single), two = IrSteps.close(other, single);
        String multi = IrSteps.close(pkg, PerAppAutomationSettings.MULTI), unplug = IrSteps.disconnect();
        Runnable stale = () -> sent.add("stale");
        test.runOnMainSync(() -> {
            waits.schedule(one, 0, stale);
            waits.schedule(unplug, 0, stale);
            waits.cancelCloses(); // Mode change or unreliable task list
            waits.cancel(unplug); // Output appeared, even briefly
            waits.schedule(one, 0, stale);
            waits.cancelApp(pkg);
            waits.schedule(two, 0, stale);
            waits.retain(java.util.Set.of()); // Service stopped
            waits.schedule(one, 0, stale);
            waits.retain(java.util.Set.of(multi)); // The other mode remains
            waits.schedule(two, 0, () -> sent.add("unchanged"));
            waits.schedule(one, 0, stale);
            var base = AppCloseAutomations.Closes.NONE;
            waits.cancelChanged(java.util.Map.of(pkg, base, other, base),
                    java.util.Map.of(pkg, base.withWait(single, 10), other, base));
            waits.schedule(unplug, 0, stale);
            waits.schedule(unplug, 0, () -> sent.add("latest"));
            main.post(drained::countDown);
        });
        check(drained.await(3, TimeUnit.SECONDS), "IR waits drained");
        check(sent.equals(List.of("unchanged", "latest")), "Only current IR steps run " + sent);
    }

    private static void handshake(Instrumentation test, int scenario) throws Exception {
        var gate = new RootHandshake();
        var main = new Handler(Looper.getMainLooper());
        var binder = new Binder();
        var current = new AtomicBoolean(true);
        var finished = new CountDownLatch(1);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var configured = new AtomicInteger();
        var published = new AtomicInteger();
        var result = new AtomicReference<RootHandshake.Result>();
        var badThread = new AtomicBoolean();
        var helper = (IPrivilegedService) Proxy.newProxyInstance(Checks1123.class.getClassLoader(),
                new Class<?>[]{IPrivilegedService.class}, (proxy, method, args) -> {
                    if (Looper.myLooper()==Looper.getMainLooper()) badThread.set(true);
                    return switch (method.getName()) {
                        case "getRemoteUid" -> {
                            if (scenario==4) { entered.countDown(); release.await(3,TimeUnit.SECONDS); finished.countDown(); }
                            yield scenario==1 ? 2000 : 0;
                        }
                        case "getHelperVersion" -> BuildConfig.VERSION_CODE - (scenario==2 ? 1 : 0);
                        case "configureGesturePrivilegeSource" -> { configured.incrementAndGet(); yield scenario!=3; }
                        case "setGestureEventCallback" -> { published.incrementAndGet(); yield null; }
                        default -> throw new AssertionError(method.getName());
                    };
                });
        test.runOnMainSync(() -> check(gate.start(main,binder,helper,null,current::get,value -> {
            if (Looper.myLooper()!=Looper.getMainLooper()) badThread.set(true);
            result.set(value);
            finished.countDown();
        }),"Worker available"));
        if (scenario==4) {
            check(entered.await(3,TimeUnit.SECONDS),"Slow UID");
            test.runOnMainSync(() -> current.set(false));
            check(!gate.start(main,binder,helper,null,()->true,result::set),"No second worker while blocked");
            release.countDown();
        }
        check(finished.await(4,TimeUnit.SECONDS),"Handshake returned");
        test.waitForIdleSync();
        check(!badThread.get(),"Handshake on worker and finish on main");
        check(result.get()==switch (scenario) {
            case 0 -> RootHandshake.Result.READY;
            case 2 -> RootHandshake.Result.VERSION;
            case 4 -> null;
            default -> RootHandshake.Result.FAILED;
        },"Correct handshake outcome " + scenario);
        check(configured.get()==(scenario==0||scenario==3?1:0) && published.get()==(scenario==0?1:0),
                "Expired or invalid connection cannot install a callback");
    }
}
