/* Apache License 2.0 - Copyright (c) 2026 Bl00mingR0se
 * Minimal InputConnection IME bridge + Canvas terminal renderer (OG-Termux parity v3).
 * Features:
 *   - Visible block cursor
 *   - Basic ANSI 16-color SGR foreground rendering
 *   - Touch vertical scrollback (auto-snaps to bottom on input)
 *   - Sticky CTRL / ALT modifier support
 *   - Visual backspace (\b) + soft line wrapping
 *   - Clipboard COPY / PASTE + font scaling helpers
 * Zero lambdas so bare javac -bootclasspath android.jar compiles cleanly.
 */
package org.inquisition.term;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public final class InqTermView extends View {
    private static final int[] ANSI_STD = new int[]{
        Color.rgb(30, 30, 30),
        Color.rgb(229, 57, 53),
        Color.rgb(67, 160, 71),
        Color.rgb(253, 216, 53),
        Color.rgb(66, 165, 245),
        Color.rgb(171, 71, 188),
        Color.rgb(38, 198, 218),
        Color.rgb(235, 235, 235)
    };
    private static final int[] ANSI_BRIGHT = new int[]{
        Color.rgb(120, 120, 120),
        Color.rgb(255, 112, 102),
        Color.rgb(129, 224, 134),
        Color.rgb(255, 241, 118),
        Color.rgb(130, 200, 255),
        Color.rgb(225, 140, 245),
        Color.rgb(120, 238, 250),
        Color.WHITE
    };

    private final String socketName;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final List<String> lines = new ArrayList<String>();
    private final List<int[]> lineColors = new ArrayList<int[]>();
    private final StringBuilder curText = new StringBuilder();
    private final List<Integer> curCols = new ArrayList<Integer>();
    private int curPos = 0;

    private LocalSocket socket;
    private OutputStream out;
    private volatile String diagLine = "starting...";
    private int lastRows = 24;
    private int lastCols = 40;
    private float textSize = 26f;
    private float cellW = 18f;
    private float cellH = 34f;
    private int curFg = Color.WHITE;
    private boolean inEsc = false;
    private boolean inCsi = false;
    private final StringBuilder csiBuf = new StringBuilder();
    private int scrollOffset = 0;
    private float lastTouchY = 0f;
    private boolean didScroll = false;
    private volatile boolean ctrlActive = false;
    private volatile boolean altActive = false;

    public InqTermView(Context context, String socketName) {
        super(context);
        this.socketName = socketName;
        setFocusable(true);
        setFocusableInTouchMode(true);
        paint.setTypeface(Typeface.MONOSPACE);
        cursorPaint.setColor(Color.WHITE);
        recalcMetrics();
    }

    private void recalcMetrics() {
        paint.setTextSize(textSize);
        cellW = Math.max(8f, paint.measureText("M"));
        Paint.FontMetrics fm = paint.getFontMetrics();
        cellH = Math.max(16f, fm.descent - fm.ascent + 6f);
        if (getWidth() > 0 && getHeight() > 0) {
            int cols = Math.max(20, (int) ((getWidth() - 16f) / cellW));
            int rows = Math.max(4, (int) (getHeight() / cellH));
            if (rows != lastRows || cols != lastCols) {
                lastRows = rows;
                lastCols = cols;
                sendResize(rows, cols);
            }
        }
    }

    public void adjustFontSize(float delta) {
        textSize = Math.max(14f, Math.min(44f, textSize + delta));
        recalcMetrics();
        invalidate();
    }

    public void toggleCtrl() {
        ctrlActive = !ctrlActive;
    }

    public void toggleAlt() {
        altActive = !altActive;
    }

    public boolean isCtrlActive() {
        return ctrlActive;
    }

    public boolean isAltActive() {
        return altActive;
    }

    public void pasteFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip()) {
            return;
        }
        ClipData data = cm.getPrimaryClip();
        if (data == null || data.getItemCount() == 0) {
            return;
        }
        CharSequence txt = data.getItemAt(0).getText();
        if (txt != null && txt.length() > 0) {
            sendRawBytes(txt.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    public void copyBufferToClipboard() {
        ClipboardManager cm = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, lines.size() - 40);
        for (int i = from; i < lines.size(); i++) {
            sb.append(lines.get(i)).append('\n');
        }
        sb.append(curText);
        cm.setPrimaryClip(ClipData.newPlainText("InqTerm", sb.toString()));
    }

    public void setDiag(final String status) {
        diagLine = status == null ? "" : status;
        post(new Runnable() {
            @Override
            public void run() {
                lines.clear();
                lineColors.clear();
                curText.setLength(0);
                curCols.clear();
                appendChunk(diagLine + "\nconnecting to @" + socketName + "...\n");
            }
        });
    }

    private void commitCurrentLine() {
        lines.add(curText.toString());
        int[] cols = new int[curCols.size()];
        for (int i = 0; i < cols.length; i++) {
            cols[i] = curCols.get(i).intValue();
        }
        lineColors.add(cols);
        curText.setLength(0);
        curCols.clear();
        curPos = 0;
        int maxLines = 500;
        while (lines.size() > maxLines) {
            lines.remove(0);
            lineColors.remove(0);
        }
    }

    private void applySgr(String params) {
        if (params.length() == 0) {
            curFg = Color.WHITE;
            return;
        }
        String[] parts = params.split(";");
        for (int i = 0; i < parts.length; i++) {
            int code;
            try {
                code = Integer.parseInt(parts[i]);
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (code == 0 || code == 39) {
                curFg = Color.WHITE;
            } else if (code >= 30 && code <= 37) {
                curFg = ANSI_STD[code - 30];
            } else if (code >= 90 && code <= 97) {
                curFg = ANSI_BRIGHT[code - 90];
            }
        }
    }

    private int parseCsiInt(String params, int idx, int defVal) {
        if (params == null || params.length() == 0) {
            return defVal;
        }
        String[] parts = params.split(";");
        if (idx >= parts.length || parts[idx].length() == 0) {
            return defVal;
        }
        try {
            return Integer.parseInt(parts[idx].replace("?", ""));
        } catch (NumberFormatException ignored) {
            return defVal;
        }
    }

    private void putCharAtCursor(char c, int wrapCols) {
        if (curPos >= wrapCols) {
            commitCurrentLine();
        }
        if (curPos < curText.length()) {
            curText.setCharAt(curPos, c);
            curCols.set(curPos, Integer.valueOf(curFg));
        } else {
            while (curText.length() < curPos) {
                curText.append(' ');
                curCols.add(Integer.valueOf(curFg));
            }
            curText.append(c);
            curCols.add(Integer.valueOf(curFg));
        }
        curPos++;
    }

    private void applyCsi(char cmd, String params) {
        if (cmd == 'm') {
            applySgr(params);
            return;
        }
        if (cmd == 'K') {
            int mode = parseCsiInt(params, 0, 0);
            if (mode == 0) {
                if (curPos < curText.length()) {
                    curText.setLength(curPos);
                    while (curCols.size() > curPos) {
                        curCols.remove(curCols.size() - 1);
                    }
                }
            } else if (mode == 1) {
                int end = Math.min(curPos + 1, curText.length());
                for (int k = 0; k < end; k++) {
                    curText.setCharAt(k, ' ');
                    curCols.set(k, Integer.valueOf(curFg));
                }
            } else if (mode == 2) {
                curText.setLength(0);
                curCols.clear();
                curPos = 0;
            }
            return;
        }
        if (cmd == 'J') {
            int mode = parseCsiInt(params, 0, 0);
            if (mode == 2 || mode == 3) {
                lines.clear();
                lineColors.clear();
                curText.setLength(0);
                curCols.clear();
                curPos = 0;
                scrollOffset = 0;
            } else if (mode == 0 && curPos < curText.length()) {
                curText.setLength(curPos);
                while (curCols.size() > curPos) {
                    curCols.remove(curCols.size() - 1);
                }
            }
            return;
        }
        if (cmd == 'H' || cmd == 'f') {
            int col = parseCsiInt(params, 1, 1);
            curPos = Math.max(0, col - 1);
            if (params.length() == 0 || params.equals("1;1")) {
                curPos = 0;
            }
            return;
        }
        if (cmd == 'D') {
            int n = Math.max(1, parseCsiInt(params, 0, 1));
            curPos = Math.max(0, curPos - n);
            return;
        }
        if (cmd == 'C') {
            int n = Math.max(1, parseCsiInt(params, 0, 1));
            int wrapCols = Math.max(20, lastCols);
            curPos = Math.min(wrapCols - 1, curPos + n);
            return;
        }
        if (cmd == 'G') {
            int col = Math.max(1, parseCsiInt(params, 0, 1));
            int wrapCols = Math.max(20, lastCols);
            curPos = Math.min(wrapCols - 1, col - 1);
        }
    }

    private void appendChunk(String chunk) {
        String decoded = chunk.replace('\u001e', '\n');
        int wrapCols = Math.max(20, lastCols);
        for (int i = 0; i < decoded.length(); i++) {
            char c = decoded.charAt(i);
            if (inCsi) {
                if (c >= 0x40 && c <= 0x7e) {
                    applyCsi(c, csiBuf.toString());
                    csiBuf.setLength(0);
                    inCsi = false;
                } else {
                    csiBuf.append(c);
                }
                continue;
            }
            if (inEsc) {
                inEsc = false;
                if (c == '[') {
                    inCsi = true;
                    csiBuf.setLength(0);
                }
                continue;
            }
            if (c == 0x1b) {
                inEsc = true;
                continue;
            }
            if (c == '\b') {
                if (curPos > 0) {
                    curPos--;
                }
                continue;
            }
            if (c == 0x7f) {
                if (curPos > 0 && curPos <= curText.length()) {
                    curPos--;
                    curText.deleteCharAt(curPos);
                    curCols.remove(curPos);
                }
                continue;
            }
            if (c == '\r') {
                curPos = 0;
                continue;
            }
            if (c == '\n') {
                commitCurrentLine();
                continue;
            }
            if (c == '\t') {
                int spaces = 4 - (curPos % 4);
                for (int s = 0; s < spaces; s++) {
                    putCharAtCursor(' ', wrapCols);
                }
                continue;
            }
            if (c >= 0x20) {
                putCharAtCursor(c, wrapCols);
            }
        }
        invalidate();
    }

    public void connectWithRetry(final int maxAttempts, final long delayMs) {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                IOException lastErr = null;
                boolean connected = false;
                for (int attempt = 1; attempt <= maxAttempts && running.get(); attempt++) {
                    LocalSocket candidate = null;
                    try {
                        candidate = new LocalSocket();
                        candidate.connect(new LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT));
                        socket = candidate;
                        out = socket.getOutputStream();
                        connected = true;
                        break;
                    } catch (IOException e) {
                        lastErr = e;
                        if (candidate != null) {
                            try {
                                candidate.close();
                            } catch (IOException ignored) {
                            }
                        }
                        try {
                            Thread.sleep(delayMs);
                        } catch (InterruptedException ignored) {
                        }
                    }
                }

                if (!connected) {
                    final String errMsg = lastErr == null ? "unknown error" : lastErr.getMessage();
                    post(new Runnable() {
                        @Override
                        public void run() {
                            appendChunk("ERR: connect failed: " + errMsg + "\n");
                        }
                    });
                    return;
                }

                post(new Runnable() {
                    @Override
                    public void run() {
                        lines.clear();
                        lineColors.clear();
                        curText.setLength(0);
                        curCols.clear();
                        scrollOffset = 0;
                        appendChunk("InqTerm ready (keys: ~/.inqterm/keys.txt)\n");
                        post(new Runnable() { @Override public void run() { recalcMetrics(); sendResize(lastRows, lastCols); } });
                    }
                });

                sendResize(lastRows, lastCols);
                try {
                    BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)
                    );
                    String line;
                    while (running.get() && (line = reader.readLine()) != null) {
                        if (line.startsWith("GRID ")) {
                            final String payload = line.substring(5);
                            post(new Runnable() {
                                @Override
                                public void run() {
                                    appendChunk(payload);
                                }
                            });
                        }
                    }
                } catch (final IOException e) {
                    post(new Runnable() {
                        @Override
                        public void run() {
                            appendChunk("\n[stream closed: " + e.getMessage() + "]\n");
                        }
                    });
                }
            }
        }, "inq-ime-bridge").start();
    }

    public void closeBridge() {
        running.set(false);
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }

    public void sendRawSeq(String seq) {
        sendRawBytes(seq.getBytes(StandardCharsets.UTF_8));
    }

    public void sendRawBytes(final byte[] utf8) {
        scrollOffset = 0;
        if (out == null || utf8 == null || utf8.length == 0) {
            return;
        }
        final byte[] header = ("KEYS " + utf8.length + " ").getBytes(StandardCharsets.UTF_8);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (InqTermView.this) {
                        out.write(header);
                        out.write(utf8);
                        out.write('\n');
                        out.flush();
                    }
                } catch (IOException ignored) {
                }
            }
        }, "inq-ime-tx").start();
    }

    public void sendTextWithMods(String text) {
        if (text == null || text.length() == 0) {
            return;
        }
        boolean useCtrl = ctrlActive;
        boolean useAlt = altActive;
        ctrlActive = false;
        altActive = false;
        if (useCtrl && text.length() == 1) {
            char ch = Character.toUpperCase(text.charAt(0));
            if (ch >= '@' && ch <= '_') {
                byte code = (byte) (ch - 64);
                if (useAlt) {
                    sendRawBytes(new byte[]{0x1b, code});
                } else {
                    sendRawBytes(new byte[]{code});
                }
                return;
            }
        }
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        if (useAlt) {
            byte[] prefixed = new byte[raw.length + 1];
            prefixed[0] = 0x1b;
            System.arraycopy(raw, 0, prefixed, 1, raw.length);
            sendRawBytes(prefixed);
        } else {
            sendRawBytes(raw);
        }
    }

    private void sendResize(int rows, int cols) {
        if (out == null) {
            return;
        }
        final byte[] msg = ("RESIZE " + rows + " " + cols + "\n").getBytes(StandardCharsets.UTF_8);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    synchronized (InqTermView.this) {
                        out.write(msg);
                        out.flush();
                    }
                } catch (IOException ignored) {
                }
            }
        }, "inq-ime-sz").start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        recalcMetrics();
    }

    private void drawColoredLine(Canvas canvas, String text, int[] colors, float y) {
        float x = 6f;
        int n = text.length();
        int i = 0;
        while (i < n) {
            int col = (colors != null && i < colors.length) ? colors[i] : Color.WHITE;
            int j = i + 1;
            while (j < n && ((colors != null && j < colors.length) ? colors[j] : Color.WHITE) == col) {
                j++;
            }
            paint.setColor(col);
            String run = text.substring(i, j);
            canvas.drawText(run, x, y, paint);
            x += paint.measureText(run);
            i = j;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.BLACK);

        int totalRows = lines.size() + 1;
        int visible = Math.max(1, (int) (getHeight() / cellH));
        int maxScroll = Math.max(0, totalRows - visible);
        if (scrollOffset > maxScroll) {
            scrollOffset = maxScroll;
        }
        int end = totalRows - scrollOffset;
        int start = Math.max(0, end - visible);

        float y = cellH;
        for (int idx = start; idx < end; idx++) {
            if (idx < lines.size()) {
                drawColoredLine(canvas, lines.get(idx), lineColors.get(idx), y);
            } else {
                String active = curText.toString();
                int[] cols = new int[curCols.size()];
                for (int c = 0; c < cols.length; c++) {
                    cols[c] = curCols.get(c).intValue();
                }
                drawColoredLine(canvas, active, cols, y);
                int cIdx = Math.min(curPos, active.length());
                float cx = 6f + paint.measureText(active.substring(0, cIdx));
                canvas.drawRect(cx, y - cellH + 8f, cx + cellW, y + 4f, cursorPaint);
            }
            y += cellH;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getAction();
        if (action == MotionEvent.ACTION_DOWN) {
            lastTouchY = event.getY();
            didScroll = false;
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            float dy = event.getY() - lastTouchY;
            if (Math.abs(dy) >= cellH) {
                int step = (int) (dy / cellH);
                scrollOffset = Math.max(0, scrollOffset + step);
                lastTouchY = event.getY();
                didScroll = true;
                invalidate();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            if (!didScroll) {
                requestFocus();
                InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
                }
            }
            return true;
        }
        return true;
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT
            | EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            | EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_ACTION_NONE;
        return new BaseInputConnection(this, false) {
            @Override
            public boolean commitText(CharSequence text, int newCursorPosition) {
                if (text != null && text.length() > 0) {
                    sendTextWithMods(text.toString());
                }
                return true;
            }

            @Override
            public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                int count = Math.max(1, beforeLength);
                for (int i = 0; i < count; i++) {
                    sendRawBytes(new byte[]{0x7f});
                }
                return true;
            }

            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    int code = event.getKeyCode();
                    if (code == KeyEvent.KEYCODE_ENTER) {
                        sendRawBytes(new byte[]{0x0a});
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DEL) {
                        sendRawBytes(new byte[]{0x7f});
                        return true;
                    }
                    int ch = event.getUnicodeChar();
                    if (ch != 0) {
                        sendTextWithMods(new String(Character.toChars(ch)));
                        return true;
                    }
                }
                return super.sendKeyEvent(event);
            }
        };
    }
}
