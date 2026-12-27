package com.gathin.tvhome;

import android.accessibilityservice.AccessibilityService;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.text.TextUtils;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * Messages from a phone: the TV serves a small page (res/raw/phone.html) on the home network, and what is written,
 * drawn or picked there shows in a card at the top right, over whatever is playing. Only addresses of the home network
 * are answered. Nothing is stored: a message lives in memory until its time is up or the phone takes it away.
 */
final class PhoneMessages {
    private static final String TAG = "PhoneMessages";
    static final int PORT = 8765;
    private static final int MAX_BODY = 4 * 1024 * 1024;
    private static final int MAX_HEADER = 16 * 1024;
    private static final int MAX_TEXT = 200;
    /** After power-on the message waits for the intro to finish. */
    private static final long AFTER_WAKE_MS = PowerOnIntro.LENGTH_MS + 600L;
    /** The address the phone typed. A name would mean another web page is trying to reach the TV through the browser. */
    private static final Pattern HOST = Pattern.compile("[0-9.]+(:[0-9]+)?");

    private final AccessibilityService service;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newFixedThreadPool(3);
    private final Runnable hide = this::hideCard;
    private final Runnable showWaiting = this::showWaiting;
    private volatile boolean closed;
    private volatile ServerSocket server;
    private View card;
    private Message waiting;

    private static final class Message {
        final String text;
        final Bitmap image;
        final int seconds;

        Message(String text, Bitmap image, int seconds) {
            this.text = text;
            this.image = image;
            this.seconds = seconds;
        }
    }

    PhoneMessages(AccessibilityService service) {
        this.service = service;
        Thread listener = new Thread(this::listen, "phone-messages");
        listener.setDaemon(true);
        listener.start();
    }

    void close() {
        closed = true;
        ServerSocket open = server;
        try {
            if (open != null) open.close();
        } catch (IOException ignored) {
        }
        workers.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        removeCard();
    }

    /** A message sent while the TV was off shows once it is on. */
    void screenOn() {
        handler.removeCallbacks(showWaiting);
        handler.postDelayed(showWaiting, AFTER_WAKE_MS);
    }

    // ---- the page -------------------------------------------------------------------------------------------------

