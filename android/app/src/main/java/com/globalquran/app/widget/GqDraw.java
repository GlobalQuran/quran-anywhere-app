package com.globalquran.app.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.util.LruCache;

import com.globalquran.app.R;
import com.globalquran.app.car.CarCatalog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Widgets cannot use the app's fonts, so the calligraphic surah names and the Quran text are drawn here as white pictures;
 * the layouts tint them with the widget colours.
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

    /** The name inside the person's progress through the surah (drawing W1): an arc clockwise from the top, a gold disc with a dark name when it is
     *  finished, and ×2 from the second time round. In its own colours, not tinted. `room` is empty space around it, as a part of the picture; the ×2
     *  sits at the top where the play button is close by. */
    static Bitmap ring(Context c, int surah, GqProgressStore.Ring r, float room, boolean badgeOnTop) {
        int s = 330;
        float side = s * (1 - 2 * room), line = side * 0.055f, m = s / 2f, rad = side / 2 - line / 2;
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        int gold = c.getColor(R.color.gqw_gold);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(line); p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(r.full() ? gold : 0x2EFFFFFF);
        cv.drawCircle(m, m, rad, p);
        p.setColor(gold);
        if (r.full()) { p.setStyle(Paint.Style.FILL); cv.drawCircle(m, m, side / 2 - line * 1.55f, p); }
        else if (r.done > 0) cv.drawArc(m - rad, m - rad, m + rad, m + rad, -90, 360 * r.part(), false, p);
        Bitmap name = name(c, surah);
        float w = side * 0.42f, h = name.getHeight() * w / name.getWidth(), most = side * 0.3f;   // the drawing's size; a name that is written tall is held by its height
        if (h > most) { w *= most / h; h = most; }
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        t.setColorFilter(new PorterDuffColorFilter(c.getColor(r.full() ? R.color.gqw_on_gold : R.color.gqw_name), PorterDuff.Mode.SRC_IN));
        cv.drawBitmap(name, null, new RectF(m - w / 2, m - h / 2, m + w / 2, m + h / 2), t);
        if (r.round > 1) {
            String x = "×" + GqShared.number(c, String.valueOf(r.round));
            Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
            q.setTypeface(Typeface.DEFAULT_BOLD); q.setTextAlign(Paint.Align.CENTER); q.setTextSize(side * 0.105f);
            float high = side * 0.17f, wide = Math.max(high * 1.1f, q.measureText(x) + side * 0.08f), edge = (s - side) / 2, right = GqShared.rtl(c) ? edge + wide : s - edge, bottom = badgeOnTop ? edge + high : s - edge;
            q.setColor(0xFFE5ECEA);
            cv.drawRoundRect(right - wide, bottom - high, right, bottom, high / 2, high / 2, q);
            q.setColor(0xFF1F2A2B);
            cv.drawText(x, right - wide / 2, bottom - high / 2 - (q.ascent() + q.descent()) / 2, q);
        }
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
