package com.globalquran.app.car;

import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.CommandButton;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaLibraryService;
import androidx.media3.session.MediaSession;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionError;
import androidx.media3.session.SessionResult;

import com.globalquran.app.MainActivity;
import com.globalquran.app.R;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.ListeningExecutorService;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;

/**
 * Android Auto (listening only, like the TV apps): the Quran read verse by verse, browsed as Home quick picks, Surahs, Juz and Reciters.
 * A media library service: Android Auto (and the lock screen, Bluetooth buttons, Google Assistant) talk to its session.
 * Like the reader: a surah other than 1 and 9 starts with the Bismillah (global verse 1), playback rolls into the next surah and stops after 114.
 * Designs: the "Car apps" canvas, directions A and B plus voice (D).
 */
public class GqCarService extends MediaLibraryService {
    private static final String ROOT = "root", HOME = "home", SURAHS = "surahs", JUZ = "juz", RECITERS = "reciters";
    private static final SessionCommand CMD_SPEED = new SessionCommand("gq.speed", Bundle.EMPTY);
    private static final float[] SPEEDS = {1f, 1.25f, 1.5f, 0.75f};

    private MediaLibrarySession session;
    private ExoPlayer player;
    private SharedPreferences prefs;
    private final ListeningExecutorService io = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2));
    private CarReciters.Reciter reciter = new CarReciters.Reciter(CarReciters.DEFAULT, "Mishary Alafasy", "128");

    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("gq.car", MODE_PRIVATE);
        player = new ExoPlayer.Builder(this)
                .setAudioAttributes(new AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).setUsage(C.USAGE_MEDIA).build(), true)
                .setHandleAudioBecomingNoisy(true)
                .build();
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        session = new MediaLibrarySession.Builder(this, new SurahProgressPlayer(player), new Callback()).setSessionActivity(open).build();
        session.setCustomLayout(ImmutableList.of(speedButton()));
        player.addListener(new Player.Listener() {
            @Override public void onMediaItemTransition(@Nullable MediaItem item, int reason) { remember(item); }
            @Override public void onPlaybackStateChanged(int state) { if (state == Player.STATE_ENDED) nextSurah(); }
        });
        io.execute(() -> { reciter = CarReciters.find(this, prefs.getString("reciter", CarReciters.DEFAULT)); });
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
            return Math.min(sl[1] * SLOT, sl[0] * SLOT + Math.min(SLOT - 1, Math.max(0, super.getCurrentPosition())));
        }
        @Override public long getContentPosition() { return getCurrentPosition(); }
        @Override public long getBufferedPosition() { return getCurrentPosition(); }
        @Override public long getDuration() { long[] sl = slots(); return sl == null ? super.getDuration() : sl[1] * SLOT; }
        @Override public long getContentDuration() { return getDuration(); }
        @Override public Player.Commands getAvailableCommands() {
            return super.getAvailableCommands().buildUpon()
                    .remove(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM).remove(Player.COMMAND_SEEK_BACK).remove(Player.COMMAND_SEEK_FORWARD).build();
        }
        // the fake position must never be used to jump inside a verse
        @Override public void seekTo(long positionMs) { }
        @Override public void seekTo(int mediaItemIndex, long positionMs) { if (mediaItemIndex != getCurrentMediaItemIndex()) super.seekTo(mediaItemIndex, 0); }
        @Override public void seekForward() { }
        @Override public void seekBack() { }
        @Override public boolean isCommandAvailable(int command) { return getAvailableCommands().contains(command); }
    }

    @Nullable @Override public MediaLibrarySession onGetSession(@NonNull MediaSession.ControllerInfo controllerInfo) { return session; }

    @Override public void onDestroy() {
        session.release(); player.release(); io.shutdown();
        super.onDestroy();
    }

    @Override public void onTaskRemoved(@Nullable Intent rootIntent) { if (!player.getPlayWhenReady()) stopSelf(); }

    // ---------- where we are ----------
    private int[] lastPosition() {
        String p = prefs.getString("pos", "1:1");
        try { String[] a = p.split(":"); int s = Integer.parseInt(a[0]), v = Integer.parseInt(a[1]); if (s >= 1 && s <= 114 && v >= 1) return new int[]{s, Math.min(v, CarCatalog.surah(this, s).c)}; } catch (Exception ignored) { }
        return new int[]{1, 1};
    }

    private void remember(@Nullable MediaItem item) {
        if (item == null) return;
        int[] id = parseVerse(item.mediaId);
        if (id != null && id[1] >= 1) prefs.edit().putString("pos", id[0] + ":" + id[1]).apply();
    }

    /** "v:SURAH:AYAH" (ayah 0 = the Bismillah) → {surah, ayah}, else null. */
    private static int[] parseVerse(String id) {
        if (id == null || !id.startsWith("v:")) return null;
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
    private String audioUrl(int surah, int ayah) {
        CarCatalog.Surah s = CarCatalog.surah(this, surah);
        int g = ayah == 0 ? 1 : s.g + ayah - 1;
        return CarReciters.AUDIO + "/" + reciter.id + "/mp3/" + reciter.kbs + "kbs/" + g + ".mp3";
    }

    private MediaItem verseItem(int surah, int ayah) {
        CarCatalog.Surah s = CarCatalog.surah(this, surah);
        // reference first: the small card beside the map cuts long lines, so the number leads
        String title = ayah == 0 ? "Bismillah · " + s.en : surah + ":" + ayah + " · " + s.en;
        MediaMetadata md = new MediaMetadata.Builder()
                .setTitle(title).setArtist(reciter.name)
                .setAlbumTitle(ayah == 0 ? "Global Quran" : "Verse " + ayah + " of " + s.c)
                .setArtworkData(CarArt.png(this, surah), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .setIsPlayable(true).setIsBrowsable(false).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build();
        return new MediaItem.Builder().setMediaId("v:" + surah + ":" + ayah).setUri(Uri.parse(audioUrl(surah, ayah))).setMediaMetadata(md).build();
    }

    /** A surah as a queue of its verses (with the Bismillah first where the reader reads it). */
    private List<MediaItem> playlist(int surah, int fromAyah) {
        CarCatalog.Surah s = CarCatalog.surah(this, surah);
        List<MediaItem> out = new ArrayList<>();
        if (surah != 1 && surah != 9) out.add(verseItem(surah, 0));
        for (int a = 1; a <= s.c; a++) out.add(verseItem(surah, a));
        return out;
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
        MediaMetadata.Builder md = new MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).setIsBrowsable(false).setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC);
        if (surahForArt > 0) md.setArtworkData(CarArt.png(this, surahForArt), MediaMetadata.PICTURE_TYPE_FRONT_COVER);
        return new MediaItem.Builder().setMediaId(id).setMediaMetadata(md.build()).build();
    }

    private List<MediaItem> children(String parent) {
        List<MediaItem> out = new ArrayList<>();
        switch (parent) {
            case ROOT:
                out.add(folder(HOME, "Home", "Quick picks"));
                out.add(folder(SURAHS, "Surahs", "All 114"));
                out.add(folder(JUZ, "Juz", "30 parts"));
                out.add(folder(RECITERS, "Reciters", reciter.name));
                break;
            case HOME: {
                int[] last = lastPosition();
                boolean played = prefs.contains("pos");
                CarCatalog.Surah ls = CarCatalog.surah(this, last[0]);
                out.add(entry(played ? "v:" + last[0] + ":" + last[1] : "s:1", played ? "Continue" : "Start with Al-Fatiha", played ? ls.en + " " + last[0] + ":" + last[1] : "Surah 1", played ? last[0] : 1));
                int[][] picks = {{1, 1}, {36, 1}, {55, 1}, {18, 1}, {67, 1}};
                for (int[] p : picks) { CarCatalog.Surah s = CarCatalog.surah(this, p[0]); out.add(entry("s:" + p[0], s.en, "Surah " + p[0] + " · " + s.me, p[0])); }
                out.add(entry("s:78", "Juz Amma", "Juz 30", 78));
                out.add(entry("v:2:255", "Ayat al-Kursi", "2:255", 2));
                break;
            }
            case SURAHS:
                for (CarCatalog.Surah s : CarCatalog.surahs(this)) out.add(entry("s:" + s.n, s.n + ". " + s.en, s.me + " · " + s.c + " verses · " + s.place, s.n));
                break;
            case JUZ:
                for (int i = 0; i < CarCatalog.JUZ.length; i++) {
                    int[] st = CarCatalog.JUZ[i];
                    out.add(entry("v:" + st[0] + ":" + st[1], "Juz " + (i + 1), CarCatalog.surah(this, st[0]).en + " " + st[0] + ":" + st[1], st[0]));
                }
                break;
            case RECITERS:
                for (CarReciters.Reciter r : CarReciters.list(this)) out.add(entry("r:" + r.id, r.name, r.id.equals(reciter.id) ? "Current reciter" : "Tap to listen with this reciter", 0));
                break;
            default:
        }
        return out;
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
        if (id.startsWith("r:")) {
            reciter = CarReciters.find(this, id.substring(2));
            prefs.edit().putString("reciter", reciter.id).apply();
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

    private CommandButton speedButton() {
        return new CommandButton.Builder(CommandButton.ICON_UNDEFINED).setCustomIconResId(R.drawable.ic_car_speed)
                .setDisplayName("Speed").setSessionCommand(CMD_SPEED).build();
    }

    // ---------- the session's callback ----------
    private final class Callback implements MediaLibrarySession.Callback {
        @NonNull @Override public MediaSession.ConnectionResult onConnect(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo controller) {
            androidx.media3.session.SessionCommands cmds = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(CMD_SPEED).build();
            return new MediaSession.ConnectionResult.AcceptedResultBuilder(s).setAvailableSessionCommands(cmds).setCustomLayout(ImmutableList.of(speedButton())).build();
        }

        @NonNull @Override public ListenableFuture<SessionResult> onCustomCommand(@NonNull MediaSession s, @NonNull MediaSession.ControllerInfo c, @NonNull SessionCommand cmd, @NonNull Bundle args) {
            if (cmd.customAction.equals(CMD_SPEED.customAction)) {
                float cur = player.getPlaybackParameters().speed; int i = 0;
                for (int k = 0; k < SPEEDS.length; k++) if (Math.abs(SPEEDS[k] - cur) < 0.01f) i = k;
                player.setPlaybackSpeed(SPEEDS[(i + 1) % SPEEDS.length]);
                return Futures.immediateFuture(new SessionResult(SessionResult.RESULT_SUCCESS));
            }
            return Futures.immediateFuture(new SessionResult(SessionError.ERROR_NOT_SUPPORTED));
        }

        @NonNull @Override public ListenableFuture<LibraryResult<MediaItem>> onGetLibraryRoot(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @Nullable LibraryParams params) {
            return Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Global Quran", ""), params));
        }

        @NonNull @Override public ListenableFuture<LibraryResult<MediaItem>> onGetItem(@NonNull MediaLibrarySession s, @NonNull MediaSession.ControllerInfo b, @NonNull String mediaId) {
            switch (mediaId) {
                case ROOT: return Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Global Quran", ""), null));
                case HOME: case SURAHS: case JUZ: case RECITERS: return Futures.immediateFuture(LibraryResult.ofItem(folder(mediaId, mediaId, ""), null));
                default:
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
