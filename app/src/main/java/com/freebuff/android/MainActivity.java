package com.freebuff.android;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.termux.terminal.TerminalSession;
import com.termux.terminal.TerminalSessionClient;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity implements TerminalSessionClient, TerminalViewClient {

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout root;
    private TextView status;
    private TerminalView terminalView;
    private TerminalSession session;
    private volatile boolean ctrl = false;
    private Button ctrlButton;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(16);
        status.setPadding(40, 80, 40, 40);
        status.setText("Freebuff: preparing...");
        root.addView(status, new LinearLayout.LayoutParams(-1, -1));
        setContentView(root);

        if (Build.VERSION.SDK_INT >= 23) {
            requestPermissions(new String[]{
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
        }

        final Setup setup = new Setup(this);
        new Thread(() -> {
            try {
                setup.run(msg -> ui.post(() -> status.setText(msg)));
                ui.post(this::startTerminal);
            } catch (final Throwable t) {
                java.io.StringWriter sw = new java.io.StringWriter();
                t.printStackTrace(new java.io.PrintWriter(sw));
                final String m = "Setup failed:\n" + sw;
                ui.post(() -> status.setText(m));
            }
        }).start();
    }

    private void startTerminal() {
        root.removeAllViews();
        terminalView = new TerminalView(this, null);
        terminalView.setTerminalViewClient(this);
        terminalView.setTextSize((int) (15 * getResources().getDisplayMetrics().scaledDensity));
        terminalView.setTypeface(Typeface.MONOSPACE);
        root.addView(terminalView, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(buildExtraKeys(), new LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT));

        Setup setup = new Setup(this);
        List<String> env = setup.prootEnv();
        List<String> args = setup.prootArgs();
        session = new TerminalSession(setup.prootBin().getAbsolutePath(),
                setup.homeDir().getAbsolutePath(),
                args.toArray(new String[0]), env.toArray(new String[0]), 5000, this);
        terminalView.attachSession(session);
        terminalView.requestFocus();
        showKeyboard();
    }

    private void showKeyboard() {
        if (terminalView == null) return;
        terminalView.post(() -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(terminalView, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    // ---- extra keys row ----
    private View buildExtraKeys() {
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setBackgroundColor(0xFF202020);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        sv.addView(row);
        addKey(row, "ESC", "\u001b");
        addKey(row, "TAB", "\t");
        ctrlButton = addToggle(row, "CTRL");
        addKey(row, "^C", "\u0003");
        addKey(row, "^D", "\u0004");
        addKey(row, "^L", "\u000c");
        addArrow(row, "\u2190", 'D');
        addArrow(row, "\u2191", 'A');
        addArrow(row, "\u2193", 'B');
        addArrow(row, "\u2192", 'C');
        addKey(row, "|", "|");
        addKey(row, "/", "/");
        addKey(row, "-", "-");
        addKey(row, "~", "~");
        addKey(row, "\\", "\\");
        Button paste = btn(row, "PASTE");
        paste.setOnClickListener(v -> onPasteTextFromClipboard(session));
        Button kb = btn(row, "KBD");
        kb.setOnClickListener(v -> showKeyboard());
        return sv;
    }

    private Button btn(LinearLayout row, String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0xFF303030);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(28, 10, 28, 10);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(4, 4, 4, 4);
        row.addView(b, lp);
        return b;
    }

    private void addKey(LinearLayout row, String label, final String send) {
        btn(row, label).setOnClickListener(v -> {
            if (session != null) {
                if (ctrl && send.length() == 1 && send.charAt(0) >= 64 && send.charAt(0) < 127) {
                    byte[] d = {(byte) (send.charAt(0) & 0x1f)};
                    session.write(d, 0, 1);
                    setCtrl(false);
                } else {
                    byte[] d = send.getBytes();
                    session.write(d, 0, d.length);
                }
            }
        });
    }

    private void addArrow(LinearLayout row, String label, final char code) {
        btn(row, label).setOnClickListener(v -> {
            if (session == null) return;
            boolean app = session.getEmulator() != null && session.getEmulator().isCursorKeysApplicationMode();
            String s = (app ? "\u001bO" : "\u001b[") + code;
            byte[] d = s.getBytes();
            session.write(d, 0, d.length);
        });
    }

    private Button addToggle(LinearLayout row, String label) {
        Button b = btn(row, label);
        b.setOnClickListener(v -> setCtrl(!ctrl));
        return b;
    }

    private void setCtrl(boolean on) {
        ctrl = on;
        if (ctrlButton != null) ui.post(() -> ctrlButton.setBackgroundColor(on ? 0xFF2E7D32 : 0xFF303030));
    }

    // ---- TerminalSessionClient ----
    @Override public void onTextChanged(TerminalSession s) { if (terminalView != null) terminalView.onScreenUpdated(); }
    @Override public void onTitleChanged(TerminalSession s) { }
    @Override public void onSessionFinished(TerminalSession s) { finish(); }
    @Override public void onCopyTextToClipboard(TerminalSession s, String text) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("freebuff", text));
    }
    @Override public void onPasteTextFromClipboard(TerminalSession s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip() && session != null) {
            CharSequence t = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
            if (t != null && session.getEmulator() != null) session.getEmulator().paste(t.toString());
        }
    }
    @Override public void onBell(TerminalSession s) { }
    @Override public void onColorsChanged(TerminalSession s) { if (terminalView != null) terminalView.onScreenUpdated(); }
    @Override public void onTerminalCursorStateChange(boolean state) { }
    @Override public Integer getTerminalCursorStyle() { return null; }

    // ---- TerminalViewClient ----
    @Override public float onScale(float scale) { return 1.0f; }
    @Override public void onSingleTapUp(MotionEvent e) { showKeyboard(); }
    @Override public boolean shouldBackButtonBeMappedToEscape() { return false; }
    @Override public boolean shouldEnforceCharBasedInput() { return true; }
    @Override public boolean shouldUseCtrlSpaceWorkaround() { return false; }
    @Override public boolean isTerminalViewSelected() { return true; }
    @Override public void copyModeChanged(boolean copyMode) { }
    @Override public boolean onKeyDown(int keyCode, KeyEvent e, TerminalSession s) { return false; }
    @Override public boolean onKeyUp(int keyCode, KeyEvent e) { return false; }
    @Override public boolean onLongPress(MotionEvent event) { return false; }
    @Override public boolean readControlKey() { return ctrl; }
    @Override public boolean readAltKey() { return false; }
    @Override public boolean readShiftKey() { return false; }
    @Override public boolean readFnKey() { return false; }
    @Override public boolean onCodePoint(int codePoint, boolean ctrlDown, TerminalSession s) {
        if (ctrl) setCtrl(false);
        return false;
    }
    @Override public void onEmulatorSet() { }

    // logging
    @Override public void logError(String tag, String message) { android.util.Log.e(tag, message); }
    @Override public void logWarn(String tag, String message) { android.util.Log.w(tag, message); }
    @Override public void logInfo(String tag, String message) { android.util.Log.i(tag, message); }
    @Override public void logDebug(String tag, String message) { android.util.Log.d(tag, message); }
    @Override public void logVerbose(String tag, String message) { android.util.Log.v(tag, message); }
    @Override public void logStackTraceWithMessage(String tag, String message, Exception e) { android.util.Log.e(tag, message, e); }
    @Override public void logStackTrace(String tag, Exception e) { android.util.Log.e(tag, "err", e); }
}
