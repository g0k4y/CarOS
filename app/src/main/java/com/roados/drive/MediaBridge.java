package com.roados.drive;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** RoadOS sesi kendisi çekmez veya kaydetmez. A2DP alıcısı cihazın sistemidir. */
final class MediaBridge {
    private final Context context;
    private final SharedPreferences preferences;
    private final Runnable changed;
    private final MediaSessionManager manager;
    private final ComponentName listener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private boolean started, listening;
    private String browserStatus = "Bekleniyor";
    private MediaBrowser browser;
    private MediaController browserController, current;
    private List<MediaController> sessions = Collections.emptyList();

    MediaBridge(Context context, SharedPreferences preferences, Runnable changed) {
        this.context = context;
        this.preferences = preferences;
        this.changed = changed;
        manager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        listener = new ComponentName(context, MediaAccessService.class);
    }

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { changed.run(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { changed.run(); }
        @Override public void onSessionDestroyed() {
            if (current == browserController) browserController = null;
            attach(null);
            refresh();
        }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionListener =
            controllers -> {
                if (!started) return;
                sessions = controllers == null ? Collections.emptyList() : controllers;
                choose();
            };

    void start() {
        if (started) return;
        started = true;
        refresh();
        connectBrowser();
    }

    void stop() {
        started = false;
        handler.removeCallbacksAndMessages(null);
        if (manager != null && listening) {
            try { manager.removeOnActiveSessionsChangedListener(sessionListener); }
            catch (RuntimeException ignored) {}
        }
        listening = false;
        attach(null);
        sessions = Collections.emptyList();
        browserController = null;
        if (browser != null) {
            try { browser.disconnect(); } catch (RuntimeException ignored) {}
            browser = null;
        }
    }

    void refresh() {
        if (!started) return;
        if (manager != null) {
            try {
                sessions = manager.getActiveSessions(listener);
                if (!listening) {
                    manager.addOnActiveSessionsChangedListener(sessionListener, listener, handler);
                    listening = true;
                }
            } catch (RuntimeException denied) {
                sessions = Collections.emptyList();
                if (listening) {
                    try { manager.removeOnActiveSessionsChangedListener(sessionListener); }
                    catch (RuntimeException ignored) {}
                    listening = false;
                }
            }
        }
        choose();
    }

    boolean notificationAccess() {
        android.app.NotificationManager nm =
                (android.app.NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (android.os.Build.VERSION.SDK_INT >= 27 && nm != null) {
            try { return nm.isNotificationListenerAccessGranted(listener); }
            catch (RuntimeException ignored) {}
        }
        String enabled = android.provider.Settings.Secure.getString(
                context.getContentResolver(), "enabled_notification_listeners");
        if (enabled != null) for (String entry : enabled.split(":")) {
            if (listener.equals(ComponentName.unflattenFromString(entry))) return true;
        }
        return false;
    }

    private static boolean isBluetoothPackage(String pkg) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase(Locale.ROOT);
        return p.equals("com.android.bluetooth") || p.contains("bluetooth")
                || p.equals("com.ts.mainui") || p.startsWith("com.ts.bt")
                || p.contains("btmusic") || p.contains("btaudio");
    }

    private void connectBrowser() {
        if (!started || browser != null) return;
        ComponentName cn = null;
        Intent intent = new Intent("android.media.browse.MediaBrowserService");
        try {
            for (ResolveInfo ri : context.getPackageManager().queryIntentServices(intent, 0)) {
                if (ri.serviceInfo != null && ri.serviceInfo.exported
                        && isBluetoothPackage(ri.serviceInfo.packageName)) {
                    ComponentName candidate = new ComponentName(ri.serviceInfo.packageName, ri.serviceInfo.name);
                    if (cn == null || "com.android.bluetooth".equals(candidate.getPackageName())) cn = candidate;
                }
            }
            if (cn == null) {
                browserStatus = "Standart BT medya servisi bulunamadı";
                changed.run();
                return;
            }
            browserStatus = "Standart BT medya servisine bağlanılıyor";
            browser = new MediaBrowser(context, cn, new MediaBrowser.ConnectionCallback() {
                @Override public void onConnected() {
                    if (!started || browser == null) return;
                    try {
                        MediaSession.Token token = browser.getSessionToken();
                        browserController = new MediaController(context, token);
                        browserStatus = "BT medya servisi erişilebilir";
                    } catch (RuntimeException ex) {
                        browserController = null;
                        browserStatus = "BT oturumu okunamadı";
                    }
                    choose();
                }
                @Override public void onConnectionSuspended() {
                    browserController = null;
                    browserStatus = "BT medya servisi kesildi";
                    choose();
                }
                @Override public void onConnectionFailed() {
                    browserController = null;
                    browserStatus = "BT medya servisi erişimi reddedildi";
                    choose();
                }
            }, null);
            browser.connect();
        } catch (RuntimeException ex) {
            browser = null;
            browserController = null;
            browserStatus = "BT medya servisi kullanılamıyor";
            choose();
        }
    }

    void reconnect() {
        if (!started) return;
        browserController = null;
        if (browser != null) {
            try { browser.disconnect(); } catch (RuntimeException ignored) {}
            browser = null;
        }
        choose();
        refresh();
        connectBrowser();
    }

    private void choose() {
        if (!started) return;
        String selected = preferences.getString("media_source", "");
        String vendor = preferences.getString("bt_app", "");
        ComponentName vendorComponent = ComponentName.unflattenFromString(vendor);
        String vendorPackage = vendorComponent == null ? "" : vendorComponent.getPackageName();
        MediaController best = null;
        int bestScore = Integer.MIN_VALUE;
        ArrayList<MediaController> candidates = new ArrayList<>(sessions);
        if (browserController != null) candidates.add(browserController);

        for (MediaController c : candidates) {
            if (c == null) continue;
            try {
                String pkg = c.getPackageName();
                boolean eligible = selected.isEmpty()
                        ? isBluetoothPackage(pkg) || pkg.equals(vendorPackage) || c == browserController
                        : pkg.equals(selected);
                if (!eligible) continue;
                int score = c == browserController ? 10 : 0;
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) score += 100;
                MediaMetadata m = c.getMetadata();
                if (m != null && (!empty(m.getString(MediaMetadata.METADATA_KEY_TITLE))
                        || !empty(m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)))) score += 40;
                if (score > bestScore) { best = c; bestScore = score; }
            } catch (RuntimeException ignored) {}
        }
        attach(best);
        changed.run();
    }

