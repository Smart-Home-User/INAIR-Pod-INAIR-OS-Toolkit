package app.inairos.toolkit;

/** Only the verified INAIR Pod platform may opt into its named, temporary DP wake-lock exemption. */
final class PodDebuggingAwakeFlags {
    static final int SCREEN_BRIGHT=10,ON_AFTER_RELEASE=0x20000000,DP_WHITELIST=0x10000;
    static int select(String manufacturer,String model,int platformFlag){
        int flags=SCREEN_BRIGHT|ON_AFTER_RELEASE;
        return "INAIR".equalsIgnoreCase(manufacturer)&&"Pod".equalsIgnoreCase(model)&&platformFlag==DP_WHITELIST
                ?flags|DP_WHITELIST:flags;
    }
    private PodDebuggingAwakeFlags(){}
}
