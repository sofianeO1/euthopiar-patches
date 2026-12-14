package app.euthopiar.extension.pixelcamera;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Le foto della tele (obiettivo 4) escono con rosso e blu scambiati: HDR+ legge l'ordine dei filtri colore
 * del sensore (SENSOR_INFO_COLOR_FILTER_ARRANGEMENT) al contrario rispetto ai dati veri. Quando HDR+ lo chiede
 * mentre scatta la tele, qui si inverte: RGGB <-> BGGR, GRBG <-> GBRG.
 */
public final class SfColor {
    private SfColor() {}

    private static final String TAG = "EuthopiarColor";
    private static final ThreadLocal<Boolean> BUSY = new ThreadLocal<>();
    private static final Map<String, Float> FOCAL = new ConcurrentHashMap<>();
    private static final float TELE_FOCAL = 10f;

    /** Chiamato al ritorno del lettore delle caratteristiche dell'app (oggetto, chiave, valore). */
    public static Object characteristic(Object chars, CameraCharacteristics.Key<?> key, Object value) {
        if (!(value instanceof Integer) || key == null
                || !key.equals(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)) return value;
        if (Boolean.TRUE.equals(BUSY.get())) return value;
        BUSY.set(true);
        try {
            if (!SfSettings.bool(SfSettings.TELE_RB_FIX, true)) return value;
            if (!isTele(chars)) return value;
            int v = (Integer) value, swapped;
            switch (v) {
                case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB:
                    swapped = CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR; break;
                case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR:
                    swapped = CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB; break;
                case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG:
                    swapped = CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG; break;
                case CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GBRG:
                    swapped = CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_GRBG; break;
                default:
                    return value;
            }
            Log.i(TAG, "tele: filtri colore " + v + " -> " + swapped);
            return swapped;
        } catch (Throwable t) {
            Log.w(TAG, "correzione colori tele non applicata: " + t);
            return value;
        } finally {
            BUSY.remove();
        }
    }

    /**
     * Tele se le caratteristiche hanno la focale della tele, oppure se l'obiettivo che sta scattando
     * (dai risultati) è la tele e HDR+ sta usando le caratteristiche della camera logica.
     */
    private static boolean isTele(Object chars) {
        float own = focalOf(chars);
        if (own >= TELE_FOCAL) return true;
        String active = LogicalCamera.lastActive();
        return active != null && focalOfCamera(active) >= TELE_FOCAL;
    }

    private static float focalOf(Object chars) {
        for (Method m : chars.getClass().getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (p.length != 1 || p[0] != CameraCharacteristics.Key.class || m.getReturnType() != Object.class) continue;
            try {
                Object f = m.invoke(chars, CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                if (f instanceof float[] && ((float[]) f).length > 0) return ((float[]) f)[0];
            } catch (Throwable ignored) {
            }
        }
        return 0f;
    }

    private static float focalOfCamera(String id) {
        Float cached = FOCAL.get(id);
        if (cached != null) return cached;
        float f = 0f;
        try {
            CameraManager m = LogicalCamera.cameraManager();
            float[] fl = m == null ? null : m.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            if (fl != null && fl.length > 0) f = fl[0];
        } catch (Throwable ignored) {
        }
        FOCAL.put(id, f);
        return f;
    }
}
