package com.globalquran.app.widget;

import android.content.Context;
import android.content.SharedPreferences;

import com.globalquran.app.car.GqCarService;

import org.json.JSONObject;

/**
 * The native copy of the person's progress through the surahs (the rings), for the car, the home screen widgets and their player
 * (the Android side of the iPhone's ProgressStore.swift). The reader keeps its own copy; the two are joined through the plugin
 * (`progressSync`, event `nativeProgress`) and the reader leads, because it knows who is signed in. With the reader asleep this copy counts
 * what is heard and, signed in, sends it itself (on PlaceSync's worker thread).
 */
public final class GqProgressStore {
    private GqProgressStore() { }

    /** How far one surah is done, as the widgets and the car's small pictures show it (rules: gq-app-rules/progress). */
    public static final class Ring {
        public final int done, total, round;
        Ring(int done, int total, int round) { this.done = Math.min(done, total); this.total = total; this.round = round; }
        public boolean full() { return done >= total; }
        /** Not started looks as it did before there were rings. */
        public boolean shown() { return done > 0 || round > 1; }
        public float part() { return (float) done / total; }
        /** 1% from the first verse on, and never 100% before the last one. */
        public int percent() { return done == 0 ? 0 : full() ? 100 : Math.min(99, Math.max(1, Math.round(100f * done / total))); }
    }

    private static GQProgress progress;   // one per process
    private static long askedAt;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("gq.widget", Context.MODE_PRIVATE); }
    private static synchronized GQProgress get(Context c) {
        if (progress == null) progress = new GQProgress(prefs(c).getString("progress", null));
        return progress;
    }
    private static synchronized void save(Context c) { prefs(c).edit().putString("progress", get(c).data()).apply(); }

    public static Ring ring(Context c, int surah) {
        int n = Math.max(1, Math.min(114, surah));
        GQProgress p = get(c);
        synchronized (p) { return new Ring(p.done(n), GQProgress.VERSES[n - 1], p.round(n)); }
    }

    /** Something changed: keep it, redraw the widgets and the car's small pictures, and tell the reader unless it was the one who said so. */
    private static void changed(Context c, boolean tell) {
        save(c);
        GqWidgets.update(c);
        GqCarService.progressChanged();
        if (tell) GqStorePlugin.nativeProgress(get(c).data());
    }

    /** A verse's recording played to its own end: the Arabic counts as listened, a translation voice as its meaning. The Bismillah before a surah is no verse. */
    public static void ended(Context ctx, int surah, int ayah, boolean translation, boolean inCar) {
        if (ayah < 1) return;
        Context c = ctx.getApplicationContext();
        prefs(c).edit().putString("progressApp", inCar ? "androidauto" : "widget").apply();
        if (get(c).mark(surah, ayah, translation ? "u" : "l") == GQProgress.Mark.NONE) { save(c); return; }   // done before: only noted for the totals
        changed(c, true);
        PlaceSync.progressIn(5, () -> exchange(c, true));
    }

    /** The reader's record comes in, the joined one goes back. */
    static String absorb(Context c, String state, boolean stats) {
        prefs(c).edit().putBoolean("progressStats", stats).apply();
        boolean valid = false;
        try { valid = new JSONObject(state).optJSONObject("s") != null; } catch (Exception ignored) { }
        if (valid) { if (get(c).absorb(state, true)) changed(c, false); else save(c); }
        return get(c).data();
    }

    // ---------- the account ----------
    /** Playback stopped: what was heard goes out at once. */
    public static void sendNow(Context ctx) {
        Context c = ctx.getApplicationContext();
        if (get(c).dirty()) PlaceSync.progressIn(0, () -> exchange(c, true));
    }
    /** The car connected or playback began: send what waits, else ask what other devices did (at most every 5 seconds). */
    public static synchronized void refresh(Context ctx) {
        long now = System.currentTimeMillis();
        if (now >= askedAt && now - askedAt < 5000) return;
        askedAt = now;
        Context c = ctx.getApplicationContext();
        PlaceSync.onWorker(() -> exchange(c, false));
    }

    /** On the worker thread, so one at a time. */
    private static void exchange(Context c, boolean onlySend) {
        GQProgress p = get(c);
        if (onlySend && !p.dirty()) return;
        String id = PlaceSync.user(c);
        if (id == null) return;   // signed out, or no connection: it stays here for the next time
        boolean fresh = false;
        String before = p.owner();
        if (!before.equals(id)) {
            JSONObject account = PlaceSync.progress(c, id, null);
            if (account == null) return;
            synchronized (p) { if (!p.owner().equals(before)) return; p.signedIn(id, GQProgress.Record.read(account)); }
            fresh = true;
        }
        // the reader may hand over another person's record while a request is on its way: that answer is then not for this record
        if (p.dirty()) {
            GQProgress.Sent t = p.take();
            JSONObject body = t.body(prefs(c).getString("progressApp", "widget"));
            try { body.put("stats", prefs(c).getBoolean("progressStats", false)); } catch (org.json.JSONException ignored) { }
            JSONObject answer = PlaceSync.progress(c, id, body);
            synchronized (p) {
                if (p.owner().equals(id)) { if (answer != null) fresh |= p.took(t, GQProgress.Record.read(answer)); else p.failed(t); }
            }
        } else if (!onlySend) {
            JSONObject answer = PlaceSync.progress(c, id, null);
            synchronized (p) { if (answer != null && p.owner().equals(id)) fresh |= p.got(GQProgress.Record.read(answer)); }
        }
        if (fresh) changed(c, true); else save(c);
    }
}
