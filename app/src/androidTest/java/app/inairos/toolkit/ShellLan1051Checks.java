package app.inairos.toolkit;

import android.app.Instrumentation;
import android.content.Context;
import android.net.Network;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

/** Owned emulator only. Read the shell UID's route with a package context, without opening a socket. */
public final class ShellLan1051Checks {
    public static void main(String[] args)throws Exception{
        if(!Build.MODEL.startsWith("sdk_gphone") || android.os.Process.myUid()!=2000 || args.length!=1)
            throw new IllegalStateException("Isolated shell test required");
        long handle=Long.parseLong(args[0]);
        if(handle<=0)throw new IllegalArgumentException();
        if(android.os.Looper.myLooper()==null)android.os.Looper.prepareMainLooper();
        Class<?> thread=Class.forName("android.app.ActivityThread");
        Object system=thread.getDeclaredMethod("systemMain").invoke(null);
        Context context=((Context)thread.getMethod("getSystemContext").invoke(system))
                .createPackageContext("app.inairos.toolkit",Context.CONTEXT_RESTRICTED);
        boolean legacy=false;
        try{
            Network net;
            try{
                Method check=WebOsDiscovery.class.getDeclaredMethod("helperLan",Context.class,long.class);
                net=(Network)check.invoke(null,context,handle);
            }catch(NoSuchMethodException previous){
                legacy=true;net=WebOsDiscovery.lan(context);
            }
            if(net.getNetworkHandle()!=handle)throw new AssertionError("Different LAN");
            if(legacy){System.out.println("ROUTE_LEGACY_ACCEPTED");return;}
            try{WebOsDiscovery.helperLan(context,handle^1);throw new AssertionError("Stale route accepted");}
            catch(WebOsDiscovery.SearchFailure expected){
                if(expected.stage!=WebOsDiscovery.Stage.CHANGED)throw new AssertionError("Unexpected stale result");
            }
            System.out.println("ROUTE_PASS");
        }catch(Exception error){
            Throwable why=error instanceof InvocationTargetException?error.getCause():error;
            System.out.println((legacy?"ROUTE_LEGACY_DENIED ":"ROUTE_DENIED ")+why.getClass().getSimpleName());
        }finally{System.out.flush();System.exit(0);}
    }

    static void run(Instrumentation test)throws Exception{
        if(!Build.MODEL.startsWith("sdk_gphone"))throw new AssertionError("Isolated emulator required");
        Context app=test.getTargetContext();
        long handle=WebOsDiscovery.pausedLanHandle(app);
        if(handle==0)handle=WebOsDiscovery.lan(app).getNetworkHandle();
        String application=test.getTargetContext().getApplicationInfo().sourceDir;
        String fixture=test.getContext().getApplicationInfo().sourceDir;
        if(!application.matches("/data/app/[a-zA-Z0-9_~=/+.\\-]+/base\\.apk")
                || !fixture.matches("/data/app/[a-zA-Z0-9_~=/+.\\-]+/base\\.apk"))throw new AssertionError("Unexpected emulator APK path");
        String cmd="/system/bin/env CLASSPATH="+application+":"+fixture+" /system/bin/app_process /system/bin "+ShellLan1051Checks.class.getName()+" "+handle;
        try(ParcelFileDescriptor file=test.getUiAutomation().executeShellCommand(cmd);
            BufferedReader lines=new BufferedReader(new InputStreamReader(
                    new ParcelFileDescriptor.AutoCloseInputStream(file),StandardCharsets.UTF_8))){
            for(String line;(line=lines.readLine())!=null;){
                if(line.equals("ROUTE_PASS"))return;
                if(line.startsWith("ROUTE_LEGACY_DENIED "))throw new AssertionError("Legacy helper route denied: "+line.substring(20));
                if(line.equals("ROUTE_LEGACY_ACCEPTED"))throw new AssertionError("Legacy path lacks a matched route recheck");
                if(line.startsWith("ROUTE_DENIED "))throw new AssertionError(line);
            }
        }
        throw new AssertionError("Shell route probe did not return a verdict");
    }
    private ShellLan1051Checks(){}
}
