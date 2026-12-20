package com.roblox.client.executor;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.ViewGroup;

// Gắn FloatingMenu thẳng vào Activity của Roblox khi resume
// (giống Delta: menu nằm trong cửa sổ game, không cần quyền overlay).
class MenuAttacher implements Application.ActivityLifecycleCallbacks {

    private Activity attached;

    static boolean isGameActivity(Activity a) {
        String name = a.getClass().getName();
        return name.contains("MainGame") || name.contains("NativeMain")
                || name.contains("GameActivity") || name.contains("ConsoleActivity");
    }

    @Override
    public void onActivityResumed(Activity a) {
        if (a == attached || !isGameActivity(a)) return;
        attached = a;
        a.runOnUiThread(() -> {
            try {
                ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
                FloatingMenu menu = new FloatingMenu(a);
                decor.addView(menu, new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
            } catch (Throwable ignored) {
            }
        });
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
