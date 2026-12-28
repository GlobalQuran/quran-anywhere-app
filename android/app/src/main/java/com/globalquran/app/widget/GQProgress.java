package com.globalquran.app.widget;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * Progress through each surah: which verses were read or heard. One record that every device and the account share.
 *
 *   z, s[surah] = (e, k, b)
 *   b  the verses done this time round, one bit per verse (verse 1 is the lowest bit of the first byte), base64, no trailing zero bytes
 *   k  which time round this is: starting a finished surah again is the next round, with no verses done yet
 *   e  when the surah was last reset (ms, 0 = never); z the same for "reset all"
 *
 * Two records are joined without losing a verse: a later reset wins, then a later round, and in the same round the verses are added together.
 * Nothing here draws, stores or sends anything. The same file is in every Android app, and the same rules are in the web and Apple apps.
 * All methods are synchronized: playback and the screen may use it from different threads.
 */
public final class GQProgress {
    public static final int[] VERSES = {7,286,200,176,120,165,206,75,129,109,123,111,43,52,99,128,111,110,98,135,112,78,118,64,77,227,93,88,69,60,34,30,73,54,45,83,182,88,75,85,54,53,89,59,37,35,38,29,18,45,60,49,62,55,78,96,29,22,24,13,14,11,11,18,12,12,30,52,52,44,28,28,20,56,40,31,50,40,46,42,29,19,36,25,22,17,19,26,30,20,15,21,11,8,8,19,5,8,8,11,11,8,3,9,5,4,7,3,6,3,5,4,5,6};
    public enum Mark { NONE, NEW, FINISHED, AGAIN }
    public interface Clock { long now(); }

    /** One surah: when it was reset, which round, and the verses. */
    static final class Surah {
        final long e; final int k; final byte[] b;
        Surah(long e, int k, byte[] b) { this.e = e; this.k = k; this.b = trim(b); }
        boolean same(Surah o) { return o != null && e == o.e && k == o.k && Arrays.equals(b, o.b); }
    }
    /** What the server keeps and answers. */
    public static final class Record {
        long z; final TreeMap<Integer, Surah> s = new TreeMap<>();
        boolean same(Record o) { if (z != o.z || !s.keySet().equals(o.s.keySet())) return false; for (Integer n : s.keySet()) if (!s.get(n).same(o.s.get(n))) return false; return true; }
        Record copy() { Record r = new Record(); r.z = z; r.s.putAll(s); return r; }
        public static Record read(JSONObject j) {
            Record r = new Record(); if (j == null) return r;
            r.z = j.optLong("z"); JSONObject s = j.optJSONObject("s");
            if (s != null) for (Iterator<String> i = s.keys(); i.hasNext(); ) {
                String key = i.next(); JSONObject v = s.optJSONObject(key); int n;
                try { n = Integer.parseInt(key); } catch (NumberFormatException x) { continue; }
                if (v != null && n >= 1 && n <= 114) r.s.put(n, new Surah(v.optLong("e"), Math.max(1, v.optInt("k", 1)), decode(v.optString("b"))));
            }
            return r;
        }
        public JSONObject write() {
            JSONObject o = new JSONObject(), l = new JSONObject();
            try { for (Map.Entry<Integer, Surah> x : s.entrySet()) l.put(String.valueOf(x.getKey()), new JSONObject().put("e", x.getValue().e).put("k", x.getValue().k).put("b", encode(x.getValue().b))); o.put("z", z).put("s", l); } catch (JSONException ignored) { }
            return o;
        }
    }
    /** What one request sends. */
    public static final class Sent { Record record; Map<String, byte[]> how; int rev;
        /** The body of PUT /api/gq/progress. */
        public JSONObject body(String app) { JSONObject o = record.write(); try { o.put("m", writeHow(how)).put("app", app); } catch (JSONException ignored) { } return o; }
    }
    public static final class Snapshot { TreeMap<Integer, Surah> s; TreeMap<Integer, Surah> fresh; Map<String, byte[]> freshHow; }
    public static final class Total { public int finished, verses; public double part; }

