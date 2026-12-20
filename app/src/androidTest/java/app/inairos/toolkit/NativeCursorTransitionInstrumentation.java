package app.inairos.toolkit;

public final class NativeCursorTransitionInstrumentation extends android.app.Instrumentation {
    public void onCreate(android.os.Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        android.os.Bundle result = new android.os.Bundle();
        try {
            NativeCursorRequest request = new NativeCursorRequest();
            check(!request.nativeShowAccepted());
            check(request.transition(false)==3);
            request.accepted(3,true);
            check(request.nativeHideAccepted());
            check(request.transition(true)==1);
            request.accepted(1,true);
            check(request.nativeShowAccepted());
            check(request.transition(true)==0);
            check(request.nativeShowAccepted());
            check(request.transition(false)==3);
            check(!request.nativeShowAccepted());
            check(request.transition(true)==1);
            request.accepted(1,false);
            check(!request.nativeShowAccepted());
            result.putString("result","PASS: native hide/show transitions, settle deduplication and failure fallback");
            finish(-1,result);
        } catch(Throwable error) { result.putString("result","FAIL: "+error); finish(0,result); }
    }
    private void check(boolean condition) { if(!condition) throw new AssertionError(); }
}
