package com.roados.drive;

import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.media.MediaMetadata;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity {
    private static final int BG = 0xFF101016, PANEL = 0xFF202029, PANEL2 = 0xFF34343F;
    private static final int ACCENT = 0xFFFF5577, INK = 0xFFFFFFFF, MUTED = 0xFFC5C5D0;
    private static final int LINE = 0xFF555563, AMBER = 0xFFEDC283;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private MediaBridge media;
    private LinearLayout page;
    private TextView clock, status, song, artist, album, source, elapsed, duration, emptyHint, play;
    private TextView prev, next;
    private ImageView artwork;
    private TextView artworkFallback;
    private SeekBar progress;
    private TextView connectionInfo;
    private boolean running, registered, dragging, compact;
    private long length;
    private int tab = 0;
    private MediaMetadata lastArtwork;
    private LinearLayout playerPanel;
    private String artKey = "";
    private int artGeneration;
    private final java.util.concurrent.ExecutorService artWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean seekPending;
    private long seekTarget, seekUntil;
    @Override protected void onDestroy() { artGeneration++; artWorker.shutdownNow(); super.onDestroy(); }

    private float uiScale = 1f;

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            updateStatus();
            if (connectionInfo != null) connectionInfo.setText(connectionSummary());
        }
    };
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (tab == 0) updateProgress();
            handler.postDelayed(this, 1000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("roados", MODE_PRIVATE);
        media = new MediaBridge(this, prefs, this::refreshMedia);
        if (state != null) tab = state.getInt("tab", 0);
        applyBrightness();
        showPage();
    }
    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        showPage();
    }
    @Override protected void onSaveInstanceState(Bundle b) {
        b.putInt("tab", tab);
        super.onSaveInstanceState(b);
    }
    @Override protected void onStart() {
        super.onStart();
        running = true;
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        f.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
        try { registerReceiver(events, f); registered = true; }
        catch (RuntimeException ignored) {}
        media.start();
        handler.removeCallbacks(ticker);
        if (tab == 0) handler.post(ticker);
    }
    @Override protected void onResume() {
        super.onResume();
        updateStatus();
        media.refresh();
        handler.postDelayed(() -> { if (running) media.refresh(); }, 900);
    }
    @Override protected void onStop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        if (registered) { unregisterReceiver(events); registered = false; }
        media.stop();
        super.onStop();
    }
    @Override public void onBackPressed() {
        if (tab != 0) selectTab(0); else super.onBackPressed();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density * uiScale);
    }
    private int rawDp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
    private void applyBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = prefs.getBoolean("night", false) ? 0.25f : -1f;
        getWindow().setAttributes(lp);
    }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }
    private GradientDrawable cardShape() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{PANEL, 0xFF181820});
        g.setCornerRadius(dp(19));
        g.setStroke(dp(1), LINE);
        return g;
    }
    private void clickStyle(View v, int color, int radius) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                shape(color, radius), shape(Color.WHITE, radius)));
        v.setFocusable(true);
        v.setClickable(true);
    }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }
    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private void space(LinearLayout parent, int amount) {
        View view = new View(this);
        if (parent.getOrientation() == LinearLayout.VERTICAL)
            parent.addView(view, new LinearLayout.LayoutParams(1, dp(amount)));
        else parent.addView(view, new LinearLayout.LayoutParams(dp(amount), 1));
    }
    private void fill(LinearLayout parent) {
        View view = new View(this);
        if (parent.getOrientation() == LinearLayout.VERTICAL)
            parent.addView(view, new LinearLayout.LayoutParams(1, 0, 1));
        else parent.addView(view, new LinearLayout.LayoutParams(0, 1, 1));
    }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size * uiScale);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }
    private TextView line(String value, int size, int color, boolean bold) {
        TextView t = text(value, size, color, bold);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }
    private TextView button(String label, boolean primary, Runnable run) {
        TextView b = text(label, 15, primary ? BG : INK, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(rawDp(48));
        b.setPadding(dp(12), dp(8), dp(12), dp(8));
        clickStyle(b, primary ? ACCENT : PANEL2, 12);
        b.setOnClickListener(v -> run.run());
        return b;
    }
    private void pair(LinearLayout parent, View a, View b) {
        LinearLayout line = row();
        line.addView(a, new LinearLayout.LayoutParams(0, -2, 1));
        space(line, 8);
        line.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(line, new LinearLayout.LayoutParams(-1, -2));
    }
    private LinearLayout card() {
        LinearLayout c = column();
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(cardShape());
        return c;
    }

    private void clearRefs() {
        song = artist = album = source = elapsed = duration = emptyHint = play = prev = next = null;
        artwork = null; artworkFallback = null; progress = null; connectionInfo = null;
        dragging = false; lastArtwork = null; artKey = ""; artGeneration++; playerPanel = null; seekPending = false;
    }
    private void selectTab(int selected) {
        if (tab == selected) return;
        tab = selected;
        showPage();
        if (running) {
            handler.removeCallbacks(ticker);
            if (tab == 0) handler.post(ticker);
        }
    }
    private String btStatus() {
        try {
            BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
            if (a == null) return "BT: OEM";
            return a.isEnabled() ? "BT: Açık" : "BT: Kapalı";
        } catch (RuntimeException e) { return "BT: OEM"; }
    }
    private void updateStatus() {
        if (clock != null) clock.setText(new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
        if (status != null) {
            String statusText = btStatus();
            status.setText(statusText);
            status.setTextColor(statusText.endsWith("Açık") ? ACCENT : MUTED);
        }
    }
    private void showPage() {
        clearRefs();
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        float w = m.widthPixels / m.density, h = m.heightPixels / m.density;
        compact = w < 760 || h < 460;
        uiScale = Math.max(0.78f, Math.min(1f, Math.min(w / 760f, h / 460f)));

        LinearLayout root = column();
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF30213C, BG, 0xFF17243A}));
        root.setPadding(dp(15), dp(7), dp(15), dp(9));

        LinearLayout top = row();
        TextView logo = text("R", 21, BG, true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(shape(ACCENT, 10));
        top.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        space(top, 9);
        top.addView(text("RoadOS", 20, INK, true));
        fill(top);
        status = line("", 14, MUTED, true);
        top.addView(status);
        space(top, 15);
        clock = text("", 23, INK, true);
        top.addView(clock);
        space(top, 10);
        TextView exit = button("Çık", false, this::finish);
        exit.setMinHeight(0);
        top.addView(exit, new LinearLayout.LayoutParams(dp(72), dp(38)));
        root.addView(top, new LinearLayout.LayoutParams(-1, dp(44)));
        space(root, 7);

        LinearLayout content = row();
        content.setGravity(Gravity.TOP);
        LinearLayout nav = column();
        nav.setBackground(shape(0xFF202029, 16));
        nav.setPadding(dp(5), dp(5), dp(5), dp(5));
        String[] labels = {"Medya", "Bağlantı", "Uygulamalar", "Ayarlar"};
        int[] icons = {0, 1, 2, 3};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2), dp(3), dp(2), dp(3));
            boolean selected = tab == i;
            Glyph glyph = new Glyph(this, icons[i], selected ? ACCENT : MUTED);
            item.addView(glyph, new LinearLayout.LayoutParams(dp(24), dp(24)));
            space(item, 3);
            TextView label = text(labels[i], compact ? 12 : 13, selected ? ACCENT : MUTED, true);
            label.setGravity(Gravity.CENTER);
            item.addView(label, new LinearLayout.LayoutParams(-1, -2));
            item.setContentDescription(labels[i]);
            clickStyle(item, selected ? PANEL2 : 0xFF202029, 12);
            item.setOnClickListener(v -> selectTab(index));
            nav.addView(item, new LinearLayout.LayoutParams(-1, 0, 1));
            if (i != labels.length - 1) space(nav, 4);
        }
        content.addView(nav, new LinearLayout.LayoutParams(dp(88), -1));
        space(content, 10);
        page = column();
        content.addView(page, new LinearLayout.LayoutParams(0, -1, 1));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        if (tab == 0) mediaPage();
        else if (tab == 1) connectionPage();
        else if (tab == 2) appsPage();
        else settingsPage();
        updateStatus();
        refreshMedia();
    }

    private void mediaPage() {
        LinearLayout header = row();
        header.addView(text("Müzik", 24, INK, true));
        fill(header);
        TextView label = line("Telefon sesi • Bluetooth", 13, MUTED, false);
        header.addView(label);
        page.addView(header, new LinearLayout.LayoutParams(-1, dp(29)));
        space(page, 7);

        LinearLayout player = card();
        playerPanel = player;
        player.setOrientation(LinearLayout.HORIZONTAL);
        player.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout cover = new FrameLayout(this);
        cover.setBackground(shape(0xFF37313F, 22));
        cover.setClipToOutline(true);
        artworkFallback = text("♫", 76, INK, true);
        artworkFallback.setGravity(Gravity.CENTER);
        cover.addView(artworkFallback, new FrameLayout.LayoutParams(-1, -1));
        artwork = new ImageView(this);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setVisibility(View.GONE);
        cover.addView(artwork, new FrameLayout.LayoutParams(-1, -1));
        int imageSize = Math.max(90, Math.min(dp(245), Math.min(getResources().getDisplayMetrics().widthPixels / 3, getResources().getDisplayMetrics().heightPixels / 2)));
        player.addView(cover, new LinearLayout.LayoutParams(imageSize, imageSize));
        space(player, 22);
        LinearLayout info = column();
        info.setGravity(Gravity.CENTER_VERTICAL);
        player.addView(info, new LinearLayout.LayoutParams(0, -1, 1));
        source = line("ŞİMDİ ÇALIYOR", 12, MUTED, true);
        info.addView(source);
        space(info, 9);
        song = text("Müzik bekleniyor", compact ? 23 : 29, INK, true);
        song.setMaxLines(2); song.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(song);
        space(info, 5);
        artist = line("Telefonunu bağla", 18, MUTED, false);
        info.addView(artist);
        album = line("", 13, MUTED, false);
        info.addView(album);
        space(info, 12);

        progress = new SeekBar(this);
        progress.setMax(1000);
        progress.setProgressTintList(ColorStateList.valueOf(INK));
        progress.setThumbTintList(ColorStateList.valueOf(INK));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
        progress.setPadding(dp(1), 0, dp(1), 0);
        progress.setContentDescription("Şarkı konumu");
        progress.setEnabled(false);
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                if (fromUser && length > 0 && elapsed != null) elapsed.setText(time(length*p/1000));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar s) {
                if (length > 0) {
                    seekTarget = length * s.getProgress() / 1000;
                    seekPending = media.seek(seekTarget);
                    seekUntil = android.os.SystemClock.elapsedRealtime() + 2500;
                    if (!seekPending) toast("Bu Bluetooth kaynağı ileri sarmayı desteklemiyor");
                }
                dragging = false;
            }
        });
        info.addView(progress, new LinearLayout.LayoutParams(-1, dp(24)));
        LinearLayout times = row();
        elapsed = text("—:—", 12, MUTED, false);
        duration = text("—:—", 12, MUTED, false);
        times.addView(elapsed);
        fill(times);
        times.addView(duration);
        info.addView(times);
        space(info, 8);

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        prev = button("|◀", false, () -> send(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        prev.setContentDescription("Önceki şarkı");
        prev.setTextSize(26 * uiScale);
        next = button("▶|", false, () -> send(KeyEvent.KEYCODE_MEDIA_NEXT));
        next.setTextSize(26 * uiScale);
        next.setContentDescription("Sonraki şarkı");
        play = button("▶", true, () -> {
            PlaybackState ps = media.state();
            if (ps == null) send(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            else send(ps.getState() == PlaybackState.STATE_PLAYING
                    ? KeyEvent.KEYCODE_MEDIA_PAUSE : KeyEvent.KEYCODE_MEDIA_PLAY);
        });
        play.setTextSize(24 * uiScale);
        int touch = Math.max(dp(48), rawDp(48));
        controls.addView(prev, new LinearLayout.LayoutParams(0, touch, 1));
        space(controls, 5);
        controls.addView(play, new LinearLayout.LayoutParams(0, touch, 1));
        space(controls, 5);
        controls.addView(next, new LinearLayout.LayoutParams(0, touch, 1));
        info.addView(controls, new LinearLayout.LayoutParams(-1, -2));
        page.addView(player, new LinearLayout.LayoutParams(-1, 0, 1));
        space(page, 7);

        LinearLayout footer = row();
        TextView bt = button("Orijinal Bluetooth", false, this::openBluetooth);
        footer.addView(bt, new LinearLayout.LayoutParams(dp(165), -2));
        space(footer, 9);
        emptyHint = line("Bağlantı durumu okunuyor", 13, MUTED, false);
        footer.addView(emptyHint, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(footer, new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout scrollPage(String title, String subtitle) {
        page.addView(text(title, 24, INK, true));
        space(page, 5);
        page.addView(text(subtitle, 13, MUTED, false));
        space(page, 8);
        ScrollView sc = new ScrollView(this);
        sc.setFillViewport(true);
        sc.setClipToPadding(false);
        LinearLayout body = column();
        body.setPadding(0, 0, dp(3), dp(5));
        sc.addView(body, new ScrollView.LayoutParams(-1, -2));
        page.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1));
        return body;
    }

    private void connectionPage() {
        LinearLayout body = scrollPage("Telefon bağlantısı", "iPhone ve Android • Mevcut araç Bluetooth'u");
        LinearLayout c = card();
        c.addView(text("Bluetooth bağlantısı", 19, INK, true));
        space(c, 8);
        connectionInfo = text(connectionSummary(), 14, MUTED, false);
        c.addView(connectionInfo);
        space(c, 10);
        pair(c, button("Orijinal Bluetooth", true, this::openBluetooth),
                button("Android BT ayarları", false, () -> safeStart(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))));
        space(c, 7);
        c.addView(button("Bluetooth uygulamasını seç", false, this::chooseVendor));
        body.addView(c);
        space(body, 10);

        c = card();
        c.addView(text("RoadOS medya erişimi", 19, INK, true));
        space(c, 7);
        c.addView(text("Şarkı verisi ve kontrol için Android'in medya oturumu gerekir. MCU bilgiyi yalnızca kendi uygulamasına veriyorsa burada görünmez.", 14, MUTED, false));
        space(c, 8);
        pair(c, button("Medya erişimi izni", true, () -> safeStart(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))),
                button("Yenile / yeniden bağlan", false, () -> { media.reconnect(); refreshMedia(); toast("Medya kaynakları yeniden kontrol edildi"); }));
        space(c, 7);
        c.addView(button("Medya kaynağını seç", false, this::chooseSource));
        body.addView(c);
    }

    private String connectionSummary() {
        return btStatus() + " (Android katmanı)\n"
                + media.browserStatus() + "\n"
                + "Medya erişimi: " + (media.notificationAccess() ? "İzinli" : "İzin verilmedi") + "\n"
                + "Oturum: " + (media.hasController() ? media.sourcePackage() : "Algılanmadı") + "\n"
                + "Telefonun gerçek bağlantı durumunu orijinal Bluetooth ekranından doğrula.";
    }

    private void appsPage() {
        LinearLayout body = scrollPage("Uygulamalar", "Multimedya cihazında kurulu uygulamalar");
        LinearLayout featured = card();
        pair(featured, button("Navigasyon aç", true, () -> safeStart(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))),
                button("Bluetooth aç", false, this::openBluetooth));
        body.addView(featured);
        space(body, 8);
        ArrayList<AppEntry> entries = apps();
        for (int i = 0; i < entries.size(); i += 2) {
            AppEntry a = entries.get(i);
            LinearLayout r = row();
            r.addView(button(a.label, false, () -> launch(a.component)), new LinearLayout.LayoutParams(0, -2, 1));
            space(r, 8);
            if (i + 1 < entries.size()) {
                AppEntry b = entries.get(i + 1);
                r.addView(button(b.label, false, () -> launch(b.component)), new LinearLayout.LayoutParams(0, -2, 1));
            } else r.addView(new View(this), new LinearLayout.LayoutParams(0, -2, 1));
            body.addView(r);
            space(body, 6);
        }
        if (entries.isEmpty()) body.addView(text("Başka açılabilir uygulama bulunamadı.", 15, MUTED, false));
    }

    private void settingsPage() {
        LinearLayout body = scrollPage("Ayarlar", "Bu değişiklikleri araç park halindeyken yap.");
        LinearLayout c = card();
        c.addView(text("Ekran", 19, INK, true));
        space(c, 5);
        Switch night = new Switch(this);
        night.setText("Düşük parlaklık (yalnız RoadOS)");
        night.setTextColor(INK); night.setChecked(prefs.getBoolean("night", false));
        night.setMinHeight(rawDp(48));
        night.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("night", on).apply(); applyBrightness();
        });
        c.addView(night);
        c.addView(button("Android sistem ayarları", false, () -> safeStart(new Intent(Settings.ACTION_SETTINGS))));
        body.addView(c);
        space(body, 9);

        c = card();
        c.addView(text("Medya uyumluluğu", 19, INK, true));
        space(c, 5);
        Switch fallback = new Switch(this);
        fallback.setText("Sistem medya tuşlarını dene");
        fallback.setTextColor(INK); fallback.setMinHeight(rawDp(48));
        fallback.setChecked(prefs.getBoolean("key_fallback", false));
        fallback.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean("key_fallback", on).apply(); refreshMedia();
        });
        c.addView(fallback);
        c.addView(text("Deneysel: Komut aktif başka bir oynatıcıya gidebilir. MCU'nun tepki vereceği garanti değildir.", 13, AMBER, false));
        space(c, 9);
        c.addView(button("Uyumluluk raporunu kopyala", false, this::report));
        space(c, 7);
        c.addView(text("RoadOS 2.0-beta • Android API 23+\nCihaz: " + Build.MODEL + " • SDK " + Build.VERSION.SDK_INT, 13, MUTED, false));
        body.addView(c);
    }

    private void refreshMedia() {
        if (connectionInfo != null) connectionInfo.setText(connectionSummary());
        if (song == null) return;
        MediaMetadata m = media.metadata();
        String title = metadata(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String performer = metadata(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        String albumTitle = metadata(m, MediaMetadata.METADATA_KEY_ALBUM);
        boolean hasTitle = !MediaBridge.empty(title);
        song.setText(hasTitle ? title : "Müzik bekleniyor");
        artist.setText(!MediaBridge.empty(performer) ? performer : hasTitle ? "Sanatçı bilgisi yok" : "Telefonundan müzik başlat");
        album.setText(MediaBridge.empty(albumTitle) ? "" : albumTitle);
        source.setText(media.hasController() ? "MEDYA OTURUMU • " + appLabel(media.sourcePackage()) : "BLUETOOTH • BEKLENİYOR");
        String key = title + "\n" + performer + "\n" + albumTitle + "\n" + metadata(m, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
        Bitmap supplied = null;
        if (m != null) try {
            supplied = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (supplied == null) supplied = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (supplied == null) supplied = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        } catch (RuntimeException ignored) {}
        if (supplied != null) key += "|bitmap:" + supplied.getGenerationId();
        if (!key.equals(artKey)) {
            artKey = key; seekPending = false;
            final int generation = ++artGeneration;
            final Bitmap original = supplied;
            final String uri = metadata(m, MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI);
            final int seed = (title + performer).hashCode();
            applyArtwork(null, seed);
            if (original != null || !uri.isEmpty()) artWorker.execute(() -> {
                Bitmap result = null;
                try {
                    if (original != null) {
                        float scale = Math.min(1f, 320f / Math.max(original.getWidth(), original.getHeight()));
                        result = Bitmap.createScaledBitmap(original, Math.max(1,(int)(original.getWidth()*scale)), Math.max(1,(int)(original.getHeight()*scale)), true);
                    } else result = readArtwork(uri);
                } catch (Exception ignored) {}
                final Bitmap ready = result;
                handler.post(() -> { if (generation == artGeneration && artwork != null && !isDestroyed()) applyArtwork(ready, seed); });
            });
        }
        PlaybackState s = media.state();
        boolean playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
        play.setText(playing ? "Ⅱ" : "▶");
        play.setContentDescription(playing ? "Duraklat" : "Oynat / duraklat");
        for (TextView control : new TextView[]{prev, play, next}) {
            control.setEnabled(media.canControl());
            control.setAlpha(media.canControl() ? 1f : .38f);
        }
        length = m == null ? 0 : Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION));
        progress.setEnabled(length > 0 && s != null && media.hasController());
        emptyHint.setText(hasTitle ? (length <= 0 ? "Süre bilgisi yok" : "İleri sarma: " + (s != null && (s.getActions() & PlaybackState.ACTION_SEEK_TO) != 0 ? "Destekleniyor" : "Deneysel"))
                : media.hasController() ? "Kaynak bulundu; şarkı verisi bekleniyor"
                : "Veri yok • Orijinal Bluetooth'u aç");
        updateProgress();
    }
    private Bitmap readArtwork(String value) throws java.io.IOException {
        Uri uri = Uri.parse(value);
        if (!"content".equals(uri.getScheme()) && !"android.resource".equals(uri.getScheme())) return null;
        android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) { android.graphics.BitmapFactory.decodeStream(in, null, opts); }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
        opts.inSampleSize = 1;
        while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 640) opts.inSampleSize *= 2;
        opts.inJustDecodeBounds = false;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) { return android.graphics.BitmapFactory.decodeStream(in, null, opts); }
    }
    private void applyArtwork(Bitmap bmp, int seed) {
        if (artwork == null || playerPanel == null) return;
        int color = Color.HSVToColor(new float[]{(seed & 0x7fffffff) % 360, .48f, .65f});
        if (bmp != null) {
            Bitmap sample = Bitmap.createScaledBitmap(bmp, 8, 8, true);
            int r=0,g=0,b=0;
            for (int y=0;y<8;y++) for (int x=0;x<8;x++) { int c=sample.getPixel(x,y); r+=Color.red(c); g+=Color.green(c); b+=Color.blue(c); }
            color=Color.rgb(r/64,g/64,b/64);
        }
        artwork.setImageBitmap(bmp);
        artwork.setVisibility(bmp == null ? View.GONE : View.VISIBLE);
        artworkFallback.setVisibility(bmp == null ? View.VISIBLE : View.GONE);
        GradientDrawable gradient = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{shade(color,.52f), shade(color,.26f), 0xFF16161E});
        gradient.setCornerRadius(dp(24));
        if (bmp != null) {
            Bitmap tiny = Bitmap.createScaledBitmap(bmp, 12, 12, true);
            android.graphics.drawable.BitmapDrawable blur = new android.graphics.drawable.BitmapDrawable(getResources(), tiny);
            blur.setGravity(Gravity.FILL); blur.setFilterBitmap(true);
            GradientDrawable veil = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xB8000000,0xE6101018});
            playerPanel.setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{blur, veil}));
            playerPanel.setOutlineProvider(new ViewOutlineProvider() { @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(24)); } });
            playerPanel.setClipToOutline(true);
        } else playerPanel.setBackground(gradient);
        artworkFallback.setBackground(shape(shade(color,.8f),22));
    }
    private int shade(int c, float factor) { return Color.rgb((int)(Color.red(c)*factor),(int)(Color.green(c)*factor),(int)(Color.blue(c)*factor)); }
    private String metadata(MediaMetadata m, String... keys) {
        if (m != null) for (String key : keys) {
            try { String s = m.getString(key); if (!MediaBridge.empty(s)) return s; }
            catch (RuntimeException ignored) {}
        }
        return "";
    }
    private static String time(long ms) {
        if (ms < 0) return "—:—";
        return String.format(Locale.ROOT, "%d:%02d", ms/60000, (ms/1000)%60);
    }
    private void updateProgress() {
        if (progress == null || dragging) return;
        long pos = media.position(length);
        if (seekPending) {
            if (pos >= 0 && Math.abs(pos-seekTarget) < 1800) seekPending = false;
            else if (android.os.SystemClock.elapsedRealtime() < seekUntil) pos = seekTarget;
            else { seekPending = false; toast("Konum değişikliği kaynaktan doğrulanamadı"); }
        }
        elapsed.setText(time(pos));
        duration.setText(length > 0 ? time(length) : "—:—");
        progress.setProgress(length > 0 && pos >= 0 ? (int)Math.min(1000, pos*1000.0/length) : 0);
    }
    private void send(int key) { toast(media.command(key)); }
    private String appLabel(String pkg) {
        try { return getPackageManager().getApplicationLabel(
                getPackageManager().getApplicationInfo(pkg, 0)).toString(); }
        catch (Exception ignored) { return pkg; }
    }
    private void toast(String value) { Toast.makeText(this, value, Toast.LENGTH_SHORT).show(); }
    private boolean safeStart(Intent intent) {
        try { startActivity(intent); return true; }
        catch (RuntimeException ignored) { toast("Bu ekran cihazda açılamadı"); return false; }
    }
    private boolean launch(ComponentName c) {
        return safeStart(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(c));
    }

    private static class AppEntry {
        final String label; final ComponentName component;
        AppEntry(String label, ComponentName component) { this.label = label; this.component = component; }
    }
    private ArrayList<AppEntry> apps() {
        PackageManager pm = getPackageManager();
        ArrayList<AppEntry> list = new ArrayList<>();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        try {
            for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
                if (ri.activityInfo == null || !ri.activityInfo.exported || getPackageName().equals(ri.activityInfo.packageName)) continue;
                ComponentName cn = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name);
                list.add(new AppEntry(String.valueOf(ri.loadLabel(pm)), cn));
            }
        } catch (RuntimeException ignored) {}
        Collections.sort(list, (a,b) -> a.label.compareToIgnoreCase(b.label));
        return list;
    }
    private void openBluetooth() {
        String value = prefs.getString("bt_app", "");
        ComponentName selected = ComponentName.unflattenFromString(value);
        if (selected != null) { if (launch(selected)) return; }
        // 8227L'nin bazı TS sürümlerinde com.ts.MainUI Bluetooth uygulamasına açılır.
        // Cihazda gerçekten bulunan launcher activity dışında bileşen çağrılmaz.
        ArrayList<AppEntry> candidates = apps();
        for (AppEntry a : candidates) {
            String n = (a.label + " " + a.component.getPackageName()).toLowerCase(Locale.ROOT);
            if (n.contains("com.ts.mainui") || n.contains("bluetooth") || n.contains("btmusic") || n.contains("btaudio")) {
                if (launch(a.component)) {
                    prefs.edit().putString("bt_app", a.component.flattenToString()).apply();
                    return;
                }
            }
        }
        chooseVendor();
    }
    private void chooseVendor() {
        ArrayList<AppEntry> list = apps();
        if (list.isEmpty()) { safeStart(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return; }
        String[] labels = new String[list.size() + 1];
        labels[0] = "Android Bluetooth ayarları";
        for (int i = 0; i < list.size(); i++) {
            AppEntry a = list.get(i);
            labels[i+1] = a.label + "\n" + a.component.getPackageName();
        }
        new AlertDialog.Builder(this).setTitle("Cihazın kendi Bluetooth uygulamasını seç")
                .setItems(labels, (d, i) -> {
                    if (i == 0) safeStart(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                    else {
                        ComponentName cn = list.get(i-1).component;
                        prefs.edit().putString("bt_app", cn.flattenToString()).apply();
                        media.refresh();
                        launch(cn);
                    }
                }).setNegativeButton("İptal", null).show();
    }
    private void chooseSource() {
        List<String> packages = media.packages();
        String[] labels = new String[packages.size()+1];
        labels[0] = "Otomatik • yalnız BT / seçilen orijinal uygulama";
        for (int i = 0; i < packages.size(); i++)
            labels[i+1] = appLabel(packages.get(i)) + "\n" + packages.get(i);
        new AlertDialog.Builder(this).setTitle("Erişilebilir medya kaynakları")
                .setItems(labels, (d, i) -> {
                    prefs.edit().putString("media_source", i == 0 ? "" : packages.get(i-1)).apply();
                    media.refresh();
                }).setNegativeButton("İptal", null).show();
    }
    private void report() {
        StringBuilder b = new StringBuilder("RoadOS 2.0-beta uyumluluk raporu\n");
        b.append("Model: ").append(Build.MODEL).append("\nSDK: ").append(Build.VERSION.SDK_INT)
                .append("\nAndroid: ").append(Build.VERSION.RELEASE).append("\n")
                .append(connectionSummary()).append("\n");
        b.append("Seçili BT bileşeni: ").append(prefs.getString("bt_app", "")).append("\n");
        b.append("Medya oturumu paketleri: ").append(media.packages()).append("\n");
        b.append("Şarkı metaverisi okunuyor: ").append(!MediaBridge.empty(metadata(media.metadata(),
                MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE))).append("\n");
        b.append("BT adayları:\n");
        for (AppEntry a : apps()) {
            String n = (a.label + " " + a.component.getPackageName()).toLowerCase(Locale.ROOT);
            if (n.contains("bluetooth") || n.contains("com.ts") || n.contains("btmusic") || n.contains("btaudio"))
                b.append(a.component.flattenToString()).append("\n");
        }
        new AlertDialog.Builder(this).setTitle("Uyumluluk raporu")
                .setMessage(b.toString())
                .setPositiveButton("Kopyala", (d, which) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) { cm.setPrimaryClip(ClipData.newPlainText("RoadOS raporu", b)); toast("Rapor kopyalandı"); }
                }).setNegativeButton("Kapat", null).show();
    }

    /** Dört basit vektör çizgisi; bitmap, WebView ve harici ikon kütüphanesi yok. */
    private static class Glyph extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(3);
        private final int type;
        Glyph(Context c, int type, int color) {
            super(c); this.type = type;
            p.setColor(color); p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(1.8f); p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }
        @Override protected void onDraw(android.graphics.Canvas c) {
            super.onDraw(c); c.save(); c.scale(getWidth()/24f, getHeight()/24f);
            if (type == 0) {
                c.drawRoundRect(3, 5, 21, 19, 3, 3, p);
                c.drawLine(10, 9, 15, 12, p); c.drawLine(15, 12, 10, 15, p); c.drawLine(10,15,10,9,p);
            } else if (type == 1) {
                c.drawLine(12, 2, 12, 22, p); c.drawLine(12, 2, 18, 8, p);
                c.drawLine(18,8,6,18,p); c.drawLine(6,6,18,16,p); c.drawLine(18,16,12,22,p);
            } else if (type == 2) {
                c.drawRoundRect(3,3,10,10,1.5f,1.5f,p); c.drawRoundRect(14,3,21,10,1.5f,1.5f,p);
                c.drawRoundRect(3,14,10,21,1.5f,1.5f,p); c.drawRoundRect(14,14,21,21,1.5f,1.5f,p);
            } else {
                c.drawLine(4,5,20,5,p); c.drawLine(4,12,20,12,p); c.drawLine(4,19,20,19,p);
                c.drawCircle(9,5,2.5f,p); c.drawCircle(15,12,2.5f,p); c.drawCircle(8,19,2.5f,p);
            }
            c.restore();
        }
    }
}
