package com.roblox.client.executor;

import android.app.AlertDialog;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Menu nổi kiểu DeltaX/KRNL: bong bóng ⚡ kéo được, bấm mở panel, nút − để ẩn.
// Chạy dưới dạng overlay (SYSTEM_ALERT_WINDOW) nên KHÔNG che màn hình và game không bị pause.
public class OverlayService extends Service {

    private static final int PURPLE = 0xFF8B5CF6;
    private static final int CYAN = 0xFF22D3EE;
    private static final int TEXT = 0xFFEDEDF2;
    private static final int MUTED = 0xFF8A8A9E;
    private static final int GREEN = 0xFF4ADE80;
    private static final int RED = 0xFFFF5C6C;

    private static Throwable sLoadError;

    static {
        try {
            System.loadLibrary("executor");
        } catch (Throwable t) {
            sLoadError = t;
        }
    }

    private static native String nativeExecute(String script);

    private WindowManager wm;
    private WindowManager.LayoutParams bubbleParams;
    private WindowManager.LayoutParams panelParams;
    private View bubble;
    private View panel;
    private boolean panelVisible;
    private LinearLayout output;
    private ScrollView outputScroll;
    private EditText editor;
    private TextView status;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        buildBubble();
        buildPanel();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
        try {
            if (panel != null && panelVisible) wm.removeView(panel);
            if (bubble != null) wm.removeView(bubble);
        } catch (Throwable ignored) {
        }
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    // ---------- bong bóng nổi ----------

    private void buildBubble() {
        TextView b = new TextView(this);
        b.setText("⚡");
        b.setTextSize(22);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{PURPLE, CYAN});
        bg.setShape(GradientDrawable.OVAL);
        b.setBackground(bg);
        b.setElevation(dp(8));
        bubble = b;

        bubbleParams = new WindowManager.LayoutParams(
                dp(56), dp(56),
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = dp(12);
        bubbleParams.y = dp(140);

        bubble.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = bubbleParams.x;
                    startY = bubbleParams.y;
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) moved = true;
                    bubbleParams.x = startX + (int) dx;
                    bubbleParams.y = startY + (int) dy;
                    wm.updateViewLayout(bubble, bubbleParams);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    if (!moved) togglePanel();
                    return true;
                default:
                    return false;
                }
            }
        });

        wm.addView(bubble, bubbleParams);
    }

    // ---------- panel ----------

    private void buildPanel() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF20C0C14, 0xF208080D});
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), 0x40FFFFFF);
        root.setBackground(bg);
        root.setElevation(dp(12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("ASYNCTAS");
        title.setTextColor(TEXT);
        title.setTextSize(16);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView hide = new TextView(this);
        hide.setText("−");
        hide.setTextSize(24);
        hide.setTextColor(MUTED);
        hide.setPadding(dp(14), 0, dp(6), 0);
        hide.setOnClickListener(v -> togglePanel());
        head.addView(hide);
        root.addView(head);

        editor = new EditText(this);
        editor.setHint("script Luau...");
        editor.setHintTextColor(0xFF5A5A6E);
        editor.setTextColor(TEXT);
        editor.setTextSize(13);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setBackground(rounded(0xFF15151F, 12));
        editor.setPadding(dp(10), dp(8), dp(10), dp(8));
        editor.setMinLines(4);
        LinearLayout.LayoutParams edLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(110));
        edLp.topMargin = dp(10);
        root.addView(editor, edLp);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(8), 0, 0);

        TextView run = pillButton("Chạy", true);
        TextView clear = pillButton("Xoá log", false);
        TextView save = pillButton("Lưu", false);
        actions.addView(run, rowLp());
        actions.addView(clear, rowLp());
        actions.addView(save, rowLp());
        root.addView(actions);

        outputScroll = new ScrollView(this);
        output = new LinearLayout(this);
        output.setOrientation(LinearLayout.VERTICAL);
        outputScroll.addView(output);
        LinearLayout.LayoutParams outLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(140));
        outLp.topMargin = dp(8);
        root.addView(outputScroll, outLp);

        status = new TextView(this);
        status.setTextSize(10);
        status.setTextColor(MUTED);
        root.addView(status);

        panel = root;
        panelParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        panelParams.gravity = Gravity.TOP | Gravity.START;
        panelParams.x = dp(10);
        panelParams.y = dp(60);
        panelParams.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;

        run.setOnClickListener(v -> runScript(editor.getText().toString()));
        clear.setOnClickListener(v -> output.removeAllViews());
        save.setOnClickListener(v -> saveScript());

        log("menu nổi sẵn sàng. Kéo ⚡ để di chuyển, bấm để mở.", MUTED);
        if (sLoadError != null) log("loadLibrary lỗi: " + sLoadError, RED);
    }

    private LinearLayout.LayoutParams rowLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
        lp.rightMargin = dp(8);
        return lp;
    }

    private TextView pillButton(String label, boolean primary) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(13);
        b.setTextColor(primary ? 0xFF0B0B12 : TEXT);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        if (primary) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{PURPLE, CYAN});
            g.setCornerRadius(dp(12));
            b.setBackground(g);
        } else {
            b.setBackground(rounded(0xFF1D1D2A, 12));
        }
        return b;
    }

    private void togglePanel() {
        if (panelVisible) {
            InputMethodManager imm =
                    (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(panel.getWindowToken(), 0);
            wm.removeView(panel);
            panelVisible = false;
            return;
        }
        wm.addView(panel, panelParams);
        panelVisible = true;
        panel.setAlpha(0f);
        panel.setTranslationY(dp(-12));
        panel.animate().alpha(1f).translationY(0f).setDuration(180).start();
    }

    // ---------- chạy script ----------

    private void runScript(String src) {
        if (src == null || src.trim().isEmpty()) {
            log("không có script để chạy.", MUTED);
            return;
        }
        log("> " + src.split("\n", 2)[0], 0xFFB49CFF);
        status.setText("đang chạy...");
        final String script = src;
        executor.submit(() -> {
            String result;
            try {
                result = nativeExecute(script);
            } catch (Throwable t) {
                result = "error: " + t;
            }
            final String out = result;
            ui.post(() -> {
                log(out == null || out.trim().isEmpty() ? "ok" : out.trim(),
                        isError(out) ? RED : GREEN);
                status.setText("sẵn sàng");
            });
        });
    }

    private static boolean isError(String out) {
        if (out == null) return false;
        String s = out.toLowerCase();
        return s.startsWith("error") || s.startsWith("[lỗi") || s.startsWith("[loi")
                || s.contains("attempt to") || s.contains("stack traceback");
    }

    private void log(String line, int color) {
        ui.post(() -> {
            TextView tv = new TextView(this);
            tv.setText(line);
            tv.setTextSize(11);
            tv.setTextColor(color);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            output.addView(tv);
            while (output.getChildCount() > 200) output.removeViewAt(0);
            outputScroll.post(() -> outputScroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void saveScript() {
        final EditText name = new EditText(this);
        name.setHint("tên script");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Lưu script")
                .setView(name)
                .setPositiveButton("Lưu", (d, w) -> {
                    File f = ScriptStore.save(this, name.getText().toString(),
                            editor.getText().toString());
                    log("đã lưu: " + f.getName(), GREEN);
                })
                .setNegativeButton("Huỷ", null)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
        }
        dialog.show();
    }
}
