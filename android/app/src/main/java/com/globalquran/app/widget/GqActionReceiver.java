package com.globalquran.app.widget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.globalquran.app.car.GqCarService;

/**
 * The widget buttons that start no new sound: pause, moving while something plays, repeat, speed, and the verse widget's arrows and star.
 * (Buttons that start sound go straight to the player service, which Android allows from a widget tap.)
 * Whoever holds the sound takes the command: the reader while it is reciting, else the native player.
 */
public class GqActionReceiver extends BroadcastReceiver {
    private static final float[] SPEEDS = {0.75f, 1f, 1.25f, 1.5f};

    @Override public void onReceive(Context c, Intent intent) {
        String action = intent.getData() == null ? "" : String.valueOf(intent.getData().getHost());
        String ref = intent.getData() == null ? null : intent.getData().getLastPathSegment();
        switch (action) {
            case "pause":
                if (GqStorePlugin.toReader("pause", 0)) { GqShared.readerPlaying = false; GqShared.readerVerse = null; }
                else GqCarService.pauseNow();
                break;
            case "next":
            case "previous":
                if (!GqStorePlugin.toReader(action, 0)) GqCarService.stepNow(action.equals("next") ? 1 : -1);
                break;
            case "repeat": {
                boolean on = !GqShared.repeat(c);
                GqShared.setRepeat(c, on);
                if (!GqStorePlugin.toReader("repeat", 0)) { GqShared.choose(c, "repeat", on); GqCarService.settingsChanged(); }
                break;
            }
            case "speed": {
                float cur = GqShared.speed(c); int i = 0;
                for (int k = 0; k < SPEEDS.length; k++) if (Math.abs(SPEEDS[k] - cur) < 0.01f) i = k;
                float next = SPEEDS[(i + 1) % SPEEDS.length];
                GqShared.setSpeed(c, next);
                if (!GqStorePlugin.toReader("speed", next)) { GqShared.choose(c, "speed", next); GqCarService.settingsChanged(); }
                break;
            }
            case "browse": {
                GqShared.Place p = GqShared.Place.parse(ref, System.currentTimeMillis());
                if (p != null) GqShared.setBrowse(c, p);
                break;
            }
            case "save":
                if (ref != null) GqShared.toggleSaved(c, ref);
                break;
            default:
        }
        GqWidgets.update(c);
    }
}
