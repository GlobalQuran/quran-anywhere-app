package com.globalquran.app.widget;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Keeps the signed-in person's place in step while the native player is in charge (home screen widgets, car screen), when the reader's
 * own sync may not be running at all. It uses the app's device token (saved by `native.js` with the secure storage plugin) and the same
 * endpoint as the reader. It also carries the progress record for GqProgressStore. Signed out, or offline: it does nothing and everything stays here.
 */
public final class PlaceSync {
    private PlaceSync() { }

    private static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    // touched only on the worker thread
    private static String access, accessFor, accessUser;   // accessFor: the device token it was made from; when somebody else signs in that one changes
    private static long accessUntil;
    private static GqShared.Place pending;
    private static ScheduledFuture<?> sender;
    private static ScheduledFuture<?> progressTimer;

    public interface Answer { void place(GqShared.Place place); }

    /** The account's place, with the time the account was last written; null when signed out or unreachable. Answers on a worker thread. */
    public static void fetch(Context ctx, Answer answer) {
        Context c = ctx.getApplicationContext();
        worker.execute(() -> {
            GqShared.Place out = null;
            try {
                String t = token(c);
                JSONObject j = t == null ? null : call(c, "GET", "/api/gq/sync", null, t);
                if (j != null) out = GqShared.Place.parse(j.getJSONObject("data").optString("pos", null), time(j.optString("updated_at", "")));
            } catch (Exception ignored) { }
            answer.place(out);
        });
    }

    /** Sends the newest place a few seconds from now (verses change every few seconds while listening), or at once. */
    public static void send(Context ctx, GqShared.Place place, boolean now) {
        Context c = ctx.getApplicationContext();
        worker.execute(() -> {
            pending = place;
            if (now && sender != null) { sender.cancel(false); sender = null; }
            if (now) flush(c);
            else if (sender == null) sender = worker.schedule(() -> flush(c), 4, TimeUnit.SECONDS);
        });
    }

    private static void flush(Context c) {
        sender = null;
        GqShared.Place p = pending;
        if (p == null) return;
        pending = null;
        try {
            String t = token(c);
            if (t != null) call(c, "PUT", "/api/gq/sync", new JSONObject().put("data", new JSONObject().put("pos", p.ref())), t);
        } catch (Exception ignored) { }
    }

    /** The long-lived device token, as @aparajita/capacitor-secure-storage keeps it: AES/GCM with a Keystore key named like the entry. */
    private static String refreshToken(Context c) {
        try {
            SharedPreferences p = c.getSharedPreferences("WSSecureStorageSharedPreferences", Context.MODE_PRIVATE);
            String stored = p.getString("gq.device", null);
            if (stored == null) return null;
            int cut = stored.indexOf('\u0010');
            if (cut < 0) return null;
            int flags = Base64.NO_PADDING | Base64.NO_WRAP;
            byte[] data = Base64.decode(stored.substring(0, cut), flags), iv = Base64.decode(stored.substring(cut + 1), flags);
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            SecretKey key = (SecretKey) ks.getKey("gq.device", null);
            if (key == null) return null;
            Cipher cipher = Cipher.getInstance(KeyProperties.KEY_ALGORITHM_AES + "/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            String refresh = new JSONObject(new String(cipher.doFinal(data), StandardCharsets.UTF_8)).optString("refresh", "");
            return refresh.isEmpty() ? null : refresh;
        } catch (Exception e) { return null; }
    }

    private static String token(Context c) throws Exception {
        // the stored token is asked every time, so signing out in the app stops this at once
        String refresh = refreshToken(c);
        if (refresh == null) { access = null; return null; }
        if (access != null && refresh.equals(accessFor) && accessUntil - System.currentTimeMillis() > 60_000) return access;
        JSONObject j = call(c, "POST", "/api/gq/app/refresh", new JSONObject().put("refresh_token", refresh), null);
        if (j == null || j.optString("token", "").isEmpty()) return null;
        access = j.getString("token");
        accessFor = refresh;
        accessUser = j.optJSONObject("user") == null ? "" : j.optJSONObject("user").optString("user_id", "");
        accessUntil = System.currentTimeMillis() + j.optLong("expires_in", 600) * 1000;
        return access;
    }

    // ---------- progress through the surahs (GqProgressStore), all on the worker thread ----------
    static void onWorker(Runnable work) { worker.execute(() -> { try { work.run(); } catch (RuntimeException e) { android.util.Log.w("gq", "progress: " + e); } }); }
    /** Runs `work` some seconds from now, counted from the last call (0 = at once). */
    static void progressIn(int seconds, Runnable work) {
        worker.execute(() -> {
            if (progressTimer != null) progressTimer.cancel(false);
            progressTimer = worker.schedule(() -> onWorker(work), seconds, TimeUnit.SECONDS);
        });
    }
    /** The person this device is signed in as; null when signed out or unreachable. */
    static String user(Context c) {
        try { return token(c) == null || accessUser.isEmpty() ? null : accessUser; } catch (Exception e) { return null; }
    }
    /** This person's record in the account, after adding `send` to it (null: only asks). Null when it did not work, or when somebody else has signed in meanwhile. */
    static JSONObject progress(Context c, String user, JSONObject send) {
        try {
            String t = token(c);
            return t == null || !user.equals(accessUser) ? null : call(c, send == null ? "GET" : "PUT", "/api/gq/progress", send, t);
        } catch (Exception e) { return null; }
    }

    /** A local login service may be named for testing (this machine, or the emulator's name for it); otherwise the real one. */
    private static String base(Context c) {
        String dev = GqShared.auth(c);
        String host = dev.isEmpty() ? null : Uri.parse(dev).getHost();
        boolean local = "localhost".equals(host) || "127.0.0.1".equals(host) || "10.0.2.2".equals(host);
        return local ? dev : "https://api-login.globalquran.com";
    }

    private static JSONObject call(Context c, String method, String path, JSONObject body, String token) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(base(c) + path).openConnection();
            h.setRequestMethod(method);
            h.setConnectTimeout(8000); h.setReadTimeout(8000);
            if (token != null) h.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                h.setRequestProperty("Content-Type", "application/json");
                h.setDoOutput(true);
                try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int code = h.getResponseCode();
            if (code == 401) access = null;
            if (code != 200) return null;
            try (InputStream in = h.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return new JSONObject(out.toString("UTF-8"));
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    /** "2026-11-28T09:15:04.123456+00:00" or "...Z" → milliseconds since 1970 (0 when unreadable). */
    private static long time(String iso) {
        if (iso.length() < 19) return 0;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        Date d = f.parse(iso, new ParsePosition(0));
        if (d == null) return 0;
        long ms = d.getTime();
        int i = 19;
        if (i < iso.length() && iso.charAt(i) == '.') {
            int j = i + 1; String frac = "";
            while (j < iso.length() && Character.isDigit(iso.charAt(j))) frac += iso.charAt(j++);
            ms += Long.parseLong((frac + "000").substring(0, 3));
            i = j;
        }
        if (i + 6 <= iso.length() && (iso.charAt(i) == '+' || iso.charAt(i) == '-')) {
            long off = (Integer.parseInt(iso.substring(i + 1, i + 3)) * 60L + Integer.parseInt(iso.substring(i + 4, i + 6))) * 60_000L;
            ms += iso.charAt(i) == '+' ? -off : off;
        }
        return ms;
    }
}
