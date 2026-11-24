package com.globalquran.app.car;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** The Arabic reciters from the API (cached, so the car still has them on a bad connection). Call from a background thread. */
final class CarReciters {
    static final String API = "https://api.globalquran.com";
    static final String AUDIO = "https://audio.globalquran.com";
    /** The Android app's identification key (same as native/native.js KEYS.android), so car usage counts with the Android app. */
    static final String KEY = "gq_android_32e7af9243429bceface60400170fbca";
    static final String DEFAULT = "ar.alafasy";

    static final class Reciter {
        final String id, name, kbs;
        Reciter(String id, String name, String kbs) { this.id = id; this.name = name; this.kbs = kbs; }
    }

    private static List<Reciter> cached;
    private static final String[] RANK = {"mp3-128", "mp3-192", "mp3-64", "mp3-48", "mp3-40", "mp3-32"};

    static synchronized List<Reciter> list(Context ctx) {
        if (cached != null) return cached;
        File f = new File(ctx.getCacheDir(), "car-list-recitor.json");
        String text = null;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(API + "/v2/list/recitor?app=v5").openConnection();
            c.setRequestProperty("X-API-Key", KEY);
            c.setConnectTimeout(8000); c.setReadTimeout(12000);
            if (c.getResponseCode() == 200) {
                try (InputStream in = c.getInputStream(); ByteArrayOutputStream bo = new ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192]; int n;
                    while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                    text = bo.toString("UTF-8");
                }
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(text.getBytes(StandardCharsets.UTF_8)); }
            }
        } catch (Exception ignored) { }
        if (text == null) {
            try (InputStream in = new java.io.FileInputStream(f)) { text = new String(in.readAllBytes(), StandardCharsets.UTF_8); } catch (Exception ignored) { }
        }
        List<Reciter> out = new ArrayList<>();
        try {
            if (text != null) {
                JSONObject l = new JSONObject(text).getJSONObject("list");
                for (Iterator<String> it = l.keys(); it.hasNext(); ) {
                    String id = it.next();
                    JSONObject e = l.getJSONObject(id);
                    if (!"ar".equals(e.optString("language_code"))) continue;
                    JSONObject media = e.optJSONObject("media");
                    if (media == null) continue;
                    String kbs = null;
                    for (String k : RANK) {
                        JSONObject m = media.optJSONObject(k);
                        if (m == null) continue;
                        String st = m.optString("status");
                        if (st.equals("inactive") || st.equals("disabled")) continue;
                        kbs = k.substring(4); break;
                    }
                    if (kbs == null) continue;
                    String name = e.optString("english_name", e.optString("name", id));
                    out.add(new Reciter(id, name, kbs));
                }
            }
        } catch (Exception ignored) { }
        if (out.isEmpty()) { out.add(new Reciter(DEFAULT, "Mishary Alafasy", "128")); }
        else Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
        cached = out;
        return out;
    }

    static Reciter find(Context ctx, String id) {
        List<Reciter> all = list(ctx);
        Reciter d = null;
        for (Reciter r : all) { if (r.id.equals(id)) return r; if (r.id.equals(DEFAULT)) d = r; }
        return d != null ? d : all.get(0);
    }
}
