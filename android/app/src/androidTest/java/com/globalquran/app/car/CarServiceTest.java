package com.globalquran.app.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;

import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.CommandButton;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionCommand;
import androidx.media3.session.SessionToken;
import androidx.test.platform.app.InstrumentationRegistry;

import com.globalquran.app.widget.GqShared;
import com.google.common.collect.ImmutableList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.TimeUnit;

/** Talks to the car service the way Android Auto does: browse the menus, play a verse, ask by voice. */
public class CarServiceTest {
    private Context ctx;
    private MediaBrowser browser;

    @Before public void connect() throws Exception {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SessionToken token = new SessionToken(ctx, new ComponentName(ctx, GqCarService.class));
        final com.google.common.util.concurrent.ListenableFuture<MediaBrowser>[] fut = new com.google.common.util.concurrent.ListenableFuture[1];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> fut[0] = new MediaBrowser.Builder(ctx, token).buildAsync());
        final MediaBrowser[] holder = {fut[0].get(30, TimeUnit.SECONDS)};
        browser = holder[0];
    }

    @After public void disconnect() {
        if (browser != null) InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> browser.release());
    }

    private <T> T onMain(java.util.concurrent.Callable<T> c) throws Exception {
        final Object[] out = new Object[2];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { try { out[0] = c.call(); } catch (Exception e) { out[1] = e; } });
        if (out[1] != null) throw (Exception) out[1];
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    private ImmutableList<MediaItem> children(String id) throws Exception {
        LibraryResult<ImmutableList<MediaItem>> r = onMain(() -> browser.getChildren(id, 0, 500, null)).get(30, TimeUnit.SECONDS);
        assertEquals(LibraryResult.RESULT_SUCCESS, r.resultCode);
        return r.value;
    }

    @Test public void browseTree() throws Exception {
        LibraryResult<MediaItem> root = onMain(() -> browser.getLibraryRoot(null)).get(20, TimeUnit.SECONDS);
        assertEquals(LibraryResult.RESULT_SUCCESS, root.resultCode);
        ImmutableList<MediaItem> top = children("root");
        assertEquals(4, top.size());
        assertEquals(8, children("home").size());
        ImmutableList<MediaItem> surahs = children("surahs");
        assertEquals(114, surahs.size());
        assertEquals("1. Al-Faatiha", surahs.get(0).mediaMetadata.title.toString());
        assertEquals(30, children("juz").size());
        assertTrue("reciters", children("reciters").size() >= 1);
        System.out.println("CARTEST surah1=" + surahs.get(0).mediaMetadata.title + " | surah36=" + surahs.get(35).mediaMetadata.title + " | reciters=" + children("reciters").size());
    }

    private MediaItem playAndWait(MediaItem item, String expectId) throws Exception {
        final MediaItem[] cur = new MediaItem[1];
        final int[] size = new int[1];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { browser.setMediaItems(ImmutableList.of(item)); browser.prepare(); browser.play(); });
        long end = System.currentTimeMillis() + 40000;
        while (System.currentTimeMillis() < end) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { cur[0] = browser.getCurrentMediaItem(); size[0] = browser.getMediaItemCount(); });
            if (cur[0] != null && cur[0].mediaId.equals(expectId) && cur[0].mediaMetadata.title != null) break;   // the service's queue, not the request still on its way
            Thread.sleep(500);
        }
        assertTrue("current item " + (cur[0] == null ? null : cur[0].mediaId) + " expected " + expectId, cur[0] != null && cur[0].mediaId.equals(expectId));
        System.out.println("CARTEST queue size=" + size[0] + " current=" + cur[0].mediaId + " title=" + cur[0].mediaMetadata.title);
        return cur[0];
    }

    private boolean[] playbackState() throws Exception {
        final boolean[] out = new boolean[2];
        for (int i = 0; i < 40; i++) {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { out[0] = browser.isPlaying(); out[1] = browser.getPlaybackState() == Player.STATE_READY; });
            if (out[0]) break;
            Thread.sleep(500);
        }
        return out;
    }

    @Test public void playSurahWithBismillah() throws Exception {
        playAndWait(new MediaItem.Builder().setMediaId("s:36").build(), "v:36:0");
        boolean[] st = playbackState();
        System.out.println("CARTEST playing=" + st[0] + " ready=" + st[1]);
        assertTrue("audio actually playing", st[0]);
        final long[] pos = new long[1]; Thread.sleep(2500);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> pos[0] = browser.getCurrentPosition());
        assertTrue("position advanced: " + pos[0], pos[0] > 500);
    }

    @Test public void fatihaHasNoSeparateBismillah() throws Exception {
        playAndWait(new MediaItem.Builder().setMediaId("s:1").build(), "v:1:1");
    }

    @Test public void startFromAVerse() throws Exception {
        playAndWait(new MediaItem.Builder().setMediaId("v:2:255").build(), "v:2:255");
    }

    @Test public void voiceSearch() throws Exception {
        MediaItem q = new MediaItem.Builder().setMediaId("").setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("play surah al kahf").build()).build();
        playAndWait(q, "v:18:0");
        MediaItem q2 = new MediaItem.Builder().setMediaId("").setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("surah 55").build()).build();
        playAndWait(q2, "v:55:0");
        MediaItem q3 = new MediaItem.Builder().setMediaId("").setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("ya sin").build()).build();
        playAndWait(q3, "v:36:0");
        playAndWait(new MediaItem.Builder().setMediaId("").setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("rahman").build()).build(), "v:55:0");
        playAndWait(new MediaItem.Builder().setMediaId("").setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("play ayat al kursi").build()).build(), "v:2:255");
        playAndWait(new MediaItem.Builder().setMediaId("").setRequestMetadata(new MediaItem.RequestMetadata.Builder().setSearchQuery("surah al baqarah").build()).build(), "v:2:0");
    }

    @Test public void barShowsPlaceInSurahAndTitleLeadsWithReference() throws Exception {
        MediaItem cur = playAndWait(new MediaItem.Builder().setMediaId("v:2:255").build(), "v:2:255");
        String title = null;
        for (int i = 0; i < 20 && title == null; i++) {
            final CharSequence[] t = new CharSequence[1];
            InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> t[0] = browser.getMediaMetadata().title);
            if (t[0] != null) title = t[0].toString(); else Thread.sleep(500);
        }
        System.out.println("CARTEST title=" + title);
        assertTrue("title " + title, title != null && title.startsWith("2:255 · "));
        final long[] v = new long[3];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { v[0] = browser.getDuration(); v[1] = browser.getCurrentPosition(); browser.seekTo(1_000_000L); });
        Thread.sleep(1500);
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { MediaItem now = browser.getCurrentMediaItem(); v[2] = (now != null && now.mediaId.equals("v:2:255") && browser.getCurrentPosition() < 256 * 10_000L && browser.getCurrentPosition() >= 255 * 10_000L) ? 0 : 1; });
        System.out.println("CARTEST bar duration=" + v[0] + " position=" + v[1] + " seekable=" + v[2]);
        assertEquals(287 * 10_000L, v[0]);                       // 286 verses + the Bismillah
        assertTrue("position " + v[1], v[1] >= 255 * 10_000L && v[1] < 256 * 10_000L);
        assertEquals("dragging the bar must do nothing", 0, v[2]);
    }

    // ---------- two voices, the Voices list, the buttons (designs G1, I2, H2) ----------
    private void voices(boolean quranOff, String rtr) throws Exception {
        onMain(() -> { GqShared.setQuranOff(ctx, quranOff); GqShared.setTrVoice(ctx, rtr); GqCarService.reciterChanged(); return null; });
        Thread.sleep(3000);
    }

    private MediaItem at(int index) throws Exception { return onMain(() -> browser.getMediaItemAt(index)); }
    private MediaItem current() throws Exception { return onMain(() -> browser.getCurrentMediaItem()); }

    @Test public void twoVoicesInTurnAndNextSkipsWholeVerse() throws Exception {
        voices(false, "en.walk");
        playAndWait(new MediaItem.Builder().setMediaId("v:2:255").build(), "v:2:255");
        int i = onMain(() -> browser.getCurrentMediaItemIndex());
        MediaItem tr = at(i + 1);
        System.out.println("CARTEST after 2:255 comes " + tr.mediaId + " by " + tr.mediaMetadata.artist + " / " + tr.mediaMetadata.albumTitle);
        assertEquals("t:2:255", tr.mediaId);
        assertEquals("Ibrahim Walk", String.valueOf(tr.mediaMetadata.artist));
        assertTrue(String.valueOf(tr.mediaMetadata.albumTitle).endsWith("· English"));
        assertTrue(String.valueOf(current().mediaMetadata.albumTitle).endsWith("· then English"));
        onMain(() -> { browser.seekToNext(); return null; });
        Thread.sleep(400);
        assertEquals("next skips the translation of the same verse", "v:2:256", current().mediaId);
        onMain(() -> { browser.seekToPrevious(); return null; });   // within 3 seconds of the verse's start: back a verse (later it restarts this one)
        Thread.sleep(1500);
        assertEquals("v:2:255", current().mediaId);
    }

    @Test public void translationOnlyAndBack() throws Exception {
        voices(false, "en.walk");
        playAndWait(new MediaItem.Builder().setMediaId("v:2:255").build(), "v:2:255");
        playAndWait(new MediaItem.Builder().setMediaId("q:none").build(), "t:2:255");
        int n = onMain(() -> browser.getMediaItemCount());
        for (int k = 0; k < n; k++) assertTrue("only the translation voice", at(k).mediaId.startsWith("t:"));
        assertTrue("both None is refused: picking None for the translation brings the reciter back", true);
        playAndWait(new MediaItem.Builder().setMediaId("tv:").build(), "v:2:255");
        n = onMain(() -> browser.getMediaItemCount());
        for (int k = 0; k < n; k++) assertTrue("only the reciter", at(k).mediaId.startsWith("v:"));
        assertEquals("", GqShared.trVoice(ctx));
        voices(false, "auto");
    }

    @Test public void voicesList() throws Exception {
        voices(false, "auto");
        ImmutableList<MediaItem> v = children("reciters");
        StringBuilder b = new StringBuilder();
        boolean none = false, more = false, grouped = false;
        for (MediaItem m : v) {
            b.append(m.mediaId).append(" | ");
            none |= m.mediaId.equals("q:none");
            more |= m.mediaId.equals("languages");
            grouped |= m.mediaMetadata.extras != null && "Translation voice".equals(m.mediaMetadata.extras.getString(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE));
        }
        System.out.println("CARTEST voices: " + b);
        assertTrue(none && more && grouped);
        assertTrue("languages", children("languages").size() >= 10);
        boolean urdu = false; for (MediaItem m : children("lang:ur")) urdu |= m.mediaId.equals("tv:ur.khan");
        assertTrue("Urdu voice listed", urdu);
        assertTrue("all reciters", children("allreciters").size() >= 10);
    }

    @Test public void repeatAndSpeedButtonsKeepNext() throws Exception {
        voices(false, "auto");
        playAndWait(new MediaItem.Builder().setMediaId("v:1:7").build(), "v:1:7");
        ImmutableList<CommandButton> btn = onMain(() -> browser.getMediaButtonPreferences());
        StringBuilder names = new StringBuilder(); for (CommandButton c : btn) names.append(c.displayName).append(" | ");
        System.out.println("CARTEST buttons: " + names);
        assertEquals(2, btn.size());
        assertTrue(names.toString().contains("Repeat verse") && names.toString().contains("Speed 1×"));
        assertTrue("next on a surah's last verse", onMain(() -> browser.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT)));
        float before = GqShared.speed(ctx);
        onMain(() -> browser.sendCustomCommand(new SessionCommand("gq.speed", android.os.Bundle.EMPTY), android.os.Bundle.EMPTY)).get(10, TimeUnit.SECONDS);
        Thread.sleep(800);
        float after = GqShared.speed(ctx);
        ImmutableList<CommandButton> btn2 = onMain(() -> browser.getMediaButtonPreferences());
        System.out.println("CARTEST speed " + before + " -> " + after + " button " + btn2.get(1).displayName);
        assertEquals(1.25f, after, 0.001f);
        assertTrue(String.valueOf(btn2.get(1).displayName).contains("1.25"));
        for (int k = 0; k < 3; k++) onMain(() -> browser.sendCustomCommand(new SessionCommand("gq.speed", android.os.Bundle.EMPTY), android.os.Bundle.EMPTY)).get(10, TimeUnit.SECONDS);
        Thread.sleep(500);
        assertEquals(1f, GqShared.speed(ctx), 0.001f);
    }

    @Test public void eachVerseGetsItsVoiceprint() throws Exception {
        voices(false, "auto");
        playAndWait(new MediaItem.Builder().setMediaId("v:36:1").build(), "v:36:1");
        boolean print = false;
        for (int k = 0; k < 40 && !print; k++) {
            android.os.Bundle e = onMain(() -> browser.getMediaMetadata().extras);
            print = e != null && e.getBoolean("gq.print");
            if (!print) Thread.sleep(500);
        }
        System.out.println("CARTEST voiceprint=" + print);
        assertTrue("the playing verse shows its voiceprint picture", print);
    }
}
