package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * now_playing: the song another app (Spotify) keeps playing after it was left, in a card above the dock's right end,
 * with previous, pause and next. It listens only while Home is on screen and is hidden when nothing plays or when
 * MusicAccess is not approved.
 */
final class NowPlaying {
    interface Focus {
        void toTopBar();
        void toDock();
    }

    /** A song paused longer ago than this is no longer offered. */
    static final long PAUSED_FOR_MS = 30 * 60_000L;

    private final Context context;
    /** Null on the screensaver, where the card is the only thing the remote can reach. */
    private final Focus focus;
    private Runnable visibilityChanged;
    private final MediaSessionManager sessions;
    private final ComponentName access;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final float density;
    private final LinearLayout card;
    private final ImageView art;
    private final TextView title;
    private final TextView artist;
    private final ImageView previous;
    private final ImageView toggle;
    private final ImageView next;
    private boolean listening;
    private MediaController controller;
    private Bitmap artSource;

    private final MediaSessionManager.OnActiveSessionsChangedListener changed = this::choose;
    private final Runnable expire = this::refresh;
    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            refresh();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            show();
        }

        @Override
        public void onSessionDestroyed() {
            refresh();
        }
    };

    NowPlaying(Context context, FrameLayout root, Focus focus) {
        this.context = context;
        this.focus = focus;
        sessions = context.getSystemService(MediaSessionManager.class);
        access = new ComponentName(context, MusicAccess.class);
        density = context.getResources().getDisplayMetrics().density;

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(8), dp(7), dp(10), dp(7));
        GradientDrawable glass = new GradientDrawable();
        glass.setColor(0xB3101014);
        glass.setStroke(Math.max(1, dp(1)), 0x33FFFFFF);
        glass.setCornerRadius(dp(16));
        card.setBackground(glass);
        card.setVisibility(View.GONE);

        art = new ImageView(context);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setClipToOutline(true);
        art.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(9));
            }
        });
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(art, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        title = line(15, 0xFFFFFFFF, R.font.outfit_medium);
        artist = line(12, 0xB3FFFFFF, R.font.outfit_regular);
        words.addView(title);
        words.addView(artist);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(dp(172), ViewGroup.LayoutParams.WRAP_CONTENT);
        at.setMarginStart(dp(12));
        at.setMarginEnd(dp(8));
        card.addView(words, at);

        previous = button(R.drawable.ic_media_previous, R.string.media_previous);
        toggle = button(R.drawable.ic_media_pause, R.string.media_pause);
        next = button(R.drawable.ic_media_next, R.string.media_next);
        previous.setOnClickListener(v -> {
            if (controller != null) controller.getTransportControls().skipToPrevious();
        });
        next.setOnClickListener(v -> {
            if (controller != null) controller.getTransportControls().skipToNext();
        });
        toggle.setOnClickListener(v -> {
            if (controller == null) return;
            if (isPlaying(controller.getPlaybackState())) controller.getTransportControls().pause();
            else controller.getTransportControls().play();
        });

        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.RIGHT);
        place.rightMargin = dp(56);
        card.setTranslationY(-dp(200));   // until the dock's place is known
        root.addView(card, place);
    }

    /** Its bottom edge, in the root's pixels; the card rides up with the grid and fades like the race panel. */
    void place(float bottom, int scrolled) {
        int height = dp(56);
        card.setTranslationY(bottom - height - scrolled);
        card.setAlpha(Math.max(0f, 1f - scrolled / (float) dp(60)));
    }

    /** The screensaver's place for it: along the bottom edge, x and y from 0 to 1, moved every minute so it cannot burn in. */
    void drift(int parentWidth, int parentHeight, float x, float y) {
        card.setTranslationX(-x * Math.max(0, parentWidth - dp(384) - 2 * dp(56)));
        card.setTranslationY(parentHeight - dp(56) - dp(36) - y * dp(24));
    }

    /** The strip along the bottom edge that drift() keeps the card in. */
    int strip() {
        return dp(56) + dp(36) + dp(24) + dp(12);
    }

    void onVisibilityChanged(Runnable action) {
        visibilityChanged = action;
    }

    boolean visible() {
        return card.getVisibility() == View.VISIBLE;
    }

    View view() {
        return card;
    }

    /** The keys that work the card on the screensaver, or that must not wake it; any other key ends it. */
    static boolean staysAsleep(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                return true;
            default:
                return false;
        }
    }

    void start() {        if (listening || sessions == null) return;
        try {
            sessions.addOnActiveSessionsChangedListener(changed, access, handler);
            listening = true;
            choose(sessions.getActiveSessions(access));
        } catch (SecurityException notApproved) {
            follow(null);
            show();
        }
    }

    void stop() {
        handler.removeCallbacks(expire);
        if (listening) sessions.removeOnActiveSessionsChangedListener(changed);
        listening = false;
        follow(null);
    }

    boolean requestFocus() {
        return card.getVisibility() == View.VISIBLE && card.getAlpha() > 0.5f && toggle.requestFocus();
    }

    private void refresh() {
        if (!listening) return;
        try {
            choose(sessions.getActiveSessions(access));
        } catch (SecurityException revoked) {
            choose(null);
        }
    }

    /** What plays comes first; then the song on the card, or another one, paused a short while ago. */
    private void choose(List<MediaController> active) {
        if (!listening) return;
        MediaController pick = null;
        if (active != null) {
            for (MediaController c : active) {
                if (hasTitle(c) && isPlaying(c.getPlaybackState())) {
                    pick = c;
                    break;
                }
            }
            for (MediaController c : active) {
                if (pick == null && hasTitle(c) && isMusic(c) && pausedLately(c.getPlaybackState())) pick = c;
            }
        }
        follow(pick);
        show();
    }

    private void follow(MediaController pick) {
        if (controller != null && pick != null && controller.getSessionToken().equals(pick.getSessionToken())) return;
        if (controller != null) controller.unregisterCallback(callback);
        controller = pick;
        if (pick != null) pick.registerCallback(callback, handler);
    }

    private void show() {
        handler.removeCallbacks(expire);
        MediaMetadata song = controller == null ? null : controller.getMetadata();
        if (song == null) {
            if (focus != null && card.hasFocus()) focus.toDock();
            setVisible(false);
            art.setImageDrawable(null);
            artSource = null;
            return;
        }
        setText(title, text(song, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE));
        String by = text(song, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        setText(artist, by);
        artist.setVisibility(by.isEmpty() ? View.GONE : View.VISIBLE);
        showArt(song);

        PlaybackState state = controller.getPlaybackState();
        boolean playing = isPlaying(state);
        toggle.setImageResource(playing ? R.drawable.ic_media_pause : R.drawable.ic_media_play);
        toggle.setContentDescription(context.getString(playing ? R.string.media_pause : R.string.media_play));
        long actions = state == null ? 0 : state.getActions();
        previous.setImageAlpha((actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0 ? 255 : 90);
        next.setImageAlpha((actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0 ? 255 : 90);
        setVisible(true);
        if (!playing) handler.postDelayed(expire, PAUSED_FOR_MS);
    }

    private void setVisible(boolean visible) {
        boolean changed = visible != visible();
        card.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible && focus == null && !card.hasFocus()) toggle.requestFocus();
        if (changed && visibilityChanged != null) visibilityChanged.run();
    }

    /** The cover, scaled to the card; the app's icon when the app publishes none. */
    private void showArt(MediaMetadata song) {
        Bitmap cover = song.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (cover == null) cover = song.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (cover == null) cover = song.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        if (cover != null && cover.getWidth() > 0 && cover.getHeight() > 0) {
            if (cover == artSource) return;
            artSource = cover;
            float scale = Math.min(1f, dp(42) / (float) Math.min(cover.getWidth(), cover.getHeight()));
            art.setImageBitmap(Bitmap.createScaledBitmap(cover, Math.max(1, Math.round(cover.getWidth() * scale)),
                    Math.max(1, Math.round(cover.getHeight() * scale)), true));
            return;
        }
        artSource = null;
        try {
            art.setImageDrawable(context.getPackageManager().getApplicationIcon(controller.getPackageName()));
        } catch (PackageManager.NameNotFoundException gone) {
            art.setImageDrawable(null);
        }
    }

    private boolean onKey(View v, int keyCode, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (focus != null) focus.toTopBar();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (focus != null) focus.toDock();
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (v != previous) (v == next ? toggle : previous).requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (v != next) (v == previous ? toggle : next).requestFocus();
                return true;
            default:
                return false;
        }
    }

    private static boolean hasTitle(MediaController c) {
        MediaMetadata song = c.getMetadata();
        return song != null && !text(song, MediaMetadata.METADATA_KEY_DISPLAY_TITLE, MediaMetadata.METADATA_KEY_TITLE).isEmpty();
    }

    private static boolean isMusic(MediaController c) {
        MediaMetadata song = c.getMetadata();
        return song != null && !text(song, MediaMetadata.METADATA_KEY_ALBUM, MediaMetadata.METADATA_KEY_ARTIST).isEmpty();
    }

    private static boolean isPlaying(PlaybackState state) {
        return state != null && playing(state.getState());
    }

    private static boolean pausedLately(PlaybackState state) {
        return state != null && pausedLately(state.getState(), state.getLastPositionUpdateTime(), SystemClock.elapsedRealtime());
    }

    /** Between two songs an app buffers or skips: that is still playing. */
    static boolean playing(int state) {
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
                || state == PlaybackState.STATE_CONNECTING || state == PlaybackState.STATE_SKIPPING_TO_NEXT
                || state == PlaybackState.STATE_SKIPPING_TO_PREVIOUS || state == PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM;
    }

    static boolean pausedLately(int state, long updated, long now) {
        return state == PlaybackState.STATE_PAUSED && now - updated < PAUSED_FOR_MS;
    }

    private static String text(MediaMetadata song, String first, String second) {
        CharSequence value = song.getText(first);
        if (TextUtils.isEmpty(value)) value = song.getText(second);
        return value == null ? "" : value.toString().trim();
    }

    private static void setText(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private TextView line(int sp, int color, int font) {
        TextView view = new TextView(context);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setTypeface(context.getResources().getFont(font));
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        return view;
    }

    private ImageView button(int icon, int label) {
        ImageView view = new ImageView(context);
        view.setImageResource(icon);
        view.setImageTintList(context.getColorStateList(R.drawable.pill_text));
        view.setBackgroundResource(R.drawable.pill_bg);
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setContentDescription(context.getString(label));
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnKeyListener(this::onKey);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(dp(38), dp(38));
        at.setMarginStart(dp(6));
        card.addView(view, at);
        return view;
    }

    private int dp(float value) {
        return Math.round(value * density);
    }
}
