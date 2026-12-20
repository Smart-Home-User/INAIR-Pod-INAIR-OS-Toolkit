package app.inairos.toolkit;

/** History is diagnostic evidence, never a current compatibility or rendering verdict. */
final class AndroidWidgetStatus {
    static final String HISTORY="INAIR blocked an earlier background update";
    static String footer(boolean bound,boolean received){
        return footer(bound,received,null);
    }
    /** stuckApp: the provider app's name when the widget is stuck loading. */
    static String footer(boolean bound,boolean received,String stuckApp){
        if(bound&&!received&&stuckApp!=null&&!stuckApp.isBlank())
            return "Open "+shortName(stuckApp)+" to load · Tap to fix";
        return !bound?PodEmptyFace.NOTE:received?"Tap to edit on external display":"Setup may be needed · Tap to edit";
    }
    /** Keeps the Pod's one-line note inside the round screen. */
    static String shortName(String app){
        String name=app.trim();
        return name.length()<=16?name:name.substring(0,15).trim()+"…";
    }
}
