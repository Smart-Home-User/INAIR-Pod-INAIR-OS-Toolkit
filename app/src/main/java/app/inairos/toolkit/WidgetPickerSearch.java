package app.inairos.toolkit;

/** Search the displayed app name, never provider labels or package identifiers. */
final class WidgetPickerSearch {
    static boolean matches(String app,String query){
        String prefix=query==null?"":query.trim().toLowerCase(java.util.Locale.ROOT);
        return prefix.isEmpty()||app!=null&&app.trim().toLowerCase(java.util.Locale.ROOT).startsWith(prefix);
    }
    private WidgetPickerSearch(){}
}
