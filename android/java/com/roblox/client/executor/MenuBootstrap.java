package com.roblox.client.executor;

import android.app.Activity;
import android.view.ViewGroup;

// Được gọi từ smali đã patch trong MainGameActivity.onCreate / ActivityNativeMain.onCreate
// (giống Delta gọi Loader.startLib). Gắn menu sau khi onCreate chạy xong.
public final class MenuBootstrap {
    private MenuBootstrap() {}

    public static void attach(final Activity a) {
        if (a == null) return;
        a.runOnUiThread(() -> {
            try {
                final ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
                decor.post(() -> {
                    try {
                        for (int i = 0; i < decor.getChildCount(); ++i) {
                            if (decor.getChildAt(i) instanceof FloatingMenu) return;
                        }
                        decor.addView(new FloatingMenu(a), new ViewGroup.LayoutParams(-1, -1));
                        ExecLog.w(a, "bootstrap attached: " + a.getClass().getName());
                    } catch (Throwable t) {
                        ExecLog.w(a, "bootstrap fail", t);
                    }
                });
            } catch (Throwable t) {
                ExecLog.w(a, "bootstrap outer fail", t);
            }
        });
    }
}
