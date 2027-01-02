package org.atr.dbms;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;

/**
 * "Confirm your identity": the officer must do it, so there is no "Not now" (user, 2027-01-03). The tap opens the front camera,
 * which takes the photo by itself after 3 seconds; the officer sees it and sends it or takes it again. The screen says that a
 * photo is taken; nothing is taken without the tap. Back and Home still leave it, so that calls, SOS and fire alerts are never
 * blocked: the notification stays, and the question comes again when the app is opened. See Selfie.
 */
@SuppressWarnings("deprecation")   // the old camera interface works on every phone from Android 7 and needs no library
public class SelfieActivity extends Activity implements TextureView.SurfaceTextureListener {
    private static final int GREEN = 0xFF1B5E20, LONG_SIDE = 480;   // small on purpose, about 25 KB: the Drive is nearly full (user, 2027-01-03)
    private static SelfieActivity now;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private JSONObject asked;
    private Camera camera;
    private int cameraId;
    private boolean front, wantCamera, taking;
    private FrameLayout stage;
    private TextureView view;
    private TextView count;
    private byte[] photo;
    private long taken;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        now = this;
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        start();
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (!wantCamera && photo == null) start(); }

    private void start() {
        asked = Selfie.open(this);
        if (asked == null) { Selfie.close(this); finish(); return; }
        Selfie.shown(this);
        LiveService.look(this);   // still in the forest? If not, the question goes away
        question();
    }

    /** The phone is outside the forest: the question goes away. */
    static void leave() {
        if (now == null || now.isFinishing()) return;
        now.say("You are outside the forest. Your photo is not needed here.");
        now.finish();
    }

    @Override protected void onDestroy() { if (now == this) now = null; super.onDestroy(); }

    // ------------------------------------------------------------------ the three screens

    private void question() {
        LinearLayout box = column();
        text(box, "Amrabad Tiger Reserve", 14, 0xFFCFE3D0, false);
        text(box, "Confirm your identity", 26, Color.WHITE, true);
        text(box, "You have reached the forest. Your photo is taken 3 seconds after you press Confirm, and is saved with the date, time and place.", 17, Color.WHITE, false);
        button(box, "Confirm", Color.WHITE, GREEN, v -> openCamera());
    }

    private void openCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
            return;
        }
        photo = null;
        wantCamera = true;
        stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        view = new TextureView(this);
        view.setSurfaceTextureListener(this);
        stage.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        count = new TextView(this);
        count.setTextColor(Color.WHITE); count.setTextSize(96); count.setTypeface(Typeface.DEFAULT_BOLD);
        count.setShadowLayer(dp(6), 0, 0, Color.BLACK);
        stage.addView(count, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
        ((FrameLayout.LayoutParams) count.getLayoutParams()).bottomMargin = dp(64);
        setContentView(stage);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] r) {
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) { openCamera(); return; }
        if (r.length == 0) return;   // the question was cut off
        say("Camera permission is needed to confirm your identity.");
        if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))   // refused for good: only the settings can change it
            try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) { }
    }

    private void preview(Bitmap b) {
        LinearLayout box = column();
        ImageView i = new ImageView(this);
        i.setImageBitmap(b);
        i.setContentDescription("Your photo");
        box.addView(i, 0, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        button(box, "Send", Color.WHITE, GREEN, v -> {
            v.setEnabled(false);
            if (!Selfie.send(this, asked, photo, taken)) { v.setEnabled(true); say("Could not save the photo. Please try again."); return; }
            say(OfflineCache.online(this) ? "Identity confirmed. The photo is being sent." : "Identity confirmed. The photo is sent when there is internet.");
            Selfie.close(this);
            finish();
        });
        button(box, "Take again", 0x33FFFFFF, Color.WHITE, v -> openCamera());
    }

    // ------------------------------------------------------------------ camera

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { begin(s); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { fit(); }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { stopCamera(); return true; }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { }

    private void begin(SurfaceTexture s) {
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            cameraId = 0; front = false;
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) { cameraId = i; front = true; break; }
            }
            camera = Camera.open(cameraId);
            Camera.getCameraInfo(cameraId, info);
            Camera.Parameters p = camera.getParameters();
            Camera.Size best = null;   // the smallest photo that is large enough
            for (Camera.Size z : p.getSupportedPictureSizes()) {
                boolean ok = Math.max(z.width, z.height) >= LONG_SIDE, bestOk = best != null && Math.max(best.width, best.height) >= LONG_SIDE;
                long a = (long) z.width * z.height, b = best == null ? 0 : (long) best.width * best.height;
                if (best == null || ok && (!bestOk || a < b) || !ok && !bestOk && a > b) best = z;
            }
            if (best != null) p.setPictureSize(best.width, best.height);
            Camera.Size show = null;
            for (Camera.Size z : p.getSupportedPreviewSizes()) {
                double want = best == null ? 4 / 3.0 : (double) best.width / best.height;
                if (z.width > 1920) continue;
                double off = Math.abs((double) z.width / z.height - want), bestOff = show == null ? 9 : Math.abs((double) show.width / show.height - want);
                if (show == null || off < bestOff - 0.01 || Math.abs(off - bestOff) <= 0.01 && z.width > show.width) show = z;
            }
            if (show != null) p.setPreviewSize(show.width, show.height);
            // the photo is turned here, not by the camera: some phones ignore setRotation
            if (p.getSupportedFocusModes() != null && p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(p);
            int turn = screenDegrees();
            camera.setDisplayOrientation(front ? (360 - (info.orientation + turn) % 360) % 360 : (info.orientation - turn + 360) % 360);
            camera.setPreviewTexture(s);
            camera.startPreview();
            fit();
            tickDown(3);
        } catch (Exception e) {
            stopCamera();
            wantCamera = false;
            say("The camera could not be opened. Close other apps that use it and try again.");
            question();
        }
    }

    private int screenDegrees() { return getWindowManager().getDefaultDisplay().getRotation() * 90; }

    /** Keeps the shape of the picture: bars instead of a stretched face. */
    private void fit() {
        if (camera == null || stage == null || stage.getWidth() == 0) return;
        Camera.Size z = camera.getParameters().getPreviewSize();
        boolean upright = screenDegrees() % 180 == 0;
        float w = upright ? z.height : z.width, h = upright ? z.width : z.height;
        float k = Math.min(stage.getWidth() / w, stage.getHeight() / h);
        int vw = Math.round(w * k), vh = Math.round(h * k);
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp.width != vw || lp.height != vh) { lp.width = vw; lp.height = vh; view.post(() -> view.setLayoutParams(lp)); }
    }

    private void tickDown(int n) {
        if (camera == null) return;
        count.setText(n > 0 ? String.valueOf(n) : "");
        if (n > 0) { ui.postDelayed(() -> tickDown(n - 1), 1000); return; }
        if (taking) return;
        taking = true;
        int turn = screenDegrees();
        try {
            camera.takePicture(null, null, (data, c) -> { taking = false; stopCamera(); wantCamera = false; keep(data, turn); });
        } catch (Exception e) { taking = false; stopCamera(); wantCamera = false; say("The photo was not taken. Please try again."); question(); }
    }

    private void keep(byte[] data, int turn) {
        try {
            taken = System.currentTimeMillis();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int side = Math.max(o.outWidth, o.outHeight);
            o.inJustDecodeBounds = false;
            o.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, side / LONG_SIDE)));
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(cameraId, info);
            Matrix m = new Matrix();
            float k = Math.min(1f, (float) LONG_SIDE / Math.max(b.getWidth(), b.getHeight()));
            m.postScale(k, k);
            m.postRotate(front ? (info.orientation + turn) % 360 : (info.orientation - turn + 360) % 360);
            b = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 65, out);
            photo = out.toByteArray();
            preview(b);
        } catch (Exception | OutOfMemoryError e) { photo = null; say("The photo was not taken. Please try again."); question(); }
    }

    private void stopCamera() {
        ui.removeCallbacksAndMessages(null);
        if (camera == null) return;
        try { camera.stopPreview(); } catch (Exception ignored) { }
        camera.release();
        camera = null;
        taking = false;
    }

    /** Another app or the lock screen came in front: back to the question, so that no photo is taken unseen. */
    @Override
    protected void onPause() {
        super.onPause();
        if (wantCamera) { stopCamera(); wantCamera = false; question(); }
    }

    // ------------------------------------------------------------------ small parts

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private void say(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(GREEN);
        box.setPadding(dp(24), dp(24), dp(24), dp(24));
        FrameLayout page = new FrameLayout(this);   // the bars of the phone take their own space: that replaces the padding of a view
        page.setBackgroundColor(GREEN);
        page.setFitsSystemWindows(true);
        page.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(page);
        return box;
    }

    private void text(LinearLayout to, String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(12));
        to.addView(t);
    }

    private void button(LinearLayout to, String s, int back, int ink, View.OnClickListener tap) {
        Button b = new Button(this);
        b.setText(s); b.setAllCaps(false); b.setTextSize(18); b.setTextColor(ink);
        GradientDrawable g = new GradientDrawable();
        g.setColor(back); g.setCornerRadius(dp(26));
        b.setBackground(g); b.setStateListAnimator(null);
        b.setOnClickListener(tap);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54));
        p.topMargin = dp(12);
        to.addView(b, p);
    }
}
