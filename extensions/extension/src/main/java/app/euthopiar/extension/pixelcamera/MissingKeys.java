package app.euthopiar.extension.pixelcamera;

import android.hardware.camera2.CaptureRequest;

/**
 * Le chiavi fotocamera "sperimentali" dei Pixel sugli altri telefoni non esistono e restano null.
 * Al loro posto si usa una chiave segnaposto, che non viene mai scritta nelle richieste alla fotocamera.
 */
@SuppressWarnings("unused")
public final class MissingKeys {
    private MissingKeys() {}

    public static final CaptureRequest.Key<Object> MISSING =
            new CaptureRequest.Key<>("app.euthopiar.missing_pixel_key", Object.class);

    /** Restituisce la chiave, o il segnaposto se è null. */
    @SuppressWarnings("rawtypes")
    public static CaptureRequest.Key orPlaceholder(CaptureRequest.Key key) {
        return key != null ? key : MISSING;
    }

    /** Come CaptureRequest.Builder.set, ma salta il segnaposto e le chiavi null. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void set(CaptureRequest.Builder builder, CaptureRequest.Key key, Object value) {
        if (key == null || key == MISSING) return;
        builder.set(key, value);
    }
}
