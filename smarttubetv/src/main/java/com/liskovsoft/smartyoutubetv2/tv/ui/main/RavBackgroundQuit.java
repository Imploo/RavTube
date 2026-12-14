package com.liskovsoft.smartyoutubetv2.tv.ui.main;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.misc.BackgroundPlaybackService;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.prefs.RemoteControlData;

import java.util.ArrayList;
import java.util.List;

/**
 * RavTube closes itself after {@link #QUIT_MS} out of sight. On the TV (2.8 GB) it kept 220-420 MB while another
 * app was in front, and the TV started swapping: other apps (RavReddit) got stuck for seconds.
 * Not while playback goes on in the background. With "remote control" on (cast from a phone) only the screens
 * close: the process (and its small listening service) stays, so the phone can still reach it.
 */
final class RavBackgroundQuit implements Application.ActivityLifecycleCallbacks {
    private static final String TAG = "RavBackgroundQuit";
    private static final long QUIT_MS = 5 * 60 * 1000;

    private final Application mApp;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final List<Activity> mAlive = new ArrayList<>();
    private int mStarted;
    private final Runnable mQuit = this::quit;

    private RavBackgroundQuit(Application app) {
        mApp = app;
    }

    static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new RavBackgroundQuit(app));
    }

    private void quit() {
        if (mStarted > 0) return;
        if (BackgroundPlaybackService.sRunning) { // playing in the background: ask again later
            mMain.postDelayed(mQuit, QUIT_MS);
            return;
        }
        if (RemoteControlData.instance(mApp).isRemoteListeningEnabled()) {
            Log.d(TAG, "out of sight for a while: closing the screens (remote control stays reachable)");
            for (Activity a : new ArrayList<>(mAlive)) {
                if (a instanceof MotherActivity) {
                    ViewManager.instance(mApp).properlyFinishTheApp(a);
                    return;
                }
            }
            for (Activity a : new ArrayList<>(mAlive)) a.finish();
            return;
        }
        Log.d(TAG, "out of sight for a while: closing");
        for (Activity a : new ArrayList<>(mAlive)) a.finishAndRemoveTask();
        mMain.postDelayed(() -> { if (mStarted == 0) Process.killProcess(Process.myPid()); }, 1000);
    }

    @Override public void onActivityStarted(Activity a) { mStarted++; mMain.removeCallbacks(mQuit); }
    @Override public void onActivityStopped(Activity a) {
        if (--mStarted <= 0) { mStarted = 0; mMain.removeCallbacks(mQuit); mMain.postDelayed(mQuit, QUIT_MS); }
    }
    @Override public void onActivityCreated(Activity a, Bundle b) { mAlive.add(a); }
    @Override public void onActivityDestroyed(Activity a) { mAlive.remove(a); }
    @Override public void onActivityResumed(Activity a) { }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
}
