package com.globalquran.app.car;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.database.StandaloneDatabaseProvider;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.cache.CacheDataSource;
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import androidx.media3.datasource.cache.SimpleCache;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaConstants;
import androidx.media3.session.DefaultMediaNotificationProvider;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionCommands;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;

import com.globalquran.app.MainActivity;
import com.globalquran.app.R;
import com.globalquran.app.widget.GqProgressStore;
import com.globalquran.app.widget.GqShared;
import com.globalquran.app.widget.GqStorePlugin;
import com.globalquran.app.widget.GqWidgets;
import com.globalquran.app.widget.PlaceSync;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android Auto (listening only, like the TV apps): the Quran read verse by verse, browsed as Home quick picks, Surahs, Juz and Voices.
 * Like the reader, each verse can have two voices in turn: the Quran reciter ("v:" items), then a translation voice ("t:" items); either may be off.
 * The playing screen has Repeat and Speed buttons (design I2); previous / next always keep their places and move by whole verses.
 * A media library service: Android Auto (and the lock screen, Bluetooth buttons, Google Assistant) talk to its session.
 * Like the reader: a surah other than 1 and 9 starts with the Bismillah (global verse 1), playback rolls into the next surah and stops after 114.
 * Designs: the "Car apps" canvas, directions A and B plus voice (D).
 * The home screen widgets play through this same service (their buttons arrive as "gq.widget.*" start commands), so the car, the widgets
 * and the system's media controls are one player with one place (GqShared, synced to the account by PlaceSync).
 */
@UnstableApi
public class GqCarService extends MediaLibraryService {
    private static final String ROOT = "root", HOME = "home", SURAHS = "surahs", JUZ = "juz", RECITERS = "reciters",
            ALL_RECITERS = "allreciters", LANGUAGES = "languages", LANGUAGE = "lang:";
    private static final int[] HOME_SURAHS = {1, 36, 55, 18, 67, 78, 2};
    private static final SessionCommand CMD_REPEAT = new SessionCommand("gq.repeat", Bundle.EMPTY), CMD_SPEED = new SessionCommand("gq.speed", Bundle.EMPTY);
    private static final float[] SPEEDS = {1f, 1.25f, 1.5f, 0.75f};   // the reader's speeds, from normal
    /** The verse files, kept for repeats and read once for both the player and the voiceprint pictures. One per process. */
    private static SimpleCache files;
    public static final String WIDGET_TOGGLE = "gq.widget.TOGGLE", WIDGET_PLAY = "gq.widget.PLAY", WIDGET_NEXT = "gq.widget.NEXT", WIDGET_PREVIOUS = "gq.widget.PREVIOUS";
    /** The running service (one process), so the reader and the widgets can reach the player. Used on the main thread only. */
    private static GqCarService running;
    private final Handler main = new Handler(Looper.getMainLooper());
    private String published = "";

