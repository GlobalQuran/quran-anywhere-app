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

/** The voices from the API (cached, so the car still has them on a bad connection): the Arabic reciters and the translation voices. Call from a background thread. */
final class CarReciters {
    static final String API = "https://api.globalquran.com";
    static final String AUDIO = "https://audio.globalquran.com";
    /** The Android app's identification key (same as native/native.js KEYS.android), so car usage counts with the Android app. */
    static final String KEY = "gq_android_32e7af9243429bceface60400170fbca";
    static final String DEFAULT = "ar.alafasy";

    static final class Reciter {
        final String id, name, kbs, lang;
        /** The API's usual voice for its language (en.walk for English). */
        final boolean usual;
        Reciter(String id, String name, String kbs) { this(id, name, kbs, "ar", false); }
        Reciter(String id, String name, String kbs, String lang, boolean usual) { this.id = id; this.name = name; this.kbs = kbs; this.lang = lang; this.usual = usual; }
        /** "English", "Urdu"… (the car screen is in English). */
        String language() { return languageName(lang); }
    }

    static String languageName(String code) { String n = new java.util.Locale(code).getDisplayLanguage(java.util.Locale.ENGLISH); return n.isEmpty() ? code.toUpperCase(java.util.Locale.ROOT) : n; }

    private static List<Reciter> cached, voices;
    /** mp3 files that follow the verses, best first (whole-surah recordings, "mp3-128-surah", cannot follow them). */
    private static final String[] RANK = {"mp3-128", "mp3-192", "mp3-120", "mp3-64", "mp3-48", "mp3-40", "mp3-32", "mp3-16"};

    /** Translation voices, by language then name. */
    static synchronized List<Reciter> translationVoices(Context ctx) { list(ctx); return voices; }
    @androidx.annotation.Nullable static Reciter voice(Context ctx, String id) { for (Reciter r : translationVoices(ctx)) if (r.id.equals(id)) return r; return null; }
    /** A language's usual translation voice: the API's default, else its first. */
    @androidx.annotation.Nullable static Reciter usualVoice(Context ctx, String lang) {
        Reciter first = null;
        for (Reciter r : translationVoices(ctx)) { if (!r.lang.equals(lang)) continue; if (r.usual) return r; if (first == null) first = r; }
        return first;
    }

    /** The Arabic reciters. */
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
        List<Reciter> out = new ArrayList<>(), tr = new ArrayList<>();
        try {
            if (text != null) {
                JSONObject l = new JSONObject(text).getJSONObject("list");
                for (Iterator<String> it = l.keys(); it.hasNext(); ) {
                    String id = it.next();
                    JSONObject e = l.getJSONObject(id);
                    String lang = e.optString("language_code");
                    if (lang.isEmpty()) continue;
                    JSONObject media = e.optJSONObject("media");
                    if (media == null) continue;
                    String kbs = null;
                    for (String k : RANK) {
                        JSONObject m = media.optJSONObject(k);
                        if (m == null) continue;
                        String st = m.optString("status");
                        if (st.equals("inactive") || st.equals("disabled") || st.equals("draft") || st.equals("blocked") || st.equals("incomplete")) continue;
                        kbs = k.substring(4); break;
                    }
                    if (kbs == null) continue;
                    String name = e.optString("english_name", e.optString("name", id));
                    Reciter r = new Reciter(id, name, kbs, lang, e.optBoolean("default"));
                    if (lang.equals("ar")) out.add(r); else tr.add(r);
                }
            }
        } catch (Exception ignored) { }
        if (out.isEmpty()) { out.add(new Reciter(DEFAULT, "Mishary Alafasy", "128")); }
        else Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
        if (tr.isEmpty()) tr.add(new Reciter("en.walk", "Ibrahim Walk", "192", "en", true));
        Collections.sort(tr, (a, b) -> { int l = a.language().compareTo(b.language()); return l != 0 ? l : a.name.compareToIgnoreCase(b.name); });
        voices = tr;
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
