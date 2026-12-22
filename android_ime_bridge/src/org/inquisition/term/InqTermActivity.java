/* Apache License 2.0 - Copyright (c) 2026 Bl00mingR0se
 * Thin Android OS UI shim only (outside bootstrap/ and P-Roar).
 * Zero scrollback, zero ANSI parsing, zero session state.
 */
package org.inquisition.term;

import android.app.Activity;
import android.os.Bundle;

public final class InqTermActivity extends Activity {
    private InqTermView termView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String sockName = getPackageName() + ".inqterm";
        termView = new InqTermView(this, sockName);
        setContentView(termView);
        termView.connectAsync();
    }

    @Override
    protected void onDestroy() {
        if (termView != null) {
            termView.closeBridge();
        }
        super.onDestroy();
    }
}
