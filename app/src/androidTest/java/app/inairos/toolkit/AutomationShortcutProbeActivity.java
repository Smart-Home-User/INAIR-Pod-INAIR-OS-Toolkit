package app.inairos.toolkit;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** Emulator-only publisher. Its demo shortcut opens a message and performs no device action. */
public final class AutomationShortcutProbeActivity extends Activity {
    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        TextView message = new TextView(this);
        message.setGravity(android.view.Gravity.CENTER);
        message.setText("app.inairos.toolkit.test.SHOW_MESSAGE".equals(getIntent().getAction())
                ? "Automation shortcut received" : "Toolkit shortcut test");
        setContentView(message);
    }
}
