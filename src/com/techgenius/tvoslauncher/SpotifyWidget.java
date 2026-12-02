package com.techgenius.tvoslauncher;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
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
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** A Spotify-only media-session card; callbacks and progress ticks stop when hidden. */
final class SpotifyWidget extends LinearLayout {
    private final MainActivity host;
    private final FrameLayout card;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageView artwork;
    private final TextView title, artist, time;
    private final ProgressBar progress;
    private final ImageView[] buttons = new ImageView[4];
    private final MediaSessionManager manager;
    private MediaController controller;
    private boolean watching, listening;
    private Bitmap displayedArt;
    private PlaybackState playback;
    private long duration;
    private int selectedControl = -1;
    private String artworkUri = "";
    private int artworkGeneration;
    private java.util.concurrent.Future<?> artworkTask;
    private static final java.util.concurrent.ExecutorService ART_IO = Ui.newIdlePool(1, 15, "spotify-art");
    private static final android.util.LruCache<String, Bitmap> ART_CACHE = new android.util.LruCache<String, Bitmap>(2048) {
        @Override protected int sizeOf(String key, Bitmap value) { return Math.max(1, value.getAllocationByteCount() / 1024); }
    };
    private final Runnable tick = this::updateProgress;
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = list -> bind(list);
    private final MediaController.Callback changes = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { if (watching) renderMetadata(metadata); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { if (watching) renderPlayback(state); }
        @Override public void onSessionDestroyed() { if (watching) refresh(); }
    };

    static View create(MainActivity host) {
        FrameLayout card = HomeDashboard.createBaseGlassCard(host, 0xFF1DB954);
        SpotifyWidget content = new SpotifyWidget(host, card);
        card.addView(content, new FrameLayout.LayoutParams(-1, -1));
        card.setTag(content);
        card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        card.setFocusableInTouchMode(true);
        View.OnFocusChangeListener baseFocus = card.getOnFocusChangeListener();
        card.setOnFocusChangeListener((view, focused) -> {
            if (baseFocus != null) baseFocus.onFocusChange(view, focused);
            if (!focused) { content.selectedControl = -1; content.renderButtons(); }
        });
        card.setOnClickListener(v -> content.activate());
        java.lang.ref.WeakReference<SpotifyWidget> weak = new java.lang.ref.WeakReference<>(content);
        HomeDashboard.registerCardRefresher(card, () -> {
            SpotifyWidget live = weak.get();
            if (live != null) live.refresh();
        });
        return card;
    }

