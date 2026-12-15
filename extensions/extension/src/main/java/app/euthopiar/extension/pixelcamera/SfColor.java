package app.euthopiar.extension.pixelcamera;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Colori dalla camera fisica giusta.
 *
 * Sul OnePlus 15 la camera "0" vista dalle app è logica e riporta dati di colore segnaposto: matrice colore
 * generica e ordine dei filtri RGGB. I dati veri sono nelle camere fisiche: principale (2, RGGB), grandangolo
 * (3, BGGR) e tele (4, BGGR). Sono gli stessi dei file di calibrazione OnePlus in /odm/etc/camera/dng.
 * Se HDR+ usa i dati della camera 0, i colori vengono sbagliati: dominante giallo-verde, e rosso e blu
 * scambiati sulla tele.
 *
 * 1) preferredPhysical: quando HDR+ sceglie le caratteristiche per uno scatto, usa la camera fisica indicata
 *    nel risultato di quello scatto (LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID).
 * 2) characteristic: se HDR+ legge comunque i dati di colore dalla camera logica, li prende dalla camera fisica
 *    che sta scattando.
 */
public final class SfColor {
    private SfColor() {}

    private static final String TAG = "EuthopiarColor";
    private static final ThreadLocal<Boolean> BUSY = new ThreadLocal<>();
    /** Per ogni oggetto caratteristiche dell'app: id della camera logica, "" se non è logica. */
    private static final Map<Object, String> LOGICAL = Collections.synchronizedMap(new WeakHashMap<>());

    private static final Set<CameraCharacteristics.Key<?>> COLOR_KEYS = new HashSet<>();

    static {
        Collections.addAll(COLOR_KEYS,
                CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT,
                CameraCharacteristics.SENSOR_COLOR_TRANSFORM1, CameraCharacteristics.SENSOR_COLOR_TRANSFORM2,
                CameraCharacteristics.SENSOR_FORWARD_MATRIX1, CameraCharacteristics.SENSOR_FORWARD_MATRIX2,
                CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM1, CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM2,
                CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1, CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2,
                CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN, CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
    }

    static boolean enabled() {
        return SfSettings.bool(SfSettings.PHYSICAL_COLORS, true);
    }

    /**
     * All'inizio della scelta delle caratteristiche per HDR+ (camera logica, fornitore, risultato, camera
     * preferita). Se non c'è una camera preferita, restituisce quella fisica attiva nello scatto.
     */
    public static Object preferredPhysical(Object logical, Object provider, Object result, Object current) {
        if (current != null || logical == null || result == null || !enabled()) return current;
        try {
            Object a = LogicalCamera.readResultKey(result, CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
            if (!(a instanceof String)) return null;
            String active = (String) a;
            LogicalCamera.setLastActive(active);
            Object id = findId(logical, active);
            if (id != null) Log.i(TAG, "scatto con la camera fisica " + active);
            else Log.w(TAG, "camera fisica " + active + " non tra quelle note all'app");
            return id;
        } catch (Throwable t) {
            Log.w(TAG, "camera fisica dello scatto non letta: " + t);
            return null;
        }
    }

    /** Cerca tra gli insiemi della camera logica l'oggetto id con quel nome. */
    private static Object findId(Object logical, String name) throws Exception {
        for (Method m : logical.getClass().getMethods()) {
            if (m.getParameterTypes().length != 0 || !Set.class.isAssignableFrom(m.getReturnType())) continue;
            Object set = m.invoke(logical);
            if (!(set instanceof Set)) continue;
            for (Object o : (Set<?>) set) {
                if (o != null && name.equals(stringField(o))) return o;
            }
        }
        return null;
    }

    private static String stringField(Object o) {
        if (o instanceof String) return (String) o;
        for (Field f : o.getClass().getFields()) {
            if (f.getType() == String.class && !Modifier.isStatic(f.getModifiers())) {
                try {
                    return (String) f.get(o);
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    /** Chiamato al ritorno del lettore delle caratteristiche dell'app (oggetto, chiave, valore). */
    public static Object characteristic(Object chars, CameraCharacteristics.Key<?> key, Object value) {
        if (key == null || !COLOR_KEYS.contains(key)) return value;
        if (key.equals(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)) {
            int forced = SfSettings.integer(SfSettings.TELE_CFA, -1);
            if (forced >= 0 && "4".equals(LogicalCamera.lastActive())) {
                Log.i(TAG, "tele: ordine dei filtri colore forzato a " + forced + " (dichiarato " + value + ")");
                return forced;
            }
        }
        if (Boolean.TRUE.equals(BUSY.get())) return value;
        BUSY.set(true);
        try {
            if (!enabled()) return value;
            String logical = logicalId(chars);
            if (logical == null || logical.isEmpty()) return value;
            String active = LogicalCamera.lastActive();
            CameraManager m = LogicalCamera.cameraManager();
            if (active == null || m == null) return value;
            if (!m.getCameraCharacteristics(logical).getPhysicalCameraIds().contains(active)) return value;
            Object v = m.getCameraCharacteristics(active).get(key);
            if (v == null) return value;
            Log.i(TAG, key.getName() + ": dalla camera fisica " + active + " invece della logica " + logical);
            return v;
        } catch (Throwable t) {
            Log.w(TAG, "dato di colore non sostituito: " + t);
            return value;
        } finally {
            BUSY.remove();
        }
    }

    /** Id della camera logica a cui corrisponde l'oggetto caratteristiche, "" se è una camera fisica. */
    private static String logicalId(Object chars) throws Exception {
        String cached = LOGICAL.get(chars);
        if (cached != null) return cached;
        String result = "";
        CameraManager m = LogicalCamera.cameraManager();
        if (m != null) {
            for (Method g : chars.getClass().getMethods()) {
                if (g.getParameterTypes().length != 0 || !Set.class.isAssignableFrom(g.getReturnType())) continue;
                Object set = g.invoke(chars);
                if (!(set instanceof Set) || ((Set<?>) set).size() < 2) continue;
                Set<String> names = new HashSet<>();
                for (Object o : (Set<?>) set) {
                    String s = o == null ? null : stringField(o);
                    if (s != null) names.add(s);
                }
                for (String id : m.getCameraIdList()) {
                    Set<String> phys = m.getCameraCharacteristics(id).getPhysicalCameraIds();
                    if (phys.size() > 1 && phys.containsAll(names) && !names.isEmpty()) {
                        result = id;
                        break;
                    }
                }
                if (!result.isEmpty()) break;
            }
        }
        LOGICAL.put(chars, result);
        return result;
    }
}
