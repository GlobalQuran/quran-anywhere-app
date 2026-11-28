package com.globalquran.app.car;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** The 114 surahs (names, verse counts, global first verse), read once from the app's bundled reader files, and the juz table. */
public final class CarCatalog {
    public static final class Surah {
        public final int n, c, g;
        public final String ar, en, me, place;
        Surah(int n, String ar, String en, String me, int c, int g, String type) {
            this.n = n; this.ar = ar; this.en = en; this.me = me; this.c = c; this.g = g;
            this.place = "D".equals(type) ? "Medinan" : "Meccan";
        }
    }

    /** Where each juz starts (surah, verse), the standard Hafs division the reader uses. */
    static final int[][] JUZ = {{1,1},{2,142},{2,253},{3,93},{4,24},{4,148},{5,82},{6,111},{7,88},{8,41},{9,93},{11,6},{12,53},{15,1},{17,1},
            {18,75},{21,1},{23,1},{25,21},{27,56},{29,46},{33,31},{36,28},{39,32},{41,47},{46,1},{51,31},{58,1},{67,1},{78,1}};

    private static List<Surah> surahs;

    public static synchronized List<Surah> surahs(Context ctx) {
        if (surahs != null) return surahs;
        List<Surah> out = new ArrayList<>();
        try (InputStream in = ctx.getAssets().open("public/data/surahs.json")) {
            byte[] b = in.readAllBytes();
            JSONArray a = new JSONObject(new String(b, "UTF-8")).getJSONArray("surahs");
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Surah(o.getInt("n"), o.optString("ar"), o.optString("en"), o.optString("me"), o.getInt("c"), o.getInt("g"), o.optString("t")));
            }
        } catch (Exception ignored) { }
        if (out.size() != 114) {
            out.clear();
            for (int i = 1; i <= 114; i++) out.add(new Surah(i, "", "Surah " + i, "", 286, 1, "M"));
        }
        surahs = out;
        return out;
    }

    public static Surah surah(Context ctx, int n) { return surahs(ctx).get(Math.max(0, Math.min(113, n - 1))); }
}
