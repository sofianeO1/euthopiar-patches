/*
 * offline_test: prima elaborazione vera sul chip d'immagine Snapdragon (servizio offline Qualcomm).
 *
 * Apre una sessione offline, la configura (ingresso RAW16, uscita YUV), alloca due buffer grafici,
 * riempie l'ingresso con un RAW (file o motivo di prova), manda una richiesta e salva l'uscita YUV.
 *
 * Interfaccia ricostruita da vendor.qti.hardware.camera.offlinecamera-V3-ndk.so (vedi docs/snapdragon-offline.md).
 *
 * Compilazione in Termux (pkg install clang):
 *   clang -O2 -o offline_test offline_test.c -lbinder_ndk -lnativewindow -llog
 *   (se il linker non trova le librerie: aggiungi -L/system/lib64)
 * Uso (root):
 *   su -c "./offline_test mode=1 camera=2 w=4096 h=3072 in=raw.bin out=/data/adb/offline_out"
 *   in=  file RAW16 little-endian w*h (opzionale: senza, motivo di prova)
 */
#include <android/binder_ibinder.h>
#include <android/binder_parcel.h>
#include <android/binder_status.h>
#include <android/hardware_buffer.h>
#include <errno.h>
#include <stdarg.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

/* API di sistema non presenti negli header pubblici dell'NDK (esportate da libbinder_ndk/libnativewindow). */
AIBinder *AServiceManager_checkService(const char *instance);
void AIBinder_markVintfStability(AIBinder *binder);
void ABinderProcess_setThreadPoolMaxThreadCount(uint32_t numThreads);
void ABinderProcess_startThreadPool(void);
typedef struct native_handle {
    int version;
    int numFds;
    int numInts;
    int data[0];
} native_handle_t;
const native_handle_t *AHardwareBuffer_getNativeHandle(const AHardwareBuffer *buffer);

#define SERVICE "vendor.qti.hardware.camera.offlinecamera.IOfflineCameraService/default"
#define D_SERVICE "vendor.qti.hardware.camera.offlinecamera.IOfflineCameraService"
#define D_SESSION "vendor.qti.hardware.camera.offlinecamera.IOfflineCameraSession"
#define D_CALLBACK "vendor.qti.hardware.camera.offlinecamera.IOfflineCameraCallback"
#define HASH "d67e971e13a6b0b4af5c00bf84b749b8ddbf498e"

#define FMT_RAW16 0x20
#define FMT_YUV 0x23
#define USAGE_CPU_RW 0x33ULL            /* CPU read/write often */
#define USAGE_CAMERA_READ 0x40000ULL    /* GRALLOC_USAGE_HW_CAMERA_READ */
#define USAGE_CAMERA_WRITE 0x20000ULL   /* GRALLOC_USAGE_HW_CAMERA_WRITE */

static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_cond = PTHREAD_COND_INITIALIZER;
static int g_results = 0, g_notifies = 0;

static void msg(const char *fmt, ...) __attribute__((format(printf, 1, 2)));
static void msg(const char *fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    vprintf(fmt, ap);
    va_end(ap);
    printf("\n");
    fflush(stdout);
}

/* ---------- parcelable: intestazione con la dimensione ---------- */
static int32_t begin(AParcel *p) {
    int32_t s = AParcel_getDataPosition(p);
    AParcel_writeInt32(p, 0);
    return s;
}
static void end(AParcel *p, int32_t s) {
    int32_t e = AParcel_getDataPosition(p);
    AParcel_setDataPosition(p, s);
    AParcel_writeInt32(p, e - s);
    AParcel_setDataPosition(p, e);
}

/* CameraMetadata { byte[] metadata } con un camera_metadata_t vuoto. */
static void write_empty_metadata(AParcel *p) {
    uint32_t h[12] = {48, 1, 0, 0, 0, 48, 0, 0, 48, 0, 0xffffffff, 0xffffffff};
    int32_t s = begin(p);
    AParcel_writeByteArray(p, (const int8_t *)h, sizeof h);
    end(p, s);
}

/* android.hardware.camera.device.Stream (V3) */
static void write_stream(AParcel *p, int id, int type, int w, int h, int fmt, uint64_t usage, const char *phys) {
    int32_t s = begin(p);
    AParcel_writeInt32(p, id);
    AParcel_writeInt32(p, type);
    AParcel_writeInt32(p, w);
    AParcel_writeInt32(p, h);
    AParcel_writeInt32(p, fmt);
    AParcel_writeInt64(p, (int64_t)usage);
    AParcel_writeInt32(p, 0);  /* dataSpace */
    AParcel_writeInt32(p, 0);  /* rotation */
    AParcel_writeString(p, phys, (int32_t)strlen(phys));
    AParcel_writeInt32(p, 0);  /* bufferSize */
    AParcel_writeInt32(p, -1); /* groupId */
    int32_t modes[1] = {0};
    AParcel_writeInt32Array(p, modes, 1); /* sensorPixelModesUsed */
    AParcel_writeInt64(p, 1);  /* dynamicRangeProfile STANDARD */
    AParcel_writeInt64(p, 0);  /* useCase DEFAULT */
    AParcel_writeInt32(p, -1); /* colorSpace */
    end(p, s);
}

