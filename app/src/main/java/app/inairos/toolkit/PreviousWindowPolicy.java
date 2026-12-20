package app.inairos.toolkit;

final class PreviousWindowPolicy {
    static boolean appDisplay(String name, String owner) {
        if (!"com.duoping.launcher".equals(owner) || name == null) return false;
        return name.replace("vitual_", "virtual_").matches(
                "virtual_display_(main|first|second|third|fourth|fifth|sixth|seventh|eighth|ninth|tenth)");
    }
    static boolean appPackage(String pkg, String toolkit) {
        if (pkg == null || pkg.isBlank()) return false;
        // Exclude known UI infrastructure, not every app from the same vendor.
        // The separate display check also excludes keyboard/assistant/system surfaces.
        return !java.util.Set.of("com.duoping.launcher",
                "com.android.inairlauncher3", "com.android.dplauncher3").contains(pkg);
    }
    /** The app switching in is the one an automation just opened (and that mark hasn't expired). Pure. */
    static boolean automationLaunch(String nextPackage, String launchedPackage, long now, long until) {
        return nextPackage != null && nextPackage.equals(launchedPackage) && now <= until;
    }

    static boolean enabled(int policy,boolean service,int single) {
        return (policy==1 || policy==2) && service && single==1;
    }
    static boolean candidate(boolean eligible,
            int previousId,int nextId,String previousPackage,String nextPackage,boolean oldExists) {
        return eligible && oldExists && previousId>=0 && nextId>=0
                && previousId!=nextId && previousPackage!=null && nextPackage!=null
                && !previousPackage.equals(nextPackage);
    }
}
