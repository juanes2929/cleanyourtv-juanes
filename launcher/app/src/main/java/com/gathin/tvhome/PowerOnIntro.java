package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import java.io.File;
import java.util.Random;

/**
 * What the TV shows when it is switched on: Home's wallpaper alone with custom_greeting, and then Home's clock and
 * apps appear over that same picture. It lives in an accessibility overlay that is put up, black, when the screen goes
 * off, so the stock launcher's flash on wake stays hidden. The window never takes focus: the remote keeps working
 * under it, and it always goes away by itself.
 */
final class PowerOnIntro {
    private static final String TAG = "PowerOnIntro";
    static final long LENGTH_MS = 5_600L;
    private static final long FADE_MS = 900L;
    private static final long TEXT_OUT_MS = 500L;
    /** At boot the picture and the greeting stay here until Home is up, or this long at most. */
    static final long HOLD_AT_MS = LENGTH_MS - FADE_MS - TEXT_OUT_MS;
    static final long HOLD_MAX_MS = 30_000L;
    /** Home's first frames, before the cover starts to go. */
    private static final long HOME_DRAWN_MS = 900L;
    private static IntroView shown;

    private PowerOnIntro() {
    }

    /** Screen off: a black cover, ready for the next power-on. */
    static void arm(AccessibilityService service) {
        remove();
        if (!service.getResources().getBoolean(R.bool.power_on_intro)) return;
        IntroView view = new IntroView(service);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.setTitle("PowerOnIntro");
        try {
            service.getSystemService(WindowManager.class).addView(view, lp);
            shown = view;
            view.loadPicture();
        } catch (RuntimeException e) {
            Log.w(TAG, "no overlay", e);
        }
    }

    /** Screen on (or the first bind after boot): run it, putting the cover up first if it is not there. */
    static void play(AccessibilityService service, boolean atBoot) {
        if (shown == null) arm(service);
        if (shown == null) return;
        shown.hold = atBoot;
        shown.start();
    }

    /** At boot, still covering the stock home. */
    static boolean holding() {
        return shown != null && shown.hold;
    }

    /** Home is in front: the intro may end. */
    static void homeUp() {
        IntroView view = shown;
        if (view != null && view.hold) view.handler.postDelayed(view::release, HOME_DRAWN_MS);
    }

    /** Takes away a cover put up at boot that nothing played, unless the screen is off and it waits for the next one. */
    static void removeUnplayed() {
        if (shown != null && shown.startedAt == 0
                && shown.getContext().getSystemService(android.os.PowerManager.class).isInteractive()) remove();
    }
    static void remove() {
        IntroView view = shown;
        shown = null;
        if (view == null) return;
        view.stop();
        try {
            view.getContext().getSystemService(WindowManager.class).removeViewImmediate(view);
        } catch (RuntimeException ignored) {
        }
    }