/* NativeHandle { ParcelFileDescriptor[] fds; int[] ints } */
static void write_native_handle(AParcel *p, const native_handle_t *h) {
    int32_t s = begin(p);
    if (!h) {
        AParcel_writeInt32(p, 0);
        AParcel_writeInt32Array(p, NULL, 0);
    } else {
        AParcel_writeInt32(p, h->numFds);
        for (int i = 0; i < h->numFds; i++) AParcel_writeParcelFileDescriptor(p, h->data[i]);
        AParcel_writeInt32Array(p, h->data + h->numFds, h->numInts);
    }
    end(p, s);
}

/* StreamBuffer { int streamId; long bufferId; NativeHandle buffer; int status; NativeHandle acquire; NativeHandle release } */
static void write_stream_buffer(AParcel *p, int stream, int64_t id, const native_handle_t *h) {
    int32_t s = begin(p);
    AParcel_writeInt32(p, stream);
    AParcel_writeInt64(p, id);
    AParcel_writeInt32(p, 1);
    write_native_handle(p, h);
    AParcel_writeInt32(p, 0); /* BufferStatus OK */
    AParcel_writeInt32(p, 1);
    write_native_handle(p, NULL);
    AParcel_writeInt32(p, 1);
    write_native_handle(p, NULL);
    end(p, s);
}

/* OfflineFrameInfo { StreamBuffer[] buffers; int frameNumber; CameraMetadata settings } */
static void write_frame_info(AParcel *p, int stream, int64_t id, const native_handle_t *h, int frame) {
    int32_t s = begin(p);
    AParcel_writeInt32(p, 1);
    AParcel_writeInt32(p, 1);
    write_stream_buffer(p, stream, id, h);
    AParcel_writeInt32(p, frame);
    AParcel_writeInt32(p, 1);
    write_empty_metadata(p);
    end(p, s);
}

/* ---------- classi binder ---------- */
static void *on_create(void *args) { return args; }
static void on_destroy(void *ud) { (void)ud; }
static binder_status_t client_tx(AIBinder *b, transaction_code_t c, const AParcel *in, AParcel *out) {
    (void)b; (void)c; (void)in; (void)out;
    return STATUS_UNKNOWN_TRANSACTION;
}

static binder_status_t callback_tx(AIBinder *b, transaction_code_t code, const AParcel *in, AParcel *out) {
    (void)b;
    AStatus *ok = AStatus_newOk();
    if (code == 0xffffff) {
        AParcel_writeStatusHeader(out, ok);
        AParcel_writeInt32(out, 3);
    } else if (code == 0xfffffe) {
        AParcel_writeStatusHeader(out, ok);
        AParcel_writeString(out, HASH, (int32_t)strlen(HASH));
    } else {
        msg("callback dal servizio: codice %u, %d byte", code, AParcel_getDataSize(in));
        AParcel_writeStatusHeader(out, ok);
        if (code == 3) { /* requestStreamBuffers -> int stato, array vuoto */
            AParcel_writeInt32(out, 1);
            AParcel_writeInt32(out, 0);
        }
        pthread_mutex_lock(&g_lock);
        if (code == 2) g_results++;
        if (code == 1) g_notifies++;
        pthread_cond_broadcast(&g_cond);
        pthread_mutex_unlock(&g_lock);
    }
    AStatus_delete(ok);
    return STATUS_OK;
}

static int status_of(const AParcel *reply, const char *what) {
    AStatus *st = NULL;
    binder_status_t r = AParcel_readStatusHeader(reply, &st);
    int ok = r == STATUS_OK && st && AStatus_isOk(st);
    if (!ok) {
        msg("%s: errore (trasporto %d, eccezione %d, specifico %d) %s", what, r, st ? AStatus_getExceptionCode(st) : 0,
            st ? AStatus_getServiceSpecificError(st) : 0, st && AStatus_getMessage(st) ? AStatus_getMessage(st) : "");
    }
    if (st) AStatus_delete(st);
    return ok;
}

