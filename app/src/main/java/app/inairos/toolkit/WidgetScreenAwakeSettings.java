package app.inairos.toolkit;

import android.content.Context;

final class WidgetScreenAwakeSettings {
    private WidgetScreenAwakeSettings(){}
    static boolean enabled(Context context){return context.getSharedPreferences("widget_display",Context.MODE_PRIVATE).getBoolean("debugging_keep_awake",true);}
    static void set(Context context,boolean enabled){context.getSharedPreferences("widget_display",Context.MODE_PRIVATE).edit().putBoolean("debugging_keep_awake",enabled).apply();}
    static boolean utilitiesEnabled(Context context){return context.getSharedPreferences("widget_display",Context.MODE_PRIVATE).getBoolean("utilities_keep_awake",true);}
    static void setUtilities(Context context,boolean enabled){context.getSharedPreferences("widget_display",Context.MODE_PRIVATE).edit().putBoolean("utilities_keep_awake",enabled).apply();}
    static boolean remoteControlsEnabled(Context context){return context.getSharedPreferences("widget_display",Context.MODE_PRIVATE).getBoolean("remote_controls_keep_awake",true);}
    static void setRemoteControls(Context context,boolean enabled){context.getSharedPreferences("widget_display",Context.MODE_PRIVATE).edit().putBoolean("remote_controls_keep_awake",enabled).apply();}
    /** USB Camera keeps the screen on only while its video is live, not on its no-camera or error pages. */
    static boolean pageEnabled(boolean debugging,boolean utilities,int page,boolean cameraLive){
        return pageEnabled(debugging,utilities,false,page,cameraLive);
    }
    static boolean pageEnabled(boolean debugging,boolean utilities,boolean remoteControls,int page,boolean cameraLive){
        return page==WidgetPages.DEBUGGING&&debugging||page==3&&utilities||page==WidgetPages.CAMERA&&cameraLive
                ||WidgetPages.isRemotePage(page)&&remoteControls;
    }
    static boolean shouldHold(boolean debugging,boolean utilities,boolean visible,int page,boolean external,boolean interactive,boolean controller,boolean destroyed){
        return shouldHold(debugging,utilities,false,visible,page,external,interactive,controller,destroyed);
    }
    static boolean shouldHold(boolean debugging,boolean utilities,boolean cameraLive,boolean visible,int page,boolean external,boolean interactive,boolean controller,boolean destroyed){
        return pageEnabled(debugging,utilities,page,cameraLive)&&visible&&!external&&interactive&&controller&&!destroyed;
    }
    static boolean shouldHold(boolean debugging,boolean utilities,boolean remoteControls,boolean cameraLive,boolean visible,int page,boolean external,boolean interactive,boolean controller,boolean destroyed){
        return pageEnabled(debugging,utilities,remoteControls,page,cameraLive)&&visible&&!external&&interactive&&controller&&!destroyed;
    }
    static boolean shouldHold(boolean enabled,boolean visible,int page,boolean external,boolean interactive,boolean controller,boolean destroyed){
        return enabled&&visible&&page==WidgetPages.DEBUGGING&&!external&&interactive&&controller&&!destroyed;
    }
}