    private SpotifyWidget(MainActivity host, FrameLayout card) {
        super(host);
        this.host = host;
        this.card = card;
        manager = host.getSystemService(MediaSessionManager.class);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        artwork = new ImageView(host);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setClipToOutline(true);
        artwork.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), u(8));
            }
        });
        addView(artwork, new LinearLayout.LayoutParams(u(56), u(56)));
        LinearLayout info = new LinearLayout(host);
        info.setOrientation(VERTICAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, -1, 1);
        ilp.leftMargin = u(10);
        addView(info, ilp);
        // Reserve the timeline/transport rows first; font metrics must not push buttons outside the card.
        LinearLayout metadata = new LinearLayout(host);
        metadata.setOrientation(VERTICAL);
        metadata.setGravity(Gravity.CENTER_VERTICAL);
        info.addView(metadata, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView header = label(9, "semibold", 0xE6FFFFFF);
        header.setText("SPOTIFY");
        header.setLetterSpacing(0.06f);
        metadata.addView(header);
        title = label(12, "semibold", Color.WHITE);
        metadata.addView(title);
        artist = label(10, "regular", 0xBBFFFFFF);
        metadata.addView(artist);
        LinearLayout controls = new LinearLayout(host);
        controls.setOrientation(HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        int[] labels = { R.string.spotify_previous, R.string.spotify_play,
                R.string.spotify_next, R.string.spotify_open };
        for (int i = 0; i < buttons.length; i++) {
            final int action = i;
            ImageView button = new ImageView(host);
            buttons[i] = button;
            button.setScaleType(ImageView.ScaleType.CENTER);
            button.setContentDescription(text(labels[i]));
            button.setOnClickListener(v -> command(action));
            button.setFocusable(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(u(22), u(22));
            if (i > 0) lp.leftMargin = u(4);
            controls.addView(button, lp);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, u(22));
        clp.topMargin = u(2);
        info.addView(controls, clp);
        progress = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF1DB954));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x33FFFFFF));
        LinearLayout timeline = new LinearLayout(host);
        timeline.setOrientation(HORIZONTAL);
        timeline.setGravity(Gravity.CENTER_VERTICAL);
        timeline.addView(progress, new LinearLayout.LayoutParams(0, u(3), 1));
        time = label(9.5f, "medium", 0xBBFFFFFF);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = u(7);
        timeline.addView(time, tlp);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, u(14));
        plp.topMargin = u(2);
        info.addView(timeline, info.indexOfChild(controls), plp);
        showEmpty();
    }

    private int u(float units) { return Ui.px(host, units); }
    private String text(int resource) { return I18n.resourceString(host, resource); }
    private TextView label(float size, String font, int color) {
        TextView view = new TextView(host);
        Ui.textSize(view, size);
        view.setTypeface(Ui.font(host, font));
        view.setTextColor(color);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        return view;
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); syncVisibility(); }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); syncVisibility(); }
    @Override protected void onVisibilityChanged(View changed, int visibility) { super.onVisibilityChanged(changed, visibility); syncVisibility(); }
    @Override public void onVisibilityAggregated(boolean visible) { if (android.os.Build.VERSION.SDK_INT >= 24) super.onVisibilityAggregated(visible); syncVisibility(); }
    @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }

    private void syncVisibility() {
        if (main == null || card == null) return;
        if (isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE) {
            if (!watching) { watching = true; refresh(); }
        } else stop();
    }

    private void stop() {
        watching = false;
        main.removeCallbacks(tick);
        selectedControl = -1;
        artworkGeneration++;
        artworkUri = "";
        if (artworkTask != null) artworkTask.cancel(true);
        if (listening && manager != null) {
            try { manager.removeOnActiveSessionsChangedListener(sessions); } catch (RuntimeException ignored) { }
        }
        listening = false;
        detachController();
        displayedArt = null;
        artwork.setImageDrawable(null);
    }

    private void detachController() {
        if (controller != null) {
            try { controller.unregisterCallback(changes); } catch (RuntimeException ignored) { }
        }
        controller = null;
    }

    void refresh() {
        if (!watching) return;
        if (!MediaWatchService.granted(host) || manager == null) {
            detachController();
            showEmpty();
            return;
        }
        try {
            ComponentName listener = new ComponentName(host, MediaWatchService.class);
            if (!listening) {
                manager.addOnActiveSessionsChangedListener(sessions, listener, main);
                listening = true;
            }
            bind(manager.getActiveSessions(listener));
        } catch (RuntimeException e) {
            detachController();
            showEmpty();
        }
    }

    private static boolean isSpotify(String pkg) {
        return "com.spotify.tv.android".equals(pkg) || "com.spotify.music".equals(pkg);
    }

    private void bind(List<MediaController> sessions) {
        if (!watching) return;
        MediaController selected = null;
        if (sessions != null) for (MediaController candidate : sessions) {
            if (candidate == null || !isSpotify(candidate.getPackageName())) continue;
            if (selected == null) selected = candidate;
            PlaybackState state = candidate.getPlaybackState();
            if (state != null && state.getState() == PlaybackState.STATE_PLAYING) { selected = candidate; break; }
        }
        if (selected == null) { detachController(); showEmpty(); return; }
        if (controller == null || !controller.getSessionToken().equals(selected.getSessionToken())) {
            detachController();
            controller = selected;
            controller.registerCallback(changes, main);
        }
        renderMetadata(controller.getMetadata());
        renderPlayback(controller.getPlaybackState());
    }

    private void defaultArtwork() {
        try { artwork.setImageDrawable(host.getPackageManager().getApplicationIcon("com.spotify.tv.android")); }
        catch (Exception ignored) { artwork.setImageBitmap(Glyphs.get("music", u(40), 0xFF1DB954)); }
    }

    private void showEmpty() {
        playback = null;
        duration = 0;
        main.removeCallbacks(tick);
        displayedArt = null;
        defaultArtwork();
        boolean access = MediaWatchService.granted(host);
        title.setText(text(access ? R.string.spotify_idle_title : R.string.spotify_access_title));
        artist.setText(text(access ? R.string.spotify_idle_hint : R.string.spotify_access_hint));
        time.setText("--:-- / --:--");
        progress.setProgress(0);
        renderButtons();
        card.setContentDescription("Spotify. " + title.getText() + ". " + artist.getText());
    }

    private void renderMetadata(MediaMetadata metadata) {
        String track = metadata == null ? null : metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
        String performer = metadata == null ? null : metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
        title.setText(TextUtils.isEmpty(track) ? text(R.string.spotify_idle_title) : track);
        artist.setText(TextUtils.isEmpty(performer) ? "Spotify" : performer);
        duration = metadata == null ? 0 : metadata.getLong(MediaMetadata.METADATA_KEY_DURATION);
        Bitmap cover = null;
        if (metadata != null) {
            cover = metadata.getDescription().getIconBitmap();
            if (cover == null) cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (cover == null) cover = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        }
        bindArtwork(cover, metadata);
        card.setContentDescription("Spotify. " + title.getText() + ". " + artist.getText() + ". " + text(R.string.spotify_controls_hint));
        updateProgress();
    }

    /** Spotify TV often supplies an artwork URI rather than a Bitmap. Load it off the UI thread. */
    private void bindArtwork(Bitmap bitmap, MediaMetadata metadata) {
        String uri = "";
        if (metadata != null) {
            for (String key : new String[]{ MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                    MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI }) {
                String value = metadata.getString(key);
                if (!TextUtils.isEmpty(value)) { uri = value; break; }
            }
        }
        if (uri.isEmpty()) {
            MediaWatchService listener = MediaWatchService.instance;
            if (listener != null) try {
                for (android.service.notification.StatusBarNotification notification : listener.getActiveNotifications()) {
                    if (!isSpotify(notification.getPackageName())) continue;
                    android.graphics.drawable.Icon icon = notification.getNotification().getLargeIcon();
                    if (icon == null) continue;
                    android.graphics.drawable.Drawable drawable = icon.loadDrawable(host);
                    if (drawable instanceof android.graphics.drawable.BitmapDrawable) {
                        Bitmap notificationArt = ((android.graphics.drawable.BitmapDrawable) drawable).getBitmap();
                        if (notificationArt != null) {
                            artworkGeneration++;
                            artworkUri = "";
                            if (artworkTask != null) artworkTask.cancel(true);
                            displayedArt = notificationArt;
                            artwork.setImageBitmap(notificationArt);
                            return;
                        }
                    }
                }
            } catch (RuntimeException ignored) { }
        }
        if (uri.isEmpty() && bitmap != null && !bitmap.isRecycled()) {
            artworkGeneration++;
            artworkUri = "";
            if (artworkTask != null) artworkTask.cancel(true);
            if (displayedArt != bitmap) { displayedArt = bitmap; artwork.setImageBitmap(bitmap); }
            return;
        }
        if (uri.equals(artworkUri) && displayedArt != null) return;
        if (uri.equals(artworkUri) && artworkTask != null && !artworkTask.isDone()) return;
        artworkUri = uri;
        int generation = ++artworkGeneration;
        if (artworkTask != null) artworkTask.cancel(true);
        displayedArt = null;
        defaultArtwork();
        if (uri.isEmpty()) return;
        Bitmap cached = ART_CACHE.get(uri);
        if (cached != null) { displayedArt = cached; artwork.setImageBitmap(cached); return; }
        final String source = uri;
        final android.content.Context app = host.getApplicationContext();
        final java.lang.ref.WeakReference<SpotifyWidget> weak = new java.lang.ref.WeakReference<>(this);
        artworkTask = ART_IO.submit(() -> {
            Bitmap result = loadArtwork(app, source);
            if (result != null) ART_CACHE.put(source, result);
            new Handler(Looper.getMainLooper()).post(() -> {
                SpotifyWidget live = weak.get();
                if (live == null || !live.watching || generation != live.artworkGeneration) return;
                if (result != null) { live.displayedArt = result; live.artwork.setImageBitmap(result); }
            });
        });
    }

    private static Bitmap loadArtwork(android.content.Context app, String source) {
        java.net.HttpURLConnection connection = null;
        try {
            android.net.Uri uri = android.net.Uri.parse(source);
            String scheme = uri.getScheme();
            java.io.InputStream input;
            if ("https".equalsIgnoreCase(scheme)) {
                connection = (java.net.HttpURLConnection) new java.net.URL(source).openConnection();
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                int status = connection.getResponseCode();
                if (status != 200) return null;
                input = connection.getInputStream();
            } else if ("content".equals(scheme) || "android.resource".equals(scheme)) {
                input = app.getContentResolver().openInputStream(uri);
            } else return null;
            if (input == null) return null;
            byte[] data;
            try (java.io.InputStream stream = input; java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = stream.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted() || bytes.size() + n > 2 * 1024 * 1024) return null;
                    bytes.write(buffer, 0, n);
                }
                data = bytes.toByteArray();
            }
            android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0 || options.outWidth > 8192 || options.outHeight > 8192) return null;
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 256) options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            return android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (Exception error) {
            android.util.Log.w("SpotifyWidget", "Artwork unavailable: " + error.getClass().getSimpleName());
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private void renderPlayback(PlaybackState state) {
        playback = state;
        renderButtons();
        updateProgress();
    }

    private boolean playing() { return playback != null && playback.getState() == PlaybackState.STATE_PLAYING; }
    private boolean supports(long action) { return playback != null && (playback.getActions() & action) != 0; }

    private void renderButtons() {
        String[] glyphs = { "skip_previous", playing() ? "pause" : "play", "skip_next", "spotify_open" };
        boolean[] available = { supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
                controller != null && (supports(playing() ? PlaybackState.ACTION_PAUSE : PlaybackState.ACTION_PLAY)
                        || supports(PlaybackState.ACTION_PLAY_PAUSE)),
                supports(PlaybackState.ACTION_SKIP_TO_NEXT), true };
        for (int i = 0; i < buttons.length; i++) {
            if (buttons[i] == null) continue;
            boolean focused = selectedControl == i && card.hasFocus();
            GradientDrawable background = new GradientDrawable();
            background.setCornerRadius(u(12));
            background.setColor(focused ? Color.WHITE : 0x18FFFFFF);
            buttons[i].setBackground(background);
            buttons[i].setImageBitmap(Glyphs.get(glyphs[i], u(13), focused ? 0xFF121218 : Color.WHITE));
            buttons[i].setAlpha(available[i] ? 1f : 0.35f);
        }
        if (buttons[1] != null) buttons[1].setContentDescription(text(playing() ? R.string.spotify_pause : R.string.spotify_play));
    }

    private void updateProgress() {
        main.removeCallbacks(tick);
        long position = playback == null ? 0 : Math.max(0, playback.getPosition());
        if (playing() && playback.getLastPositionUpdateTime() > 0) {
            long elapsed = Math.max(0, SystemClock.elapsedRealtime() - playback.getLastPositionUpdateTime());
            position += (long) (elapsed * playback.getPlaybackSpeed());
        }
        if (duration > 0) position = Math.min(duration, position);
        progress.setProgress(duration > 0 ? (int) (position * 1000.0 / duration) : 0);
        if (controller != null) time.setText(formatTime(position) + " / " + (duration > 0 ? formatTime(duration) : "--:--"));
        if (watching && playing() && isShown() && getWindowVisibility() == VISIBLE) main.postDelayed(tick, 1000);
    }

    private static String formatTime(long ms) {
        long seconds = Math.max(0, ms) / 1000;
        return String.format(java.util.Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    private void activate() {
        if (!MediaWatchService.granted(host)) {
            new AlertDialog.Builder(host, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(text(R.string.spotify_access_title))
                    .setMessage(text(R.string.spotify_access_detail))
                    .setPositiveButton(text(R.string.spotify_access_action), (d, w) -> Perms.requestListener(host))
                    .setNegativeButton(text(R.string.text_not_now), null).show();
        } else if (controller == null) openSpotify();
        else {
            selectedControl = 1;
            card.requestFocus();
            renderButtons();
        }
    }

    private void leaveControls() {
        selectedControl = -1;
        renderButtons();
    }

    private void command(int action) {
        if (action == 3) { openSpotify(); return; }
        if (!MediaWatchService.granted(host)) { activate(); return; }
        if (controller == null) { openSpotify(); return; }
        try {
            MediaController.TransportControls controls = controller.getTransportControls();
            if (action == 0 && supports(PlaybackState.ACTION_SKIP_TO_PREVIOUS)) controls.skipToPrevious();
            else if (action == 2 && supports(PlaybackState.ACTION_SKIP_TO_NEXT)) controls.skipToNext();
            else if (action == 1) {
                if (playing() && (supports(PlaybackState.ACTION_PAUSE) || supports(PlaybackState.ACTION_PLAY_PAUSE))) controls.pause();
                else if (!playing() && (supports(PlaybackState.ACTION_PLAY) || supports(PlaybackState.ACTION_PLAY_PAUSE))) controls.play();
            }
        } catch (RuntimeException e) {
            Toast.makeText(host, text(R.string.spotify_command_failed), Toast.LENGTH_SHORT).show();
            refresh();
        }
    }

    private void openSpotify() {
        for (String pkg : new String[]{"com.spotify.tv.android", "com.spotify.music"}) {
            Intent intent = host.getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (intent == null) intent = host.getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent != null) { host.startActivity(intent); return; }
        }
        Toast.makeText(host, text(R.string.spotify_not_installed), Toast.LENGTH_SHORT).show();
    }

    /** Keep ordinary dashboard navigation outside control mode; Back/Up/Down leave it. */
    static boolean handleRemote(MainActivity host, KeyEvent event) {
        View focus = host.getCurrentFocus();
        View node = focus;
        SpotifyWidget widget = null;
        while (node != null) {
            if (node.getTag() instanceof SpotifyWidget) { widget = (SpotifyWidget) node.getTag(); break; }
            node = node.getParent() instanceof View ? (View) node.getParent() : null;
        }
        if (widget == null || widget.selectedControl < 0 || !widget.card.hasFocus()) return false;
        int key = event.getKeyCode();
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (key == KeyEvent.KEYCODE_BACK) { if (!down) widget.leaveControls(); return true; }
        if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (down) widget.leaveControls();
            return false;
        }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (down) {
                int next = widget.selectedControl + (key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
                if (next >= 0 && next < widget.buttons.length) {
                    widget.selectedControl = next;
                    widget.renderButtons();
                } else widget.leaveControls();
            }
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
            if (!down) widget.command(widget.selectedControl);
            return true;
        }
        return false;
    }
}
