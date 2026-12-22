/* Apache License 2.0 - Copyright (c) 2026 Bl00mingR0se
 * Minimal InputConnection IME bridge + multi-line Canvas terminal renderer.
 * Decodes \x1e record-separator back to newlines for multi-line GRID frames.
 * Zero lambdas so bare javac -bootclasspath android.jar compiles cleanly.
 */
package org.inquisition.term;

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
import java.util.concurrent.atomic.AtomicBoolean;

public final class InqTermView extends View {
    private final String socketName;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final StringBuilder scrollBuf = new StringBuilder();

    private LocalSocket socket;
    private OutputStream out;
    private volatile String diagLine = "starting...";
    private String[] frameLines = new String[]{"InqTerm booting..."};
    private int lastRows = 24;
    private int lastCols = 40;
    private float cellW = 18f;
    private float cellH = 34f;

    public InqTermView(Context context, String socketName) {
        super(context);
        this.socketName = socketName;
        setFocusable(true);
        setFocusableInTouchMode(true);
        paint.setTypeface(Typeface.MONOSPACE);
        paint.setTextSize(26f);
        paint.setColor(Color.WHITE);
        cellW = Math.max(10f, paint.measureText("M"));
        Paint.FontMetrics fm = paint.getFontMetrics();
        cellH = Math.max(20f, fm.descent - fm.ascent + 6f);
    }

    public void setDiag(final String status) {
        diagLine = status == null ? "" : status;
        post(new Runnable() {
            @Override
            public void run() {
                frameLines = new String[]{diagLine, "connecting to @" + socketName + "..."};
                invalidate();
            }
        });
    }

    private void appendChunk(String chunk) {
        // Record separator 0x1e represents newline inside a single GRID line
        String decoded = chunk.replace('\u001e', '\n');
        scrollBuf.append(decoded);
        int maxChars = 6000;
        if (scrollBuf.length() > maxChars) {
            scrollBuf.delete(0, scrollBuf.length() - maxChars);
        }
        String all = scrollBuf.toString();
        String[] split = all.split("\n", -1);
        int visible = Math.max(1, lastRows - 2);
        if (split.length > visible) {
            String[] tail = new String[visible];
            System.arraycopy(split, split.length - visible, tail, 0, visible);
            frameLines = tail;
        } else {
            frameLines = split;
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
                            frameLines = new String[]{
                                diagLine,
                                "ERR: connect failed after " + maxAttempts + " tries",
                                "sock: @" + socketName,
                                "reason: " + errMsg
                            };
                            invalidate();
                        }
                    });
                    return;
                }

                post(new Runnable() {
                    @Override
                    public void run() {
                        scrollBuf.setLength(0);
                        appendChunk("InqTerm /system/bin/sh ready\n");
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

    private void sendKeys(final byte[] utf8) {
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
        int cols = Math.max(1, (int) (w / cellW));
        int rows = Math.max(1, (int) (h / cellH));
        if (rows != lastRows || cols != lastCols) {
            lastRows = rows;
            lastCols = cols;
            sendResize(rows, cols);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(Color.BLACK);
        float y = cellH;
        for (String rowText : frameLines) {
            canvas.drawText(rowText, 8f, y, paint);
            y += cellH;
            if (y > getHeight() + cellH) {
                break;
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            requestFocus();
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
            }
        }
        return true;
    }

    @Override
    public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT | EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN | EditorInfo.IME_ACTION_NONE;
        return new BaseInputConnection(this, false) {
            @Override
            public boolean commitText(CharSequence text, int newCursorPosition) {
                if (text != null && text.length() > 0) {
                    sendKeys(text.toString().getBytes(StandardCharsets.UTF_8));
                }
                return true;
            }

            @Override
            public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                for (int i = 0; i < beforeLength; i++) {
                    sendKeys(new byte[]{0x7f});
                }
                return true;
            }

            @Override
            public boolean sendKeyEvent(KeyEvent event) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    int code = event.getKeyCode();
                    if (code == KeyEvent.KEYCODE_ENTER) {
                        sendKeys(new byte[]{0x0a});
                        return true;
                    }
                    if (code == KeyEvent.KEYCODE_DEL) {
                        sendKeys(new byte[]{0x7f});
                        return true;
                    }
                    int ch = event.getUnicodeChar();
                    if (ch != 0) {
                        sendKeys(new String(Character.toChars(ch)).getBytes(StandardCharsets.UTF_8));
                        return true;
                    }
                }
                return super.sendKeyEvent(event);
            }
        };
    }
}