    private final Clock clock;
    private Record rec = new Record();
    private Map<String, byte[]> how = new HashMap<>();                 // "2l" -> verses of surah 2 that were listened to, not sent yet
    private String own = "";
    private boolean dirty;
    private TreeMap<Integer, Surah> fresh;                             // done since signing out, null while signed in
    private Map<String, byte[]> freshHow = new HashMap<>();
    private final Map<Integer, Integer> last = new HashMap<>();        // the verse that finished a surah: its translation, or a repeat of it, right after is not the start of a new round
    private final Map<Integer, byte[]> again = new HashMap<>();        // verses done of a surah that is already finished: verses 1 and 2 again mean a new round
    private int rev;

    public GQProgress(String saved) { this(saved, System::currentTimeMillis); }
    public GQProgress(String saved, Clock clock) {
        this.clock = clock;
        if (saved == null || saved.isEmpty()) return;
        try {
            JSONObject j = new JSONObject(saved);
            rec = Record.read(j); how = readHow(j.optJSONObject("m")); own = j.optString("own"); dirty = j.optBoolean("dirty");
            JSONObject f = j.optJSONObject("fresh");
            if (f != null) { fresh = Record.read(f).s; freshHow = readHow(f.optJSONObject("m")); }
        } catch (JSONException ignored) { }
    }
    /** What to store on the device. */
    public synchronized String data() {
        JSONObject o = rec.write();
        try {
            o.put("m", writeHow(how)).put("own", own).put("dirty", dirty);
            if (fresh != null) { Record f = new Record(); f.s.putAll(fresh); o.put("fresh", f.write().put("m", writeHow(freshHow))); }
        } catch (JSONException ignored) { }
        return o.toString();
    }

