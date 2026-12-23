package com.eshara.gestures;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.LifecycleService;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Watches the front camera while the notification is showing. Frames are never saved or sent anywhere. */
public class GestureService extends LifecycleService {
    static volatile boolean running;

    private static final String TAG = "GestureService";
    private static final String CHANNEL = "watching";
    private static final String STOP = "com.eshara.gestures.STOP";
    private static final float MIN_SCORE = 0.6f;
    private static final long IDLE_FRAME_MS = 200;   // about 5 frames a second, to save battery
    private static final long AWAKE_FRAME_MS = 80;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final GestureEngine engine = new GestureEngine();   // main thread only
    private final Runnable hidePill = this::removePill;
    private ExecutorService worker;
    private GestureRecognizer recognizer;                       // worker thread only
    private long lastFrame;                                     // worker thread only
    private volatile long frameGap = IDLE_FRAME_MS;
    private ProcessCameraProvider cameras;
    private ImageAnalysis analysis;
    private boolean started;
    private TextView pill;

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                if (cameras != null) cameras.unbindAll();
            } else {
                bindCamera();
            }
        }
    };

    private final DisplayManager.DisplayListener rotation = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) {
            if (id == Display.DEFAULT_DISPLAY && analysis != null) analysis.setTargetRotation(displayRotation());
        }
    };

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        super.onStartCommand(intent, flags, startId);
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (started) return START_NOT_STICKY;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            stopSelf();
            return START_NOT_STICKY;
        }
        started = true;
        running = true;
        goForeground();

        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screen, f);
        getSystemService(DisplayManager.class).registerDisplayListener(rotation, main);

        worker = Executors.newSingleThreadExecutor();
        worker.execute(this::createRecognizer);
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (!running) return;
            try {
                cameras = future.get();
                bindCamera();
            } catch (Exception e) {
                fail(e);
            }
        }, getMainExecutor());
        return START_NOT_STICKY;
    }

    private void goForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, getString(R.string.running), NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, GestureService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_hand)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.running))
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, getString(R.string.stop), stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        else startForeground(1, n);
    }

    private void createRecognizer() {
        try {
            GestureRecognizer.GestureRecognizerOptions options = GestureRecognizer.GestureRecognizerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumHands(1)
                    .setResultListener((result, image) -> {
                        String g = topGesture(result);
                        main.post(() -> onGesture(g));
                    })
                    .setErrorListener(e -> Log.e(TAG, "recognizer", e))
                    .build();
            recognizer = GestureRecognizer.createFromOptions(this, options);
        } catch (RuntimeException e) {
            main.post(() -> fail(e));
        }
    }

    private static String topGesture(GestureRecognizerResult result) {
        List<List<Category>> hands = result.gestures();
        if (hands.isEmpty() || hands.get(0).isEmpty()) return null;
        Category c = hands.get(0).get(0);
        return c.score() >= MIN_SCORE && Gestures.known(c.categoryName()) ? c.categoryName() : null;
    }

    private int displayRotation() {
        return getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRotation();
    }

    private void bindCamera() {
        if (cameras == null || !running) return;
        try {
            cameras.unbindAll();
            analysis = new ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setTargetRotation(displayRotation())
                    .build();
            analysis.setAnalyzer(worker, this::analyze);
            cameras.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
        } catch (Exception e) {
            fail(e);
        }
    }

    private void analyze(ImageProxy frame) {
        try (frame) {
            long now = SystemClock.uptimeMillis();
            if (recognizer == null || now - lastFrame < frameGap) return;
            lastFrame = now;
            Bitmap raw = frame.toBitmap();
            Matrix m = new Matrix();
            m.postRotate(frame.getImageInfo().getRotationDegrees());
            Bitmap upright = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            recognizer.recognizeAsync(new BitmapImageBuilder(upright).build(), now);
        } catch (RuntimeException e) {
            Log.e(TAG, "frame", e);
        }
    }

    private void onGesture(String gesture) {
        if (!running) return;
        switch (engine.onFrame(gesture, SystemClock.uptimeMillis())) {
            case WOKE -> showPill(getString(R.string.waiting), GestureEngine.WINDOW_MS);
            case COMMAND -> run(engine.command());
            case TIMEOUT -> removePill();
            default -> { }
        }
        frameGap = engine.isAwake() ? AWAKE_FRAME_MS : IDLE_FRAME_MS;
    }

    private void run(String gesture) {
        String pkg = Gestures.packageFor(this, gesture);
        Intent launch = pkg == null ? null : getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) {
            showPill(getString(R.string.unmapped, Gestures.label(gesture)), 2000);
            return;
        }
        showPill(Gestures.label(gesture), 1200);
        try {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Log.e(TAG, "launch " + pkg, e);
        }
    }

    private void showPill(String text, long ms) {
        main.removeCallbacks(hidePill);
        try {
            if (pill == null) {
                TextView v = new TextView(this);
                v.setTextColor(Color.WHITE);
                v.setTextSize(20);
                v.setBackgroundResource(R.drawable.pill);
                int p = Math.round(16 * getResources().getDisplayMetrics().density);
                v.setPadding(2 * p, p, 2 * p, p);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                        PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.y = 3 * p;
                getSystemService(WindowManager.class).addView(v, lp);
                pill = v;
            }
            pill.setText(text);
            main.postDelayed(hidePill, ms);
        } catch (RuntimeException e) {   // overlay permission was switched off
            Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        }
    }

    private void removePill() {
        main.removeCallbacks(hidePill);
        if (pill != null) getSystemService(WindowManager.class).removeView(pill);
        pill = null;
    }

    private void fail(Exception e) {
        Log.e(TAG, "fatal", e);
        Toast.makeText(this, getString(R.string.camera_error, e.getMessage()), Toast.LENGTH_LONG).show();
        stopSelf();
    }

    @Override public void onDestroy() {
        running = false;
        if (started) {
            unregisterReceiver(screen);
            getSystemService(DisplayManager.class).unregisterDisplayListener(rotation);
            if (cameras != null) cameras.unbindAll();
            worker.execute(() -> {
                if (recognizer != null) recognizer.close();
                recognizer = null;
            });
            worker.shutdown();
            removePill();
        }
        super.onDestroy();
    }
}
