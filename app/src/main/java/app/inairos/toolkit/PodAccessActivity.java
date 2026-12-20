package app.inairos.toolkit;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.view.Display;
import android.util.Log;

/** Internal ordinary-app host: stays independent of the privileged drawing process. */
public final class PodAccessActivity extends MainActivity {
    static final String RECOVERY="pod_access_recovery", RETURN_PAGE="pod_access_return", TARGET="pod_access_target";
    // Only this nonexported, isolated physical-screen task uses INAIR's routing
    // mask. Never reuse these flags for MainActivity or an external app window.
    static final int PHYSICAL_FLAGS=Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            |Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY|Intent.FLAG_ACTIVITY_NO_ANIMATION;
    static void open(Context context,boolean recovery,int returnPage){
        open(context,recovery,returnPage,AppPreferences.getPrivilegeMode(context)==AppPreferences.PrivilegeMode.ROOT
                ?PodAccessState.ROOT:PodAccessState.SHIZUKU);
    }
    static void open(Context context,boolean recovery,int returnPage,int target){
        if(ExternalDisplayMonitor.isExternalOrMiracastActive(context))return;
        Intent intent=request(context,recovery,returnPage,target);
        if(intent==null)return;
        try{
            context.startActivity(intent,ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle());
            Log.i("INAIRPodAccess","Physical controls launch requested target="+(target==PodAccessState.ROOT?"Root":"Shizuku")+"; visibility not yet confirmed");
        }catch(RuntimeException blocked){Log.w("INAIRPodAccess","Ordinary Pod controls unavailable; native controls retained");}
    }
    static Intent request(Context context,boolean recovery,int returnPage,int target){
        if(target!=PodAccessState.ROOT&&target!=PodAccessState.SHIZUKU)return null;
        int page=returnPage>=0&&returnPage<WidgetPages.COUNT?returnPage:WidgetPages.CONTROLS;
        return new Intent(context,PodAccessActivity.class)
                .putExtra(RECOVERY,recovery).putExtra(RETURN_PAGE,page)
                .putExtra(TARGET,target).addFlags(PHYSICAL_FLAGS);
    }
}
