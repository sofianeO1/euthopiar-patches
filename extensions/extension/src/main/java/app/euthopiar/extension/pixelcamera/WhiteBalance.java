package app.euthopiar.extension.pixelcamera;

import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Bilanciamento del bianco del telefono: HDR+ con il tuning generico calcola un bilanciamento troppo
 * caldo. Qui teniamo l'ultimo bilanciamento calcolato dal driver OnePlus (guadagni + matrice colore,
 * già convertiti dall'app in AwbInfo) e lo imponiamo a ogni scatto HDR+ con ShotParams.force_wb.
 */
@SuppressWarnings("unused")
public final class WhiteBalance {
    private WhiteBalance() {}

    private static final String TAG = "EuthopiarWB";
    private static final Object LOCK = new Object();

    private static Class<?> jni;
    private static Object latest; // copia di proprietà nostra
    private static boolean broken;

    /** Chiamato con l'AwbInfo appena creato dai risultati del driver: ne teniamo una copia. */
    public static void remember(Object awbInfo) {
        if (awbInfo == null || broken) return;
        try {
            synchronized (LOCK) {
                Class<?> awbClass = awbInfo.getClass();
                init(awbClass);
                long ptr = pointer(awbInfo);
                long copy = (long) jni.getMethod("new_AwbInfo__SWIG_1", long.class, awbClass)
                        .invoke(null, ptr, awbInfo);
                Constructor<?> ctor = awbClass.getDeclaredConstructor(long.class, boolean.class);
                ctor.setAccessible(true);
                Object old = latest;
                latest = ctor.newInstance(copy, true);
                if (old != null) {
                    jni.getMethod("delete_AwbInfo", long.class).invoke(null, pointer(old));
                    markReleased(old);
                }
            }
        } catch (Throwable t) {
            broken = true;
            Log.e(TAG, "bilanciamento del bianco non disponibile: " + t);
        }
    }

    /** Chiamato subito prima di Gcam_StartShotCapture con i ShotParams dello scatto. */
    public static void apply(Object shotParams) {
        if (shotParams == null || broken) return;
        try {
            synchronized (LOCK) {
                if (latest == null) return;
                jni.getMethod("ShotParams_force_wb_set", long.class, shotParams.getClass(), long.class, latest.getClass())
                        .invoke(null, pointer(shotParams), shotParams, pointer(latest), latest);
            }
        } catch (Throwable t) {
            broken = true;
            Log.e(TAG, "impossibile forzare il bilanciamento del bianco: " + t);
        }
    }

    private static void init(Class<?> anyGcamClass) throws ClassNotFoundException {
        if (jni == null) {
            jni = Class.forName("com.google.googlex.gcam.GcamModuleJNI", false, anyGcamClass.getClassLoader());
        }
    }

    /** Ogni classe SWIG ha un metodo statico (Classe) -> long che restituisce il puntatore nativo. */
    private static long pointer(Object swigObject) throws Exception {
        for (Method m : swigObject.getClass().getDeclaredMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (Modifier.isStatic(m.getModifiers()) && m.getReturnType() == long.class
                    && p.length == 1 && p[0] == swigObject.getClass()) {
                m.setAccessible(true);
                return (long) m.invoke(null, swigObject);
            }
        }
        // Alcune classi SWIG (es. ShotParams) non hanno getCPtr: il puntatore è nel campo long "a".
        for (Class<?> c = swigObject.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && f.getType() == long.class) {
                    f.setAccessible(true);
                    return f.getLong(swigObject);
                }
            }
        }
        throw new IllegalStateException("puntatore non trovato per " + swigObject.getClass().getName());
    }

    /** Dopo delete_AwbInfo l'oggetto Java non deve liberare di nuovo la memoria: azzeriamo i campi. */
    private static void markReleased(Object swigObject) {
        for (java.lang.reflect.Field f : swigObject.getClass().getDeclaredFields()) {
            try {
                f.setAccessible(true);
                if (f.getType() == long.class) f.setLong(swigObject, 0L);
                else if (f.getType() == boolean.class) f.setBoolean(swigObject, false);
            } catch (Throwable ignored) {
            }
        }
    }
}