    private MediaLibrarySession session;
    private ExoPlayer player;
    private final ListeningExecutorService io = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2));
    private volatile CarReciters.Reciter reciter = new CarReciters.Reciter(CarReciters.DEFAULT, "Mishary Alafasy", "128");
    /** The translation voice read after the Arabic; null = none. */
    @Nullable private volatile CarReciters.Reciter trVoice;
    /** The Quran reciter is on (off = translation only). */
    private volatile boolean quranOn = true;
    private DataSource.Factory sources;
    /** The verse playing before the last change, for repeating a verse with two voices. */
    @Nullable private int[] lastVerse;

    @Override public void onCreate() {
        super.onCreate();
        synchronized (GqCarService.class) {
            if (files == null) files = new SimpleCache(new java.io.File(getCacheDir(), "car-audio"), new LeastRecentlyUsedCacheEvictor(60L << 20), new StandaloneDatabaseProvider(this));
        }
        sources = new CacheDataSource.Factory().setCache(files).setUpstreamDataSourceFactory(new DefaultHttpDataSource.Factory().setUserAgent("GlobalQuran-Android"));
        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(new DefaultMediaSourceFactory(sources))
                .setAudioAttributes(new AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).setUsage(C.USAGE_MEDIA).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaLibrarySession.Builder(this, new SurahProgressPlayer(player), new Callback()).setSessionActivity(open).build();
        // previous and next always keep their places on the car's bar: a custom button never takes them (the meter did, on a surah's last verse)
        Bundle extras = new Bundle();
        extras.putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true);
        extras.putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true);
        session.setSessionExtras(extras);
        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(@Nullable MediaItem item, int reason) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && repeatsPair() && item != null && lastVerse != null) {
                    int[] now = parseVerse(item.mediaId);
                    if (now != null && (now[0] != lastVerse[0] || now[1] != lastVerse[1])) {   // repeat a verse with two voices: back to its first voice
                        int at = firstIndexOf(lastVerse[0], lastVerse[1]);
                        if (at >= 0) { player.seekTo(at, 0); return; }
                    }
                }
                if (item != null) lastVerse = parseVerse(item.mediaId);
                if (player.getPlayWhenReady()) remember(item);
                prints();
            }
            @Override public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) { if (playWhenReady) started(); else paused(); }
            @Override public void onPlaybackStateChanged(int state) { if (state == Player.STATE_ENDED) { ended(player.getCurrentMediaItem()); nextSurah(); } }
            // the player went on by itself (also to the same verse, when repeating): the one before ran to its own end. Going to another verse is another reason
            @Override public void onPositionDiscontinuity(@NonNull Player.PositionInfo from, @NonNull Player.PositionInfo to, int reason) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) ended(from.mediaItem);
            }
            @Override public void onEvents(@NonNull Player p, @NonNull Player.Events events) { publish(); }
        });
        running = this;
        shownInCar = carKeys();
        io.execute(this::loadReciter);
    }

    // ---------- progress through the surahs (the small pictures and the last word of a surah's line; nothing else in the car shows it) ----------
    /** A verse's recording ran to its own end. */
    private void ended(@Nullable MediaItem item) {
        int[] id = parseVerse(item == null ? null : item.mediaId);
        if (id != null) GqProgressStore.ended(this, id[0], id[1], item.mediaId.startsWith("t:"), inCar());
    }
    private boolean isCar(MediaSession.ControllerInfo c) { return session != null && (session.isAutoCompanionController(c) || session.isAutomotiveController(c)); }
    private boolean inCar() {
        if (session != null) for (MediaSession.ControllerInfo c : session.getConnectedControllers()) if (isCar(c)) return true;
        return false;
    }
    /** What the car's lists show of each surah's progress: a long surah moves only when its percent does. */
    private int[] shownInCar = new int[115];
    private int[] carKeys() {
        int[] k = new int[115];
        for (int n = 1; n <= 114; n++) { GqProgressStore.Ring r = GqProgressStore.ring(this, n); k[n] = r.shown() ? 1 + r.percent() : 0; }
        return k;
    }
    private final Runnable refreshLists = () -> {
        int[] now = carKeys();
        boolean any = false, home = false, juz = false;
        for (int n = 1; n <= 114; n++) if (now[n] != shownInCar[n]) {
            any = true;
            for (int p : HOME_SURAHS) home |= p == n;
            for (int[] j : CarCatalog.JUZ) juz |= j[0] == n;
        }
        shownInCar = now;
        if (session == null) return;
        if (any) session.notifyChildrenChanged(SURAHS, 114, null);
        if (home) session.notifyChildrenChanged(HOME, 8, null);
        if (juz) session.notifyChildrenChanged(JUZ, CarCatalog.JUZ.length, null);
    };
    public static void progressChanged() {
        GqCarService s = running;
        if (s != null) { s.main.removeCallbacks(s.refreshLists); s.main.postDelayed(s.refreshLists, 1000); }
    }

    /** Playback began (car, widget, headset, notification): the reader yields, and the widgets' speed and repeat apply. */
    private void started() {
        GqProgressStore.refresh(this);   // other devices may have gone on
        GqStorePlugin.nativeStarted();
        applySettings();
        remember(player.getCurrentMediaItem());
    }

    private void paused() {
        GqShared.Place p = GqShared.place(this);
        if (p != null && player.getCurrentMediaItem() != null) PlaceSync.send(this, p, true);
        GqProgressStore.sendNow(this);
    }

    private boolean both() { return quranOn && trVoice != null; }
    /** Repeat-this-verse with two voices: done here, as the player's own repeat would repeat only one file. */
    private boolean repeatsPair() { return GqShared.repeat(this) && both(); }

    private void applySettings() {
        player.setPlaybackSpeed(GqShared.speed(this));
        player.setRepeatMode(GqShared.repeat(this) && !both() ? Player.REPEAT_MODE_ONE : Player.REPEAT_MODE_OFF);
        if (session != null) session.setMediaButtonPreferences(buttons());
    }

    // ---------- the car's buttons (design I2) ----------
    private ImmutableList<CommandButton> buttons() {
        boolean rep = GqShared.repeat(this);
        float sp = GqShared.speed(this);
        int speedIcon = Math.abs(sp - 0.75f) < 0.01 ? R.drawable.ic_car_speed_0_75 : Math.abs(sp - 1.25f) < 0.01 ? R.drawable.ic_car_speed_1_25
                : Math.abs(sp - 1.5f) < 0.01 ? R.drawable.ic_car_speed_1_5 : R.drawable.ic_car_speed_1_0;
        CommandButton repeat = new CommandButton.Builder(rep ? CommandButton.ICON_REPEAT_ONE : CommandButton.ICON_REPEAT_OFF)
                .setDisplayName(rep ? "Repeat verse: on" : "Repeat verse: off").setSessionCommand(CMD_REPEAT)
                .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW).build();
        CommandButton speed = new CommandButton.Builder(CommandButton.ICON_UNDEFINED).setCustomIconResId(speedIcon)
                .setDisplayName("Speed " + (sp == Math.round(sp) ? String.valueOf((int) sp) : String.valueOf(sp)) + "×").setSessionCommand(CMD_SPEED)
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW).build();
        return ImmutableList.of(repeat, speed);
    }

    private void command(String action) {
        if (CMD_REPEAT.customAction.equals(action)) {
            boolean on = !GqShared.repeat(this);
            GqShared.setRepeat(this, on); GqShared.choose(this, "repeat", on);
        } else if (CMD_SPEED.customAction.equals(action)) {
            float sp = GqShared.speed(this); int i = 0;
            for (int k = 0; k < SPEEDS.length; k++) if (Math.abs(SPEEDS[k] - sp) < 0.01) i = k;
            float next = SPEEDS[(i + 1) % SPEEDS.length];
            GqShared.setSpeed(this, next); GqShared.choose(this, "speed", next);
        }
        applySettings();
        GqWidgets.update(this);
    }

    /** Tells the widgets what is sounding, when that changed. */
    private void publish() {
        int state = player.getPlaybackState();
        boolean on = player.getPlayWhenReady() && state != Player.STATE_IDLE && state != Player.STATE_ENDED;
        MediaItem cur = player.getCurrentMediaItem();
        int[] id = parseVerse(cur == null ? null : cur.mediaId);
        String now = on + " " + (cur == null ? "" : cur.mediaId);
        if (now.equals(published)) return;
        published = now;
        GqShared.nativePlaying = on;
        GqShared.nativeVerse = id == null ? null : new GqShared.Place(id[0], id[1], 0);
        GqWidgets.update(this);
    }

    /** Loads the chosen voices (may ask the network): the app's choice, else the phone's language, else English. Call from a background thread. */
    private void loadReciter() {
        String id = GqShared.reciter(this);
        reciter = CarReciters.find(this, id.isEmpty() ? CarReciters.DEFAULT : id);
        String choice = GqShared.trVoice(this);
        trVoice = translationVoice(choice == null ? "auto" : choice);
        quranOn = !GqShared.quranOff(this) || trVoice == null;   // never silent
        GqShared.setReciterName(this, quranOn ? reciter.name : trVoice.name);
    }

    /** "auto": the usual voice for the language of the translation the app shows (or the phone's language before the app has said), else English. */
    @Nullable private CarReciters.Reciter translationVoice(String choice) {
        if (choice.isEmpty()) return null;
        if (!choice.equals("auto")) { CarReciters.Reciter v = CarReciters.voice(this, choice); if (v != null) return v; }
        String lang = GqShared.translationSet(this) ? GqShared.translation(this).split("\\.")[0] : Locale.getDefault().getLanguage();
        CarReciters.Reciter v = CarReciters.usualVoice(this, lang);
        return v != null ? v : CarReciters.usualVoice(this, "en");
    }

    /** Chosen in the car: kept for the app too (the reader takes it the next time it opens). Background thread. */
    private void setVoices(@Nullable CarReciters.Reciter q, @Nullable CarReciters.Reciter t) {
        if (q == null && t == null) { if (quranOn) t = translationVoice("auto"); else q = reciter; }   // never both off: the other comes back
        if (q != null) GqShared.setReciter(this, q.id);
        GqShared.setQuranOff(this, q == null);
        GqShared.setTrVoice(this, t == null ? "" : t.id);
        GqShared.chooseVoices(this, q == null ? "" : q.id, t == null ? "" : t.id);
        loadReciter();
    }

    private String voices() { return (quranOn ? reciter.id : "-") + "+" + (trVoice == null ? "-" : trVoice.id); }

    // ---------- from the reader and the widgets (main thread) ----------
    public static void yieldToReader() { if (running != null && running.player.getPlayWhenReady()) running.player.pause(); }
    public static void pauseNow() { if (running != null) running.player.pause(); }
    public static void settingsChanged() { if (running != null) running.applySettings(); }
    public static void stepNow(int direction) { if (running != null && running.player.getCurrentMediaItem() != null) running.step(direction); }
    public static void reciterChanged() {
        GqCarService s = running;
        if (s == null) return;
        s.io.execute(() -> {
            String before = s.voices();
            s.loadReciter();
            if (before.equals(s.voices())) return;
            s.main.post(() -> {   // the loaded verses point at the old voice: rebuild them at the same verse
                if (running != s) return;
                MediaItem cur = s.player.getCurrentMediaItem();
                int[] id = parseVerse(cur == null ? null : cur.mediaId);
                if (id == null) return;
                List<MediaItem> list = s.playlist(id[0], 1);
                s.player.setMediaItems(list, indexOf(list, id[1]), 0);
                s.player.prepare();
                s.applySettings();
            });
        });
    }

    @Override public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (action == null || !action.startsWith("gq.widget.")) return super.onStartCommand(intent, flags, startId);
        foreground();
        addSession(session);
        widget(action, intent.getData() == null ? null : intent.getData().getLastPathSegment());
        return START_NOT_STICKY;
    }

    /** A service started from a widget must show its notification at once; the player's own media notification replaces this one. */
    private void foreground() {
        String channel = DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager m = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (m.getNotificationChannel(channel) == null) m.createNotificationChannel(new NotificationChannel(channel, "Now playing", NotificationManager.IMPORTANCE_LOW));
        }
        Notification n = new NotificationCompat.Builder(this, channel).setSmallIcon(androidx.media3.session.R.drawable.media3_notification_small_icon)
                .setContentTitle("Global Quran").setSilent(true).build();
        try {
            ServiceCompat.startForeground(this, DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, n,
                    Build.VERSION.SDK_INT >= 29 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK : 0);
        } catch (RuntimeException e) { android.util.Log.w("gq", "widget start without foreground: " + e); }
    }

    private boolean online() {
        ConnectivityManager m = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        Network n = m == null ? null : m.getActiveNetwork();
        NetworkCapabilities c = n == null ? null : m.getNetworkCapabilities(n);
        return c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    private void done() {
        if (player.getPlayWhenReady()) return;
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void widget(String action, @Nullable String ref) {
        if (WIDGET_TOGGLE.equals(action) && player.getPlayWhenReady() && player.getPlaybackState() != Player.STATE_IDLE) { player.pause(); return; }
        // the player streams, so with no connection a widget press says so (the widgets show it for a minute) instead of doing nothing
        boolean up = online();
        GqShared.setOfflineAt(this, up ? 0 : System.currentTimeMillis());
        if (!up) { GqWidgets.update(this); done(); return; }
        if (WIDGET_PLAY.equals(action)) {
            GqShared.Place p = GqShared.Place.parse(ref, 0);
            if (p == null) { done(); return; }
            withReciter(() -> playFrom(p.surah, Math.max(1, p.ayah)));
        } else if (WIDGET_TOGGLE.equals(action)) {
            continuePlace();
        } else {
            int d = WIDGET_NEXT.equals(action) ? 1 : -1;
            if (player.getCurrentMediaItem() != null && player.getPlaybackState() != Player.STATE_IDLE) { step(d); player.play(); }
            else {
                int[] last = lastPosition();
                int[] to = d > 0 ? following(last) : preceding(last);
                if (to == null) { done(); return; }
                withReciter(() -> playFrom(to[0], Math.max(1, to[1])));
            }
        }
    }

    private void withReciter(Runnable then) { io.execute(() -> { loadReciter(); main.post(() -> { if (running == this) then.run(); }); }); }

    private void playFrom(int surah, int ayah) {
        List<MediaItem> list = playlist(surah, 1);
        player.setMediaItems(list, ayah <= 1 ? 0 : indexOf(list, ayah), 0);
        player.prepare(); player.play();
    }

    /** "Continue": from the place (the account's, when another device moved on since). Resumes the loaded verse when that is still the place. */
    private void continuePlace() {
        AtomicBoolean went = new AtomicBoolean();
        Runnable go = () -> {
            if (running != this || !went.compareAndSet(false, true)) return;
            withReciter(() -> {
                int[] last = lastPosition();
                MediaItem cur = player.getCurrentMediaItem();
                int[] id = parseVerse(cur == null ? null : cur.mediaId);
                if (id != null && id[0] == last[0] && Math.max(1, id[1]) == last[1] && player.getPlaybackState() == Player.STATE_READY && cur.mediaMetadata.artist != null
                        && reciter.name.contentEquals(cur.mediaMetadata.artist)) player.play();
                else playFrom(last[0], last[1]);
            });
        };
        main.postDelayed(go, 2500);
        PlaceSync.fetch(this, remote -> main.post(() -> {
            GqShared.Place here = GqShared.place(this);
            if (!went.get() && remote != null && (here == null || (remote.at > here.at && !remote.ref().equals(here.ref())))) {
                GqShared.setPlace(this, remote);
                GqStorePlugin.nativePlace(remote);
                GqWidgets.update(this);
            }
            go.run();
        }));
    }

    /** Previous / next move by whole verses (both voices of a verse). */
    private void step(int d) {
        MediaItem cur = player.getCurrentMediaItem();
        int[] id = parseVerse(cur == null ? null : cur.mediaId);
        if (id == null) return;
        int i = player.getCurrentMediaItemIndex();
        if (d > 0) {
            for (int k = i + 1; k < player.getMediaItemCount(); k++) {
                int[] o = parseVerse(player.getMediaItemAt(k).mediaId);
                if (o != null && (o[0] != id[0] || o[1] != id[1])) { player.seekTo(k, 0); return; }
            }
            nextSurah(); return;
        }
        if (player.getCurrentPosition() > 3000) { player.seekTo(0); return; }
        int first = firstIndexOf(id[0], id[1]);
        if (first >= 0 && first < i) { player.seekTo(first, 0); return; }   // in the translation: back to this verse's Arabic
        if (first > 0) { int[] prev = parseVerse(player.getMediaItemAt(first - 1).mediaId); if (prev != null) { player.seekTo(firstIndexOf(prev[0], prev[1]), 0); return; } }
        if (id[0] > 1) { List<MediaItem> list = playlist(id[0] - 1, 1); int last = CarCatalog.surah(this, id[0] - 1).c; player.setMediaItems(list, indexOf(list, last), 0); player.prepare(); }
        else player.seekTo(0);
    }

    /** Where a verse's first voice is in the queue (-1 when it is not there). */
    private int firstIndexOf(int surah, int ayah) {
        for (int k = 0; k < player.getMediaItemCount(); k++) { int[] o = parseVerse(player.getMediaItemAt(k).mediaId); if (o != null && o[0] == surah && o[1] == ayah) return k; }
        return -1;
    }

    private int[] following(int[] p) {
        if (p[1] < CarCatalog.surah(this, p[0]).c) return new int[]{p[0], p[1] + 1};
        return p[0] < 114 ? new int[]{p[0] + 1, 1} : null;
    }

    private int[] preceding(int[] p) {
        if (p[1] > 1) return new int[]{p[0], p[1] - 1};
        return p[0] > 1 ? new int[]{p[0] - 1, CarCatalog.surah(this, p[0] - 1).c} : null;
    }

    /**
     * The progress bar shows the place in the surah, not the seconds of one short verse: each verse is a slot of 10 seconds,
     * the bar sits at (verse slot + how far into this verse) of (all slots). Previous / next still move by verse, and the bar cannot be dragged.
     */
    private final class SurahProgressPlayer extends androidx.media3.common.ForwardingPlayer {
        private static final long SLOT = 10_000;
        SurahProgressPlayer(Player p) { super(p); }

        private long[] slots() {
            MediaItem cur = getWrappedPlayer().getCurrentMediaItem();
            int[] id = parseVerse(cur == null ? null : cur.mediaId);
            if (id == null) return null;
            CarCatalog.Surah s = CarCatalog.surah(GqCarService.this, id[0]);
            boolean bis = id[0] != 1 && id[0] != 9;
            long slot = bis ? id[1] : id[1] - 1;
            long total = bis ? s.c + 1 : s.c;
            return new long[]{slot, total};
        }

        @Override public long getCurrentPosition() {
            long[] sl = slots(); if (sl == null) return super.getCurrentPosition();
            long in = Math.max(0, super.getCurrentPosition());
            if (both()) {   // the verse's slot is shared by its two voices
                MediaItem cur = getWrappedPlayer().getCurrentMediaItem();
                boolean tr = cur != null && cur.mediaId.startsWith("t:");
                in = (tr ? SLOT / 2 : 0) + Math.min(SLOT / 2 - 1, in / 2);
            }
            return Math.min(sl[1] * SLOT, sl[0] * SLOT + Math.min(SLOT - 1, in));
        }
        @Override public long getContentPosition() { return getCurrentPosition(); }
        @Override public long getBufferedPosition() { return getCurrentPosition(); }
        @Override public long getDuration() { long[] sl = slots(); return sl == null ? super.getDuration() : sl[1] * SLOT; }
        @Override public long getContentDuration() { return getDuration(); }
        @Override public Player.Commands getAvailableCommands() {
            Player.Commands.Builder b = super.getAvailableCommands().buildUpon()
                    .remove(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM).remove(Player.COMMAND_SEEK_BACK).remove(Player.COMMAND_SEEK_FORWARD);
            // next is there on a surah's last verse too (it goes on to the next surah), so its place on the car's bar never empties
            if (getWrappedPlayer().getCurrentMediaItem() != null) b.addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM);
            return b.build();
        }
        @Override public void seekToNext() { step(1); }
        @Override public void seekToNextMediaItem() { step(1); }
        @Override public void seekToPrevious() { step(-1); }
        @Override public void seekToPreviousMediaItem() { step(-1); }
        @Override public boolean hasNextMediaItem() { return getWrappedPlayer().getCurrentMediaItem() != null; }
        // the fake position must never be used to jump inside a verse
        @Override public void seekTo(long positionMs) { }
        @Override public void seekTo(int mediaItemIndex, long positionMs) { if (mediaItemIndex != getCurrentMediaItemIndex()) super.seekTo(mediaItemIndex, 0); }
        @Override public void seekForward() { }
        @Override public void seekBack() { }
        @Override public boolean isCommandAvailable(int command) { return getAvailableCommands().contains(command); }
    }

    @Nullable @Override public MediaLibrarySession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) { return session; }

    @Override public void onDestroy() {
        running = null;
        main.removeCallbacksAndMessages(null);
        GqShared.nativePlaying = false;
        GqShared.nativeVerse = null;
        GqWidgets.update(this);
        session.release(); player.release(); io.shutdown();
        super.onDestroy();
    }

    @Override public void onTaskRemoved(@Nullable Intent rootIntent) { if (!player.getPlayWhenReady()) stopSelf(); }

    // ---------- where we are ----------
    private int[] lastPosition() {
        GqShared.Place p = GqShared.place(this);
        if (p == null) return new int[]{1, 1};
        return new int[]{p.surah, Math.max(1, Math.min(p.ayah, CarCatalog.surah(this, p.surah).c))};
    }

    /** The player reached a verse: it is now the place, on this device and (signed in) in the account. */
    private void remember(@Nullable MediaItem item) {
        if (item == null) return;
        int[] id = parseVerse(item.mediaId);
        if (id == null || id[1] < 1) return;
        GqShared.Place p = new GqShared.Place(id[0], id[1], System.currentTimeMillis()), here = GqShared.place(this);
        boolean moved = here == null || !here.ref().equals(p.ref());
        GqShared.setPlace(this, p);
        if (!moved) return;
        GqStorePlugin.nativePlace(p);
        PlaceSync.send(this, p, false);
    }

    /** "v:SURAH:AYAH" (the reciter) or "t:SURAH:AYAH" (the translation voice; ayah 0 = the Bismillah) → {surah, ayah}, else null. */
    private static int[] parseVerse(String id) {
        if (id == null || !(id.startsWith("v:") || id.startsWith("t:"))) return null;
        try { String[] a = id.split(":"); return new int[]{Integer.parseInt(a[1]), Integer.parseInt(a[2])}; } catch (Exception e) { return null; }
    }

    private void nextSurah() {
        MediaItem cur = player.getCurrentMediaItem();
        int[] id = parseVerse(cur == null ? null : cur.mediaId);
        if (id == null || id[0] >= 114) return;
        List<MediaItem> list = playlist(id[0] + 1, 1);
        player.setMediaItems(list, 0, 0);
        player.prepare(); player.play();
    }

    // ---------- items ----------
    private String audioUrl(int surah, int ayah, CarReciters.Reciter v) {
        CarCatalog.Surah s = CarCatalog.surah(this, surah);
        int g = ayah == 0 ? 1 : s.g + ayah - 1;
        return CarReciters.AUDIO + "/" + v.id + "/mp3/" + v.kbs + "kbs/" + g + ".mp3";
    }

    private MediaItem verseItem(int surah, int ayah) { return verseItem(surah, ayah, !quranOn && trVoice != null); }

    /** One voice of one verse. The picture is the verse's voiceprint once it has been read (design H2), else the surah's picture. */
    private MediaItem verseItem(int surah, int ayah, boolean tr) {
        CarCatalog.Surah s = CarCatalog.surah(this, surah);
        CarReciters.Reciter t = trVoice, v = tr && t != null ? t : reciter;
        String url = audioUrl(surah, ayah, v);
        // reference first: the small card beside the map cuts long lines, so the number leads
        String title = ayah == 0 ? "Bismillah · " + s.en : surah + ":" + ayah + " · " + s.en;
        String place = ayah == 0 ? "Bismillah" : "Verse " + ayah + " of " + s.c;
        String detail = t == null ? (ayah == 0 ? "Global Quran" : place) : tr ? place + " · " + t.language() : both() ? place + " · then " + t.language() : place;
        float[] print = CarVoiceprint.cached(url);
        Bundle extras = new Bundle(); extras.putBoolean("gq.print", print != null);
        MediaMetadata md = new MediaMetadata.Builder()
                .setTitle(title).setArtist(v.name).setAlbumTitle(detail)
                .setArtworkData(print != null ? CarArt.voiceprint(this, surah, print) : CarArt.png(this, surah), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .setExtras(extras)
                .setIsPlayable(true).setIsBrowsable(false).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build();
        return new MediaItem.Builder().setMediaId((tr ? "t:" : "v:") + surah + ":" + ayah).setUri(Uri.parse(url)).setMediaMetadata(md).build();
    }

    /** A surah as a queue of its verses (with the Bismillah first where the reader reads it), each with its voices in turn. */
    private List<MediaItem> playlist(int surah, int fromAyah) {
        CarCatalog.Surah s = CarCatalog.surah(this, surah);
        List<MediaItem> out = new ArrayList<>();
        for (int a = (surah != 1 && surah != 9) ? 0 : 1; a <= s.c; a++) {
            if (quranOn) out.add(verseItem(surah, a, false));
            if (trVoice != null) out.add(verseItem(surah, a, true));
        }
        return out;
    }

    /** Reads the voiceprints of the verse playing and the next three, and gives each its picture when ready (one still picture per verse). */
    private void prints() {
        int from = player.getCurrentMediaItemIndex();
        for (int k = Math.max(0, from); k < Math.min(player.getMediaItemCount(), from + 4); k++) {
            MediaItem it = player.getMediaItemAt(k);
            if (it.localConfiguration == null || (it.mediaMetadata.extras != null && it.mediaMetadata.extras.getBoolean("gq.print"))) continue;
            String url = it.localConfiguration.uri.toString(), mid = it.mediaId;
            io.execute(() -> {
                if (CarVoiceprint.load(sources, url) == null) return;
                main.post(() -> {
                    if (running != this) return;
                    for (int j = 0; j < player.getMediaItemCount(); j++) {
                        MediaItem now = player.getMediaItemAt(j);
                        int[] id = parseVerse(now.mediaId);
                        if (id == null || !now.mediaId.equals(mid) || now.localConfiguration == null || !url.equals(now.localConfiguration.uri.toString())) continue;
                        player.replaceMediaItem(j, verseItem(id[0], id[1], mid.startsWith("t:")));
                        return;
                    }
                });
            });
        }
    }

    private static int indexOf(List<MediaItem> list, int ayah) {
        for (int i = 0; i < list.size(); i++) { int[] id = parseVerse(list.get(i).mediaId); if (id != null && id[1] == ayah) return i; }
        return 0;
    }

    private MediaItem folder(String id, String title, String subtitle) {
        MediaMetadata md = new MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle)
                .setIsBrowsable(true).setIsPlayable(false).setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build();
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(md).build();
    }

    private MediaItem entry(String id, String title, String subtitle, int surahForArt) {
        return entry(id, title, subtitle, surahForArt > 0 ? CarArt.list(this, surahForArt, GqProgressStore.ring(this, surahForArt)) : null);
    }
    private MediaItem entry(String id, String title, String subtitle, @Nullable byte[] picture) {
        MediaMetadata.Builder md = new MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).setIsBrowsable(false).setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC);
        if (picture != null) md.setArtworkData(picture, MediaMetadata.PICTURE_TYPE_FRONT_COVER);
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(md.build()).build();
    }

    /** The last word of a surah's line: "49%" or "finished", else where it was revealed. */
    private String state(CarCatalog.Surah s) {
        GqProgressStore.Ring r = GqProgressStore.ring(this, s.n);
        return r.full() ? "finished" : r.shown() ? r.percent() + "%" : s.place;
    }

    private List<MediaItem> children(String parent) {
        if (parent.equals(SURAHS) || parent.equals(HOME)) GqProgressStore.refresh(this);   // a car stays on for hours: ask the account when the list opens
        List<MediaItem> out = new ArrayList<>();
        switch (parent) {
            case ROOT:
                out.add(folder(HOME, "Home", "Quick picks"));
                out.add(folder(SURAHS, "Surahs", "All 114"));
                out.add(folder(JUZ, "Juz", "30 parts"));
                out.add(folder(RECITERS, "Voices", (quranOn ? reciter.name : "Translation only") + (trVoice == null ? "" : " + " + trVoice.language())));
                break;
            case HOME: {
                int[] last = lastPosition();
                boolean played = GqShared.place(this) != null;
                CarCatalog.Surah ls = CarCatalog.surah(this, last[0]);
                out.add(entry(played ? "v:" + last[0] + ":" + last[1] : "s:1", played ? "Continue" : "Start with Al-Fatiha", played ? ls.en + " " + last[0] + ":" + last[1] : "Surah 1",
                        CarArt.png(this, played ? last[0] : 1)));   // the Continue tile shows no progress
                int[][] picks = {{1, 1}, {36, 1}, {55, 1}, {18, 1}, {67, 1}};
                for (int[] p : picks) { CarCatalog.Surah s = CarCatalog.surah(this, p[0]); out.add(entry("s:" + p[0], s.en, "Surah " + p[0] + " · " + s.me, p[0])); }
                out.add(entry("s:78", "Juz Amma", "Juz 30", 78));
                out.add(entry("v:2:255", "Ayat al-Kursi", "2:255", 2));
                break;
            }
            case SURAHS:
                for (CarCatalog.Surah s : CarCatalog.surahs(this)) out.add(entry("s:" + s.n, s.n + ". " + s.en, s.me + " · " + s.c + " verses · " + state(s), s.n));
                break;
            case JUZ:
                for (int i = 0; i < CarCatalog.JUZ.length; i++) {
                    int[] st = CarCatalog.JUZ[i];
                    out.add(entry("v:" + st[0] + ":" + st[1], "Juz " + (i + 1), CarCatalog.surah(this, st[0]).en + " " + st[0] + ":" + st[1], st[0]));
                }
                break;
            case RECITERS: {   // design G1: the Quran reciter and the translation voice, each with None
                CarReciters.Reciter t = trVoice;
                String q = "Quran reciter", tv = "Translation voice";
                if (quranOn) out.add(group(entry("r:" + reciter.id, reciter.name, "Chosen", 0), q));
                out.add(group(entry("q:none", "None", quranOn ? "Translation only" : "Chosen · translation only", 0), q));
                out.add(group(folder(ALL_RECITERS, "All reciters", CarReciters.list(this).size() + " reciters"), q));
                String lang = t != null ? t.lang : Locale.getDefault().getLanguage();
                if (t != null) out.add(group(entry("tv:" + t.id, t.name, "Chosen · " + t.language(), 0), tv));
                out.add(group(entry("tv:", "None", t == null ? "Chosen · Quran only" : "Quran only", 0), tv));
                for (CarReciters.Reciter v : CarReciters.translationVoices(this)) if (v.lang.equals(lang) && (t == null || !v.id.equals(t.id))) out.add(group(entry("tv:" + v.id, v.name, v.language(), 0), tv));
                out.add(group(folder(LANGUAGES, "More languages", "Translation voices in other languages"), tv));
                break;
            }
            case ALL_RECITERS:
                for (CarReciters.Reciter r : CarReciters.list(this)) out.add(entry("r:" + r.id, r.name, quranOn && r.id.equals(reciter.id) ? "Chosen" : "Quran reciter", 0));
                break;
            case LANGUAGES: {
                List<String> langs = new ArrayList<>();
                for (CarReciters.Reciter v : CarReciters.translationVoices(this)) if (!langs.contains(v.lang)) langs.add(v.lang);
                for (String l : langs) out.add(folder(LANGUAGE + l, CarReciters.languageName(l), trVoice != null && trVoice.lang.equals(l) ? "Chosen: " + trVoice.name : ""));
                break;
            }
            default:
                if (parent.startsWith(LANGUAGE)) {
                    String l = parent.substring(LANGUAGE.length());
                    for (CarReciters.Reciter v : CarReciters.translationVoices(this)) if (v.lang.equals(l)) out.add(entry("tv:" + v.id, v.name, trVoice != null && v.id.equals(trVoice.id) ? "Chosen" : v.language(), 0));
                }
        }
        return out;
    }

    /** Puts a list row under a heading ("Quran reciter", "Translation voice") in the car's list. */
    private static MediaItem group(MediaItem item, String title) {
        Bundle b = new Bundle(); b.putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, title);
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(b).build()).build();
    }

    /** What a tapped entry (or a voice request) becomes: a queue of verses, and where in it to start. */
    private static final class Resolved { final List<MediaItem> items; final int index; Resolved(List<MediaItem> i, int x) { items = i; index = x; } }

    @Nullable private Resolved resolve(MediaItem item) {
        String id = item.mediaId;
        String q = item.requestMetadata.searchQuery;
        if (q != null && !q.trim().isEmpty()) {
            if (q.toLowerCase(Locale.ROOT).contains("kursi")) { List<MediaItem> l = playlist(2, 255); return new Resolved(l, indexOf(l, 255)); }
            int s = matchSurah(q);
            if (s > 0) { List<MediaItem> l = playlist(s, 1); return new Resolved(l, 0); }
            int[] last = lastPosition(); List<MediaItem> l = playlist(last[0], last[1]); return new Resolved(l, indexOf(l, last[1]));
        }
        if (id.startsWith("s:")) { List<MediaItem> l = playlist(Integer.parseInt(id.substring(2)), 1); return new Resolved(l, 0); }
        int[] v = parseVerse(id);
        if (v != null) { List<MediaItem> l = playlist(v[0], v[1]); return new Resolved(l, indexOf(l, v[1])); }
        if (id.startsWith("r:") || id.equals("q:none") || id.startsWith("tv:")) {   // a voice picked: on with the place, in the new voices
            CarReciters.Reciter keepQ = quranOn ? reciter : null, keepT = trVoice;
            if (id.startsWith("r:")) setVoices(CarReciters.find(this, id.substring(2)), keepT);
            else if (id.equals("q:none")) setVoices(null, keepT);
            else setVoices(keepQ, id.length() > 3 ? CarReciters.voice(this, id.substring(3)) : null);
            main.post(this::applySettings);
            int[] last = lastPosition(); List<MediaItem> l = playlist(last[0], last[1]); return new Resolved(l, indexOf(l, last[1]));
        }
        return null;
    }

    /** How a name sounds, so "ya sin", "yasin" and "Yaseen" (or "rahman" and "Ar-Rahmaan") are the same word. */
    private static String sound(String t) {
        String x = t.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        x = x.replaceAll("^(al|an|ar|as|ash|at|ad|az|adh|ath|az)(?=[a-z]{3})", "");
        x = x.replace("ee", "i").replace("ii", "i").replace("aa", "a").replace("oo", "u").replace("uu", "u").replace("ou", "u").replace("ei", "i")
                .replace("kh", "k").replace("q", "k").replace("th", "t").replace("dh", "d").replace("sh", "s").replace("ay", "ai").replace("aw", "au");
        x = x.replaceAll("(.)\\1", "$1").replaceAll("h$", "").replaceAll("[ae]$", "");
        return x;
    }

    /** "play surah al kahf", "surah 36", "ya sin", "rahman", "juz amma": the surah the words point to (0 when none). */
    private int matchSurah(String query) {
        String q = query.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9\\u0600-\\u06FF ]", " ").replaceAll("\\s+", " ").trim();
        if (q.contains("juz amma") || q.contains("juz ama")) return 78;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:surah|sura|chapter)?\\s*(\\d{1,3})").matcher(q);
        if (m.find()) { int n = Integer.parseInt(m.group(1)); if (n >= 1 && n <= 114) return n; }
        String words = q.replaceAll("\\b(play|surah|sura|surat|chapter|the|quran|recite|read|please|me|listen|to|of|from)\\b", " ");
        String qs = sound(words);
        if (qs.length() < 2) return 0;
        int best = 0;
        for (CarCatalog.Surah s : CarCatalog.surahs(this)) {
            if (!s.ar.isEmpty() && q.contains(s.ar)) return s.n;
            String name = sound(s.en);
            if (name.isEmpty()) continue;
            if (name.equals(qs)) return s.n;
            if (best == 0 && Math.min(name.length(), qs.length()) >= 3 && (name.startsWith(qs) || qs.startsWith(name))) best = s.n;
        }
        return best;
    }

    // ---------- the session's callback ----------
    private final class Callback implements MediaLibrarySession.Callback {
        @NonNull @Override public MediaSession.ConnectionResult onConnect(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo controller) {
            // Repeat and Speed (showing its value, design I2); previous / next keep their places (see the session extras). The old speed button was a meter
            // that gave no sign it worked and, on a surah's last verse, took Next's place (user, 9 Dec 2026).
            if (isCar(controller)) GqProgressStore.refresh(GqCarService.this);
            SessionCommands cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(CMD_REPEAT).add(CMD_SPEED).build();
            return new MediaSession.ConnectionResult.AcceptedResultBuilder(s).setAvailableSessionCommands(cmds).setMediaButtonPreferences(buttons()).build();
        }

        @NonNull @Override public ListenableFuture<SessionResult> onCustomCommand(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo c, @NonNull SessionCommand cmd, @NonNull Bundle args) {
            command(cmd.customAction);
            return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
        }

        @NonNull @Override public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @Nullable LibraryParams params) {
            return Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Global Quran", ""), params));
        }

        @NonNull @Override public ListenableFuture<LibraryResult<MediaItem>> onGetItem(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String mediaId) {
            switch (mediaId) {
                case ROOT: return Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Global Quran", ""), null));
                case HOME: case SURAHS: case JUZ: case RECITERS: case ALL_RECITERS: case LANGUAGES: return Futures.immediateFuture(LibraryResult.ofItem(folder(mediaId, mediaId, ""), null));
                default:
                    if (mediaId.startsWith(LANGUAGE)) return Futures.immediateFuture(LibraryResult.ofItem(folder(mediaId, mediaId, ""), null));
            }
            return io.submit(() -> {
                if (mediaId.startsWith("s:")) { int n = Integer.parseInt(mediaId.substring(2)); CarCatalog.Surah su = CarCatalog.surah(GqCarService.this, n); return LibraryResult.ofItem(entry(mediaId, su.en, su.me, n), null); }
                int[] v = parseVerse(mediaId);
                if (v != null) return LibraryResult.ofItem(verseItem(v[0], v[1]), null);
                return LibraryResult.<MediaItem>ofError(SessionError.ERROR_BAD_VALUE);
            });
        }

        @NonNull @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetChildren(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String parentId, int page, int pageSize, @Nullable LibraryParams params) {
            return io.submit(() -> {
                List<MediaItem> all = children(parentId);
                int from = Math.min(all.size(), page * pageSize), to = Math.min(all.size(), from + pageSize);
                return LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params);
            });
        }

        @NonNull @Override public ListenableFuture<LibraryResult<Void>> onSearch(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String query, @Nullable LibraryParams params) {
            s.notifySearchResultChanged(b, query, matchSurah(query) > 0 ? 1 : 0, params);
            return Futures.immediateFuture(LibraryResult.ofVoid());
        }

        @NonNull @Override public ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> onGetSearchResult(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String query, int page, int pageSize, @Nullable LibraryParams params) {
            int n = matchSurah(query);
            if (n == 0) return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(), params));
            CarCatalog.Surah su = CarCatalog.surah(GqCarService.this, n);
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(entry("s:" + n, su.en, su.me, n)), params));
        }

        @NonNull @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo c, @NonNull List<MediaItem> items, int startIndex, long startPositionMs) {
            if (items.size() == 1) {
                MediaItem only = items.get(0);
                return io.submit(() -> {
                    Resolved r = resolve(only);
                    if (r == null) return new MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs);
                    return new MediaSession.MediaItemsWithStartPosition(r.items, r.index, 0);
                });
            }
            return Futures.immediateFuture(new MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs));
        }

        @NonNull @Override public ListenableFuture<List<MediaItem>> onAddMediaItems(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo c, @NonNull List<MediaItem> items) {
            return io.submit(() -> {
                List<MediaItem> out = new ArrayList<>();
                for (MediaItem it : items) { Resolved r = resolve(it); if (r != null) out.addAll(r.items); else out.add(it); }
                return out;
            });
        }

        /** The play button after the system stopped the service (Bluetooth, headphones, the car): pick up where it left off. */
        @NonNull @Override public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onPlaybackResumption(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo c) {
            return io.submit(() -> {
                int[] last = lastPosition();
                List<MediaItem> l = playlist(last[0], last[1]);
                return new MediaSession.MediaItemsWithStartPosition(l, indexOf(l, last[1]), 0);
            });
        }
    }
}
