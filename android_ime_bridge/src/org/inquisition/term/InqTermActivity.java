/* Apache License 2.0 - Copyright (c) 2026 Bl00mingR0se
 * Thin Android OS UI shim only (outside engine/ and P-Roar).
 * Launches libinqterm.so from nativeLibraryDir, then connects InqTermView
 * over the abstract AF_UNIX LocalSocket. Zero lambdas for bare android.jar.
 */
package org.inquisition.term;

import android.app.Activity;
import android.os.Bundle;

import java.io.File;
import java.io.IOException;

public final class InqTermActivity extends Activity {
    private InqTermView termView;
    private Process engineProcess;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        startEngineBinary();
        String sockName = getPackageName() + ".inqterm";
        termView = new InqTermView(this, sockName);
        setContentView(termView);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(150);
                } catch (InterruptedException ignored) {
                }
                if (termView != null) {
                    termView.connectAsync();
                }
            }
        }, "inq-engine-wait").start();
    }

    private void startEngineBinary() {
        String libDir = getApplicationInfo().nativeLibraryDir;
        File bin = new File(libDir, "libinqterm.so");
        if (!bin.exists()) {
            return;
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath());
            pb.redirectErrorStream(true);
            engineProcess = pb.start();
        } catch (IOException ignored) {
            engineProcess = null;
        }
    }

    @Override
    protected void onDestroy() {
        if (termView != null) {
            termView.closeBridge();
        }
        if (engineProcess != null) {
            engineProcess.destroy();
            engineProcess = null;
        }
        super.onDestroy();
    }
}
