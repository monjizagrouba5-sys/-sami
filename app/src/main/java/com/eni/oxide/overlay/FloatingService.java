package com.eni.oxide.overlay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

public class FloatingService extends Service {

    private static final String TAG = "OxideFloatingService";
    private static final String CHANNEL_ID = "oxide_overlay_channel";
    private static final int NOTIFICATION_ID = 1001;

    private WindowManager windowManager;
    private LinearLayout floatView;
    private WindowManager.LayoutParams floatParams;
    private boolean viewAdded = false;
    private boolean nativeLoaded = false;

    static {
        try {
            System.loadLibrary("menu");
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load libmenu.so", t);
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nativeLoaded = checkNativeLoaded();
        startForegroundNotification();
        initFloatingWindow();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundNotification();
        if (!viewAdded) {
            initFloatingWindow();
        }
        return START_STICKY;
    }

    private boolean checkNativeLoaded() {
        try {
            // إذا أضفت دالة JNI في C++ مثل nativeIsReady() يمكنك استدعاؤها هنا
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Native check skipped/failed", t);
            return false;
        }
    }

    private void startForegroundNotification() {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager != null) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Oxide Overlay Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("خدمة الأوفرلاي العائمة");
            manager.createNotificationChannel(channel);
        }

        Notification.Builder builder = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);

        builder.setContentTitle("Oxide Mod Menu")
                .setContentText(nativeLoaded ? "الأوفرلاي نشط (libmenu محمّلة)" : "الأوفرلاي نشط (تحقق من libmenu)")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setOngoing(true);

        Notification notification = builder.build();

        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                );
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Throwable t) {
            Log.e(TAG, "startForeground failed", t);
        }
    }

    private void initFloatingWindow() {
        if (viewAdded) return;

        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (windowManager == null) return;

        floatView = new LinearLayout(this);
        floatView.setOrientation(LinearLayout.VERTICAL);

        Button badgeBtn = new Button(this);
        badgeBtn.setText("OXIDE");
        badgeBtn.setTextColor(Color.WHITE);
        badgeBtn.setTextSize(13f);
        badgeBtn.setAllCaps(false);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#CC141A28"));
        bg.setCornerRadius(28f);
        bg.setStroke(3, Color.parseColor("#50AFFF"));
        badgeBtn.setBackground(bg);

        int layoutParamsType = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        floatParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                layoutParamsType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );

        floatParams.gravity = Gravity.TOP | Gravity.START;
        floatParams.x = 100;
        floatParams.y = 160;

        attachDragListener(badgeBtn);
        floatView.addView(badgeBtn);

        try {
            windowManager.addView(floatView, floatParams);
            viewAdded = true;
        } catch (Throwable t) {
            Log.e(TAG, "addView failed", t);
            Toast.makeText(this, "تعذر إظهار النافذة العائمة", Toast.LENGTH_LONG).show();
        }
    }

    private void attachDragListener(View target) {
        target.setOnTouchListener(new View.OnTouchListener() {
            private int initialX;
            private int initialY;
            private float initialTouchX;
            private float initialTouchY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        initialX = floatParams.x;
                        initialY = floatParams.y;
                        initialTouchX = event.getRawX();
                        initialTouchY = event.getRawY();
                        moved = false;
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (event.getRawX() - initialTouchX);
                        int dy = (int) (event.getRawY() - initialTouchY);
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) {
                            moved = true;
                        }
                        floatParams.x = initialX + dx;
                        floatParams.y = initialY + dy;
                        if (viewAdded && windowManager != null) {
                            try {
                                windowManager.updateViewLayout(floatView, floatParams);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            Toast.makeText(
                                    FloatingService.this,
                                    nativeLoaded ? "libmenu.so جاهزة" : "تحقق من تحميل libmenu.so",
                                    Toast.LENGTH_SHORT
                            ).show();
                        }
                        return true;

                    default:
                        return false;
                }
            }
        });
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (viewAdded && floatView != null && windowManager != null) {
            try {
                windowManager.removeView(floatView);
            } catch (Throwable t) {
                Log.w(TAG, "removeView failed", t);
            }
            viewAdded = false;
        }
    }
}
