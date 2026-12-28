package com.globalquran.app.widget;

import android.os.Handler;
import android.os.Looper;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.globalquran.app.car.GqCarService;

import org.json.JSONObject;

/**
 * The bridge between the reader (native/native.js `nativeLink`) and the native side on Android: the home screen widgets and the car player.
 * Same method and event names as the iPhone plugin, so the web code is one.
 */
@CapacitorPlugin(name = "GqStore")
public class GqStorePlugin extends Plugin {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile GqStorePlugin live;

    @Override public void load() {
        live = this;
        GqShared.readerPlaying = false;
        GqShared.readerVerse = null;
    }

    @Override protected void handleOnDestroy() {
        if (live == this) {
            live = null;
            GqShared.readerPlaying = false;
            GqShared.readerVerse = null;
            GqWidgets.update(getContext());
        }
        super.handleOnDestroy();
    }

    /** Hands a widget's button to the reader while it is the one reciting. False when it is not. */
    static boolean toReader(String command, double value) {
        GqStorePlugin p = live;
        if (!GqShared.readerPlaying || p == null) return false;
        p.notifyListeners("widgetCommand", new JSObject().put("command", command).put("value", value));
        return true;
    }

    /** The native player started: the reader yields, so the two never sound together. */
    public static void nativeStarted() {
        GqShared.readerPlaying = false;
        GqShared.readerVerse = null;
        GqStorePlugin p = live;
        if (p != null) p.notifyListeners("carPlay", new JSObject());
    }

    /** The native player reached a verse: the open reader follows. */
    public static void nativePlace(GqShared.Place place) {
        GqStorePlugin p = live;
        if (p != null) p.notifyListeners("nativePlace", new JSObject().put("pos", place.ref()).put("at", place.at));
    }

    /** The native player counted a verse, or the account had more: the open reader joins it to its own record. */
    static void nativeProgress(String state) {
        GqStorePlugin p = live;
        if (p != null) p.notifyListeners("nativeProgress", new JSObject().put("state", state));
    }

    /** The rings: the reader's record comes in, both are joined here, and the joined one goes back (GQRing.state / GQRing.absorb in the reader). */
    @PluginMethod public void progressSync(PluginCall call) {
        main.post(() -> call.resolve(new JSObject().put("state",
                GqProgressStore.absorb(getContext().getApplicationContext(), call.getString("state", ""), Boolean.TRUE.equals(call.getBoolean("stats", false))))));
    }

    /** The reader hands over what the car screen and the home screen widgets show: the place, the player and the language. */
    @PluginMethod public void widgetSync(PluginCall call) {
        main.post(() -> {
            JSONObject d = call.getData();
            android.content.Context c = getContext();
            boolean playing = d.optBoolean("playing");
            if (playing) GqCarService.yieldToReader();
            GqShared.readerPlaying = playing;
            GqShared.readerVerse = playing ? GqShared.Place.parse(d.optString("recited"), 0) : null;
            // the place is taken only when it is not older than the one here (the car or a widget may have moved on while the page slept)
            GqShared.Place p = GqShared.Place.parse(d.optString("pos"), d.optLong("at")), here = GqShared.place(c);
            if (p != null && (here == null || p.at >= here.at) && !GqShared.nativePlaying) GqShared.setPlace(c, p);
            if (!GqShared.nativePlaying || playing) {
                GqShared.setSpeed(c, (float) d.optDouble("speed", 1));
                GqShared.setRepeat(c, d.optBoolean("repeat"));
                if (d.has("reciterName")) GqShared.setReciterName(c, d.optString("reciterName"));
            }
            GqShared.setLanguage(c, d.optJSONObject("words") == null ? null : d.optJSONObject("words").toString(),
                    d.optBoolean("rtl"), d.optBoolean("arabicNames"), d.optInt("zero"));
            if (d.has("translation")) GqShared.setTranslation(c, d.optString("translation"), d.optBoolean("translationRtl"));
            GqShared.setSaved(c, d.optJSONArray("saved"));
            GqShared.setAuth(c, d.optString("auth"));
            String reciter = d.optString("reciter");
            if (d.has("rtr")) {   // a reader that sends both voices (its reciter "" = translation only)
                GqShared.setQuranOff(c, reciter.isEmpty());
                if (!reciter.isEmpty()) GqShared.setReciter(c, reciter);
                GqShared.setTrVoice(c, d.optString("rtr"));
                GqCarService.reciterChanged();
            } else if (!reciter.isEmpty() && !reciter.equals(GqShared.reciter(c))) {
                GqShared.setReciter(c, reciter);
                GqCarService.reciterChanged();
            }
            GqWidgets.update(c);
            call.resolve();
        });
    }

    /** What changed natively while the page was away: the place, saves made on a widget, and whether the native player is on. */
    @PluginMethod public void widgetState(PluginCall call) {
        main.post(() -> {
            JSObject out = new JSObject().put("saves", GqShared.pendingSaves(getContext())).put("playing", GqShared.nativePlaying);
            out.put("chosen", GqShared.takeChosen(getContext()));
            GqShared.Place p = GqShared.place(getContext());
            if (p != null) out.put("pos", p.ref()).put("at", p.at);
            call.resolve(out);
        });
    }

    /** The reader has taken over these widget saves. */
    @PluginMethod public void widgetSaved(PluginCall call) {
        main.post(() -> {
            GqShared.setSaved(getContext(), call.getData().optJSONArray("saved"));
            GqShared.saveTaken(getContext(), call.getData().optJSONObject("saves"));
            GqWidgets.update(getContext());
            call.resolve();
        });
    }

    /** The reader started playing: the native player yields. */
    @PluginMethod public void carPause(PluginCall call) {
        main.post(() -> {
            GqShared.readerPlaying = true;
            GqCarService.yieldToReader();
            call.resolve();
        });
    }
}
