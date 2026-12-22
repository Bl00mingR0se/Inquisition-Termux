/* Apache License 2.0 - Copyright (c) 2026 Bl00mingR0se
 * Thin Android OS UI shim: sets up $PREFIX/$HOME, launches libinqterm.so,
 * and shows stdout breadcrumbs + exit code on screen. Zero lambdas.
 */
package org.inquisition.term;

import android.app.Activity;
import android.os.Bundle;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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

    private String readAvailable(InputStream in) {
        try {
            byte[] buf = new byte[512];
            int total = 0;
            while (in.available() > 0 && total < buf.length) {
                int n = in.read(buf, total, buf.length - total);
                if (n <= 0) {
                    break;
                }
                total += n;
            }
            if (total == 0) {
                return "(no stdout)";
            }
            return new String(buf, 0, total, StandardCharsets.UTF_8).replace('\n', ' ').trim();
        } catch (IOException e) {
            return "(read err: " + e.getMessage() + ")";
        }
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
                Thread.sleep(100);
            } catch (InterruptedException ignored) {
            }
            String out = readAvailable(engineProcess.getInputStream());
            try {
                int rc = engineProcess.exitValue();
                return "ERR: rc=" + rc + " " + execFlag + " out=" + out;
            } catch (IllegalThreadStateException stillRunning) {
                return "OK: running " + execFlag + " out=" + out;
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
