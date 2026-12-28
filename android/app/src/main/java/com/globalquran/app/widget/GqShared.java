package com.globalquran.app.widget;

import android.content.Context;
import android.content.SharedPreferences;

import com.globalquran.app.car.CarCatalog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;

/**
 * What the app, the car screen and the home screen widgets share (the Android side of the iPhone's GqShared.swift).
 * The reader writes it through `native.js`; the native player writes the place while it plays.
 * What is sounding right now is kept in memory only: a stopped app is not playing.
 */
public final class GqShared {
    private GqShared() { }

    /** A place in the Quran: surah, verse (0 = the Bismillah read before a surah) and when the person set it (ms since 1970). */
    public static final class Place {
        public final int surah, ayah;
        public final long at;
        public Place(int surah, int ayah, long at) { this.surah = surah; this.ayah = ayah; this.at = at; }
        public String ref() { return surah + ":" + Math.max(1, ayah); }
        public static Place parse(String ref, long at) {
            if (ref == null) return null;
            try {
                String[] p = ref.split(":");
                if (p.length != 2) return null;
                int s = Integer.parseInt(p[0]), a = Integer.parseInt(p[1]);
                return s >= 1 && s <= 114 && a >= 0 && a <= 286 ? new Place(s, a, at) : null;
            } catch (NumberFormatException e) { return null; }
        }
    }

    // ---------- the player (memory only) ----------
    /** The native player (widgets and car) is sounding, and the verse it is on. */
    public static volatile boolean nativePlaying;
    public static volatile Place nativeVerse;
    /** The reader in the app is reciting, and the verse it is on (null for a saved-verses list). */
    public static volatile boolean readerPlaying;
    public static volatile Place readerVerse;

    public static boolean playing() { return nativePlaying || readerPlaying; }
    public static Place recited() { return readerPlaying ? readerVerse : nativePlaying ? nativeVerse : null; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("gq.widget", Context.MODE_PRIVATE); }
    private static String text(Context c, String key) { return prefs(c).getString(key, ""); }
    private static void put(Context c, String key, String value) { prefs(c).edit().putString(key, value == null ? "" : value).apply(); }

    // ---------- the place ----------
    /** Where the person left off (reading or listening), on this device. Null until something has been read or played. */
    public static Place place(Context c) {
        Place p = Place.parse(text(c, "pos"), prefs(c).getLong("posAt", 0));
        if (p != null) return p;
        return Place.parse(c.getSharedPreferences("gq.car", Context.MODE_PRIVATE).getString("pos", null), 0);   // saved by version 1.1
    }
    public static void setPlace(Context c, Place p) { prefs(c).edit().putString("pos", p.ref()).putLong("posAt", p.at).apply(); }