    // ---- sets of verses
    private static final String AB = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    static byte[] decode(String b) {   // own base64: java.util.Base64 needs Android 8 and android.util.Base64 does not run in unit tests
        byte[] out = new byte[b.length() * 3 / 4 + 1]; int n = 0, acc = 0, bits = 0;
        for (int i = 0; i < b.length(); i++) { int v = AB.indexOf(b.charAt(i)); if (v < 0) break; acc = (acc << 6) | v; bits += 6; if (bits >= 8) { bits -= 8; out[n++] = (byte) (acc >> bits); acc &= (1 << bits) - 1; } }
        return trim(Arrays.copyOf(out, n));
    }
    static String encode(byte[] a) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < a.length; i += 3) {
            int x = (a[i] & 255) << 16 | (i + 1 < a.length ? (a[i + 1] & 255) << 8 : 0) | (i + 2 < a.length ? a[i + 2] & 255 : 0);
            s.append(AB.charAt(x >> 18)).append(AB.charAt(x >> 12 & 63)).append(i + 1 < a.length ? AB.charAt(x >> 6 & 63) : '=').append(i + 2 < a.length ? AB.charAt(x & 63) : '=');
        }
        return s.toString();
    }
    private static byte[] trim(byte[] b) { int n = b.length; while (n > 0 && b[n - 1] == 0) n--; return n == b.length ? b : Arrays.copyOf(b, n); }
    private static boolean has(byte[] b, int a) { int i = (a - 1) >> 3; return a >= 1 && i < b.length && (b[i] & 1 << ((a - 1) & 7)) != 0; }
    private static byte[] add(byte[] b, int a) { int i = (a - 1) >> 3; byte[] x = Arrays.copyOf(b, Math.max(b.length, i + 1)); x[i] |= (byte) (1 << ((a - 1) & 7)); return x; }
    private static int count(byte[] b) { int n = 0; for (byte v : b) n += Integer.bitCount(v & 255); return n; }
    private static byte[] union(byte[] a, byte[] b) { byte[] x = Arrays.copyOf(a, Math.max(a.length, b.length)); for (int i = 0; i < b.length; i++) x[i] |= b[i]; return trim(x); }
    private static byte[] all(int n) { byte[] x = new byte[(VERSES[n - 1] + 7) / 8]; for (int i = 0; i < VERSES[n - 1]; i++) x[i >> 3] |= (byte) (1 << (i & 7)); return x; }
    private static final byte[] NO = new byte[0];
    private static Map<String, byte[]> readHow(JSONObject j) {
        Map<String, byte[]> out = new HashMap<>(); if (j == null) return out;
        for (Iterator<String> i = j.keys(); i.hasNext(); ) { String n = i.next(); JSONObject v = j.optJSONObject(n); if (v != null) for (Iterator<String> h = v.keys(); h.hasNext(); ) { String m = h.next(); out.put(n + m, decode(v.optString(m))); } }
        return out;
    }
    private static JSONObject writeHow(Map<String, byte[]> m) throws JSONException {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, byte[]> x : m.entrySet()) { String key = x.getKey(), n = key.substring(0, key.length() - 1); JSONObject v = o.optJSONObject(n); if (v == null) o.put(n, v = new JSONObject()); v.put(key.substring(key.length() - 1), encode(x.getValue())); }
        return o;
    }

    // ---- joining
    public static Record join(Record a, Record b) {
        Record out = new Record(); out.z = Math.max(a.z, b.z);
        for (int n = 1; n <= 114; n++) {
            Surah x = a.s.get(n), y = b.s.get(n), j = x == null ? y : y == null ? x : x.e != y.e ? (x.e > y.e ? x : y) : x.k != y.k ? (x.k > y.k ? x : y) : new Surah(x.e, x.k, union(x.b, y.b));
            if (j != null && j.e >= out.z) out.s.put(n, j);
        }
        return out;
    }
    /** What was done with nobody signed in goes into the account that signs in, also into surahs that account has reset or started again since. */
    private static Record adopt(TreeMap<Integer, Surah> mine, Record account) {
        Record fit = new Record(); fit.z = account.z;
        for (Map.Entry<Integer, Surah> i : mine.entrySet()) { Surah x = i.getValue(), y = account.s.get(i.getKey()); if (x.k > 1 || x.b.length > 0) fit.s.put(i.getKey(), new Surah(Math.max(fit.z, y == null ? 0 : y.e), Math.max(x.k, y == null ? 1 : y.k), x.b)); }
        return join(fit, account);
    }

    // ---- reading it
    private static boolean ok(int n) { return n >= 1 && n <= 114; }
    private Surah at(int n) { Surah x = rec.s.get(n); return x != null ? x : new Surah(rec.z, 1, NO); }
    public synchronized int done(int n) { return ok(n) ? count(at(n).b) : 0; }
    public synchronized int left(int n) { return ok(n) ? VERSES[n - 1] - done(n) : 0; }
    public synchronized float part(int n) { return ok(n) ? (float) done(n) / VERSES[n - 1] : 0; }
    public synchronized boolean full(int n) { return ok(n) && done(n) >= VERSES[n - 1]; }
    public synchronized int round(int n) { return at(n).k; }
    /** Finished at least once: starting again does not take it away. */
    public synchronized boolean finished(int n) { return at(n).k > 1 || full(n); }
    public synchronized boolean has(int n, int a) { return has(at(n).b, a); }
    /** Surahs finished, verses done at least once, and that as a part of the Quran. */
    public synchronized Total total() { Total t = new Total(); for (int n = 1; n <= 114; n++) if (finished(n)) { t.finished++; t.verses += VERSES[n - 1]; } else t.verses += done(n); t.part = t.verses / 6236.0; return t; }
    public synchronized String owner() { return own; }
    public synchronized boolean dirty() { return dirty; }

    // ---- changing it
    private void put(int n, int a, String m) {
        Surah x = at(n); rec.s.put(n, new Surah(x.e, x.k, add(x.b, a)));
        note(n, a, m);
        if (fresh != null) {
            x = fresh.get(n); fresh.put(n, new Surah(0, x == null ? 1 : x.k, add(x == null ? NO : x.b, a)));
            if (m != null) { byte[] h = freshHow.get(n + m); freshHow.put(n + m, add(h == null ? NO : h, a)); }
        }
    }
    /** For the totals only; goes along with the next send. */
    private void note(int n, int a, String m) { if (m != null) { byte[] h = how.get(n + m); how.put(n + m, add(h == null ? NO : h, a)); } }
    private void changed() { dirty = true; rev++; }
    private void next(int n) {
        Surah x = at(n); rec.s.put(n, new Surah(x.e, x.k + 1, NO));
        Surah f = fresh == null ? null : fresh.get(n); if (f != null && count(f.b) >= VERSES[n - 1]) fresh.put(n, new Surah(0, f.k + 1, NO));
        again.remove(n);
    }
    /** A verse was read ("r"), heard ("l") or its meaning was ("u"). */
    public synchronized Mark mark(int n, int a, String m) {
        if (!ok(n) || a < 1 || a > VERSES[n - 1]) return Mark.NONE;
        if (full(n)) {
            if (last.get(n) != null && last.get(n) == a) { note(n, a, m); return Mark.NONE; }
            last.remove(n);
            byte[] g = again.get(n); g = add(g == null ? NO : g, a); again.put(n, g);
            if (!has(g, 1) || !has(g, 2)) { note(n, a, m); return Mark.NONE; }
            next(n);
            for (int i = 1; i <= VERSES[n - 1]; i++) if (has(g, i)) put(n, i, m);
            changed(); if (full(n)) last.put(n, a);
            return full(n) ? Mark.FINISHED : Mark.AGAIN;
        }
        if (has(n, a)) { note(n, a, m); return Mark.NONE; }
        put(n, a, m); changed(); if (full(n)) last.put(n, a);
        return full(n) ? Mark.FINISHED : Mark.NEW;
    }
    public synchronized void markAll(int n) {
        Surah x = at(n); rec.s.put(n, new Surah(x.e, x.k, all(n)));
        if (fresh != null) { x = fresh.get(n); fresh.put(n, new Surah(0, x == null ? 1 : x.k, all(n))); }
        again.remove(n); changed();
    }
    public synchronized void startAgain(int n) { if (full(n)) { next(n); changed(); } }
    private static void forget(Map<String, byte[]> m, int n) { m.remove(n + "r"); m.remove(n + "l"); m.remove(n + "u"); }
    public synchronized void reset(int n) {
        rec.s.put(n, new Surah(Math.max(clock.now(), Math.max(at(n).e + 1, rec.z + 1)), 1, NO)); forget(how, n);
        if (fresh != null) { fresh.remove(n); forget(freshHow, n); }
        again.remove(n); changed();
    }
    public synchronized void resetAll() {
        long t = Math.max(clock.now(), rec.z + 1); for (Surah x : rec.s.values()) t = Math.max(t, x.e + 1);
        rec = new Record(); rec.z = t; how = new HashMap<>();
        if (fresh != null) { fresh = new TreeMap<>(); freshHow = new HashMap<>(); }
        again.clear(); changed();
    }
    /** Undo: a snapshot from before the change. What changed since is put back as a newer reset, so every device follows. */
    public synchronized Snapshot snapshot() { Snapshot p = new Snapshot(); p.s = new TreeMap<>(rec.s); if (fresh != null) { p.fresh = new TreeMap<>(fresh); p.freshHow = new HashMap<>(freshHow); } return p; }
    public synchronized void restore(Snapshot before) {
        long t = Math.max(clock.now(), rec.z + 1);
        for (int n = 1; n <= 114; n++) {
            Surah x = before.s.get(n), y = rec.s.get(n);
            if (x == y || (x != null && x.same(y))) continue;
            rec.s.put(n, new Surah(Math.max(t, (y == null ? 0 : y.e) + 1), x == null ? 1 : x.k, x == null ? NO : x.b));
        }
        if (fresh != null && before.fresh != null) { fresh = new TreeMap<>(before.fresh); freshHow = new HashMap<>(before.freshHow); }
        again.clear(); changed();
    }

    // ---- whose it is
    public synchronized void signedOut() { if (!own.isEmpty() && fresh == null) { fresh = new TreeMap<>(); freshHow = new HashMap<>(); rev++; } }
    /** Someone signed in and `account` is what the server has. The same person: everything joins. Somebody else: only what was done since the last sign-out. */
    public synchronized void signedIn(String id, Record account) {
        Record acc = join(account == null ? new Record() : account, new Record());
        if (own.equals(id)) rec = join(rec, acc);
        else {
            rec = adopt(own.isEmpty() ? rec.s : fresh == null ? new TreeMap<>() : fresh, acc);
            if (!own.isEmpty()) how = fresh == null ? new HashMap<>() : freshHow;
        }
        own = id; fresh = null; freshHow = new HashMap<>(); again.clear(); changed();
    }

    // ---- sending: take() before the request, then took(answer) or failed(). Only the signed-in owner sends or asks, so from here on nothing counts as
    // "done since signing out" any more: kept, it would go to whoever signs in next.
    public synchronized Sent take() { fresh = null; freshHow = new HashMap<>(); Sent t = new Sent(); t.record = rec.copy(); t.how = how; t.rev = rev; how = new HashMap<>(); return t; }
    /** True when something changed here. */
    public synchronized boolean took(Sent t, Record answer) { return answered(answer, t.rev == rev); }
    public synchronized boolean got(Record answer) { fresh = null; freshHow = new HashMap<>(); return answered(answer, !dirty); }
    private boolean answered(Record answer, boolean same) {
        Record was = rec, clean = join(answer, new Record());
        rec = same ? clean : join(clean, was); if (same) dirty = false;
        return !rec.same(was);
    }
    /**
     * Another copy on the same device: the reader and the car and widget part of one app each keep one. `leads`: the other one is the reader, which knows
     * who is signed in. How verses were done is not taken over, so nothing is counted twice. True when something changed here.
     */
    public synchronized boolean absorb(String saved, boolean leads) {
        GQProgress o = new GQProgress(saved, clock); Record was = rec.copy(); String wasOwn = own; TreeMap<Integer, Surah> wasFresh = fresh;
        if (!o.own.equals(own)) {
            if (!leads) return false;
            rec = o.rec; how = new HashMap<>(); own = o.own; dirty = o.dirty; fresh = o.fresh; freshHow = new HashMap<>(); again.clear();
        } else {
            GQProgress l = leads ? o : this, f = leads ? this : o; TreeMap<Integer, Surah> x = null;
            if (l.fresh != null) {
                x = new TreeMap<>(l.fresh);
                if (f.fresh != null) for (Map.Entry<Integer, Surah> v : f.fresh.entrySet()) {
                    int n = v.getKey(); Surah fs = f.rec.s.get(n), ls = l.rec.s.get(n);
                    if ((fs == null ? f.rec.z : fs.e) < Math.max(l.rec.z, ls == null ? 0 : ls.e)) continue;
                    Record a = new Record(), b = new Record(); if (x.get(n) != null) a.s.put(n, x.get(n)); b.s.put(n, v.getValue());
                    x.put(n, join(a, b).s.get(n));
                }
            }
            if (x == null) freshHow = new HashMap<>();
            rec = join(rec, o.rec); fresh = x; dirty |= o.dirty;
        }
        if (rec.same(was) && own.equals(wasOwn) && sameFresh(fresh, wasFresh)) return false;
        rev++; return true;
    }
    private static boolean sameFresh(TreeMap<Integer, Surah> a, TreeMap<Integer, Surah> b) {
        if (a == null || b == null) return a == b;
        Record x = new Record(), y = new Record(); x.s.putAll(a); y.s.putAll(b); return x.same(y);
    }
    public synchronized void failed(Sent t) { for (Map.Entry<String, byte[]> x : t.how.entrySet()) { byte[] h = how.get(x.getKey()); how.put(x.getKey(), h == null ? x.getValue() : union(h, x.getValue())); } }
}
