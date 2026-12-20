package app.inairos.toolkit;

/** Explicitly requested recovery test; invokes the normal app-owned stop path. */
public final class StopControllerDiagnostic extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            android.content.Context context = getTargetContext();
            context.startService(new android.content.Intent(context, ControlOverlayService.class)
                    .setAction("app.inairos.toolkit.STOP"));
            Thread.sleep(2500);
            result.putString("result", "Normal Stop action dispatched; verify helper release and physical input separately.");
            finish(-1,result);
        } catch (Exception error) {
            result.putString("result", "Stop dispatch failed: " + error);
            finish(0,result);
        }
    }
}