    public static String reciter(Context c) {
        String r = text(c, "reciter");
        return !r.isEmpty() ? r : c.getSharedPreferences("gq.car", Context.MODE_PRIVATE).getString("reciter", "");
    }
    public static void setReciter(Context c, String id) { put(c, "reciter", id); }
    public static String reciterName(Context c) { return text(c, "reciterName"); }
    public static void setReciterName(Context c, String name) { put(c, "reciterName", name); }
    public static float speed(Context c) { float v = prefs(c).getFloat("speed", 1f); return v > 0 ? v : 1f; }
    public static void setSpeed(Context c, float v) { prefs(c).edit().putFloat("speed", v).apply(); }
    public static boolean repeat(Context c) { return prefs(c).getBoolean("repeat", false); }
    /** Speed or repeat picked on a widget or in the car, waiting for the reader to take it (else its next sync would put its own back). */
    public static void choose(Context c, String what, Object value) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (value instanceof Boolean) e.putBoolean("chosen." + what, (Boolean) value);
        else if (value instanceof String) e.putString("chosen." + what, (String) value);
        else e.putFloat("chosen." + what, ((Number) value).floatValue());
        e.apply();
    }
    /** The Quran reciter ("" = none) and translation voice ("" = none) picked in the car, for the reader to take. */
    public static void chooseVoices(Context c, String reciter, String rtr) {
        prefs(c).edit().putString("chosen.reciter", reciter).putString("chosen.rtr", rtr).apply();
    }
    public static JSONObject takeChosen(Context c) {
        SharedPreferences p = prefs(c); JSONObject out = new JSONObject(); SharedPreferences.Editor e = p.edit();
        try {
            if (p.contains("chosen.speed")) out.put("speed", p.getFloat("chosen.speed", 1f));
            if (p.contains("chosen.repeat")) out.put("repeat", p.getBoolean("chosen.repeat", false));
            if (p.contains("chosen.rtr")) out.put("voices", new JSONObject().put("reciter", p.getString("chosen.reciter", "")).put("rtr", p.getString("chosen.rtr", "")));
        } catch (org.json.JSONException ignored) { }
        e.remove("chosen.speed").remove("chosen.repeat").remove("chosen.reciter").remove("chosen.rtr").apply();
        return out;
    }
    public static void setRepeat(Context c, boolean on) { prefs(c).edit().putBoolean("repeat", on).apply(); }
    /** No Quran reciter: translation only (the reader's reciter is ""; `reciter` keeps the last one chosen). */
    public static boolean quranOff(Context c) { return prefs(c).getBoolean("quranOff", false); }
    public static void setQuranOff(Context c, boolean off) { prefs(c).edit().putBoolean("quranOff", off).apply(); }
    /** The translation voice as the reader keeps it (gq2.rtr): "auto", "" (none) or a voice id; null until the reader has said. */
    @androidx.annotation.Nullable public static String trVoice(Context c) { return prefs(c).getString("rtr", null); }
    public static void setTrVoice(Context c, String v) { prefs(c).edit().putString("rtr", v).apply(); }
    /** The reader has said which translation it shows (else `translation` is only the default). */
    public static boolean translationSet(Context c) { return prefs(c).contains("tr"); }

    /** When a widget's Play found no connection (0 = it did not). */
    public static long offlineAt(Context c) { return prefs(c).getLong("offlineAt", 0); }
    public static void setOfflineAt(Context c, long at) { prefs(c).edit().putLong("offlineAt", at).apply(); }

    // ---------- language ----------
    /** Words in the reader's language, keyed by the English text (as in the reader). Missing words show in English. */
    public static String word(Context c, String english) {
        try {
            String w = new JSONObject(prefs(c).getString("words", "{}")).optString(english, "");
            return w.isEmpty() ? english : w;
        } catch (Exception e) { return english; }
    }
    public static void setLanguage(Context c, String wordsJson, boolean rtl, boolean arabicNames, int zero) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (wordsJson != null) e.putString("words", wordsJson);
        e.putBoolean("rtl", rtl).putBoolean("arabicNames", arabicNames).putInt("zero", zero).apply();
    }
    public static boolean rtl(Context c) { return prefs(c).getBoolean("rtl", false); }
    public static boolean arabicNames(Context c) { return prefs(c).getBoolean("arabicNames", false); }
    /** The number in the reader's digits (the calligraphic surah names are never converted). */
    public static String number(Context c, String s) {
        int zero = prefs(c).getInt("zero", 0);
        if (zero <= 48) return s;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if (ch >= '0' && ch <= '9') b.appendCodePoint(zero + ch - '0'); else b.append(ch); }
        return b.toString();
    }

    public static String surahName(Context c, int n) {
        CarCatalog.Surah s = CarCatalog.surah(c, n);
        if (!arabicNames(c) || s.ar.isEmpty()) return s.en;
        return s.ar.replaceAll("[\\u064B-\\u065F\\u0670\\u06D6-\\u06ED]", "").replace("سورة ", "").replace("ٱ", "ا");
    }
    public static String ref(Context c, Place p) { return p.ayah == 0 ? word(c, "Bismillah") : number(c, p.surah + ":" + p.ayah); }
    public static String verseOf(Context c, Place p) {
        if (p.ayah == 0) return word(c, "Bismillah");
        return word(c, "Ayah {n} of {total}").replace("{n}", number(c, String.valueOf(p.ayah))).replace("{total}", number(c, String.valueOf(CarCatalog.surah(c, p.surah).c)));
    }

    public static String percent(Context c, GqProgressStore.Ring r) { return number(c, r.percent() + "%"); }
    /** "42% · 165 left", or "Finished · 7 verses". The reader sends each surah length with its plural ("7 verses"). */
    public static String status(Context c, GqProgressStore.Ring r) {
        if (r.full()) return word(c, "Finished") + " · " + number(c, word(c, r.total + " verses"));
        return word(c, "{p} · {n} left").replace("{p}", percent(c, r)).replace("{n}", number(c, String.valueOf(r.total - r.done)));
    }

    /** The translation shown under a verse; "" = Arabic only (Arabic readers). Before the app has said anything: Sahih International. */
    public static String translation(Context c) { return prefs(c).getString("tr", "en.sahih"); }
    public static boolean translationRtl(Context c) { return prefs(c).getBoolean("trRtl", false); }
    public static void setTranslation(Context c, String id, boolean rtl) { prefs(c).edit().putString("tr", id).putBoolean("trRtl", rtl).apply(); }

    // ---------- saved verses ----------
    /** The reader's saved verses (so the verse widget can show its star). */
    public static void setSaved(Context c, JSONArray list) { if (list != null) put(c, "saved", list.toString()); }
    /** Saved or unsaved from a widget and not yet taken over by the reader: verse -> saved. */
    public static synchronized JSONObject pendingSaves(Context c) {
        try { return new JSONObject(prefs(c).getString("pendingSaves", "{}")); } catch (Exception e) { return new JSONObject(); }
    }
    public static boolean isSaved(Context c, String ref) {
        JSONObject p = pendingSaves(c);
        if (p.has(ref)) return p.optBoolean(ref);
        try {
            JSONArray a = new JSONArray(prefs(c).getString("saved", "[]"));
            for (int i = 0; i < a.length(); i++) if (ref.equals(a.optString(i))) return true;
        } catch (Exception ignored) { }
        return false;
    }
    public static synchronized void toggleSaved(Context c, String ref) {
        JSONObject p = pendingSaves(c);
        try { p.put(ref, !isSaved(c, ref)); } catch (Exception ignored) { }
        put(c, "pendingSaves", p.toString());
    }
    /** The reader took these saves over: forget those it saw (one changed again since stays pending). */
    public static synchronized void saveTaken(Context c, JSONObject done) {
        if (done == null) return;
        JSONObject p = pendingSaves(c);
        for (Iterator<String> it = done.keys(); it.hasNext(); ) {
            String k = it.next();
            if (p.has(k) && p.optBoolean(k) == done.optBoolean(k)) p.remove(k);
        }
        put(c, "pendingSaves", p.toString());
    }

    // ---------- the verse widget's arrows ----------
    /** A verse the person moved to with the widget's arrows (without sound). It gives way as soon as the place changes. */
    public static Place browse(Context c) { return Place.parse(text(c, "browse"), prefs(c).getLong("browseAt", 0)); }
    public static void setBrowse(Context c, Place p) { prefs(c).edit().putString("browse", p.ref()).putLong("browseAt", p.at).apply(); }

    /** A local sign-in service named for testing (only on this machine or its emulator host); "" = the real one. */
    public static String auth(Context c) { return text(c, "auth"); }
    public static void setAuth(Context c, String url) { put(c, "auth", url); }
}
