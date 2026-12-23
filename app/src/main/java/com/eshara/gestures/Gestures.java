package com.eshara.gestures;

import android.content.Context;
import android.content.SharedPreferences;

/** The commands the user can map, and where the mapping is saved. */
final class Gestures {
    static final String[] IDS = {"Victory", "Closed_Fist", "Thumb_Up", "Thumb_Down", "Pointing_Up", "ILoveYou"};
    static final String[] LABELS = {"✌️ علامة النصر", "✊ قبضة", "👍 صباع لفوق", "👎 صباع لتحت", "☝️ السبابة لفوق", "🤟 الإبهام والسبابة والخنصر"};

    private Gestures() {}

    static String label(String id) {
        for (int i = 0; i < IDS.length; i++) if (IDS[i].equals(id)) return LABELS[i];
        return id;
    }

    static boolean known(String id) {
        if (GestureEngine.WAKE.equals(id)) return true;
        for (String s : IDS) if (s.equals(id)) return true;
        return false;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("mapping", Context.MODE_PRIVATE);
    }

    static String packageFor(Context c, String id) { return prefs(c).getString(id, null); }

    static void save(Context c, String id, String pkg) {
        if (pkg == null) prefs(c).edit().remove(id).apply();
        else prefs(c).edit().putString(id, pkg).apply();
    }
}
