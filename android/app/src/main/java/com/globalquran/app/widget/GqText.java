package com.globalquran.app.widget;

import android.content.Context;

import com.globalquran.app.car.CarApi;
import com.globalquran.app.car.CarCatalog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * One verse's words for the verse widget: Arabic and, when the reader shows one, the chosen translation. A whole surah is asked for at once
 * and kept, so the arrows work without waiting and without a connection afterwards. Call from a background thread.
 */
final class GqText {
    private GqText() { }

    static final class Verse {
        final String arabic, translation;
        Verse(String a, String t) { arabic = a; translation = t; }
    }

    static Verse verse(Context c, GqShared.Place p) {
        int a = Math.max(1, p.ayah);
        String edition = GqShared.translation(c);
        String[] arabic = lines(c, "quran-uthmani", p.surah);
        if (arabic == null || a > arabic.length) return null;
        String[] tr = edition.isEmpty() ? null : lines(c, edition, p.surah);
        return new Verse(arabic[a - 1], tr == null || a > tr.length ? "" : tr[a - 1]);
    }

    private static synchronized String[] lines(Context c, String edition, int surah) {
        String safe = edition.replaceAll("[^A-Za-z0-9._-]", "");
        if (safe.isEmpty()) return null;
        int count = CarCatalog.surah(c, surah).c;
        File dir = new File(c.getFilesDir(), "gq-widget-text");
        File file = new File(dir, safe + "-" + surah + ".json");
        if (file.exists()) {
            try (InputStream in = new FileInputStream(file)) {
                JSONArray a = new JSONArray(read(in));
                if (a.length() == count) { String[] out = new String[count]; for (int i = 0; i < count; i++) out[i] = a.getString(i); return out; }
            } catch (Exception ignored) { }
        }
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(CarApi.BASE + "/v1/surah/" + surah + "/" + safe).openConnection();
            CarApi.sign(h);
            h.setConnectTimeout(8000); h.setReadTimeout(12000);
            if (h.getResponseCode() != 200) return null;
            String[] out = new String[count];
            try (InputStream in = h.getInputStream()) {
                JSONObject verses = new JSONObject(read(in)).getJSONObject("quran").getJSONObject(safe);
                for (Iterator<String> it = verses.keys(); it.hasNext(); ) {
                    JSONObject v = verses.getJSONObject(it.next());
                    int n = v.getInt("ayah");
                    if (n >= 1 && n <= count) out[n - 1] = v.getString("verse").trim();
                }
            }
            JSONArray keep = new JSONArray();
            for (String s : out) { if (s == null || s.isEmpty()) return null; keep.put(s); }
            if (dir.isDirectory() || dir.mkdirs()) try (FileOutputStream o = new FileOutputStream(file)) { o.write(keep.toString().getBytes(StandardCharsets.UTF_8)); }
            return out;
        } catch (Exception e) {
            return null;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    private static String read(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toString("UTF-8");
    }
}
