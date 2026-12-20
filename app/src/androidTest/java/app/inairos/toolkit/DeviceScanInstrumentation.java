package app.inairos.toolkit;

/** Page lifecycle/discovery only: does not pair devices or send media/input commands. */
public final class DeviceScanInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args){super.onCreate(args);start();}
    public void onStart(){
        android.os.Bundle result=new android.os.Bundle();android.app.Activity activity=null;
        try{
            activity=startActivitySync(new android.content.Intent(getTargetContext(),TvRemoteSetupActivity.class)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            android.app.Activity page=activity;
            java.lang.reflect.Field scanning=TvRemoteSetupActivity.class.getDeclaredField("scanning");scanning.setAccessible(true);
            java.lang.reflect.Field iconField=TvRemoteSetupActivity.class.getDeclaredField("scanIcon");iconField.setAccessible(true);
            java.lang.reflect.Field statusField=TvRemoteSetupActivity.class.getDeclaredField("scanStatus");statusField.setAccessible(true);
            if(!scanning.getBoolean(page))throw new AssertionError("Opening page did not start scan");
            Thread.sleep(21500);
            final Throwable[] failure={null};
            runOnMainSync(()->{try{
                DeviceScanIcon icon=(DeviceScanIcon)iconField.get(page);
                android.widget.TextView status=(android.widget.TextView)statusField.get(page);
                if(scanning.getBoolean(page)||!icon.isEnabled()||!"Scan complete".contentEquals(status.getText()))
                    throw new AssertionError("Scan failed to finish and enable refresh: "+status.getText());
                if(icon.getBackground()!=null||!icon.isFocusable())throw new AssertionError("Refresh icon styling/accessibility");
                icon.performClick();
                if(!scanning.getBoolean(page)||icon.isEnabled())throw new AssertionError("Refresh failed to start bounded scan");
                page.finish();
            }catch(Throwable e){failure[0]=e;}});
            if(failure[0]!=null)throw failure[0];
            waitForIdleSync();
            if(scanning.getBoolean(page))throw new AssertionError("Leaving page did not stop scan");
            result.putString("result","PASS: automatic scan, completion, refresh, and exit cancellation");finish(-1,result);
        }catch(Throwable e){result.putString("result","FAIL: "+e);finish(0,result);}
        finally{if(activity!=null){android.app.Activity page=activity;runOnMainSync(page::finish);}}
    }
}
