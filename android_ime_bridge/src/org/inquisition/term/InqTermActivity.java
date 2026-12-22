/* Apache License 2.0 - Copyright (c) 2026 Bl00mingR0se
 * Thin Android OS UI shim: sets up Termux-style $PREFIX / $HOME / $TMPDIR / $PATH,
 * launches libinqterm.so from nativeLibraryDir, and reports diagnostics on screen.
 * Zero lambdas so bare javac -bootclasspath android.jar compiles cleanly.
 */
package org.inquisition.term;

import android.app.Activity;
import android.os.Bundle;

import java.io.File;
import java.io.IOException;
import java.util.Map;

public final class InqTermActivity extends Activity {
    private InqTermView termView;
    private Process engineProcess;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String sockName = getPackageName() + ".inqterm";
        termView = new InqTermView(this, sockName);
        setContentView(termView);

        String startStatus = startEngineBinary();
        termView.setDiag(startStatus);
        termView.connectWithRetry(10, 200);
    }

    private String startEngineBinary() {
        File filesDir = getFilesDir();
        File prefixDir = new File(filesDir, "usr");
        File binDir = new File(prefixDir, "bin");
        File tmpDir = new File(prefixDir, "tmp");
        File homeDir = new File(filesDir, "home");

        binDir.mkdirs();
        tmpDir.mkdirs();
        homeDir.mkdirs();

        String libDir = getApplicationInfo().nativeLibraryDir;
        File bin = new File(libDir, "libinqterm.so");
        if (!bin.exists()) {
            return "ERR: missing " + bin.getAbsolutePath();
        }
        String execFlag = bin.canExecute() ? "exec=yes" : "exec=no";
        try {
            ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath());
            pb.directory(homeDir);
            Map<String, String> env = pb.environment();
            env.put("PREFIX", prefixDir.getAbsolutePath());
            env.put("HOME", homeDir.getAbsolutePath());
            env.put("TMPDIR", tmpDir.getAbsolutePath());
            env.put("TERM", "xterm-256color");
            env.put("PATH", libDir + ":" + binDir.getAbsolutePath() + ":/system/bin");
            pb.redirectErrorStream(true);
            engineProcess = pb.start();
            try {
                Thread.sleep(80);
            } catch (InterruptedException ignored) {
            }
            try {
                int rc = engineProcess.exitValue();
                return "ERR: libinqterm.so exited rc=" + rc + " (" + execFlag + ")";
            } catch (IllegalThreadStateException stillRunning) {
                return "OK: libinqterm.so running (" + execFlag + ") PREFIX=" + prefixDir.getAbsolutePath();
            }
        } catch (IOException e) {
            engineProcess = null;
            return "ERR: exec failed (" + execFlag + "): " + e.getMessage();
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
