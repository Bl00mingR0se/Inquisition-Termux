/* Apache License 2.0 - Copyright (c) 2026 Bl00mingR0se
 * Thin Android OS UI shim: sets up Termux-style $PREFIX/$HOME/$TMPDIR/$PATH,
 * launches libinqterm.so from nativeLibraryDir, and provides a customizable
 * 2-row Extra Keys bar loaded from $HOME/.inqterm/keys.txt.
 * Zero Gradle, zero Kotlin, zero AndroidX, zero lambdas.
 */
package org.inquisition.term;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class InqTermActivity extends Activity {
    private InqTermView termView;
    private Process engineProcess;
    private Button ctrlBtn;
    private Button altBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        File filesDir = getFilesDir();
        File homeDir = new File(filesDir, "home");
        homeDir.mkdirs();

        String sockName = getPackageName() + ".inqterm";
        termView = new InqTermView(this, sockName);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        LinearLayout.LayoutParams termParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        );
        root.addView(termView, termParams);

        LinearLayout extraBar = buildExtraKeysBar(homeDir);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        root.addView(extraBar, barParams);

        setContentView(root);

        String startStatus = startEngineBinary();
        termView.setDiag(startStatus);
        termView.connectWithRetry(10, 200);
    }

    private List<String[]> loadExtraKeyRows(File homeDir) {
        File cfgDir = new File(homeDir, ".inqterm");
        cfgDir.mkdirs();
        File cfgFile = new File(cfgDir, "keys.txt");
        if (!cfgFile.exists()) {
            try {
                FileWriter fw = new FileWriter(cfgFile);
                fw.write("ESC / TAB HOME UP END PGUP\n");
                fw.write("STAB CTRL ALT LEFT DOWN RIGHT PGDN\n");
                fw.close();
            } catch (IOException ignored) {
            }
        }
        List<String[]> rows = new ArrayList<String[]>();
        try {
            BufferedReader br = new BufferedReader(new FileReader(cfgFile));
            String line;
            while ((line = br.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.length() == 0 || trimmed.startsWith("#")) {
                    continue;
                }
                rows.add(trimmed.split("\\s+"));
            }
            br.close();
        } catch (IOException ignored) {
        }
        if (rows.isEmpty()) {
            rows.add(new String[]{"ESC", "/", "TAB", "HOME", "UP", "END", "PGUP"});
            rows.add(new String[]{"STAB", "CTRL", "ALT", "LEFT", "DOWN", "RIGHT", "PGDN"});
        }
        return rows;
    }

    private String labelForKey(String token) {
        if ("TAB".equals(token)) return "\u21c6";
        if ("STAB".equals(token)) return "S-TAB";
        if ("UP".equals(token)) return "\u2191";
        if ("DOWN".equals(token)) return "\u2193";
        if ("LEFT".equals(token)) return "\u2190";
        if ("RIGHT".equals(token)) return "\u2192";
        return token;
    }

    private void updateModButtons() {
        if (ctrlBtn != null) {
            ctrlBtn.setBackgroundColor(termView.isCtrlActive() ? Color.rgb(46, 125, 50) : Color.rgb(24, 24, 24));
        }
        if (altBtn != null) {
            altBtn.setBackgroundColor(termView.isAltActive() ? Color.rgb(46, 125, 50) : Color.rgb(24, 24, 24));
        }
    }

    private LinearLayout buildExtraKeysBar(File homeDir) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(Color.rgb(18, 18, 18));

        List<String[]> rows = loadExtraKeyRows(homeDir);
        for (int r = 0; r < rows.size(); r++) {
            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            String[] keys = rows.get(r);
            for (int k = 0; k < keys.length; k++) {
                final String tok = keys[k];
                Button btn = new Button(this);
                btn.setText(labelForKey(tok));
                btn.setTextColor(Color.WHITE);
                btn.setAllCaps(false);
                btn.setTextSize(12f);
                btn.setTypeface(Typeface.MONOSPACE);
                btn.setPadding(2, 10, 2, 10);
                btn.setMinHeight(0);
                btn.setMinimumHeight(0);
                btn.setMinWidth(0);
                btn.setMinimumWidth(0);
                btn.setGravity(Gravity.CENTER);
                btn.setBackgroundColor(Color.rgb(24, 24, 24));

                if ("CTRL".equals(tok)) {
                    ctrlBtn = btn;
                } else if ("ALT".equals(tok)) {
                    altBtn = btn;
                }

                btn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        handleExtraKey(tok);
                    }
                });

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                );
                lp.setMargins(1, 1, 1, 1);
                rowLayout.addView(btn, lp);
            }
            bar.addView(rowLayout);
        }
        return bar;
    }

    private void handleExtraKey(String tok) {
        if ("CTRL".equals(tok)) {
            termView.toggleCtrl();
            updateModButtons();
            return;
        }
        if ("ALT".equals(tok)) {
            termView.toggleAlt();
            updateModButtons();
            return;
        }
        if ("PASTE".equals(tok)) {
            termView.pasteFromClipboard();
            return;
        }
        if ("COPY".equals(tok)) {
            termView.copyBufferToClipboard();
            return;
        }
        if ("FONT+".equals(tok)) {
            termView.adjustFontSize(2f);
            return;
        }
        if ("FONT-".equals(tok)) {
            termView.adjustFontSize(-2f);
            return;
        }
        if ("ESC".equals(tok)) {
            termView.sendRawBytes(new byte[]{0x1b});
        } else if ("TAB".equals(tok)) {
            termView.sendRawBytes(new byte[]{0x09});
        } else if ("STAB".equals(tok)) {
            termView.sendRawSeq("\u001b[Z");
        } else if ("UP".equals(tok)) {
            termView.sendRawSeq("\u001b[A");
        } else if ("DOWN".equals(tok)) {
            termView.sendRawSeq("\u001b[B");
        } else if ("RIGHT".equals(tok)) {
            termView.sendRawSeq("\u001b[C");
        } else if ("LEFT".equals(tok)) {
            termView.sendRawSeq("\u001b[D");
        } else if ("HOME".equals(tok)) {
            termView.sendRawSeq("\u001b[H");
        } else if ("END".equals(tok)) {
            termView.sendRawSeq("\u001b[F");
        } else if ("PGUP".equals(tok)) {
            termView.sendRawSeq("\u001b[5~");
        } else if ("PGDN".equals(tok)) {
            termView.sendRawSeq("\u001b[6~");
        } else {
            termView.sendTextWithMods(tok);
        }
        updateModButtons();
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
                return "ERR: rc=" + rc + " " + execFlag;
            } catch (IllegalThreadStateException stillRunning) {
                return "OK: libinqterm.so running (" + execFlag + ")";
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
