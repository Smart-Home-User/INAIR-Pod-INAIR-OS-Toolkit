package app.inairos.toolkit;

public final class AssistantVisibilityInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            String session = "mComponent=test.provider/.VoiceService\nmShown=true\n";
            String visible = "  Window #0 Window{abc u0 test.provider/.assistant.FloatyActivity}:\n"
                    + "mDisplayId=0 rootTaskId=2\nmHasSurface=true isReadyForDisplay()=true\nisVisible=true\n";
            check(AssistantVisibility.isVisible(session, visible, false), "visible standalone");
            check(!AssistantVisibility.isVisible(session, visible.replace("mHasSurface=true", "mHasSurface=false"), false), "hidden surface");
            check(!AssistantVisibility.isVisible(session, visible.replace("isVisible=true", "isVisible=false"), false), "hidden window");
            check(!AssistantVisibility.isVisible(session, visible.replace("mDisplayId=0", "mDisplayId=753"), false), "wrong screen");
            check(AssistantVisibility.isVisible(session, visible.replace("mDisplayId=0", "mDisplayId=753"), true), "external virtual window");
            check(!AssistantVisibility.isVisible(session, visible.replace(".assistant.FloatyActivity", ".GoogleAppActivity"), true), "ordinary app");
            check(!AssistantVisibility.isVisible(session.replace("mShown=true", "mShown=false"), visible, true), "no session");
            check(!AssistantVisibility.isVisible(session, visible.replace("test.provider/", "other.provider/"), true), "wrong provider");
            check(!AssistantVisibility.isVisible(session, "", true), "missing windows");
            result.putString("result", "PASS: 9 assistant visibility checks"); finish(-1,result);
        } catch (Throwable e) { result.putString("result", "FAIL: "+e); finish(0,result); }
    }
    private static void check(boolean ok, String name) { if (!ok) throw new AssertionError(name); }
}
