package com.roblox.client.executor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Menu nổi kiểu KRNL cho executor: bong bóng ⚡ kéo được, panel tối 3 tab
// (Script / Log / Cài đặt). Gắn thẳng vào decor view của Activity - không cần
// quyền overlay, không AndroidX.
public class FloatingMenu extends FrameLayout {

    private static final int BG_TOP = 0xFF0B0B12;
    private static final int BG_BOTTOM = 0xFF12121C;
    private static final int CARD = 0xFF15151F;
    private static final int TEXT = 0xFFEDEDF2;
    private static final int MUTED = 0xFF8A8A9E;
    private static final int DIM = 0xFF5A5A6E;
    private static final int PURPLE = 0xFF8B5CF6;
    private static final int BLURPLE = 0xFF5865F2;
    private static final int CYAN = 0xFF22D3EE;
    private static final int GREEN = 0xFF4ADE80;
    private static final int RED = 0xFFFF5C6C;
    private static final int ECHO = 0xFFB49CFF;
    private static final int MAX_LOG_LINES = 200;

    private final Activity activity;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final TextView[] tabs = new TextView[3];
    private final View[] pages = new View[3];

    private View bubble;
    private LinearLayout panel;
    private ScrollView panelScroll;
    private boolean panelVisible;

    private EditText editor;
    private TextView runButton;
    private TextView status;

    private LinearLayout logList;
    private ScrollView logScroll;
    private View headerBar;

    private Switch autoSwitch;
    private SharedPreferences prefs;

    private int pending;

    public FloatingMenu(Activity activity) {
        super(activity);
        this.activity = activity;
        setClipChildren(false);
        setClipToPadding(false);
        prefs = activity.getSharedPreferences("executor_ui", Context.MODE_PRIVATE);

        panel = buildPanel();
        bubble = buildBubble();
        // bọc panel trong ScrollView để không bị đẩy khỏi màn hình (nhất là màn ngang)
        panelScroll = new ScrollView(activity);
        panelScroll.setFillViewport(true);
        panelScroll.addView(panel);
        FrameLayout.LayoutParams scrollLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        scrollLp.topMargin = dp(8);
        panelScroll.setLayoutParams(scrollLp);
        addView(panelScroll);
        addView(bubble);
        panelScroll.setVisibility(GONE);
        // kéo panel bằng header để tránh vùng topbar của Roblox
        makeDraggable(headerBar, panelScroll);

        log("ASYNCTAS sẵn sàng. (build 4: attach cả 2 activity)", MUTED);
        log("script: " + ScriptStore.scriptsDir(activity).getAbsolutePath(), MUTED);
        String dump = ExecLog.dump();
        if (!dump.isEmpty()) {
            for (String line : dump.split("\n")) log(line, MUTED);
        }
    }

