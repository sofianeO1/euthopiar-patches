package app.euthopiar.extension.pixelcamera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureResult;

import java.lang.reflect.Method;
import android.util.SizeF;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Il OnePlus riporta i risultati degli scatti con l'ID della fotocamera logica (es. "0") invece di quello
 * dell'obiettivo fisico. HDR+ però vuole le caratteristiche di un obiettivo fisico.
 */
@SuppressWarnings("unused")
public final class LogicalCamera {
    private LogicalCamera() {}

    private static final ThreadLocal<Object> CURRENT = new ThreadLocal<>();
    private static final Map<String, String> PHYSICAL = new ConcurrentHashMap<>();

    public static void remember(Object characteristics) {
        CURRENT.set(characteristics);
    }

    public static Object recall() {
        return CURRENT.get();
    }

    /**
     * Se l'ID è di una fotocamera logica, restituisce il suo obiettivo fisico principale
     * (quello con il sensore più grande); altrimenti l'ID così com'è.
     */
    public static String physicalId(String id) {
        if (id == null) return null;
        String cached = PHYSICAL.get(id);
        if (cached != null) return cached;

        String result = id;
        try {
            CameraManager manager = cameraManager();
            if (manager != null) {
                Set<String> physical = manager.getCameraCharacteristics(id).getPhysicalCameraIds();
                float bestArea = -1f;
                for (String candidate : physical) {
                    SizeF size = manager.getCameraCharacteristics(candidate)
                            .get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
                    float area = size == null ? 0f : size.getWidth() * size.getHeight();
                    if (area > bestArea) {
                        bestArea = area;
                        result = candidate;
                    }
                }
            }
        } catch (Throwable ignored) {
            result = id;
        }
        PHYSICAL.put(id, result);
        return result;
    }

    /**
     * Come physicalId(id), ma prima prova a leggere dal risultato dello scatto quale obiettivo fisico
     * stava scattando davvero (LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID), così grandangolo e tele
     * usano i propri dati di calibrazione.
     */
    public static String physicalId(Object result, String id) {
        String fallback = physicalId(id);
        if (fallback == null || fallback.equals(id) || result == null) return fallback;
        try {
            Object active = readResultKey(result, CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
            if (active instanceof String) {
                CameraManager manager = cameraManager();
                if (manager != null && manager.getCameraCharacteristics(id).getPhysicalCameraIds().contains(active)) {
                    return (String) active;
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static final Map<Class<?>, Method> READERS = new ConcurrentHashMap<>();

    /** Il risultato dell'app ha un metodo (CaptureResult.Key) -> Object: lo cerchiamo per tipo. */
    private static Object readResultKey(Object result, CaptureResult.Key<?> key) throws Exception {
        Method reader = READERS.get(result.getClass());
        if (reader == null) {
            for (Method m : result.getClass().getMethods()) {
                Class<?>[] params = m.getParameterTypes();
                if (params.length == 1 && params[0] == CaptureResult.Key.class && m.getReturnType() == Object.class) {
                    reader = m;
                    break;
                }
            }
            if (reader == null) return null;
            READERS.put(result.getClass(), reader);
        }
        return reader.invoke(result, key);
    }

    @SuppressLint("PrivateApi")
    private static CameraManager cameraManager() throws Exception {
        Context app = (Context) Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null);
        return app == null ? null : (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
    }
}
