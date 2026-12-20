package app.inairos.toolkit;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/** DUMP-protected, invisible entry for shell/Root. The actual editor remains non-exported. */
public final class WidgetSetupEntryActivity extends Activity {
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        try{
            long request=getIntent().getLongExtra(WidgetSetupPolicy.EXTRA,0);
            if(request<=0||WidgetSetupHandoff.token(this)!=request||!WidgetSetupHandoff.attempted(this)||WidgetSetupHandoff.confirmWait(this)<=0
                    ||!AppPreferences.isControllerRequested(this)||!AppPreferences.isWidgetDeckEnabled(this)
                    ||!ExternalDisplayMonitor.isExternalOrMiracastActive(this)){
                Log.i("INAIRWidgetSetup","Setup entry rejected stale or cancelled request");return;
            }
            // The request's target: Android Widget setup or the wallpaper photo picker.
            startActivity(new Intent(this,WidgetSetupHandoff.editor(this)).putExtra(WidgetSetupPolicy.EXTRA,request));
        }catch(RuntimeException blocked){Log.w("INAIRWidgetSetup","Setup entry could not dispatch editor; manual fallback remains");}
        finally{finish();}
    }
}
