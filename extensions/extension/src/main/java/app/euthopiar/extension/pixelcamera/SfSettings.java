package app.euthopiar.extension.pixelcamera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * Impostazioni "SF patches" modificabili mentre l'app è installata, senza ripatchare.
 * I valori predefiniti sono quelli scelti in Morphe; le modifiche si salvano nelle preferenze
 * "euthopiar_sf" dell'app (si possono cambiare dalla schermata SF patches, con un intent, oppure con root
 * modificando shared_prefs/euthopiar_sf.xml e chiudendo forzatamente l'app).
 */
public final class SfSettings {
    private SfSettings() {}

    static final String PREFS = "euthopiar_sf";

    // Chiavi.
    static final String AI_ENABLED = "ai_enabled";
    static final String AI_STRENGTH = "ai_strength";
    static final String AI_ACCELERATOR = "ai_accelerator";   // 0 NPU, 1 GPU, 2 CPU
    static final String ZOOM_AI = "zoom_ai";
    static final String ZOOM_AI_THRESHOLD = "zoom_ai_threshold_x10"; // 30 = 3,0x
    static final String WB_FORCE = "wb_force";
    static final String WB_NEUTRAL = "wb_neutral";
    static final String VIEWER = "viewer";
    static final String TELE_CROP = "tele_crop";

    private static SharedPreferences prefs;

    @SuppressLint("PrivateApi")
    static synchronized SharedPreferences prefs() {
        if (prefs != null) return prefs;
        try {
            Context app = (Context) Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            if (app != null) prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Throwable ignored) {
        }
        return prefs;
    }

    static boolean bool(String key, boolean def) {
        SharedPreferences p = prefs();
        try {
            return p == null ? def : p.getBoolean(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    static int integer(String key, int def) {
        SharedPreferences p = prefs();
        try {
            return p == null ? def : p.getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    static void put(String key, Object value) {
        SharedPreferences p = prefs();
        if (p == null) return;
        SharedPreferences.Editor e = p.edit();
        if (value instanceof Boolean) e.putBoolean(key, (Boolean) value);
        else if (value instanceof Integer) e.putInt(key, (Integer) value);
        e.apply();
    }

    static void resetAll() {
        SharedPreferences p = prefs();
        if (p != null) p.edit().clear().apply();
    }
}
