package com.eni.oxide.overlay;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {

    private static final int REQ_OVERLAY = 1234;
    private static final int REQ_NOTIF = 1235;

    private static final String[] SU_PATHS = {
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/data/local/bin/su",
            "/data/local/xbin/su",
            "/data/local/su",
            "/system/sd/xbin/su",
            "/system/bin/failsafe/su",
            "/su/bin/su",
            "/debug_ramdisk/su",
            "/product/bin/su"
    };

    private TextView tvStatus;
    private volatile boolean rootVerified = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        Button btnPermission = findViewById(R.id.btnPermission);
        Button btnRoot = findViewById(R.id.btnRoot);
        Button btnStart = findViewById(R.id.btnStart);
        Button btnStop = findViewById(R.id.btnStop);

        refreshStatus();

        // 1. طلب إذن العرض فوق التطبيقات + الإشعارات (Android 13+/16)
        btnPermission.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                if (!Settings.canDrawOverlays(this)) {
                    Intent intent = new Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())
                    );
                    startActivityForResult(intent, REQ_OVERLAY);
                } else {
                    Toast.makeText(this, "إذن العرض فوق التطبيقات مفعّل مسبقاً.", Toast.LENGTH_SHORT).show();
                    refreshStatus();
                }
            }
        });

        // 2. فحص وطلب صلاحيات الروت بشكل حقيقي
        btnRoot.setOnClickListener(v -> {
            btnRoot.setEnabled(false);
            updateStatus("الحالة: جاري طلب وفحص صلاحيات الروت...");

            new Thread(() -> {
                RootResult result = requestAndVerifyRoot();
                runOnUiThread(() -> {
                    btnRoot.setEnabled(true);
                    rootVerified = result.granted;
                    if (result.granted) {
                        updateStatus("الحالة: الروت مفعّل فعلياً (uid=0)");
                        Toast.makeText(this, "تم منح والتحقق من الروت (uid=0).", Toast.LENGTH_SHORT).show();
                    } else {
                        updateStatus("الحالة: " + result.reason);
                        Toast.makeText(this, result.reason, Toast.LENGTH_LONG).show();
                    }
                });
            }).start();
        });

        // 3. تشغيل خدمة الأوفرلاي العائمة
        btnStart.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "الرجاء منح إذن العرض فوق التطبيقات أولاً.", Toast.LENGTH_SHORT).show();
                refreshStatus();
                return;
            }

            Intent serviceIntent = new Intent(MainActivity.this, FloatingService.class);
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent);
                } else {
                    startService(serviceIntent);
                }
                Toast.makeText(this, "تم طلب تشغيل الأوفرلاي.", Toast.LENGTH_SHORT).show();
                finish();
            } catch (Exception e) {
                updateStatus("الحالة: تعذر بدء الخدمة (" + e.getClass().getSimpleName() + ")");
                Toast.makeText(this, "فشل تشغيل الخدمة: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });

        // 4. إيقاف الخدمة
        btnStop.setOnClickListener(v -> {
            Intent serviceIntent = new Intent(MainActivity.this, FloatingService.class);
            stopService(serviceIntent);
            updateStatus("الحالة: تم إيقاف الأوفرلاي");
            Toast.makeText(this, "تم إيقاف الأوفرلاي.", Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private static class RootResult {
        final boolean granted;
        final String reason;

        RootResult(boolean granted, String reason) {
            this.granted = granted;
            this.reason = reason;
        }
    }

    private boolean hasSuBinary() {
        for (String path : SU_PATHS) {
            if (new File(path).exists()) {
                return true;
            }
        }
        return false;
    }

    private RootResult requestAndVerifyRoot() {
        Process process = null;
        try {
            process = new ProcessBuilder("su")
                    .redirectErrorStream(false)
                    .start();

            try (DataOutputStream os = new DataOutputStream(process.getOutputStream());
                 BufferedReader stdout = new BufferedReader(new InputStreamReader(process.getInputStream()));
                 BufferedReader stderr = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {

                os.writeBytes("id -u\n");
                os.writeBytes("exit\n");
                os.flush();

                boolean finished = process.waitFor(10, TimeUnit.SECONDS);
                if (!finished) {
                    process.destroyForcibly();
                    return new RootResult(false, "انتهت مهلة انتظار تأكيد الروت");
                }

                String uidLine = stdout.readLine();
                String errLine = stderr.readLine();
                int exitCode = process.exitValue();

                if (exitCode == 0 && uidLine != null && "0".equals(uidLine.trim())) {
                    return new RootResult(true, "uid=0");
                }

                if (errLine != null && !errLine.trim().isEmpty()) {
                    return new RootResult(false, "رُفض الروت: " + errLine.trim());
                }
                return new RootResult(false, "الروت غير مفعّل أو مرفوض (exit=" + exitCode + ")");
            }
        } catch (Exception e) {
            if (!hasSuBinary()) {
                return new RootResult(false, "لا يوجد su (الجهاز غير مروت أو مخفي)");
            }
            return new RootResult(false, "فشل فحص الروت: " + e.getClass().getSimpleName());
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private void refreshStatus() {
        boolean overlayOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
        boolean notifOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;

        String rootTag = rootVerified ? "ROOT:OK" : "ROOT:?";
        String status = "Overlay: " + (overlayOk ? "OK" : "OFF")
                + " | Notif: " + (notifOk ? "OK" : "OFF")
                + " | " + rootTag;
        updateStatus(status);
    }

    private void updateStatus(String text) {
        if (tvStatus != null) {
            tvStatus.setText(text);
        }
    }
}