    private void listen() {
        while (!closed) {
            try (ServerSocket open = new ServerSocket(PORT, 8)) {
                server = open;
                Log.i(TAG, "listening");
                while (!closed) {
                    Socket phone = open.accept();
                    workers.execute(() -> serve(phone));
                }
            } catch (IOException | RuntimeException e) {
                if (closed) return;
                Log.w(TAG, "not listening: " + e);
            }
            try {
                Thread.sleep(15_000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void serve(Socket socket) {
        try (Socket phone = socket) {
            InetAddress from = phone.getInetAddress();
            if (!from.isSiteLocalAddress() && !from.isLoopbackAddress()) return;
            phone.setSoTimeout(10_000);
            InputStream in = new BufferedInputStream(phone.getInputStream());
            String[] head = readHead(in).split("\r\n");
            String[] request = head[0].split(" ");
            if (request.length < 2) return;
            String host = "", own = "";
            int length = 0;
            for (int i = 1; i < head.length; i++) {
                int colon = head[i].indexOf(':');
                if (colon < 0) continue;
                String name = head[i].substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT);
                String value = head[i].substring(colon + 1).trim();
                if (name.equals("host")) host = value;
                if (name.equals("x-tv")) own = value;
                if (name.equals("content-length")) length = Integer.parseInt(value);
            }
            OutputStream out = phone.getOutputStream();
            if (!HOST.matcher(host).matches()) {
                answer(out, "403 Forbidden", "text/plain", "no".getBytes(StandardCharsets.UTF_8));
            } else if (request[0].equals("GET") && request[1].split("\\?")[0].equals("/")) {
                answer(out, "200 OK", "text/html; charset=utf-8", page());
            } else if (!request[0].equals("POST")) {
                answer(out, "404 Not Found", "text/plain", "no".getBytes(StandardCharsets.UTF_8));
            } else if (!own.equals("1")) {
                // Only the TV's own page can add this header: a page of another site cannot post here.
                answer(out, "403 Forbidden", "text/plain", "no".getBytes(StandardCharsets.UTF_8));
            } else if (length < 0 || length > MAX_BODY) {
                answer(out, "413 Payload Too Large", "text/plain", "no".getBytes(StandardCharsets.UTF_8));
            } else if (request[1].equals("/clear")) {
                handler.post(() -> {
                    waiting = null;
                    hideCard();
                });
                answer(out, "200 OK", "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
            } else if (request[1].equals("/send")) {
                Message message = parse(new String(readBody(in, length), StandardCharsets.UTF_8));
                boolean on = service.getSystemService(PowerManager.class).isInteractive();
                if (message != null) handler.post(() -> receive(message));
                answer(out, message == null ? "400 Bad Request" : "200 OK", "application/json",
                        ("{\"ok\":" + (message != null) + ",\"on\":" + on + "}").getBytes(StandardCharsets.UTF_8));
            } else {
                answer(out, "404 Not Found", "text/plain", "no".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception | OutOfMemoryError e) {
            Log.w(TAG, "request dropped: " + e);
        }
    }

    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int b, matched = 0;
        while (matched < 4 && (b = in.read()) >= 0) {
            head.write(b);
            matched = b == (matched % 2 == 0 ? '\r' : '\n') ? matched + 1 : b == '\r' ? 1 : 0;
            if (head.size() > MAX_HEADER) throw new IOException("header too long");
        }
        return head.toString("ISO-8859-1");
    }

    private static byte[] readBody(InputStream in, int length) throws IOException {
        byte[] body = new byte[length];
        int at = 0;
        while (at < length) {
            int n = in.read(body, at, length - at);
            if (n < 0) throw new IOException("body cut short");
            at += n;
        }
        return body;
    }

    private static void answer(OutputStream out, String status, String type, byte[] body) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    private byte[] page() throws IOException {
        try (InputStream in = service.getResources().openRawResource(R.raw.phone)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    private static Message parse(String body) throws Exception {
        JSONObject json = new JSONObject(body);
        String text = json.optString("text", "").trim();
        if (text.length() > MAX_TEXT) text = text.substring(0, MAX_TEXT);
        Bitmap image = null;
        String data = json.optString("image", "");
        if (!data.isEmpty()) {
            byte[] bytes = Base64.decode(data.substring(data.indexOf(',') + 1), Base64.DEFAULT);
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(options.outWidth, options.outHeight) / sample > 1280) sample *= 2;
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (image == null) return null;
        }
        if (text.isEmpty() && image == null) return null;
        int seconds = json.optInt("seconds", 60);
        return new Message(text, image, seconds <= 0 ? 0 : Math.max(5, Math.min(3600, seconds)));
    }

    // ---- the card ------------------------------------------------------------------------------------------------

    private void receive(Message message) {
        if (closed) return;
        waiting = message;
        // Off: screenOn() shows it.
        if (service.getSystemService(PowerManager.class).isInteractive()) showWaiting();
    }

    private void showWaiting() {
        Message message = waiting;
        waiting = null;
        if (message == null || closed) return;
        removeCard();
        View next = makeCard(message);
        DisplayMetrics dm = service.getResources().getDisplayMetrics();
        int width = Math.round(dm.widthPixels * 0.31f);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(width,
                message.image == null ? WindowManager.LayoutParams.WRAP_CONTENT : width * 10 / 16,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        // Under Home's buttons, at their right edge.
        lp.gravity = Gravity.TOP | Gravity.RIGHT;
        lp.x = Math.round(dm.widthPixels * 0.058f);
        lp.y = Math.round(dm.heightPixels * 0.21f);
        lp.setTitle("PhoneMessage");
        try {
            service.getSystemService(WindowManager.class).addView(next, lp);
        } catch (RuntimeException e) {
            Log.w(TAG, "no overlay", e);
            return;
        }
        card = next;
        next.setAlpha(0f);
        next.setTranslationY(-dm.heightPixels * 0.03f);
        next.animate().alpha(1f).translationY(0f).setDuration(350).start();
        chime();
        Log.i(TAG, "shown for " + message.seconds + " s");
        if (message.seconds > 0) handler.postDelayed(hide, message.seconds * 1000L);
    }

    private View makeCard(Message message) {
        Resources res = service.getResources();
        float unit = res.getDisplayMetrics().heightPixels / 720f;
        float radius = 26 * unit;
        FrameLayout box = new FrameLayout(service);
        GradientDrawable back = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {0xF23B2F63, 0xF21B1733});
        back.setCornerRadius(radius);
        box.setBackground(back);
        box.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        box.setClipToOutline(true);
        if (message.image != null) {
            ImageView picture = new ImageView(service);
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            picture.setImageBitmap(message.image);
            box.addView(picture, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (!message.text.isEmpty()) {
            TextView words = new TextView(service);
            words.setText(message.text);
            words.setTextColor(Color.WHITE);
            int length = message.text.length();
            words.setTextSize(TypedValue.COMPLEX_UNIT_PX, unit * (length <= 24 ? 36 : length <= 60 ? 29 : length <= 120 ? 24 : 20));
            words.setMaxLines(8);
            words.setEllipsize(TextUtils.TruncateAt.END);
            words.setGravity(Gravity.CENTER);
            words.setShadowLayer(9 * unit, 0, unit, 0xE6000000);
            Typeface face = null;
            try {
                face = UiFont.get(service, R.string.font_medium);
            } catch (RuntimeException ignored) {
                // the system font is fine
            }
            if (face != null) words.setTypeface(face);
            int side = Math.round(26 * unit), top = Math.round((message.image == null ? 34 : 14) * unit);
            words.setPadding(side, top, side, top);
            box.addView(words, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        }
        return box;
    }

    /** Two short notes, so a message is noticed while something plays. */
    private void chime() {
        try {
            ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 250);
            handler.postDelayed(tone::release, 600);
        } catch (RuntimeException e) {
            Log.w(TAG, "no sound: " + e);
        }
    }

    private void hideCard() {
        handler.removeCallbacks(hide);
        View old = card;
        if (old == null) return;
        card = null;
        old.animate().alpha(0f).setDuration(300).withEndAction(() -> remove(old)).start();
        handler.postDelayed(() -> remove(old), 600);
    }

    private void removeCard() {
        handler.removeCallbacks(hide);
        View old = card;
        card = null;
        if (old != null) remove(old);
    }

    private void remove(View view) {
        if (!view.isAttachedToWindow()) return;
        try {
            service.getSystemService(WindowManager.class).removeViewImmediate(view);
        } catch (RuntimeException ignored) {
        }
    }
}
