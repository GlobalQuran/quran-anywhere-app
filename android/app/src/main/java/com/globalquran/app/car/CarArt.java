package com.globalquran.app.car;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;

/** The pictures the car shows, drawn here so they match the app: the surah's Arabic name on rings of light (the Listen view's Ripples). */
final class CarArt {
    private static final int GOLD = 0xFFDFC366, PALE = 0xFFF6E4A6;
    private static final Map<Integer, byte[]> cache = new HashMap<>();
    private static Typeface face;

    private static Typeface face(Context ctx) {
        if (face == null) {
            try { face = Typeface.createFromAsset(ctx.getAssets(), "public/fonts/AmiriQuran-Regular.ttf"); } catch (Exception e) { face = Typeface.DEFAULT_BOLD; }
        }
        return face;
    }

    /** PNG bytes of a square picture for the given surah (cached). */
    static synchronized byte[] png(Context ctx, int surah) {
        byte[] c = cache.get(surah);
        if (c != null) return c;
        int s = 320;
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(s / 2f, s * 0.42f, s * 0.75f, new int[]{0xFF2F4A50, 0xFF152429}, new float[]{0f, 0.72f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, s, s, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f);
        float[][] rings = {{0.47f, 0.10f}, {0.38f, 0.17f}, {0.29f, 0.26f}, {0.21f, 0.38f}};
        for (float[] r : rings) {
            p.setColor(GOLD); p.setAlpha((int) (r[1] * 255));
            cv.drawCircle(s / 2f, s * 0.49f, s * r[0], p);
        }
        CarCatalog.Surah su = CarCatalog.surah(ctx, surah);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setStyle(Paint.Style.FILL); t.setColor(PALE); t.setTextAlign(Paint.Align.CENTER); t.setTypeface(face(ctx));
        String text = su.ar.isEmpty() ? su.en : su.ar;
        t.setTextSize(s * 0.2f);
        float w = t.measureText(text), max = s * 0.78f;
        if (w > max) t.setTextSize(t.getTextSize() * max / w);
        cv.drawText(text, s / 2f, s * 0.49f + t.getTextSize() * 0.3f, t);
        Paint n = new Paint(Paint.ANTI_ALIAS_FLAG);
        n.setColor(0xFFCFB35A); n.setTextAlign(Paint.Align.CENTER); n.setTextSize(s * 0.055f); n.setTypeface(Typeface.DEFAULT_BOLD); n.setLetterSpacing(0.12f);
        cv.drawText(su.en.toUpperCase(), s / 2f, s * 0.92f, n);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 90, bo);
        byte[] out = bo.toByteArray();
        cache.put(surah, out);
        return out;
    }
}