    // ---------- tiện ích ----------

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private GradientDrawable gradient(GradientDrawable.Orientation orientation,
            int[] colors, float radius) {
        GradientDrawable g = new GradientDrawable(orientation, colors);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView t = new TextView(activity);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView sectionLabel(String value) {
        TextView t = text(value, 10, 0xFF9C8CFF, true);
        t.setLetterSpacing(0.18f);
        return t;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(activity);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    // ---------- bong bóng nổi ----------

    private View buildBubble() {
        TextView b = new TextView(activity);
        b.setText("⚡");
        b.setTextSize(22);
        b.setTextColor(0xFFFFFFFF);
        b.setGravity(Gravity.CENTER);
        b.setContentDescription("Mở menu executor");
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{PURPLE, BLURPLE});
        bg.setShape(GradientDrawable.OVAL);
        b.setBackground(bg);
        b.setElevation(dp(30));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(52), dp(52));
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = dp(14);
        lp.topMargin = dp(40);
        b.setLayoutParams(lp);

        b.setOnTouchListener(new OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) v.getLayoutParams();
                switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = p.leftMargin;
                    startY = p.topMargin;
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    int dx = (int) (e.getRawX() - downX);
                    int dy = (int) (e.getRawY() - downY);
                    if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) moved = true;
                    int maxX = Math.max(0, getWidth() - v.getWidth());
                    int maxY = Math.max(0, getHeight() - v.getHeight());
                    p.leftMargin = Math.max(0, Math.min(maxX, startX + dx));
                    p.topMargin = Math.max(0, Math.min(maxY, startY + dy));
                    v.setLayoutParams(p);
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
        return b;
    }

    // ---------- panel ----------

    private LinearLayout buildPanel() {
        LinearLayout root = column();
        root.setPadding(dp(16), dp(16), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{BG_TOP, BG_BOTTOM});
        bg.setCornerRadius(dp(20));
        bg.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        root.setBackground(bg);
        root.setElevation(dp(24));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = dp(12);
        lp.rightMargin = dp(12);
        root.setLayoutParams(lp);

        View header = buildHeader();
        root.addView(header);
        this.headerBar = header;

        View accent = new View(activity);
        accent.setBackground(gradient(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{PURPLE, BLURPLE, CYAN}, 999));
        LinearLayout.LayoutParams accentLp = new LinearLayout.LayoutParams(dp(52), dp(2));
        accentLp.topMargin = dp(12);
        root.addView(accent, accentLp);

        LinearLayout tabRow = new LinearLayout(activity);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tabRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tabRowLp.topMargin = dp(12);
        root.addView(tabRow, tabRowLp);

        String[] names = {"Script", "Log", "Cài đặt"};
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            TextView pill = text(names[i], 12, MUTED, true);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(10), dp(8), dp(10), dp(8));
            pill.setOnClickListener(v -> selectTab(index));
            LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            if (i < names.length - 1) pillLp.rightMargin = dp(8);
            tabRow.addView(pill, pillLp);
            tabs[i] = pill;
        }

        LinearLayout host = column();
        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hostLp.topMargin = dp(12);
        root.addView(host, hostLp);

        pages[0] = buildScriptTab();
        pages[1] = buildLogTab();
        pages[2] = buildSettingsTab();
        for (View p : pages) {
            host.addView(p);
            p.setVisibility(GONE);
        }

        selectTab(0);
        return root;
    }

    private View buildHeader() {
        LinearLayout head = new LinearLayout(activity);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView logo = text("A", 18, 0xFFFFFFFF, true);
        logo.setGravity(Gravity.CENTER);
        GradientDrawable logoBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{PURPLE, BLURPLE});
        logoBg.setShape(GradientDrawable.OVAL);
        logo.setBackground(logoBg);
        logo.setElevation(dp(4));
        head.addView(logo, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titles = column();
        LinearLayout.LayoutParams titlesLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titlesLp.leftMargin = dp(10);
        head.addView(titles, titlesLp);

        TextView title = text("ASYNCTAS", 17, TEXT, true);
        title.setLetterSpacing(0.06f);
        titles.addView(title);
        titles.addView(text("by @hhquan888", 11, MUTED, false));

        TextView hide = text("−", 22, MUTED, true);
        hide.setGravity(Gravity.CENTER);
        hide.setContentDescription("Thu nhỏ menu");
        hide.setBackground(rounded(0x14FFFFFF, 999));
        hide.setOnClickListener(v -> closePanel());
        head.addView(hide, new LinearLayout.LayoutParams(dp(34), dp(34)));

        return head;
    }

    // ---------- tab Script ----------

    private View buildScriptTab() {
        LinearLayout tab = column();

        editor = new EditText(activity);
        editor.setHint("script Luau...");
        editor.setHintTextColor(DIM);
        editor.setTextColor(TEXT);
        editor.setTextSize(13);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        // không cho Android mở khung nhập fullscreen/extract
        editor.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_FULLSCREEN);
        editor.setHorizontallyScrolling(false);
        editor.setBackground(rounded(CARD, 12));
        editor.setPadding(dp(12), dp(10), dp(12), dp(10));
        editor.setMinLines(4);
        tab.addView(editor, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(130)));

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(10);
        tab.addView(actions, actionsLp);

        runButton = actionButton("Chạy", true);
        TextView clearButton = actionButton("Xoá", false);
        TextView saveButton = actionButton("Lưu", false);
        actions.addView(runButton, buttonLp(true));
        actions.addView(clearButton, buttonLp(true));
        actions.addView(saveButton, buttonLp(false));

        runButton.setOnClickListener(v -> runScript(editor.getText().toString()));
        clearButton.setOnClickListener(v -> {
            editor.setText("");
            log("đã xoá editor.", MUTED);
        });
        saveButton.setOnClickListener(v -> saveScript());

        status = text("sẵn sàng", 10, MUTED, false);
        status.setTypeface(Typeface.MONOSPACE);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = dp(8);
        tab.addView(status, statusLp);

        return tab;
    }

    // ---------- tab Log ----------

    private View buildLogTab() {
        LinearLayout tab = column();

        LinearLayout head = new LinearLayout(activity);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(sectionLabel("NHẬT KÝ"), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView clear = text("Xoá log", 11, MUTED, true);
        clear.setPadding(dp(8), dp(2), dp(2), dp(2));
        clear.setOnClickListener(v -> logList.removeAllViews());
        head.addView(clear);
        tab.addView(head);

        logScroll = new ScrollView(activity);
        logScroll.setFillViewport(true);
        logScroll.setBackground(rounded(CARD, 12));
        logScroll.setPadding(dp(10), dp(8), dp(10), dp(8));

        logList = column();
        logScroll.addView(logList, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(210));
        scrollLp.topMargin = dp(8);
        tab.addView(logScroll, scrollLp);

        return tab;
    }

    // ---------- tab Cài đặt ----------

    private View buildSettingsTab() {
        LinearLayout tab = column();

        LinearLayout autoCard = new LinearLayout(activity);
        autoCard.setOrientation(LinearLayout.HORIZONTAL);
        autoCard.setGravity(Gravity.CENTER_VERTICAL);
        autoCard.setBackground(rounded(CARD, 12));
        autoCard.setPadding(dp(12), dp(12), dp(10), dp(12));

        LinearLayout autoTexts = column();
        autoCard.addView(autoTexts, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        autoTexts.addView(text("Auto-exec", 14, TEXT, true));

        TextView autoSub = text("chạy mọi script trong autoexec/ khi mở app", 11, MUTED, false);
        LinearLayout.LayoutParams autoSubLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        autoSubLp.topMargin = dp(2);
        autoTexts.addView(autoSub, autoSubLp);

        autoSwitch = new Switch(activity);
        autoSwitch.setChecked(prefs.getBoolean("autoexec", false));
        autoSwitch.setThumbTintList(ColorStateList.valueOf(PURPLE));
        autoSwitch.setTrackTintList(ColorStateList.valueOf(0xFF2A2A3E));
        autoSwitch.setOnCheckedChangeListener((v, checked) -> {
            prefs.edit().putBoolean("autoexec", checked).apply();
            log(checked ? "auto-exec: bật" : "auto-exec: tắt", MUTED);
        });
        autoCard.addView(autoSwitch);
        tab.addView(autoCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView pathLabel = sectionLabel("THƯ MỤC SCRIPT");
        LinearLayout.LayoutParams pathLabelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pathLabelLp.topMargin = dp(12);
        tab.addView(pathLabel, pathLabelLp);

        TextView path = text(ScriptStore.scriptsDir(activity).getAbsolutePath(), 11, TEXT, false);
        path.setTypeface(Typeface.MONOSPACE);
        path.setTextIsSelectable(true);
        path.setBackground(rounded(CARD, 12));
        path.setPadding(dp(10), dp(9), dp(10), dp(9));
        LinearLayout.LayoutParams pathLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pathLp.topMargin = dp(6);
        tab.addView(path, pathLp);

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        actionsLp.topMargin = dp(12);
        tab.addView(actions, actionsLp);

        TextView console = actionButton("Mở console", true);
        TextView close = actionButton("Đóng menu", false);
        actions.addView(console, buttonLp(true));
        actions.addView(close, buttonLp(false));

        console.setOnClickListener(v -> {
            try {
                activity.startActivity(new Intent(activity, ConsoleActivity.class));
            } catch (Throwable t) {
                log("không mở được console: " + t, RED);
                ExecLog.w(activity, "open console fail", t);
            }
        });
        close.setOnClickListener(v -> closePanel());

        return tab;
    }

    // ---------- nút ----------

    private LinearLayout.LayoutParams buttonLp(boolean withGap) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        if (withGap) lp.rightMargin = dp(8);
        return lp;
    }

    private TextView actionButton(String label, boolean primary) {
        TextView b = text(label, 13, primary ? 0xFF0B0B12 : TEXT, true);
        b.setGravity(Gravity.CENTER);
        GradientDrawable content = primary
                ? gradient(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{PURPLE, BLURPLE}, 12)
                : rounded(0xFF1D1D2A, 12);
        if (!primary) content.setStroke(Math.max(1, dp(1)), 0xFF2E2E42);
        b.setBackground(new RippleDrawable(
                ColorStateList.valueOf(primary ? 0x66FFFFFF : 0x33FFFFFF), content, null));
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    // ---------- tab / panel ----------

    private void selectTab(int index) {
        for (int i = 0; i < 3; i++) {
            boolean active = i == index;
            if (pages[i] != null) {
                pages[i].setVisibility(active ? VISIBLE : GONE);
                if (active) {
                    pages[i].setAlpha(0f);
                    pages[i].animate().alpha(1f).setDuration(150).start();
                }
            }
            TextView pill = tabs[i];
            if (pill == null) continue;
            if (active) {
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{0x338B5CF6, 0x335865F2});
                g.setCornerRadius(dp(999));
                g.setStroke(Math.max(1, dp(1)), 0x558B5CF6);
                pill.setBackground(g);
                pill.setTextColor(0xFFFFFFFF);
            } else {
                pill.setBackground(rounded(0x00000000, 999));
                pill.setTextColor(MUTED);
            }
        }
        if (index == 1) scrollLogToBottom();
    }

    private void scrollLogToBottom() {
        if (logScroll == null) return;
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void makeDraggable(View handle, View target) {
        if (handle == null) return;
        handle.setOnTouchListener(new OnTouchListener() {
            float downX, downY;
            int startLeft, startTop;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) target.getLayoutParams();
                switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startLeft = lp.leftMargin;
                    startTop = lp.topMargin;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    lp.leftMargin = Math.max(0, (int) (startLeft + e.getRawX() - downX));
                    lp.topMargin = Math.max(0, (int) (startTop + e.getRawY() - downY));
                    target.setLayoutParams(lp);
                    return true;
                default:
                    return false;
                }
            }
        });
    }

    private void togglePanel() {
        if (panelVisible) closePanel();
        else openPanel();
    }

    private void openPanel() {
        panelVisible = true;
        panelScroll.setVisibility(VISIBLE);
        panelScroll.setAlpha(0f);
        panelScroll.setScaleX(0.96f);
        panelScroll.setScaleY(0.96f);
        panelScroll.post(() -> {
            if (!panelVisible) return;
            panelScroll.setPivotX(panelScroll.getWidth() / 2f);
            panelScroll.setPivotY(0f);
            panelScroll.animate()
                    .alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(180)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        });
    }

    private void closePanel() {
        if (!panelVisible) return;
        panelVisible = false;
        panelScroll.animate()
                .alpha(0f).scaleX(0.96f).scaleY(0.96f)
                .setDuration(130)
                .withEndAction(() -> panelScroll.setVisibility(GONE))
                .start();
    }

    // ---------- chạy script ----------

    private void runScript(String src) {
        if (src == null || src.trim().isEmpty()) {
            log("không có script để chạy.", MUTED);
            return;
        }
        if (executor.isShutdown()) return;
        final String script = src;
        String first = script.trim().split("\n", 2)[0];
        if (first.length() > 80) first = first.substring(0, 80) + "...";
        log("> " + first, ECHO);
        ExecLog.w(activity, "chạy script (" + script.length() + " ký tự)");

        pending++;
        updateRunState();
        executor.submit(() -> {
            String result;
            try {
                result = ConsoleActivity.nativeExecute(script);
            } catch (Throwable t) {
                result = "error: " + t;
                ExecLog.w(activity, "nativeExecute lỗi", t);
            }
            final String out = result;
            ui.post(() -> {
                appendResult(out);
                pending--;
                updateRunState();
            });
        });
    }

    private void appendResult(String out) {
        if (out == null || out.trim().isEmpty()) {
            log("(không có kết quả)", MUTED);
            return;
        }
        String s = out.trim();
        log(s, isError(s) ? RED : GREEN);
    }

    private static boolean isError(String out) {
        if (out == null) return false;
        String s = out.toLowerCase();
        return s.startsWith("error") || s.startsWith("[lỗi") || s.startsWith("[loi")
                || s.contains("attempt to") || s.contains("stack traceback");
    }

    private void updateRunState() {
        boolean idle = pending == 0;
        if (runButton != null) {
            runButton.setEnabled(idle);
            runButton.setAlpha(idle ? 1f : 0.55f);
        }
        if (status != null) {
            status.setText(idle ? "sẵn sàng" : "đang chạy " + pending + " script...");
            status.setTextColor(idle ? MUTED : CYAN);
        }
    }

    // ---------- log ----------

    private void log(final String line, final int color) {
        Runnable task = () -> {
            if (logList == null) return;
            TextView tv = new TextView(activity);
            tv.setText(line);
            tv.setTextSize(11);
            tv.setTextColor(color);
            tv.setTypeface(Typeface.MONOSPACE);
            tv.setTextIsSelectable(true);
            tv.setLineSpacing(dp(2), 1f);
            tv.setPadding(0, dp(2), 0, dp(2));
            logList.addView(tv, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            tv.setAlpha(0f);
            tv.animate().alpha(1f).setDuration(160).start();
            while (logList.getChildCount() > MAX_LOG_LINES) logList.removeViewAt(0);
            scrollLogToBottom();
        };
        if (Looper.myLooper() == Looper.getMainLooper()) task.run();
        else ui.post(task);
    }

    // ---------- lưu script ----------

    private void saveScript() {
        final EditText name = new EditText(activity);
        name.setHint("tên script");
        name.setHintTextColor(DIM);
        name.setTextColor(TEXT);
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        int pad = dp(12);
        name.setPadding(pad, pad, pad, pad);

        final AlertDialog dialog = new AlertDialog.Builder(activity)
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
                File f = ScriptStore.save(activity, n, editor.getText().toString());
                ExecLog.w(activity, "lưu script: " + f.getName());
                dialog.dismiss();
                log("đã lưu: " + f.getName(), GREEN);
            });
        });
        dialog.show();
    }
}
