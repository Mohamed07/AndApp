package com.eshara.gestures;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ = 1;
    private static final int REQ_GAME = 2;
    private boolean resumeWatching;
    private Button toggle;
    private LinearLayout rows;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        toggle = findViewById(R.id.toggle);
        rows = findViewById(R.id.rows);
        findViewById(R.id.game).setOnClickListener(v -> play());
        toggle.setOnClickListener(v -> {
            if (GestureService.running) {
                stopService(new Intent(this, GestureService.class));
                showRunning(false);
            } else {
                start();
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        showRunning(GestureService.running);
        if (resumeWatching) {
            resumeWatching = false;
            start();
        }
        showRows();
    }

    /** The game needs the camera to itself, so the watcher stops now and comes back afterwards. */
    private void play() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_GAME);
            return;
        }
        resumeWatching = GestureService.running;
        stopService(new Intent(this, GestureService.class));
        startActivity(new Intent(this, GameActivity.class));
    }

    private void showRunning(boolean on) { toggle.setText(on ? R.string.stop : R.string.start); }

    private void start() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(Build.VERSION.SDK_INT >= 33
                    ? new String[]{Manifest.permission.CAMERA, Manifest.permission.POST_NOTIFICATIONS}
                    : new String[]{Manifest.permission.CAMERA}, REQ);
            return;
        }
        // This permission is also what lets the service open apps from the background.
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.need_overlay, Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            return;
        }
        startForegroundService(new Intent(this, GestureService.class));
        showRunning(true);
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (results.length == 0) return;
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            if (code == REQ_GAME) play();
            else start();
        }
        else Toast.makeText(this, R.string.need_camera, Toast.LENGTH_LONG).show();
    }

    private void showRows() {
        rows.removeAllViews();
        for (int i = 0; i < Gestures.IDS.length; i++) {
            String id = Gestures.IDS[i];
            Button b = new Button(this);
            b.setAllCaps(false);
            b.setTextSize(18);
            b.setText(Gestures.LABELS[i] + "  ←  " + appName(Gestures.packageFor(this, id)));
            b.setOnClickListener(v -> pick(id));
            rows.addView(b, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
    }

    private String appName(String pkg) {
        if (pkg == null) return getString(R.string.none);
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return getString(R.string.none);
        }
    }

    private void pick(String gesture) {
        PackageManager pm = getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<String[]> apps = new ArrayList<>();
        for (ResolveInfo r : pm.queryIntentActivities(query, 0)) {
            if (!r.activityInfo.packageName.equals(getPackageName()))
                apps.add(new String[]{r.loadLabel(pm).toString(), r.activityInfo.packageName});
        }
        Collator collator = Collator.getInstance();
        apps.sort((a, b) -> collator.compare(a[0], b[0]));
        apps.add(0, new String[]{getString(R.string.none), null});
        CharSequence[] names = new CharSequence[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = apps.get(i)[0];
        new AlertDialog.Builder(this)
                .setTitle(Gestures.label(gesture))
                .setItems(names, (d, which) -> {
                    Gestures.save(this, gesture, apps.get(which)[1]);
                    showRows();
                })
                .show();
    }
}
