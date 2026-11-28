package com.globalquran.app.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.util.LruCache;

import com.globalquran.app.car.CarCatalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Widgets cannot use the app's fonts, so the calligraphic surah names and the Quran text are drawn here as white pictures;
 * the layouts tint them, which lets the phone's light or dark apply by itself.
 */
final class GqDraw {
    private GqDraw() { }

    private static Typeface names, quran;
    private static final LruCache<Integer, Bitmap> cache = new LruCache<>(6);

    private static synchronized Typeface names(Context c) {
        if (names == null) names = Typeface.createFromAsset(c.getAssets(), "gq/sura_names.ttf");
        return names;
    }
    private static synchronized Typeface quran(Context c) {
        if (quran == null) quran = Typeface.createFromAsset(c.getAssets(), "public/fonts/AmiriQuran-Regular.ttf");
        return quran;
    }

    /** The calligraphic surah name (the SurahNames font's ligature "002"; its digits are never the reader's digits). */
    static synchronized Bitmap name(Context c, int surah) {
        Bitmap have = cache.get(surah);
        if (have != null) return have;
        String text = String.format(Locale.US, "%03d", surah);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        try { p.setTypeface(names(c)); } catch (RuntimeException e) { p.setTypeface(quran(c)); text = CarCatalog.surah(c, surah).ar; }
        p.setTextSize(200);
        Rect r = new Rect();
        p.getTextBounds(text, 0, text.length(), r);
        float scale = Math.min(1f, Math.min(420f / Math.max(1, r.width()), 200f / Math.max(1, r.height())));
        p.setTextSize(200 * scale);
        p.getTextBounds(text, 0, text.length(), r);
        int pad = 4;
        Bitmap b = Bitmap.createBitmap(Math.max(1, r.width() + pad * 2), Math.max(1, r.height() + pad * 2), Bitmap.Config.ARGB_8888);
        new Canvas(b).drawText(text, pad - r.left, pad - r.top, p);
        cache.put(surah, b);
        return b;
    }

    /** A verse as one picture per line, so the widget's list can scroll through a long one. */
    static List<Bitmap> lines(Context c, String arabic, int width, float size) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTypeface(quran(c));
        p.setTextSize(size);
        StaticLayout all = layout(arabic, p, width);
        List<Bitmap> out = new ArrayList<>();
        for (int i = 0; i < all.getLineCount(); i++) {
            String line = arabic.substring(all.getLineStart(i), all.getLineEnd(i)).trim();
            if (line.isEmpty()) continue;
            StaticLayout one = layout(line, p, width + (int) size);   // a little room, so the line cannot wrap again
            Bitmap b = Bitmap.createBitmap(width, Math.max(1, one.getHeight()), Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            cv.translate((width - one.getWidth()) / 2f, 0);
            one.draw(cv);
            out.add(b);
        }
        return out;
    }

    private static StaticLayout layout(String text, TextPaint p, int width) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), p, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setTextDirection(TextDirectionHeuristics.RTL).setIncludePad(true).build();
    }
}
