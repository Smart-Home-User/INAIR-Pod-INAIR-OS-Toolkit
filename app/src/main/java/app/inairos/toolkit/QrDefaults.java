package app.inairos.toolkit;

/** Only recognize the old untouched guide default; never rename custom QR cards. */
final class QrDefaults {
    static final String WEBSITE="https://xrealguide.wixsite.com/unofficial";
    static final String OLD_LABEL="Scan to open XREAL Guide";
    static final String LABEL="Scan to open XREAL Unofficial Guide";
    private QrDefaults(){}
    static String label(String value,boolean website,String target){
        return OLD_LABEL.equals(value)&&website&&WEBSITE.equals(target)?LABEL:value;
    }
}
