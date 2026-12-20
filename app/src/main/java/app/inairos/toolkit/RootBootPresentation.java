package app.inairos.toolkit;

/** Shared pure eligibility/copy for app and Pod boot controls. No privileged operations. */
final class RootBootPresentation {
    static boolean installed(String status){return "installed".equals(status)||"disabled".equals(status);}
    static boolean canEnable(boolean root,boolean busy,String status){return root&&!busy&&!"checking".equals(status)&&!"unsupported".equals(status)&&!"conflict".equals(status);}
    static boolean canDisable(boolean root,boolean busy,String status,boolean automatic,boolean enabled){return !busy&&(automatic||enabled||root&&installed(status));}
    static String heading(String fallback,String status,boolean root){
        if(!root)return fallback;
        return switch(status){case "conflict"->"Boot recovery setup blocked";case "unsupported"->"Boot recovery unavailable";case "checking"->"Checking boot recovery…";default->fallback;};
    }
    static String visibleDetail(String status,boolean enabled,boolean root){return root?detail(status,enabled):"Connect Direct Root to check the startup helper.";}
    static String detail(String status,boolean enabled){return switch(status){
        case "installed" -> enabled?"Startup helper installed.":"Installed, but turned off.";
        case "disabled" -> "Startup file is disabled. Enable to repair it.";
        case "missing","removed" -> "Startup helper is not installed.";
        case "disabled_local" -> "Turned off. Reconnect Direct Root to remove its file.";
        case "checking" -> "Checking startup helper…";
        case "root_required" -> "Choose Root and allow access first. Opening this page does not request root.";
        case "unsupported" -> "A supported Magisk startup folder was not found. Nothing was installed.";
        case "conflict" -> "A different file uses the helper's name. Toolkit will not overwrite or remove it.";
        case "settings_failed" -> "The setting could not be confirmed. Check Root and retry.";
        default -> "Could not confirm the helper. Reconnect Direct Root and retry.";
    };}
    static final String HELP=
            "Starts Toolkit when the Pod starts. With Pod widget startup set to Root startup script, it also opens your widgets when no external display is connected.\n\n"
            + "• It's on by default once Root connects and Toolkit's Start on boot is on.\n"
            + "• Turning it on takes effect the next time the Pod starts. Turning it off works right away and doesn't stop Toolkit.\n"
            + "• If you stop Toolkit, it stays stopped until the Pod restarts.\n"
            + "• It's one small script in /data/adb/service.d. It runs once at startup. After you uninstall Toolkit, it removes itself the next time the Pod starts.\n\n"
            + "Requires: Root selected in Toolkit, with Start on boot turned on";
    private RootBootPresentation(){}
}
