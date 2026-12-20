package app.inairos.toolkit;

import android.app.Activity;
import android.os.Bundle;

/** Root/shell-only, invisible handoff from the optional Magisk boot script. */
public final class RootBootKickActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        BootRecoveryCoordinator.onRootBootKick(this);
        finish();
    }
}
