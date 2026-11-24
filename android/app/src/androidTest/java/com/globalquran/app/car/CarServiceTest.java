package com.globalquran.app.car;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.ComponentName;
import android.content.Context;

import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.session.LibraryResult;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;
import androidx.test.platform.app.InstrumentationRegistry;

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
            if (cur[0] != null && cur[0].mediaId.equals(expectId)) break;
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
}
