package com.roblox.client.executor;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

// Gắn FloatingMenu vào Activity của Roblox (kiểu Delta) và chỉ HIỆN khi đã vào
// trải nghiệm - nhận diện bằng SurfaceView/TextureView của khung hình 3D.
class MenuAttacher implements Application.ActivityLifecycleCallbacks {

    private Activity attached;
    private FloatingMenu menu;

    static boolean isHostActivity(Activity a) {
        String name = a.getClass().getName();
        // gắn cả 2 activity chính của Roblox để chắc chắn có menu trong trải nghiệm
        return name.contains("MainGameActivity") || name.contains("ActivityNativeMain")
                || name.contains("ConsoleActivity");
    }

    private void attachTo(final Activity a) {
        a.runOnUiThread(() -> {
            try {
                final ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
                if (menu == null || menu.getContext() != a) {
                    if (menu != null && menu.getParent() instanceof ViewGroup) {
                        ((ViewGroup) menu.getParent()).removeView(menu);
                    }
                    menu = new FloatingMenu(a);
                    decor.addView(menu, new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                    ExecLog.w(a, "menu created");
                    decor.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                        if (attached == a && menu != null && menu.getParent() == null) {
                            decor.addView(menu, new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                        }
                    });
                } else if (menu.getParent() == null) {
                    decor.addView(menu, new ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
                }
                menu.setVisibility(View.VISIBLE);
                ExecLog.w(a, "attach ok");
            } catch (Throwable t) {
                ExecLog.w(a, "attach fail", t);
            }
        });
    }

    @Override
    public void onActivityResumed(Activity a) {
        ExecLog.w(a, "resume " + a.getClass().getName());
        if (!isHostActivity(a)) return;
        attached = a;
        attachTo(a);
    }

    @Override
    public void onActivityCreated(Activity a, Bundle b) {
    }

    @Override
    public void onActivityStarted(Activity a) {
    }

    @Override
    public void onActivityPaused(Activity a) {
    }

    @Override
    public void onActivityStopped(Activity a) {
    }

    @Override
    public void onActivitySaveInstanceState(Activity a, Bundle b) {
    }

    @Override
    public void onActivityDestroyed(Activity a) {
        if (a == attached) attached = null;
    }
}
