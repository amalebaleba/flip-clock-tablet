package com.minimal.flipclock;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;

public class MainActivity extends Activity {

    private FlipClockView clockView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean receiverRegistered = false;

    private final Runnable minuteTicker = new Runnable() {
        @Override
        public void run() {
            if (clockView != null) {
                clockView.updateTime(true);
            }
            scheduleNextMinuteTick();
        }
    };

    private final BroadcastReceiver timeChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (clockView != null) {
                clockView.updateTime(true);
            }
            scheduleNextMinuteTick();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 屏幕常亮
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        clockView = new FlipClockView(this);
        setContentView(clockView);

        applyImmersiveMode();
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersiveMode();

        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_DATE_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            registerReceiver(timeChangeReceiver, filter);
            receiverRegistered = true;
        }

        if (clockView != null) {
            clockView.updateTime(false);
        }
        scheduleNextMinuteTick();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(minuteTicker);
        if (receiverRegistered) {
            unregisterReceiver(timeChangeReceiver);
            receiverRegistered = false;
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersiveMode();
        }
    }

    private void scheduleNextMinuteTick() {
        handler.removeCallbacks(minuteTicker);
        long now = System.currentTimeMillis();
        long delayMs = 60_000L - (now % 60_000L) + 25L;
        handler.postDelayed(minuteTicker, delayMs);
    }

    private void applyImmersiveMode() {
        View decorView = getWindow().getDecorView();
        decorView.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
        );
    }
}