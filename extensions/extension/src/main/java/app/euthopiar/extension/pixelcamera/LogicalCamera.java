package app.euthopiar.extension.pixelcamera;

/**
 * Tiene da parte le caratteristiche della fotocamera logica passate al metodo che cerca l'obiettivo fisico,
 * così, se l'ID non corrisponde a nessun obiettivo, il metodo può restituirle invece di lanciare un'eccezione.
 * Il registro del parametro può essere riusato dal metodo, quindi va salvato all'inizio.
 */
@SuppressWarnings("unused")
public final class LogicalCamera {
    private LogicalCamera() {}

    private static final ThreadLocal<Object> CURRENT = new ThreadLocal<>();

    public static void remember(Object characteristics) {
        CURRENT.set(characteristics);
    }

    public static Object recall() {
        return CURRENT.get();
    }
}
