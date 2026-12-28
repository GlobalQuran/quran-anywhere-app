package com.globalquran.app.widget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import com.globalquran.app.MainActivity;
import com.globalquran.app.R;
import com.globalquran.app.car.CarCatalog;
import com.globalquran.app.car.GqCarService;

import java.util.Locale;

/**
 * Draws the home screen widgets (approved designs A "Continue", B "Player", C "The verse") from what the app shares (GqShared).
 * Each size has its own layout; the layout follows the widget's size, the reader's language and writing direction. The look is always the dark teal.
 */
public final class GqWidgets {
    private GqWidgets() { }

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Runnable offlineEnds;

    /** Everything a widget draws, read at the moment of drawing. */
    static final class Now {
        final GqShared.Place place, current;
        final boolean started, playing, offline;
        Now(Context c) {
            GqShared.Place p = GqShared.place(c), r = GqShared.recited();
            started = p != null;
            place = p != null ? p : new GqShared.Place(1, 1, 0);
            playing = GqShared.playing();
            current = playing && r != null ? r : place;
            long off = GqShared.offlineAt(c);
            offline = off > 0 && System.currentTimeMillis() - off < 60_000;
        }
    }

    /** Redraws every widget on the home screen. */
    public static void update(Context context) {
        Context c = context.getApplicationContext();
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post(() -> update(c)); return; }
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            if (m == null) return;
            Now now = new Now(c);
            for (int id : m.getAppWidgetIds(new ComponentName(c, GqContinueWidget.class))) m.updateAppWidget(id, continueViews(c, m.getAppWidgetOptions(id), now));
            for (int id : m.getAppWidgetIds(new ComponentName(c, GqPlayerWidget.class))) m.updateAppWidget(id, playerViews(c, m.getAppWidgetOptions(id), now));
            for (int id : m.getAppWidgetIds(new ComponentName(c, GqVerseWidget.class))) {
                m.updateAppWidget(id, verseViews(c, id, m.getAppWidgetOptions(id), now));
                m.notifyAppWidgetViewDataChanged(id, R.id.gqw_list);
            }
            // "You're offline" is shown for a minute
            if (offlineEnds != null) main.removeCallbacks(offlineEnds);
            if (now.offline) { offlineEnds = () -> update(c); main.postDelayed(offlineEnds, 61_000 - (System.currentTimeMillis() - GqShared.offlineAt(c))); }
        } catch (RuntimeException e) { android.util.Log.w("gq", "widgets: " + e); }
    }

    // ---------- sizes and taps ----------
    // on a phone one launcher row is about 105-120dp high: below STRIP is a one-row widget, from TALL on it has three rows or more
    private static final int STRIP = 150, TALL = 285;
    private static int width(Bundle o) { int w = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH); return w > 0 ? w : 320; }
    private static int height(Bundle o) { int h = o == null ? 0 : o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT); return h > 0 ? h : 160; }

    static Uri openUri(GqShared.Place p, String view, boolean voices) {
        return Uri.parse("com.globalquran.app://open?ref=" + p.ref() + (view == null ? "" : "&view=" + view) + (voices ? "&voices=1" : ""));
    }
    private static PendingIntent open(Context c, GqShared.Place p, String view, boolean voices) {
        Intent i = new Intent(Intent.ACTION_VIEW, openUri(p, view, voices), c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    /** A button that starts no new sound. */
    private static PendingIntent act(Context c, String action, String ref) {
        Intent i = new Intent(c, GqActionReceiver.class).setData(Uri.parse("gqw://" + action + (ref == null ? "" : "/" + ref)));
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    /** A button that starts sound: straight to the player service (Android allows that from a widget tap, also with the app closed). */
    private static PendingIntent sound(Context c, String action, String ref) {
        Intent i = new Intent(c, GqCarService.class).setAction(action).setData(Uri.parse("gqw://svc" + (ref == null ? "" : "/" + ref)));
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        return Build.VERSION.SDK_INT >= 26 ? PendingIntent.getForegroundService(c, 0, i, flags) : PendingIntent.getService(c, 0, i, flags);
    }

    private static RemoteViews base(Context c, int layout, GqShared.Place tap) {
        RemoteViews v = new RemoteViews(c.getPackageName(), layout);
        v.setInt(android.R.id.background, "setLayoutDirection", GqShared.rtl(c) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        v.setOnClickPendingIntent(android.R.id.background, open(c, tap, null, false));
        return v;
    }
    private static void name(Context c, RemoteViews v, int view, int surah) {
        v.setImageViewBitmap(view, GqDraw.name(c, surah));
        v.setContentDescription(view, CarCatalog.surah(c, surah).en);
    }
    private static void progress(Context c, RemoteViews v, GqShared.Place p) {
        int verses = CarCatalog.surah(c, p.surah).c;
        v.setProgressBar(R.id.gqw_bar, verses, 0, false);   // a changed value makes the bar redraw; without it the fill stays on the old side
        v.setProgressBar(R.id.gqw_bar, verses, p.ayah, false);   // after a switch between a right-to-left and a left-to-right language
    }
    private static void playButton(Context c, RemoteViews v, boolean playing, PendingIntent start) {
        v.setImageViewResource(R.id.gqw_play, playing ? R.drawable.gqw_ic_pause : R.drawable.gqw_ic_play);
        v.setContentDescription(R.id.gqw_play, GqShared.word(c, playing ? "Pause" : "Play"));
        v.setOnClickPendingIntent(R.id.gqw_play, playing ? act(c, "pause", null) : start);
    }

    // ---------- A: Continue ----------
    static RemoteViews continueViews(Context c, Bundle o, Now n) {
        boolean strip = height(o) < STRIP, small = !strip && width(o) < 240;
        GqShared.Place p = n.current;
        RemoteViews v = base(c, strip ? R.layout.gqw_continue_strip : small ? R.layout.gqw_continue_small : R.layout.gqw_continue_medium, p);
        name(c, v, R.id.gqw_name, p.surah);
        String caption = GqShared.word(c, n.offline ? "You're offline" : n.started ? "Continue" : "Start reading");
        v.setTextViewText(R.id.gqw_caption, caption);
        // a surah that is not started looks as it did before there was progress: rings of light, and the bar for the place
        GqProgressStore.Ring ring = GqProgressStore.ring(c, p.surah);
        boolean on = ring.shown();
        if (on) { v.setImageViewBitmap(R.id.gqw_rings, GqDraw.ring(c, p.surah, ring, small ? 0.08f : 0, small)); v.setContentDescription(R.id.gqw_rings, CarCatalog.surah(c, p.surah).en); }
        else v.setImageViewResource(R.id.gqw_rings, R.drawable.gqw_rings);
        v.setViewVisibility(R.id.gqw_name, on ? View.GONE : View.VISIBLE);
        progress(c, v, p);
        v.setViewVisibility(R.id.gqw_bar, on ? View.GONE : View.VISIBLE);
        playButton(c, v, n.playing, sound(c, GqCarService.WIDGET_TOGGLE, null));
        if (strip) {
            v.setTextViewText(R.id.gqw_title, GqShared.surahName(c, p.surah) + " · " + GqShared.ref(c, p));
            if (on && !n.offline) v.setTextViewText(R.id.gqw_caption, GqShared.status(c, ring));
        } else if (small) {
            v.setTextViewText(R.id.gqw_title, GqShared.ref(c, p));
            v.setTextViewText(R.id.gqw_status, GqShared.ref(c, p) + " · " + GqShared.percent(c, ring));
            v.setViewVisibility(R.id.gqw_title, on ? View.GONE : View.VISIBLE);
            v.setViewVisibility(R.id.gqw_status, on ? View.VISIBLE : View.GONE);
        }
        else {
            v.setTextViewText(R.id.gqw_title, GqShared.surahName(c, p.surah));
            v.setTextViewText(R.id.gqw_sub, n.offline ? GqShared.word(c, "Saved surahs play in the app") : on ? under(c, p, ring) : n.started ? GqShared.verseOf(c, p) : GqShared.number(c, "1:1"));
            v.setViewVisibility(R.id.gqw_bar, n.offline || on ? View.GONE : View.VISIBLE);
            v.setViewVisibility(R.id.gqw_play, n.offline ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.gqw_read, GqShared.word(c, n.offline ? "Open the app" : "Read"));
            v.setOnClickPendingIntent(R.id.gqw_read, open(c, p, n.offline ? null : "read", false));
        }
        return v;
    }

    /** "Verse 121 · 42% · 165 left", or "Finished · 7 verses". */
    private static String under(Context c, GqShared.Place p, GqProgressStore.Ring r) {
        if (r.full()) return GqShared.status(c, r);
        return (p.ayah == 0 ? GqShared.word(c, "Bismillah") : GqShared.word(c, "Verse {n}").replace("{n}", GqShared.number(c, String.valueOf(p.ayah)))) + " · " + GqShared.status(c, r);
    }

    // ---------- B: Player ----------
    private static RemoteViews playerViews(Context c, Bundle o, Now n) {
        boolean strip = height(o) < STRIP, small = !strip && width(o) < 240, large = !strip && !small && height(o) >= TALL;
        GqShared.Place p = n.current;
        RemoteViews v = base(c, strip ? R.layout.gqw_player_strip : small ? R.layout.gqw_player_small : large ? R.layout.gqw_player_large : R.layout.gqw_player_medium, p);
        name(c, v, R.id.gqw_name, p.surah);
        String title = GqShared.surahName(c, p.surah) + " · " + GqShared.ref(c, p), reciter = GqShared.reciterName(c), offline = GqShared.word(c, "You're offline");
        if (strip) {
            v.setTextViewText(R.id.gqw_title, GqShared.surahName(c, p.surah));
            v.setTextViewText(R.id.gqw_sub, n.offline ? offline : GqShared.verseOf(c, p));
        } else if (small) v.setTextViewText(R.id.gqw_title, n.offline ? offline : GqShared.ref(c, p));
        else {
            v.setTextViewText(R.id.gqw_title, title);
            progress(c, v, p);
            if (!large) v.setTextViewText(R.id.gqw_sub, n.offline ? offline : reciter.isEmpty() ? GqShared.verseOf(c, p) : reciter);
            v.setImageViewResource(R.id.gqw_repeat, R.drawable.gqw_ic_repeat);
            boolean repeat = GqShared.repeat(c);
            v.setViewVisibility(R.id.gqw_repeat, repeat ? View.GONE : View.VISIBLE);
            v.setViewVisibility(R.id.gqw_repeat_on, repeat ? View.VISIBLE : View.GONE);
            for (int id : new int[]{R.id.gqw_repeat, R.id.gqw_repeat_on}) {
                v.setOnClickPendingIntent(id, act(c, "repeat", null));
                v.setContentDescription(id, GqShared.word(c, "Repeat"));
            }
        }
        if (large) {
            v.setTextViewText(R.id.gqw_chip, n.offline ? offline : (reciter.isEmpty() ? GqShared.word(c, "Voices") : reciter) + (GqShared.rtl(c) ? " ‹" : " ›"));
            v.setOnClickPendingIntent(R.id.gqw_chip, open(c, p, null, true));
            float s = GqShared.speed(c);
            String speed = s == Math.round(s) ? String.valueOf(Math.round(s)) : String.format(Locale.US, "%s", s);
            v.setTextViewText(R.id.gqw_speed, GqShared.number(c, speed) + "×");
            v.setOnClickPendingIntent(R.id.gqw_speed, act(c, "speed", null));
        }
        playButton(c, v, n.playing, sound(c, GqCarService.WIDGET_TOGGLE, null));
        v.setOnClickPendingIntent(R.id.gqw_prev, n.playing ? act(c, "previous", null) : sound(c, GqCarService.WIDGET_PREVIOUS, null));
        v.setOnClickPendingIntent(R.id.gqw_next, n.playing ? act(c, "next", null) : sound(c, GqCarService.WIDGET_NEXT, null));
        v.setContentDescription(R.id.gqw_prev, GqShared.word(c, "Previous verse"));
        v.setContentDescription(R.id.gqw_next, GqShared.word(c, "Next verse"));
        return v;
    }

    // ---------- C: The verse ----------
    /** The verse the verse widget shows: the one its arrows moved to, until the place moves. */
    private static GqShared.Place shown(Context c, Now n) {
        GqShared.Place b = GqShared.browse(c);
        if (b != null && b.at >= n.place.at) return b;
        return new GqShared.Place(n.current.surah, Math.max(1, n.current.ayah), 0);
    }
    private static GqShared.Place neighbour(Context c, GqShared.Place p, int d) {
        int s = p.surah, a = p.ayah + d;
        if (a < 1) { if (s > 1) { s--; a = CarCatalog.surah(c, s).c; } else a = 1; }
        if (a > CarCatalog.surah(c, s).c) { if (s < 114) { s++; a = 1; } else a = CarCatalog.surah(c, s).c; }
        return new GqShared.Place(s, a, 0);
    }

    private static RemoteViews verseViews(Context c, int id, Bundle o, Now n) {
        boolean large = height(o) >= TALL;
        GqShared.Place p = shown(c, n);
        RemoteViews v = base(c, large ? R.layout.gqw_verse_large : R.layout.gqw_verse_medium, p);
        if (large) {
            name(c, v, R.id.gqw_head, p.surah);
            v.setTextViewText(R.id.gqw_title, GqShared.ref(c, p));
        } else v.setTextViewText(R.id.gqw_title, GqShared.surahName(c, p.surah) + " · " + GqShared.ref(c, p));
        boolean playing = n.playing && n.current.surah == p.surah && Math.max(1, n.current.ayah) == p.ayah;
        playButton(c, v, playing, sound(c, GqCarService.WIDGET_PLAY, p.ref()));
        v.setOnClickPendingIntent(R.id.gqw_back, act(c, "browse", neighbour(c, p, -1).ref()));
        v.setOnClickPendingIntent(R.id.gqw_forward, act(c, "browse", neighbour(c, p, 1).ref()));
        v.setContentDescription(R.id.gqw_back, GqShared.word(c, "Previous verse"));
        v.setContentDescription(R.id.gqw_forward, GqShared.word(c, "Next verse"));
        if (large) {
            boolean saved = GqShared.isSaved(c, p.ref());
            v.setImageViewResource(R.id.gqw_save, saved ? R.drawable.gqw_ic_star_on : R.drawable.gqw_ic_star);
            v.setContentDescription(R.id.gqw_save, GqShared.word(c, saved ? "Saved" : "Save"));
            v.setOnClickPendingIntent(R.id.gqw_save, act(c, "save", p.ref()));
        }
        name(c, v, R.id.gqw_name, p.surah);
        v.setTextViewText(R.id.gqw_empty_text, GqShared.word(c, "Open the app"));
        int wide = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, Math.max(120, width(o) - 40), c.getResources().getDisplayMetrics());
        Intent rows = new Intent(c, GqVerseService.class)
                .setData(Uri.parse("gqw://verse/" + id + "/" + p.ref() + "/" + Uri.encode(GqShared.translation(c)) + "/" + wide + "/" + (large ? 1 : 0)));
        v.setRemoteAdapter(R.id.gqw_list, rows);
        v.setEmptyView(R.id.gqw_list, R.id.gqw_empty);
        Intent template = new Intent(Intent.ACTION_VIEW).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setPendingIntentTemplate(R.id.gqw_list, PendingIntent.getActivity(c, 1, template,
                PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0)));
        return v;
    }
}