    private void attach(MediaController next) {
        if (current != null && next != null
                && current.getSessionToken().equals(next.getSessionToken())) return;
        if (current != null) {
            try { current.unregisterCallback(callback); } catch (RuntimeException ignored) {}
        }
        current = next;
        if (current != null) {
            try { current.registerCallback(callback, handler); }
            catch (RuntimeException ex) { current = null; }
        }
    }

    static boolean empty(String v) { return v == null || v.trim().isEmpty(); }

    MediaMetadata metadata() {
        try { return current == null ? null : current.getMetadata(); }
        catch (RuntimeException ex) { return null; }
    }
    PlaybackState state() {
        try { return current == null ? null : current.getPlaybackState(); }
        catch (RuntimeException ex) { return null; }
    }
    String sourcePackage() {
        try { return current == null ? "" : current.getPackageName(); }
        catch (RuntimeException ex) { return ""; }
    }
    String browserStatus() { return browserStatus; }
    boolean hasController() { return current != null; }
    List<String> packages() {
        ArrayList<String> result = new ArrayList<>();
        for (MediaController c : sessions) {
            String p = c.getPackageName();
            if (!result.contains(p)) result.add(p);
        }
        if (browserController != null && !result.contains(browserController.getPackageName()))
            result.add(browserController.getPackageName());
        return result;
    }
    boolean canControl() {
        return current != null || preferences.getBoolean("key_fallback", false);
    }

    /** Komutun gönderilmesi, MCU tarafından uygulandığının kanıtı değildir. */
    String command(int key) {
        if (current != null) {
            try {
                PlaybackState s = state();
                long actions = s == null ? 0L : s.getActions();
                MediaController.TransportControls tc = current.getTransportControls();
                switch (key) {
                    case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
                        if ((actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0) { tc.skipToPrevious(); return "Önceki komutu gönderildi"; }
                        break;
                    case KeyEvent.KEYCODE_MEDIA_NEXT:
                        if ((actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0) { tc.skipToNext(); return "Sonraki komutu gönderildi"; }
                        break;
                    case KeyEvent.KEYCODE_MEDIA_PLAY:
                        if ((actions & PlaybackState.ACTION_PLAY) != 0) { tc.play(); return "Oynat komutu gönderildi"; }
                        break;
                    case KeyEvent.KEYCODE_MEDIA_PAUSE:
                        if ((actions & PlaybackState.ACTION_PAUSE) != 0) { tc.pause(); return "Duraklat komutu gönderildi"; }
                        break;
                    default: break;
                }
                boolean down = current.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
                boolean up = current.dispatchMediaButtonEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
                if (down || up) return "Medya komutu gönderildi";
            } catch (RuntimeException ignored) {}
        }
        if (preferences.getBoolean("key_fallback", false)) {
            try {
                AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
                    am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
                    return "Sistem medya tuşu gönderildi; sonucu kontrol et";
                }
            } catch (RuntimeException ignored) {}
        }
        return "Bu kaynak denetim komutunu kabul etmedi";
    }
    void seek(long position) {
        PlaybackState s = state();
        if (current != null && s != null && (s.getActions() & PlaybackState.ACTION_SEEK_TO) != 0) {
            try { current.getTransportControls().seekTo(position); } catch (RuntimeException ignored) {}
        }
    }
    long position(long length) {
        PlaybackState s = state();
        if (s == null || s.getPosition() < 0) return -1;
        long pos = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0)
            pos += (long)((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        return Math.max(0, length > 0 ? Math.min(length, pos) : pos);
    }
}