    /** The picture Home shows, or is about to: WallpaperPlayer changes it on resume once its time is up. */
    private static File homePicture(Context context, Config config) {
        if (!config.wallpaperEnabled || config.wallpapers.isEmpty()) return null;
        SharedPreferences prefs = context.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE);
        String name = prefs.getString("image", "");
        File current = WallpaperRotation.find(config.wallpapers, name);
        long now = System.currentTimeMillis();
        boolean next = WallpaperRotation.ORDER_SEQUENTIAL.equals(config.wallpaperOrder) && WallpaperRotation.clockSet(now)
                && WallpaperRotation.due(prefs.getLong("changed", 0), now, config.wallpaperRotationMinutes * 60_000L);
        if (current != null && !next) return current;
        return WallpaperRotation.pick(config.wallpapers, name, config.wallpaperOrder, new Random());
    }

    private static final class IntroView extends View {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Runnable end = PowerOnIntro::remove;
        private final Paint picture = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF place = new RectF();
        private final String title;
        private final String subtitle;
        private Bitmap bitmap;
        private String bitmapName = "";
        private long bitmapAt;
        private long startedAt;
        private boolean hold;
        private final Runnable release = this::release;

        IntroView(Context context) {
            super(context);
            String greeting = context.getString(R.string.custom_greeting).trim();
            int comma = greeting.indexOf(',');
            title = comma > 0 ? greeting.substring(0, comma) : greeting;
            subtitle = comma > 0 ? sentence(greeting.substring(comma + 1).trim()) : "";
            Typeface face = null;
            try {
                face = UiFont.get(context, R.string.font_light);
            } catch (RuntimeException ignored) {
                // the system font is fine
            }
            text.setTypeface(face != null ? face : Typeface.create("sans-serif-light", Typeface.NORMAL));
        }

        /** "¿qué haremos hoy?" on a line of its own starts with a capital. */
        private static String sentence(String s) {
            for (int i = 0; i < s.length(); i++) {
                if (Character.isLetter(s.charAt(i))) {
                    return s.substring(0, i) + Character.toUpperCase(s.charAt(i)) + s.substring(i + 1);
                }
            }
            return s;
        }

        /** Decoded off the main thread; called when the screen goes off and again when it comes on. */
        void loadPicture() {
            Context context = getContext();
            String loaded = bitmapName;
            new Thread(() -> {
                try {
                    Config config = Config.load(context);
                    File file = homePicture(context, config);
                    if (file == null || file.getName().equals(loaded)) return;
                    DisplayMetrics dm = context.getResources().getDisplayMetrics();
                    Bitmap decoded = ClockScene.decode(file, dm.widthPixels, dm.heightPixels, config.wallpaperTrueColor);
                    if (decoded == null) return;
                    // The dim Home paints into its picture (WallpaperPlayer.decode).
                    int shade = (config.wallpaperDim * 255 / 100) << 24;
                    handler.post(() -> {
                        // Too late to change the picture once it is on screen.
                        if (bitmap != null && startedAt != 0 && SystemClock.uptimeMillis() - startedAt > 1_500L) return;
                        bitmap = decoded;
                        bitmapName = file.getName();
                        bitmapAt = SystemClock.uptimeMillis();
                        picture.setColorFilter(shade == 0 ? null : new android.graphics.PorterDuffColorFilter(
                                shade, android.graphics.PorterDuff.Mode.SRC_ATOP));
                        Log.i(TAG, "picture " + bitmapName);
                        invalidate();
                    });
                } catch (RuntimeException e) {
                    Log.w(TAG, "no picture", e);
                }
            }, "intro-picture").start();
        }

        void start() {
            if (startedAt != 0) return;
            startedAt = SystemClock.uptimeMillis();
            Log.i(TAG, "playing");
            loadPicture();
            // Not tied to drawing: the cover goes even if no frame is ever drawn.
            if (hold) handler.postDelayed(release, HOLD_MAX_MS);
            else handler.postDelayed(end, LENGTH_MS + 200L);
            invalidate();
        }

        /** Ends a hold: the rest of the animation runs from where it stopped, or from where it is. */
        private void release() {
            if (!hold || shown != this) return;
            hold = false;
            handler.removeCallbacks(release);
            long ms = SystemClock.uptimeMillis() - startedAt;
            Log.i(TAG, "home up after " + ms);
            startedAt += Math.max(0L, ms - HOLD_AT_MS);
            handler.postDelayed(end, LENGTH_MS + 200L - Math.min(ms, HOLD_AT_MS));
            invalidate();
        }
        void stop() {
            handler.removeCallbacks(end);
            handler.removeCallbacks(release);
        }

        /** A second way to start, should the screen-on broadcast come late or not at all. */
        @Override
        public void onScreenStateChanged(int state) {
            if (state == SCREEN_STATE_ON) start();
        }

        private static float phase(long ms, long from, long length) {
            float t = Math.max(0f, Math.min(1f, (ms - from) / (float) length));
            return 1f - (1f - t) * (1f - t) * (1f - t);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (startedAt == 0) {
                canvas.drawColor(Color.BLACK);
                return;
            }
            long now = SystemClock.uptimeMillis(), ms = now - startedAt;
            boolean still = hold && ms > HOLD_AT_MS;
            if (still) ms = HOLD_AT_MS;
            float left = 1f - Math.max(0f, Math.min(1f, (ms - (LENGTH_MS - FADE_MS)) / (float) FADE_MS));
            int saved = left < 1f ? canvas.saveLayerAlpha(0, 0, w, h, Math.round(255 * left)) : canvas.save();
            canvas.drawColor(Color.BLACK);
            if (bitmap != null) {
                // Settles at exactly Home's size, so Home's apps seem to appear over this very picture.
                float zoom = 1.08f - 0.08f * phase(ms, 0, LENGTH_MS - FADE_MS);
                float scale = zoom * Math.max(w / (float) bitmap.getWidth(), h / (float) bitmap.getHeight());
                float halfW = bitmap.getWidth() * scale / 2f, halfH = bitmap.getHeight() * scale / 2f;
                place.set(w / 2f - halfW, h / 2f - halfH, w / 2f + halfW, h / 2f + halfH);
                picture.setAlpha(Math.round(255 * phase(now - Math.max(startedAt, bitmapAt), 150, 900)));
                canvas.drawBitmap(bitmap, null, place, picture);
            }
            greeting(canvas, w, h, ms);
            canvas.restoreToCount(saved);
            // Held, only a picture decoded late still has to fade in: no need for 60 frames a second while the TV boots.
            if (still) postInvalidateDelayed(120);
            else if (ms < LENGTH_MS) postInvalidateOnAnimation();
        }

        /** On the left, the side the pictures leave free. */
        private void greeting(Canvas canvas, int w, int h, long ms) {
            float out = phase(ms, LENGTH_MS - FADE_MS - TEXT_OUT_MS, TEXT_OUT_MS);
            if (out >= 1f) return;
            float x = w * 0.064f, y = h * 0.50f - h * 0.05f * out;
            text.setColor(Color.WHITE);
            text.setTextSize(h * 0.115f);
            text.setShadowLayer(h * 0.03f, 0, h * 0.004f, 0xB3000000);
            for (int i = 0; i < title.length(); i++) {
                String letter = title.substring(i, i + 1);
                float in = phase(ms, 900 + 60L * i, 500);
                if (in > 0f) {
                    text.setAlpha(Math.round(255 * in * (1f - out)));
                    canvas.drawText(letter, x, y + h * 0.05f * (1f - in), text);
                }
                x += text.measureText(letter);
            }
            float in = phase(ms, 2_000, 600);
            if (in <= 0f || subtitle.isEmpty()) return;
            text.setTextSize(h * 0.052f);
            text.setAlpha(Math.round(235 * in * (1f - out)));
            canvas.drawText(subtitle, w * 0.067f, y + h * 0.095f + h * 0.03f * (1f - in), text);
        }
    }
}
