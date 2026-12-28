package com.globalquran.app.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;

import androidx.media3.common.MediaItem;
import androidx.media3.session.MediaBrowser;
import androidx.media3.session.SessionToken;
import androidx.test.platform.app.InstrumentationRegistry;

import com.globalquran.app.car.GqCarService;
import com.google.common.collect.ImmutableList;
import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/** The rings on Android: what counts while the native player plays, what the car's lists say, and how the Continue widget looks. Pictures go to files/rings/. */
public class ProgressTest {
    private Context ctx;
    private MediaBrowser browser;

    @Before public void connect() throws Exception {
        ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SessionToken token = new SessionToken(ctx, new ComponentName(ctx, GqCarService.class));
        ListenableFuture<MediaBrowser> f = onMain(() -> new MediaBrowser.Builder(ctx, token).buildAsync());
        browser = f.get(30, TimeUnit.SECONDS);
        rings(new GQProgress(null));
    }

    @After public void disconnect() throws Exception { onMain(() -> { browser.stop(); browser.release(); return null; }); }

    private static <T> T onMain(Callable<T> c) throws Exception {
        final Object[] out = new Object[2];
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> { try { out[0] = c.call(); } catch (Exception e) { out[1] = e; } });
        if (out[1] != null) throw (Exception) out[1];
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    /** The reader hands over this record (as somebody new each time, so it replaces what was there). */
    private static int person = 0;
    private void rings(GQProgress p) throws Exception {
        JSONObject o = new JSONObject(p.data()).put("own", "test" + (++person)).put("dirty", false);
        onMain(() -> GqProgressStore.absorb(ctx, o.toString(), false));
    }
    private JSONObject heard(int surah) throws Exception {
        JSONObject m = new JSONObject(onMain(() -> GqProgressStore.absorb(ctx, "", false))).getJSONObject("m").optJSONObject(String.valueOf(surah));
        return m == null ? new JSONObject() : m;
    }
    private void voices(boolean quranOff, String rtr) throws Exception {
        onMain(() -> { GqShared.setQuranOff(ctx, quranOff); GqShared.setTrVoice(ctx, rtr); GqShared.setSpeed(ctx, 1f); GqShared.setRepeat(ctx, false); GqCarService.reciterChanged(); return null; });
        Thread.sleep(3000);
    }
    private void play(String id) throws Exception {
        onMain(() -> { browser.setMediaItems(ImmutableList.of(new MediaItem.Builder().setMediaId(id).build())); browser.prepare(); browser.play(); return null; });
        // Android 15 refuses the sound to an app that only a test has started, until its service has come to the front: press play again
        for (int i = 0; i < 10; i++) {
            Thread.sleep(1000);
            if (onMain(() -> { boolean on = browser.getPlayWhenReady(); if (!on) browser.play(); return on; })) break;
        }
    }
    private String now() throws Exception { return onMain(() -> browser.getCurrentMediaItem() == null ? "" : browser.getCurrentMediaItem().mediaId); }
    private void until(String id, int seconds) throws Exception {
        for (int i = 0; i < seconds * 5; i++) { if (id.equals(now())) return; Thread.sleep(200); }
        assertEquals(id, now());
    }

    @Test public void aVersePlayedToItsEndCountsAndASkippedOneDoesNot() throws Exception {
        voices(false, "");
        play("v:112:1");
        until("v:112:1", 40);
        assertEquals("nothing counts while it plays", 0, GqProgressStore.ring(ctx, 112).done);
        until("v:112:2", 40);
        assertEquals("112:1 was heard to its end", 1, GqProgressStore.ring(ctx, 112).done);
        assertTrue(heard(112).toString(), heard(112).has("l"));
        Thread.sleep(300);
        onMain(() -> { browser.seekToNext(); return null; });   // 112:2 skipped
        until("v:112:3", 20);
        assertEquals("a skipped verse does not count", 1, GqProgressStore.ring(ctx, 112).done);
        until("v:112:4", 40);
        assertEquals("112:3 was heard", 2, GqProgressStore.ring(ctx, 112).done);
        until("v:113:0", 40);   // the last verse ends the queue: another way out of the player
        assertEquals("112:4 was heard", 3, GqProgressStore.ring(ctx, 112).done);
        until("v:113:1", 40);
        assertEquals("the Bismillah before a surah is no verse", 0, GqProgressStore.ring(ctx, 113).done);
        assertFalse(GqProgressStore.ring(ctx, 112).full());
        onMain(() -> { browser.pause(); return null; });
        Thread.sleep(500);
        assertEquals("stopping does not count", 0, GqProgressStore.ring(ctx, 113).done);
    }

    @Test public void theTranslationVoiceCountsAsMeaningAndOnlyOnce() throws Exception {
        voices(false, "en.walk");
        play("v:112:3");
        until("v:112:3", 40);
        until("t:112:3", 40);
        assertEquals("counted when the Arabic ends", 1, GqProgressStore.ring(ctx, 112).done);
        assertFalse(heard(112).has("u"));
        until("v:112:4", 40);
        assertEquals(1, GqProgressStore.ring(ctx, 112).done);
        assertTrue("noted as meaning too", heard(112).has("u"));
        voices(true, "en.walk");
        rings(new GQProgress(null));
        play("t:112:3");
        until("t:112:3", 40);
        until("t:112:4", 40);
        assertEquals(1, GqProgressStore.ring(ctx, 112).done);
        assertTrue(heard(112).has("u") && !heard(112).has("l"));
        voices(false, "auto");
    }