static AHardwareBuffer *alloc(int w, int h, int fmt, uint64_t usage) {
    AHardwareBuffer_Desc d = {.width = (uint32_t)w, .height = (uint32_t)h, .layers = 1, .format = (uint32_t)fmt, .usage = usage};
    AHardwareBuffer *b = NULL;
    int r = AHardwareBuffer_allocate(&d, &b);
    if (r != 0) {
        msg("allocazione buffer %dx%d formato 0x%x fallita: %d", w, h, fmt, r);
        return NULL;
    }
    AHardwareBuffer_describe(b, &d);
    msg("buffer %dx%d formato 0x%x stride %u", w, h, fmt, d.stride);
    return b;
}

int main(int argc, char **argv) {
    int mode = 1, camera = 2, w = 4096, h = 3072;
    const char *in_file = NULL, *out_dir = "/data/adb/offline_out", *proc = "com.oplus.camera";
    for (int i = 1; i < argc; i++) {
        char *eq = strchr(argv[i], '=');
        if (!eq) continue;
        *eq = 0;
        const char *k = argv[i], *v = eq + 1;
        if (!strcmp(k, "mode")) mode = (int)strtol(v, NULL, 0);
        else if (!strcmp(k, "camera")) camera = atoi(v);
        else if (!strcmp(k, "w")) w = atoi(v);
        else if (!strcmp(k, "h")) h = atoi(v);
        else if (!strcmp(k, "in")) in_file = v;
        else if (!strcmp(k, "out")) out_dir = v;
        else if (!strcmp(k, "proc")) proc = v;
    }
    mkdir(out_dir, 0755);
    msg("modo %d, camera %d, %dx%d, ingresso %s", mode, camera, w, h, in_file ? in_file : "(motivo di prova)");

    ABinderProcess_setThreadPoolMaxThreadCount(2);
    ABinderProcess_startThreadPool();

    AIBinder_Class *c_service = AIBinder_Class_define(D_SERVICE, on_create, on_destroy, client_tx);
    AIBinder_Class *c_session = AIBinder_Class_define(D_SESSION, on_create, on_destroy, client_tx);
    AIBinder_Class *c_callback = AIBinder_Class_define(D_CALLBACK, on_create, on_destroy, callback_tx);

    AIBinder *svc = AServiceManager_checkService(SERVICE);
    if (!svc) { msg("servizio non trovato"); return 1; }
    AIBinder_associateClass(svc, c_service);

    AIBinder *cb = AIBinder_new(c_callback, NULL);
    AIBinder_markVintfStability(cb);

    /* buffer */
    AHardwareBuffer *bin = alloc(w, h, FMT_RAW16, USAGE_CPU_RW | USAGE_CAMERA_READ);
    AHardwareBuffer *bout = alloc(w, h, FMT_YUV, USAGE_CPU_RW | USAGE_CAMERA_WRITE);
    if (!bin || !bout) return 1;
    {
        AHardwareBuffer_Desc d;
        AHardwareBuffer_describe(bin, &d);
        uint16_t *px = NULL;
        if (AHardwareBuffer_lock(bin, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, NULL, (void **)&px) != 0) {
            msg("lock ingresso fallito");
            return 1;
        }
        FILE *f = in_file ? fopen(in_file, "rb") : NULL;
        for (int y = 0; y < h; y++) {
            uint16_t *row = px + (size_t)y * d.stride;
            if (f) {
                if (fread(row, 2, (size_t)w, f) != (size_t)w) { msg("file RAW troppo corto alla riga %d", y); break; }
            } else {
                for (int x = 0; x < w; x++) row[x] = (uint16_t)(64 + ((x * 900) / w) + ((y * 300) / h));
            }
        }
        if (f) fclose(f);
        AHardwareBuffer_unlock(bin, NULL);
    }
    const native_handle_t *hin = AHardwareBuffer_getNativeHandle(bin);
    const native_handle_t *hout = AHardwareBuffer_getNativeHandle(bout);
    msg("handle ingresso: %d fd, %d int; uscita: %d fd, %d int", hin->numFds, hin->numInts, hout->numFds, hout->numInts);

    /* 4: openOfflineSeesion(String, callback) */
    AIBinder *session = NULL;
    {
        AParcel *d = NULL, *r = NULL;
        AIBinder_prepareTransaction(svc, &d);
        const char *name = "euthopiar_native";
        AParcel_writeString(d, name, (int32_t)strlen(name));
        AParcel_writeStrongBinder(d, cb);
        binder_status_t t = AIBinder_transact(svc, 4, &d, &r, 0);
        if (t != STATUS_OK) { msg("apertura: trasporto %d", t); return 1; }
        if (!status_of(r, "apertura")) return 1;
        AParcel_readStrongBinder(r, &session);
        AParcel_delete(r);
    }
    if (!session) { msg("nessuna sessione"); return 1; }
    AIBinder_associateClass(session, c_session);
    msg("sessione aperta");

    /* 1: configureOfflineSession(OfflineSessionConfigureInfo) */
    {
        char phys[8];
        snprintf(phys, sizeof phys, "%d", camera);
        AParcel *d = NULL, *r = NULL;
        AIBinder_prepareTransaction(session, &d);
        AParcel_writeInt32(d, 1);
        int32_t s = begin(d);
        AParcel_writeString(d, proc, (int32_t)strlen(proc));
        AParcel_writeInt32(d, 2);
        AParcel_writeInt32(d, 1);
        write_stream(d, 0, 1, w, h, FMT_RAW16, USAGE_CAMERA_READ, phys);
        AParcel_writeInt32(d, 1);
        write_stream(d, 1, 0, w, h, FMT_YUV, USAGE_CAMERA_WRITE, phys);
        AParcel_writeInt32(d, mode);
        AParcel_writeInt32(d, 1);
        write_empty_metadata(d);
        AParcel_writeInt32(d, camera);
        end(d, s);
        binder_status_t t = AIBinder_transact(session, 1, &d, &r, 0);
        int ok = t == STATUS_OK && status_of(r, "configurazione");
        msg("configurazione: trasporto %d, %s", t, ok ? "ok" : "rifiutata");
        if (r) AParcel_delete(r);
    }

    /* 2: processOfflineRequest(OfflineRequestInfo[]) -> int */
    {
        AParcel *d = NULL, *r = NULL;
        AIBinder_prepareTransaction(session, &d);
        AParcel_writeInt32(d, 1);  /* un solo OfflineRequestInfo */
        AParcel_writeInt32(d, 1);
        int32_t s = begin(d);
        AParcel_writeInt32(d, 1);  /* frameNumber */
        AParcel_writeInt32(d, 1);  /* inputs: 1 */
        AParcel_writeInt32(d, 1);
        write_frame_info(d, 0, 1, hin, 1);
        AParcel_writeInt32(d, 1);  /* output */
        write_frame_info(d, 1, 2, hout, 1);
        end(d, s);
        binder_status_t t = AIBinder_transact(session, 2, &d, &r, 0);
        int32_t ret = -999;
        int ok = t == STATUS_OK && status_of(r, "richiesta");
        if (ok) AParcel_readInt32(r, &ret);
        msg("richiesta: trasporto %d, %s, ritorno %d", t, ok ? "inviata" : "rifiutata", ret);
        if (r) AParcel_delete(r);
    }

    /* attesa del risultato (max 5 s) */
    {
        struct timespec ts;
        clock_gettime(CLOCK_REALTIME, &ts);
        ts.tv_sec += 5;
        pthread_mutex_lock(&g_lock);
        while (g_results == 0) {
            if (pthread_cond_timedwait(&g_cond, &g_lock, &ts) != 0) break;
        }
        msg("risultati ricevuti: %d, notifiche: %d", g_results, g_notifies);
        pthread_mutex_unlock(&g_lock);
    }

    /* salva l'uscita YUV (anche se vuota, per controllo) */
    {
        AHardwareBuffer_Planes planes;
        if (AHardwareBuffer_lockPlanes(bout, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, NULL, &planes) == 0) {
            char path[512];
            snprintf(path, sizeof path, "%s/uscita_mode%d_%dx%d.nv", out_dir, mode, w, h);
            FILE *f = fopen(path, "wb");
            long nonzero = 0;
            for (int y = 0; y < h && f; y++) {
                uint8_t *row = (uint8_t *)planes.planes[0].data + (size_t)y * planes.planes[0].rowStride;
                fwrite(row, 1, (size_t)w, f);
                for (int x = 0; x < w; x += 64) nonzero += row[x] != 0;
            }
            for (int y = 0; y < h / 2 && f; y++) {
                for (int x = 0; x < w / 2; x++) {
                    uint8_t *u = (uint8_t *)planes.planes[1].data + (size_t)y * planes.planes[1].rowStride + (size_t)x * planes.planes[1].pixelStride;
                    uint8_t *v = (uint8_t *)planes.planes[2].data + (size_t)y * planes.planes[2].rowStride + (size_t)x * planes.planes[2].pixelStride;
                    fputc(*u, f);
                    fputc(*v, f);
                }
            }
            if (f) fclose(f);
            AHardwareBuffer_unlock(bout, NULL);
            msg("uscita salvata in %s (campioni Y non zero: %ld) — formato NV12 (Y poi UV)", path, nonzero);
        } else {
            msg("lock uscita fallito");
        }
    }

    /* 3: closeOfflineSession */
    {
        AParcel *d = NULL, *r = NULL;
        AIBinder_prepareTransaction(session, &d);
        binder_status_t t = AIBinder_transact(session, 3, &d, &r, 0);
        msg("chiusura: trasporto %d", t);
        if (r) AParcel_delete(r);
    }
    usleep(300000);
    return 0;
}
