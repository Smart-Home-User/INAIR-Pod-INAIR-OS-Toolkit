package app.inairos.toolkit;

import android.app.Instrumentation;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Main-queue ordering with a fake Pod. No input, settings or hardware are touched. */
final class Checks1140 {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}

    static String widgets(Instrumentation test)throws Exception{
        class Host implements WidgetDisconnectMonitor.Host {
            boolean ready=true,allowed=true,awake=true;
            final AtomicInteger opens=new AtomicInteger();
            public boolean ready(){return ready;}
            public boolean allowed(){return allowed;}
            public boolean awakeUnlocked(){return awake;}
            public boolean restore(){opens.incrementAndGet();return true;}
        }
        Host host=new Host();
        Handler main=new Handler(Looper.getMainLooper());
        var monitor=new WidgetDisconnectMonitor(main,host);
        Runnable request=()->monitor.request(SystemClock.elapsedRealtime()+WidgetDisconnectPolicy.WINDOW_MS);
        var result=new AtomicReference<Throwable>();
        try{
            CountDownLatch turn=new CountDownLatch(1);
            test.runOnMainSync(()->{
                monitor.start();
                request.run();
                main.post(()->{
                    try{check(host.opens.get()==1 && !monitor.pending(),"Confirmed live edge waited an extra settle");}
                    catch(Throwable problem){result.set(problem);}
                    finally{turn.countDown();}
                });
            });
            check(turn.await(3,TimeUnit.SECONDS),"main turn timeout");
            if(result.get()!=null)throw new AssertionError(result.get().getMessage(),result.get());
            test.runOnMainSync(()->{request.run();monitor.connected();});
            test.waitForIdleSync();
            check(host.opens.get()==1,"reconnect wins");
            test.runOnMainSync(()->{request.run();monitor.cancel();});
            test.waitForIdleSync();
            check(host.opens.get()==1,"manual opens win");
            test.runOnMainSync(()->{host.ready=false;request.run();});
            test.waitForIdleSync();
            check(host.opens.get()==1 && monitor.pending(),"native readiness gate");
            test.runOnMainSync(()->{monitor.cancel();host.ready=true;host.awake=false;request.run();});
            test.waitForIdleSync();
            check(host.opens.get()==1,"sleep gate");
            test.runOnMainSync(()->{monitor.cancel();host.awake=true;host.allowed=false;request.run();});
            test.waitForIdleSync();
            check(host.opens.get()==1 && !monitor.pending(),"owner gate");
            test.runOnMainSync(()->{
                host.allowed=true;
                monitor.requestRecovery(SystemClock.elapsedRealtime()+WidgetDisconnectPolicy.WINDOW_MS);
            });
            test.waitForIdleSync();
            check(monitor.pending() && monitor.recovered() && host.opens.get()==1,"recovery keeps its settle");
            test.runOnMainSync(monitor::cancel);
            test.runOnMainSync(()->{host.ready=false;request.run();});
            test.waitForIdleSync();
            test.runOnMainSync(()->host.ready=true);
            for(int i=0;i<50 && host.opens.get()==1;i++)SystemClock.sleep(30);
            check(host.opens.get()==2,"bounded readiness retry");
            return "next-turn live edge, reconnect, cancellation, sleep, readiness retry, owner and recovered edge";
        }finally{test.runOnMainSync(monitor::stop);}
    }

    static String home(){
        HomeArrival state=new HomeArrival();
        state.observe(1);
        state.observe(0);
        state.focusedHome();
        check(state.ready(true,true,true),"automatic return from app still works");
        state.selectedOnHome(61);
        check(state.manual()&&!state.pending(),"manual choice supersedes a queued return");
        for(int i=0;i<45;i++){
            state.observe(0);
            check(state.keepSelection(61,false)&&!state.pending(),"repeated Home event");
        }
        check(!state.keepSelection(-1,false)&&state.manual(),"unknown focus does not reset choice");
        state.appDisplayClosed();
        check(state.keepSelection(61,false)&&!state.pending(),"unfocused app closed on Home");
        state.observe(1);
        check(!state.keepSelection(-1,true)&&!state.manual(),"app focus ends manual visit");
        state.observe(0);
        state.focusedHome();
        check(state.ready(true,true,true),"next Home arrival switches back");
        state.selectedOnHome(61);
        check(!state.keepSelection(62,false)&&!state.manual(),"new Home display");
        state.selectedOnHome(62);
        state.displayRemoved(70);
        check(state.keepSelection(62,false),"unrelated display");
        state.displayRemoved(62);
        check(!state.manual(),"launcher removed");
        state.selectedOnHome(80);
        state.leaveHome();
        check(!state.manual(),"native selection clears exception");
        state.selectedOnHome(91);
        state.reset();
        check(!state.pending()&&!state.manual(),"owner loss");
        check(HomeArrival.skipsGesture(true,1) && !HomeArrival.skipsGesture(false,1)
                && !HomeArrival.skipsGesture(true,GestureModeOrder.NATIVE),"existing rule gates");
        return "manual Home selection, pending return, repeated checks, app focus, display replacement, reset, automation gates";
    }
}
