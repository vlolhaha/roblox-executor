package com.roblox.client.executor;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;

// Được gọi từ smali đã patch trong MainGameActivity.onCreate / ActivityNativeMain.onCreate
// (giống Delta gọi Loader.startLib). Gắn menu và chỉ hiện khi đang ở trải nghiệm.
public final class MenuBootstrap {
    private MenuBootstrap() {}

    public static void attach(final Activity a) {
        if (a == null) return;
        // gắn hook sớm để bắt state trước khi người dùng mở menu
        new Thread(() -> {
            try {
                ConsoleActivity.nativePrepare();
            } catch (Throwable ignored) {
            }
        }, "asynctas-prepare").start();
        a.runOnUiThread(() -> {
            try {
                final ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
                decor.post(() -> {
                    try {
                        FloatingMenu menu = null;
                        for (int i = 0; i < decor.getChildCount(); ++i) {
                            if (decor.getChildAt(i) instanceof FloatingMenu) {
                                menu = (FloatingMenu) decor.getChildAt(i);
                                break;
                            }
                        }
                        if (menu == null) {
                            menu = new FloatingMenu(a);
                            decor.addView(menu, new ViewGroup.LayoutParams(-1, -1));
                            ExecLog.w(a, "bootstrap attached: " + a.getClass().getName());
                        }
                        updateVisibility(a, menu);
                        final FloatingMenu m = menu;
                        decor.getViewTreeObserver()
                                .addOnGlobalLayoutListener(() -> updateVisibility(a, m));
                    } catch (Throwable t) {
                        ExecLog.w(a, "bootstrap fail", t);
                    }
                });
            } catch (Throwable t) {
                ExecLog.w(a, "bootstrap outer fail", t);
            }
        });
    }

    // Chỉ hiện trong trải nghiệm: màn hình chính của Roblox là UI thường
    // (không immersive, không landscape); trong game thì ngược lại.
    static void updateVisibility(Activity a, FloatingMenu menu) {
        try {
            boolean show;
            if (a.getClass().getName().contains("ConsoleActivity")) {
                show = true; // APK test độc lập
            } else {
                View decor = a.getWindow().getDecorView();
                int flags = decor.getSystemUiVisibility();
                boolean immersive = (flags & (View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)) != 0;
                boolean landscape = a.getResources().getConfiguration().orientation
                        == Configuration.ORIENTATION_LANDSCAPE;
                show = immersive || landscape;
            }
            menu.setVisibility(show ? View.VISIBLE : View.GONE);
        } catch (Throwable ignored) {
        }
    }
}
