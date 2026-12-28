package com.globalquran.app.car;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;

import com.globalquran.app.widget.GqProgressStore;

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
        t.setTextSize(s * 0.3f);
        float w = t.measureText(text), max = s * 0.8f;
        if (w > max) t.setTextSize(t.getTextSize() * max / w);
        cv.drawText(text, s / 2f, s * 0.49f + t.getTextSize() * 0.3f, t);   // large, no small text: it would not be readable at card size
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 90, bo);
        byte[] out = bo.toByteArray();
        cache.put(surah, out);
        return out;
    }

    private static final Map<Integer, Object[]> lists = new HashMap<>();   // surah -> {verses done, picture}
    /** The small picture of a surah in a list: its circle fills with the person's progress (a gold disc with a dark name when the surah is finished).
     *  Not started is the same picture as always, and Now Playing never shows progress. */
    static synchronized byte[] list(Context ctx, int surah, GqProgressStore.Ring ring) {
        if (!ring.shown()) return png(ctx, surah);
        Object[] have = lists.get(surah);
        if (have != null && (Integer) have[0] == ring.done) return (byte[]) have[1];
        int s = 320;
        float cx = s / 2f, cy = s / 2f, r = s * 0.38f;
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(s / 2f, s * 0.42f, s * 0.75f, new int[]{0xFF2F4A50, 0xFF152429}, new float[]{0f, 0.72f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, s, s, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(s * 0.05f); p.setStrokeCap(Paint.Cap.ROUND); p.setColor(GOLD);
        if (!ring.full()) p.setAlpha(71);
        cv.drawCircle(cx, cy, r, p);
        p.setAlpha(255);
        if (ring.full()) { p.setStyle(Paint.Style.FILL); cv.drawCircle(cx, cy, s * 0.33f, p); }
        else if (ring.done > 0) cv.drawArc(cx - r, cy - r, cx + r, cy + r, -90, 360 * ring.part(), false, p);   // clockwise from the top
        CarCatalog.Surah su = CarCatalog.surah(ctx, surah);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setStyle(Paint.Style.FILL); t.setColor(ring.full() ? 0xFF15242B : PALE); t.setTextAlign(Paint.Align.CENTER); t.setTypeface(face(ctx));
        String text = su.ar.isEmpty() ? su.en : su.ar;
        t.setTextSize(s * 0.3f);
        float w = t.measureText(text), max = s * 0.56f;   // inside the ring
        if (w > max) t.setTextSize(t.getTextSize() * max / w);
        cv.drawText(text, cx, cy + t.getTextSize() * 0.3f, t);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 90, bo);
        byte[] out = bo.toByteArray();
        lists.put(surah, new Object[]{ring.done, out});
        return out;
    }

    /** The picture of one verse (design H2): the surah's name inside a ring of sixteen soft lobes drawn from the verse's own recitation
     *  (CarVoiceprint: loud passages make tall lobes, pauses quiet ones), on the rings of light. A still picture: Android Auto allows no animation. */
    static byte[] voiceprint(Context ctx, int surah, float[] env) {
        int s = 320;
        Bitmap bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(s / 2f, s * 0.42f, s * 0.75f, new int[]{0xFF2F4A50, 0xFF152429}, new float[]{0f, 0.72f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, s, s, p);
        float cx = s / 2f, cy = s * 0.49f, R = s * 0.5f;
        p.setShader(new RadialGradient(cx, cy, R * 1.1f, new int[]{0x33DFC366, 0x0BDFC366, 0x00DFC366}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, s, s, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(GOLD);
        p.setAlpha(36); cv.drawCircle(cx, cy, R * 0.9f, p);
        p.setAlpha(22); cv.drawCircle(cx, cy, R * 0.98f, p);
        p.setStrokeJoin(Paint.Join.ROUND);
        for (int pass = 0; pass < 2; pass++) {
            Path path = new Path();
            int n = 160;
            for (int i = 0; i <= n; i++) {
                double t = (double) (i % n) / n, a = t * Math.PI * 2 - Math.PI / 2;
                double x = t * (env.length - 1); int k = (int) x; double f = x - k;
                double e = env[k] * (1 - f) + env[Math.min(env.length - 1, k + 1)] * f;
                double lobe = 0.55 + 0.45 * Math.sin(t * Math.PI * 32 + pass * 0.6);
                double r = R * (0.6 + pass * 0.06) + R * (0.24 - pass * 0.08) * e * lobe;
                float px = (float) (cx + Math.cos(a) * r), py = (float) (cy + Math.sin(a) * r);
                if (i == 0) path.moveTo(px, py); else path.lineTo(px, py);
            }
            path.close();
            p.setColor(pass == 0 ? PALE : GOLD); p.setAlpha(pass == 0 ? 220 : 120); p.setStrokeWidth(pass == 0 ? 2.4f : 1.2f);
            cv.drawPath(path, p);
        }
        CarCatalog.Surah su = CarCatalog.surah(ctx, surah);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setStyle(Paint.Style.FILL); t.setColor(PALE); t.setTextAlign(Paint.Align.CENTER); t.setTypeface(face(ctx));
        String text = su.ar.isEmpty() ? su.en : su.ar;
        t.setTextSize(s * 0.24f);
        float w = t.measureText(text), max = s * 0.62f;
        if (w > max) t.setTextSize(t.getTextSize() * max / w);
        cv.drawText(text, cx, cy + t.getTextSize() * 0.3f, t);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.PNG, 90, bo);
        return bo.toByteArray();
    }
}
