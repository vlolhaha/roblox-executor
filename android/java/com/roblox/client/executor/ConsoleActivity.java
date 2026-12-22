// UI console của executor: menu kiểu DeltaX/KRNL (dark, card 2.5D, accent tím-xanh).
// Class này nằm trong classes2.dex được ghép vào APK Roblox đã patch.
package com.roblox.client.executor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ConsoleActivity extends Activity {
    private static Throwable sLoadError;

    static {
        try {
            System.loadLibrary("executor");
        } catch (Throwable t) {
            sLoadError = t;
        }
    }

    static native String nativeExecute(String script);

    // gắn hook sớm (gọi từ MenuBootstrap khi app khởi động)
    static native void nativePrepare();

    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;

    private static final int PURPLE = 0xFF8B5CF6;
    private static final int CYAN = 0xFF22D3EE;
    private static final int TEXT = 0xFFEDEDF2;
    private static final int MUTED = 0xFF8A8A9E;
    private static final int GREEN = 0xFF4ADE80;
    private static final int RED = 0xFFFF5C6C;
    private static final int ECHO = 0xFFB49CFF;
    private static final int MAX_LINES = 300;

    // Mọi script chạy tuần tự trên thread nền, không bao giờ trên UI thread.
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    private EditText editor;
    private LinearLayout outputList;
    private ScrollView outputScroll;
    private TextView runButton;
    private TextView statusLabel;
    private LinearLayout chips;
    private TextView scriptsCount;
    private Switch autoSwitch;
    private SharedPreferences prefs;
    private int pending;
    private TextView grantButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            buildUi();
            if (sLoadError != null) appendLine("loadLibrary lỗi: " + sLoadError, RED);
        } catch (Throwable t) {
            showFatal(t);
        }
    }

    private void buildUi() {
        prefs = getSharedPreferences("executor_ui", Context.MODE_PRIVATE);

        getWindow().setStatusBarColor(0xFF07070B);
        getWindow().setNavigationBarColor(0xFF07070B);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);

        int p = dp(14);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(p, p, p, p);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF0B0B12, 0xFF08080D}));
        setContentView(root);

        // ---------- Header ----------
        TextView title = new TextView(this);
        title.setText("ASYNCTAS");
        title.setTextSize(30);
        title.setIncludeFontPadding(false);
        title.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        root.addView(title);
        title.post(() -> title.getPaint().setShader(
                new LinearGradient(0, 0, Math.max(1, title.getWidth()), 0,
                        PURPLE, CYAN, Shader.TileMode.CLAMP)));

        TextView subtitle = new TextView(this);
        subtitle.setText("by @hhquan888 - Luau console trong Roblox");
        subtitle.setTextSize(12);
        subtitle.setTextColor(MUTED);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        subLp.topMargin = dp(3);
        root.addView(subtitle, subLp);

        View accent = new View(this);
        GradientDrawable accentBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{PURPLE, CYAN});
        accentBg.setCornerRadius(dp(2));
        accent.setBackground(accentBg);
        LinearLayout.LayoutParams accentLp = new LinearLayout.LayoutParams(dp(46), dp(3));
        accentLp.topMargin = dp(8);
        root.addView(accent, accentLp);

        // ---------- Quyền ghi thư mục Executor/ ----------
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            grantButton = new TextView(this);
            grantButton.setText("Chưa có quyền ghi Executor/ - bấm để cấp quyền");
            grantButton.setTextSize(11);
            grantButton.setTextColor(CYAN);
            grantButton.setPadding(0, dp(10), 0, 0);
            grantButton.setOnClickListener(v -> requestAllFilesAccess());
            root.addView(grantButton);
        }

        // ---------- Editor ----------
        LinearLayout editorCard = card();
        editorCard.addView(sectionLabel("SCRIPT"));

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
        editor.setHorizontallyScrolling(false);
        editor.setBackground(null);
        editor.setPadding(0, dp(8), 0, 0);
        editor.setMinLines(5);
        LinearLayout.LayoutParams editorLp = new LinearLayout.LayoutParams(MATCH, dp(140));
        editorCard.addView(editor, editorLp);
        LinearLayout.LayoutParams editorCardLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        editorCardLp.topMargin = dp(16);
        root.addView(editorCard, editorCardLp);

        // ---------- Hàng nút ----------
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        runButton = actionButton("Chạy", true);
        TextView clearButton = actionButton("Xoá log", false);
        TextView saveButton = actionButton("Lưu script", false);
        TextView menuButton = actionButton("Menu nổi", false);

        LinearLayout.LayoutParams runLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        runLp.rightMargin = dp(8);
        actions.addView(runButton, runLp);
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        clearLp.rightMargin = dp(8);
        actions.addView(clearButton, clearLp);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        saveLp.rightMargin = dp(8);
        actions.addView(saveButton, saveLp);
        actions.addView(menuButton, new LinearLayout.LayoutParams(0, dp(46), 1f));
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        actionsLp.topMargin = dp(12);
        root.addView(actions, actionsLp);

        runButton.setOnClickListener(v -> runScript(editor.getText().toString(), preview(editor.getText().toString())));
        clearButton.setOnClickListener(v -> {
            outputList.removeAllViews();
            appendLine("log đã xoá.", MUTED);
        });
        saveButton.setOnClickListener(v -> showSaveDialog());
        menuButton.setOnClickListener(v -> openFloatingMenu());

        // ---------- Script đã lưu ----------
        LinearLayout scriptsHead = new LinearLayout(this);
        scriptsHead.setOrientation(LinearLayout.HORIZONTAL);
        scriptsHead.setGravity(Gravity.CENTER_VERTICAL);
        scriptsHead.addView(sectionLabel("SCRIPT ĐÃ LƯU"), new LinearLayout.LayoutParams(0, WRAP, 1f));
        scriptsCount = new TextView(this);
        scriptsCount.setTextSize(11);
        scriptsCount.setTextColor(MUTED);
        scriptsCount.setGravity(Gravity.END);
        scriptsHead.addView(scriptsCount);
        LinearLayout.LayoutParams scriptsHeadLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        scriptsHeadLp.topMargin = dp(18);
        root.addView(scriptsHead, scriptsHeadLp);

        HorizontalScrollView chipScroll = new HorizontalScrollView(this);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, dp(8), 0, dp(2));
        chipScroll.addView(chips);
        root.addView(chipScroll);

        // ---------- Auto-exec ----------
        LinearLayout autoCard = card();
        autoCard.setOrientation(LinearLayout.HORIZONTAL);
        autoCard.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout autoTexts = new LinearLayout(this);
        autoTexts.setOrientation(LinearLayout.VERTICAL);
        autoCard.addView(autoTexts, new LinearLayout.LayoutParams(0, WRAP, 1f));

        TextView autoTitle = new TextView(this);
        autoTitle.setText("Auto-exec");
        autoTitle.setTextSize(14);
        autoTitle.setTextColor(TEXT);
        autoTitle.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        autoTexts.addView(autoTitle);

        TextView autoSub = new TextView(this);
        autoSub.setText("chạy mọi script trong autoexec/ khi mở app");
        autoSub.setTextSize(11);
        autoSub.setTextColor(MUTED);
        LinearLayout.LayoutParams autoSubLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        autoSubLp.topMargin = dp(2);
        autoTexts.addView(autoSub, autoSubLp);

        autoSwitch = new Switch(this);
        autoSwitch.setChecked(prefs.getBoolean("autoexec", false));
        autoSwitch.setThumbTintList(ColorStateList.valueOf(PURPLE));
        autoSwitch.setTrackTintList(ColorStateList.valueOf(0xFF2A2A3E));
        autoCard.addView(autoSwitch);

        LinearLayout.LayoutParams autoCardLp = new LinearLayout.LayoutParams(MATCH, WRAP);
        autoCardLp.topMargin = dp(14);
        root.addView(autoCard, autoCardLp);

        // ---------- Output ----------
        LinearLayout outputCard = card();
        LinearLayout.LayoutParams outputCardLp = new LinearLayout.LayoutParams(MATCH, 0, 1f);
        outputCardLp.topMargin = dp(14);
        root.addView(outputCard, outputCardLp);

        LinearLayout outHead = new LinearLayout(this);
        outHead.setOrientation(LinearLayout.HORIZONTAL);
        outHead.setGravity(Gravity.CENTER_VERTICAL);
        outHead.addView(sectionLabel("OUTPUT"), new LinearLayout.LayoutParams(0, WRAP, 1f));
        statusLabel = new TextView(this);
        statusLabel.setTextSize(11);
        statusLabel.setTextColor(MUTED);
        statusLabel.setGravity(Gravity.END);
        outHead.addView(statusLabel);
        outputCard.addView(outHead);

        outputScroll = new ScrollView(this);
        outputScroll.setFillViewport(true);
        outputList = new LinearLayout(this);
        outputList.setOrientation(LinearLayout.VERTICAL);
        outputScroll.addView(outputList, new ScrollView.LayoutParams(MATCH, WRAP));
        LinearLayout.LayoutParams outputScrollLp = new LinearLayout.LayoutParams(MATCH, 0, 1f);
        outputScrollLp.topMargin = dp(8);
        outputCard.addView(outputScroll, outputScrollLp);

        // ---------- Wiring ----------
        autoSwitch.setOnCheckedChangeListener((v, checked) -> {
            prefs.edit().putBoolean("autoexec", checked).apply();
            appendLine(checked ? "auto-exec: bật" : "auto-exec: tắt", MUTED);
        });

        refreshScripts();
        updateRunState();
        appendLine("sẵn sàng.", MUTED);
        appendLine("script: " + ScriptStore.scriptsDir(this).getAbsolutePath(), MUTED);

        // Hiệu ứng mở menu: fade + slide nhẹ.
        root.setAlpha(0f);
        root.setTranslationY(dp(20));
        root.animate().alpha(1f).translationY(0f)
                .setDuration(300)
                .setInterpolator(new DecelerateInterpolator())
                .start();

        root.postDelayed(this::maybeRunAutoexec, 450);
    }

    private boolean pendingOverlay;

    private void openFloatingMenu() {
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            pendingOverlay = true;
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        startService(new Intent(this, OverlayService.class));
        finish();
    }

    private void showFatal(Throwable t) {
        java.io.StringWriter sw = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(sw));
        TextView tv = new TextView(this);
        tv.setText("LỖI KHỞI ĐỘNG:\n\n" + sw);
        tv.setTextColor(RED);
        tv.setTextSize(10);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        ScrollView sc = new ScrollView(this);
        sc.addView(tv);
        setContentView(sc);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    // ---------- Chạy script ----------

    private void runScript(String src, String label) {
        if (src == null || src.trim().isEmpty()) {
            appendLine("không có script để chạy.", MUTED);
            return;
        }
        if (executor.isShutdown()) return;
        appendLine("> " + label, ECHO);
        pending++;
        updateRunState();
        final String script = src;
        executor.submit(() -> {
            String result;
            try {
                result = nativeExecute(script);
            } catch (Throwable t) {
                result = "error: " + t;
            }
            final String out = result;
            runOnUiThread(() -> {
                appendResult(out);
                pending--;
                updateRunState();
            });
        });
    }

    private void appendResult(String out) {
        if (out == null || out.trim().isEmpty()) {
            appendLine("(không có kết quả)", MUTED);
            return;
        }
        String s = out.trim();
        String lower = s.toLowerCase();
        boolean err = lower.startsWith("error") || lower.startsWith("lỗi") || lower.startsWith("loi")
                || lower.contains("stack traceback") || lower.contains("attempt to");
        appendLine(s, err ? RED : GREEN);
    }

    private void maybeRunAutoexec() {
        if (!autoSwitch.isChecked()) return;
        List<File> files = ScriptStore.list(ScriptStore.autoexecDir(this));
        if (files.isEmpty()) return;
        appendLine("auto-exec: " + files.size() + " script", ECHO);
        for (final File f : files) {
            runScript(ScriptStore.read(f), "autoexec: " + f.getName());
        }
    }

    private void updateRunState() {
        boolean idle = pending == 0;
        runButton.setEnabled(idle);
        runButton.setAlpha(idle ? 1f : 0.55f);
        statusLabel.setText(idle ? "sẵn sàng" : "đang chạy " + pending);
        statusLabel.setTextColor(idle ? MUTED : CYAN);
    }

    // ---------- Script đã lưu ----------

    @Override
    protected void onResume() {
        super.onResume();
        if (grantButton != null && Build.VERSION.SDK_INT >= 30
                && Environment.isExternalStorageManager()) {
            grantButton.setVisibility(View.GONE);
            refreshScripts();
        }
        if (pendingOverlay && (Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this))) {
            pendingOverlay = false;
            startService(new Intent(this, OverlayService.class));
            finish();
        }
    }

    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    private void refreshScripts() {
        chips.removeAllViews();
        List<File> files = ScriptStore.list(ScriptStore.scriptsDir(this));
        scriptsCount.setText(files.size() + " script");
        if (files.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("chưa có script nào - lưu script để hiện ở đây");
            empty.setTextSize(12);
            empty.setTextColor(MUTED);
            empty.setPadding(dp(2), dp(8), 0, dp(8));
            chips.addView(empty);
            return;
        }
        for (final File f : files) {
            String label = f.getName();
            if (label.endsWith(".lua")) label = label.substring(0, label.length() - 4);

            TextView chip = new TextView(this);
            chip.setText(label);
            chip.setTextSize(12);
            chip.setTextColor(TEXT);
            chip.setTypeface(Typeface.MONOSPACE);
            chip.setPadding(dp(14), dp(9), dp(14), dp(9));

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF1B1B26);
            bg.setCornerRadius(dp(999));
            bg.setStroke(Math.max(1, dp(1)), 0xFF2E2E42);
            chip.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, null));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
            lp.rightMargin = dp(8);
            chips.addView(chip, lp);

            chip.setOnClickListener(v -> editor.setText(ScriptStore.read(f)));
            chip.setOnLongClickListener(v -> {
                confirmDelete(f);
                return true;
            });
        }
    }

    private void showSaveDialog() {
        final EditText name = new EditText(this);
        name.setHint("tên script");
        name.setSingleLine(true);
        name.setTextColor(TEXT);
        name.setHintTextColor(MUTED);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = dp(12);
        name.setPadding(pad, pad, pad, pad);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Lưu script")
                .setView(name)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Lưu", null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(PURPLE);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(MUTED);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String n = name.getText().toString().trim();
                if (n.isEmpty()) {
                    name.setError("nhập tên script");
                    return;
                }
                File f = ScriptStore.save(ConsoleActivity.this, n, editor.getText().toString());
                dialog.dismiss();
                refreshScripts();
                appendLine("đã lưu: " + f.getName(), GREEN);
            });
        });
        dialog.show();
    }

    private void confirmDelete(final File f) {
        new AlertDialog.Builder(this)
                .setTitle("Xoá script")
                .setMessage(f.getName() + "?")
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Xoá", (d, w) -> {
                    ScriptStore.delete(f);
                    refreshScripts();
                    appendLine("đã xoá: " + f.getName(), MUTED);
                })
                .show();
    }

    // ---------- Output ----------

    private void appendLine(final String text, final int color) {
        TextView line = new TextView(this);
        line.setText(text);
        line.setTextSize(12);
        line.setTextColor(color);
        line.setTypeface(Typeface.MONOSPACE);
        line.setLineSpacing(dp(2), 1f);
        line.setTextIsSelectable(true);
        line.setPadding(0, dp(2), 0, dp(2));
        outputList.addView(line, new LinearLayout.LayoutParams(MATCH, WRAP));

        // Fade/slide nhẹ cho dòng mới.
        line.setAlpha(0f);
        line.setTranslationY(dp(6));
        line.animate().alpha(1f).translationY(0f).setDuration(200).start();

        while (outputList.getChildCount() > MAX_LINES) {
            outputList.removeViewAt(0);
        }
        outputScroll.post(() -> outputScroll.fullScroll(View.FOCUS_DOWN));
    }

    // ---------- View helpers ----------

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF181820, 0xFF101016});
        bg.setCornerRadius(dp(18));
        bg.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        c.setBackground(bg);
        c.setElevation(dp(6));
        int p = dp(14);
        c.setPadding(p, p, p, p);
        return c;
    }

    private TextView sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(10);
        t.setLetterSpacing(0.18f);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        t.setTextColor(0xFF9C8CFF);
        return t;
    }

    private TextView actionButton(String text, boolean primary) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        b.setGravity(Gravity.CENTER);

        GradientDrawable content = primary
                ? new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{PURPLE, CYAN})
                : new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF1E1E2A, 0xFF181822});
        content.setCornerRadius(dp(14));
        if (!primary) content.setStroke(Math.max(1, dp(1)), 0xFF2E2E42);

        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(primary ? 0x66FFFFFF : 0x33FFFFFF), content, null));
        b.setTextColor(primary ? 0xFF0B0B12 : TEXT);
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    private String preview(String src) {
        String s = src.trim();
        int nl = s.indexOf('\n');
        if (nl >= 0) s = s.substring(0, nl).trim();
        if (s.length() > 42) s = s.substring(0, 42) + "...";
        return s.isEmpty() ? "chạy script từ editor" : s;
    }
}