    /** Al-Fatihah finished, Al-Baqarah 121 verses, An-Nisa 21, An-Naba 5, Al-Ma'idah finished twice, Ya-Sin finished and 11 verses of the second time. */
    private static GQProgress some() {
        GQProgress p = new GQProgress(null);
        p.markAll(1);
        for (int a = 1; a <= 121; a++) p.mark(2, a, "r");
        for (int a = 1; a <= 21; a++) p.mark(4, a, "r");
        for (int a = 1; a <= 5; a++) p.mark(78, a, "r");
        p.markAll(5); p.startAgain(5); p.markAll(5);
        p.markAll(36); p.startAgain(36); for (int a = 1; a <= 11; a++) p.mark(36, a, "l");
        p.markAll(112);
        return p;
    }

    private ImmutableList<MediaItem> children(String id) throws Exception { return onMain(() -> browser.getChildren(id, 0, 500, null)).get(30, TimeUnit.SECONDS).value; }
    private static String sub(MediaItem m) { return String.valueOf(m.mediaMetadata.subtitle); }

    @Test public void theCarsListsFollow() throws Exception {
        ImmutableList<MediaItem> before = children("surahs");
        assertTrue(sub(before.get(0)), sub(before.get(0)).endsWith("· 7 verses · Meccan"));
        rings(some());
        ImmutableList<MediaItem> l = children("surahs");
        assertEquals(114, l.size());
        assertTrue(sub(l.get(0)), sub(l.get(0)).endsWith("· 7 verses · finished"));
        assertTrue(sub(l.get(1)), sub(l.get(1)).endsWith("· 286 verses · 42%"));
        assertEquals("not started stays as it was", sub(before.get(2)), sub(l.get(2)));
        assertTrue("same picture", java.util.Arrays.equals(before.get(2).mediaMetadata.artworkData, l.get(2).mediaMetadata.artworkData));
        assertTrue(sub(l.get(35)), sub(l.get(35)).endsWith("· 83 verses · 13%"));
        for (int n : new int[]{1, 2, 3, 4, 5, 36, 78}) save("car-list-" + n + ".png", l.get(n - 1).mediaMetadata.artworkData);
        onMain(() -> { GqShared.setPlace(ctx, new GqShared.Place(2, 121, System.currentTimeMillis())); return null; });
        ImmutableList<MediaItem> home = children("home");
        save("car-continue.png", home.get(0).mediaMetadata.artworkData);
        assertFalse("the Continue tile shows no progress", java.util.Arrays.equals(home.get(0).mediaMetadata.artworkData, l.get(1).mediaMetadata.artworkData));
        assertTrue("Ayat al-Kursi has Al-Baqarah's picture", java.util.Arrays.equals(home.get(7).mediaMetadata.artworkData, l.get(1).mediaMetadata.artworkData));
    }

    @Test public void theContinueWidget() throws Exception {
        // width and height in dp: 2x2, a narrow 2x2, 4x1, 4x2, 4 of 5 columns
        int[][] sizes = {{170, 200}, {140, 190}, {340, 105}, {360, 200}, {290, 200}};
        Object[][] cases = {{"none", 3, 7}, {"partial", 2, 121}, {"finished", 1, 7}, {"again", 36, 11}, {"twice", 5, 120}, {"none-yet", 2, 255}};
        for (Object[] k : cases) {
            rings(k[0].equals("none-yet") ? new GQProgress(null) : some());
            for (int[] s : sizes) draw("en-" + k[0], (Integer) k[1], (Integer) k[2], s);
        }
        JSONObject ur = new JSONObject().put("Continue", "جاری رکھیں").put("Read", "پڑھیں").put("Verse {n}", "آیت {n}").put("{p} · {n} left", "{p} · باقی: {n}").put("Finished", "مکمل").put("Ayah {n} of {total}", "آیت {n} از {total}").put("7 verses", "۷ آیات").put("120 verses", "۱۲۰ آیات");
        onMain(() -> { GqShared.setLanguage(ctx, ur.toString(), true, true, 0x06F0); return null; });
        rings(some());
        try { for (Object[] k : cases) for (int[] s : sizes) draw("ur-" + k[0], (Integer) k[1], (Integer) k[2], s); }
        finally { onMain(() -> { GqShared.setLanguage(ctx, "{}", false, false, 0); return null; }); }
    }

    private void draw(String name, int surah, int ayah, int[] size) throws Exception {
        float d = ctx.getResources().getDisplayMetrics().density;
        int w = Math.round(size[0] * d), h = Math.round(size[1] * d);
        Bitmap b = onMain(() -> {
            GqShared.nativePlaying = false; GqShared.readerPlaying = false; GqShared.setOfflineAt(ctx, 0);
            GqShared.setPlace(ctx, new GqShared.Place(surah, ayah, System.currentTimeMillis()));
            Bundle o = new Bundle();
            o.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, size[0]); o.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, size[1]);
            FrameLayout f = new FrameLayout(ctx);
            View v = GqWidgets.continueViews(ctx, o, new GqWidgets.Now(ctx)).apply(ctx, f);
            f.addView(v, new FrameLayout.LayoutParams(w, h));
            for (int i = 0; i < 2; i++) {   // twice: text that sizes itself settles on the second pass
                f.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                f.layout(0, 0, w, h);
            }
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            f.draw(new Canvas(out));
            return out;
        });
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, bo);
        save("widget-" + name + "-" + size[0] + "x" + size[1] + ".png", bo.toByteArray());
    }

    private void save(String name, byte[] png) throws Exception {
        File dir = new File(ctx.getFilesDir(), "rings"); dir.mkdirs();
        try (FileOutputStream o = new FileOutputStream(new File(dir, name))) { o.write(png); }
    }
}
