package com.eshara.gestures;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer;
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Full-screen camera game. Frames stay in memory and are never saved or sent. */
public class GameActivity extends ComponentActivity {
    private static final String TAG = "GameActivity";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private GestureRecognizer recognizer;   // worker thread only
    private long lastTime;                  // worker thread only
    private ProcessCameraProvider cameras;
    private GameSounds sounds;
    private GameView view;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        sounds = new GameSounds();
        view = new GameView(this, sounds);
        setContentView(view);
        worker.execute(this::createRecognizer);
        openCamera();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override protected void onPause() {
        view.pauseClock();
        // Free the camera before MainActivity restarts the background watcher.
        if (isFinishing() && cameras != null) cameras.unbindAll();
        super.onPause();
    }

    private void openCamera() {
        if (isFinishing() || isDestroyed()) return;
        if (GestureService.running) {       // wait until the watcher has let go of the camera
            main.postDelayed(this::openCamera, 100);
            return;
        }
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (isFinishing() || isDestroyed()) return;
            try {
                cameras = future.get();
                cameras.unbindAll();
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setTargetRotation(getWindowManager().getDefaultDisplay().getRotation())
                        .build();
                analysis.setAnalyzer(worker, this::analyze);
                cameras.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
            } catch (Exception e) {
                fail(e);
            }
        }, getMainExecutor());
    }

    private void createRecognizer() {
        try {
            GestureRecognizer.GestureRecognizerOptions options = GestureRecognizer.GestureRecognizerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumHands(2)
                    .setResultListener((result, image) -> {
                        List<float[]> hands = points(result);
                        int w = image.getWidth(), h = image.getHeight();
                        main.post(() -> view.setHands(hands, w, h));
                    })
                    .setErrorListener(e -> Log.e(TAG, "recognizer", e))
                    .build();
            recognizer = GestureRecognizer.createFromOptions(this, options);
        } catch (RuntimeException e) {
            main.post(() -> fail(e));
        }
    }

    private static List<float[]> points(GestureRecognizerResult result) {
        List<float[]> hands = new ArrayList<>();
        for (List<NormalizedLandmark> hand : result.landmarks()) {
            if (hand.size() < 21) continue;
            float[] p = new float[42];
            for (int i = 0; i < 21; i++) {
                p[2 * i] = hand.get(i).x();
                p[2 * i + 1] = hand.get(i).y();
            }
            hands.add(p);
        }
        return hands;
    }

    private void analyze(ImageProxy frame) {
        try (frame) {
            Bitmap raw = frame.toBitmap();
            Matrix m = new Matrix();
            m.postRotate(frame.getImageInfo().getRotationDegrees());
            m.postScale(-1, 1);             // mirror, so moving right looks like moving right
            Bitmap upright = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            main.post(() -> view.setFrame(upright));
            if (recognizer == null) return;
            lastTime = Math.max(lastTime + 1, SystemClock.uptimeMillis());
            recognizer.recognizeAsync(new BitmapImageBuilder(upright).build(), lastTime);
        } catch (RuntimeException e) {
            Log.e(TAG, "frame", e);
        }
    }

    private void fail(Exception e) {
        Log.e(TAG, "fatal", e);
        Toast.makeText(this, getString(R.string.camera_error, e.getMessage()), Toast.LENGTH_LONG).show();
        finish();
    }

    @Override protected void onDestroy() {
        worker.execute(() -> {
            if (recognizer != null) recognizer.close();
            recognizer = null;
        });
        worker.shutdown();
        sounds.release();
        super.onDestroy();
    }
}
