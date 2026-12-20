// USB Camera page: isochronous UVC streaming on the file descriptor of Android's own
// UsbDeviceConnection (the app already holds USB permission and has claimed the interfaces in
// Java). Frames are YUY2; each complete frame is converted to RGBA straight into the video layer
// the helper handed over. The latest frame is kept for photos, and copied to a recording tap
// while a video is being recorded (cropped and scaled up to the zoom the Pod screen shows).
// No libusb; plain usbfs ioctls.

#include <android/bitmap.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <errno.h>
#include <jni.h>
#include <linux/usbdevice_fs.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <time.h>

// Small transfers: usbfs copies each isochronous transfer through one contiguous kernel
// buffer, and on the Pod a 32 x 3072-byte (96 KB) one failed with ENOMEM. 8 packets (24 KB,
// 1 ms at high speed) stays within the kernel's cheap allocation sizes; 24 of them keep 24 ms
// in flight. If memory runs short after MIN_URBS, the stream goes on with those.
#define URB_COUNT 24
#define PACKETS_PER_URB 8
#define MIN_URBS 4
#define MAX_PACKET 49152

enum { ERR_NONE = 0, ERR_GONE = -1, ERR_SUBMIT = -2, ERR_REAP = -3 };
// Why the last start returned 0, for the camera page: bad arguments, no memory, no reader thread.
enum { START_OK = 0, START_BAD_ARGS = 1, START_NO_MEMORY = 2, START_NO_THREAD = 3 };
static atomic_int last_start_problem;

// Recording tap: the newest frame, double-buffered for its one reader (the recorder thread).
// The stream and the recorder each hold a reference, so either side can finish first.
typedef struct {
    pthread_mutex_t lock;
    pthread_cond_t ready;
    unsigned char *front, *back;
    // The zoom crop {x, y, width, height} each buffer was delivered with.
    int front_crop[4], back_crop[4];
    size_t bytes;
    int width, height, count, closed, abandoned, refs;
    // What the recorder gets: the frame size, or a round video's square (black outside the circle).
    int out_width, out_height, round;
} Tap;

static void tap_unref(Tap *t) {
    pthread_mutex_lock(&t->lock);
    int left = --t->refs;
    pthread_mutex_unlock(&t->lock);
    if (left > 0) return;
    pthread_cond_destroy(&t->ready);
    pthread_mutex_destroy(&t->lock);
    free(t->front);
    free(t->back);
    free(t);
}

typedef struct {
    int fd, endpoint, packet, width, height;
    size_t frame_bytes;
    struct usbdevfs_urb *urbs[URB_COUNT];
    unsigned char *buffers[URB_COUNT];
    pthread_t thread;
    int thread_started;
    atomic_int running, outstanding, frames, error, window_failed, sys_errno;
    pthread_mutex_t urb_lock, frame_lock;
    ANativeWindow *window;
    unsigned char *assembly, *last;
    Tap *tap; // Guarded by frame_lock.
    int crop[4]; // Zoom crop for recordings {x, y, width, height}; guarded by frame_lock.
    size_t filled;
    int fid, bad, have_last;
} Stream;

static inline unsigned char clamp(int value) {
    return (unsigned char) (value < 0 ? 0 : value > 255 ? 255 : value);
}

// BT.601 limited range YUY2 (Y0 U Y1 V) to RGBA bytes.
static void convert(const unsigned char *yuyv, unsigned char *rgba, int stride_pixels, int width, int height) {
    for (int y = 0; y < height; y++) {
        const unsigned char *in = yuyv + (size_t) y * width * 2;
        unsigned char *out = rgba + (size_t) y * stride_pixels * 4;
        for (int x = 0; x + 1 < width; x += 2, in += 4, out += 8) {
            int d = in[1] - 128, e = in[3] - 128;
            int rv = 409 * e + 128, gv = -100 * d - 208 * e + 128, bv = 516 * d + 128;
            int c0 = 298 * (in[0] - 16), c1 = 298 * (in[2] - 16);
            out[0] = clamp((c0 + rv) >> 8); out[1] = clamp((c0 + gv) >> 8); out[2] = clamp((c0 + bv) >> 8); out[3] = 255;
            out[4] = clamp((c1 + rv) >> 8); out[5] = clamp((c1 + gv) >> 8); out[6] = clamp((c1 + bv) >> 8); out[7] = 255;
        }
    }
}

// Called with frame_lock held: the stream lets go of its tap (the recorder may still be reading).
static void detach_tap(Stream *s) {
    Tap *t = s->tap;
    if (t == NULL) return;
    s->tap = NULL;
    pthread_mutex_lock(&t->lock);
    t->closed = 1;
    pthread_cond_broadcast(&t->ready);
    pthread_mutex_unlock(&t->lock);
    tap_unref(t);
}

static void deliver(Stream *s) {
    pthread_mutex_lock(&s->frame_lock);
    unsigned char *done = s->assembly;
    s->assembly = s->last;
    s->last = done;
    s->have_last = 1;
    Tap *tap = s->tap;
    if (tap != NULL) {
        pthread_mutex_lock(&tap->lock);
        int abandoned = tap->abandoned;
        if (!abandoned) {
            memcpy(tap->front, s->last, tap->bytes);
            memcpy(tap->front_crop, s->crop, sizeof(s->crop));
            tap->count++;
            pthread_cond_broadcast(&tap->ready);
        }
        pthread_mutex_unlock(&tap->lock);
        if (abandoned) detach_tap(s);
    }
    if (s->window != NULL) {
        ANativeWindow_Buffer buffer;
        if (ANativeWindow_lock(s->window, &buffer, NULL) == 0) {
            if (buffer.width >= s->width && buffer.height >= s->height)
                convert(s->last, (unsigned char *) buffer.bits, buffer.stride, s->width, s->height);
            ANativeWindow_unlockAndPost(s->window);
        } else {
            atomic_store(&s->window_failed, 1);
        }
    }
    pthread_mutex_unlock(&s->frame_lock);
    atomic_fetch_add(&s->frames, 1);
}

static void finish(Stream *s) {
    if (!s->bad && s->filled == s->frame_bytes) deliver(s);
    s->filled = 0;
    s->bad = 0;
}

// One isochronous packet: a UVC payload header, then image bytes.
static void payload(Stream *s, const unsigned char *data, int length) {
    if (length < 2) return;
    int header = data[0];
    if (header < 2 || header > length) return;
    int flags = data[1];
    int fid = flags & 0x01;
    if (s->fid >= 0 && fid != s->fid) finish(s);
    s->fid = fid;
    if (flags & 0x40) s->bad = 1;
    size_t bytes = (size_t) (length - header);
    if (bytes > 0) {
        if (s->filled + bytes <= s->frame_bytes) {
            memcpy(s->assembly + s->filled, data + header, bytes);
            s->filled += bytes;
        } else {
            s->bad = 1;
        }
    }
    if (flags & 0x02) finish(s);
}

static int submit(Stream *s, int index) {
    struct usbdevfs_urb *urb = s->urbs[index];
    memset(urb, 0, sizeof(*urb) + PACKETS_PER_URB * sizeof(struct usbdevfs_iso_packet_desc));
    urb->type = USBDEVFS_URB_TYPE_ISO;
    urb->endpoint = (unsigned char) s->endpoint;
    urb->flags = USBDEVFS_URB_ISO_ASAP;
    urb->buffer = s->buffers[index];
    urb->buffer_length = s->packet * PACKETS_PER_URB;
    urb->number_of_packets = PACKETS_PER_URB;
    urb->usercontext = (void *) (intptr_t) index;
    for (int i = 0; i < PACKETS_PER_URB; i++) urb->iso_frame_desc[i].length = (unsigned int) s->packet;
    if (ioctl(s->fd, USBDEVFS_SUBMITURB, urb) < 0) return -1;
    atomic_fetch_add(&s->outstanding, 1);
    return 0;
}

static void *reap_loop(void *argument) {
    Stream *s = (Stream *) argument;
    while (atomic_load(&s->running) || atomic_load(&s->outstanding) > 0) {
        struct usbdevfs_urb *urb = NULL;
        if (ioctl(s->fd, USBDEVFS_REAPURB, &urb) < 0) {
            if (errno == EINTR) continue;
            atomic_store(&s->sys_errno, errno);
            atomic_store(&s->error, errno == ENODEV ? ERR_GONE : ERR_REAP);
            atomic_store(&s->running, 0);
            break;
        }
        atomic_fetch_sub(&s->outstanding, 1);
        int index = (int) (intptr_t) urb->usercontext;
        if (index < 0 || index >= URB_COUNT || urb != s->urbs[index]) continue;
        if (atomic_load(&s->running) && urb->status == 0) {
            const unsigned char *base = s->buffers[index];
            for (int i = 0; i < urb->number_of_packets; i++) {
                if (urb->iso_frame_desc[i].status != 0) continue;
                payload(s, base + (size_t) i * s->packet, (int) urb->iso_frame_desc[i].actual_length);
            }
        }
        pthread_mutex_lock(&s->urb_lock);
        if (atomic_load(&s->running) && submit(s, index) != 0
                && !(errno == ENOMEM && atomic_load(&s->outstanding) >= MIN_URBS)) {
            atomic_store(&s->sys_errno, errno);
            atomic_store(&s->error, errno == ENODEV ? ERR_GONE : ERR_SUBMIT);
            atomic_store(&s->running, 0);
        }
        pthread_mutex_unlock(&s->urb_lock);
    }
    return NULL;
}

static void stop_urbs(Stream *s) {
    pthread_mutex_lock(&s->urb_lock);
    atomic_store(&s->running, 0);
    for (int i = 0; i < URB_COUNT; i++) {
        if (s->urbs[i] != NULL) ioctl(s->fd, USBDEVFS_DISCARDURB, s->urbs[i]);
    }
    pthread_mutex_unlock(&s->urb_lock);
}

static void set_window(Stream *s, JNIEnv *env, jobject surface) {
    pthread_mutex_lock(&s->frame_lock);
    if (s->window != NULL) ANativeWindow_release(s->window);
    s->window = surface == NULL ? NULL : ANativeWindow_fromSurface(env, surface);
    if (s->window != NULL
            && ANativeWindow_setBuffersGeometry(s->window, s->width, s->height, WINDOW_FORMAT_RGBA_8888) != 0) {
        ANativeWindow_release(s->window);
        s->window = NULL;
    }
    atomic_store(&s->window_failed, s->window == NULL ? 1 : 0);
    pthread_mutex_unlock(&s->frame_lock);
}

static void destroy(Stream *s) {
    // Buffers the kernel may still own (device gone mid-transfer) are leaked rather than freed.
    if (atomic_load(&s->outstanding) == 0) {
        for (int i = 0; i < URB_COUNT; i++) { free(s->urbs[i]); free(s->buffers[i]); }
    }
    pthread_mutex_lock(&s->frame_lock);
    if (s->window != NULL) ANativeWindow_release(s->window);
    s->window = NULL;
    detach_tap(s);
    pthread_mutex_unlock(&s->frame_lock);
    free(s->assembly);
    free(s->last);
    pthread_mutex_destroy(&s->urb_lock);
    pthread_mutex_destroy(&s->frame_lock);
    free(s);
}

JNIEXPORT jlong JNICALL
Java_app_inairos_toolkit_UvcStream_start(JNIEnv *env, jclass type, jint fd, jint endpoint,
        jint packet, jint width, jint height, jobject surface) {
    (void) type;
    if (fd < 0 || (endpoint & 0x80) == 0 || packet <= 0 || packet > MAX_PACKET
            || width <= 0 || height <= 0 || width > 4096 || height > 4096 || (width & 1)) {
        atomic_store(&last_start_problem, START_BAD_ARGS);
        return 0;
    }
    Stream *s = (Stream *) calloc(1, sizeof(Stream));
    if (s == NULL) { atomic_store(&last_start_problem, START_NO_MEMORY); return 0; }
    s->fd = fd; s->endpoint = endpoint; s->packet = packet; s->width = width; s->height = height;
    s->frame_bytes = (size_t) width * height * 2;
    s->fid = -1;
    s->crop[2] = width; s->crop[3] = height;
    pthread_mutex_init(&s->urb_lock, NULL);
    pthread_mutex_init(&s->frame_lock, NULL);
    s->assembly = (unsigned char *) malloc(s->frame_bytes);
    s->last = (unsigned char *) malloc(s->frame_bytes);
    int ok = s->assembly != NULL && s->last != NULL;
    for (int i = 0; ok && i < URB_COUNT; i++) {
        s->urbs[i] = (struct usbdevfs_urb *) calloc(1, sizeof(struct usbdevfs_urb)
                + PACKETS_PER_URB * sizeof(struct usbdevfs_iso_packet_desc));
        s->buffers[i] = (unsigned char *) malloc((size_t) packet * PACKETS_PER_URB);
        ok = s->urbs[i] != NULL && s->buffers[i] != NULL;
    }
    if (!ok) { destroy(s); atomic_store(&last_start_problem, START_NO_MEMORY); return 0; }
    set_window(s, env, surface);
    atomic_store(&s->running, 1);
    for (int i = 0; i < URB_COUNT; i++) {
        if (submit(s, i) != 0) {
            if (errno == ENOMEM && i >= MIN_URBS) break; // Enough in flight; carry on with those.
            atomic_store(&s->sys_errno, errno);
            atomic_store(&s->error, errno == ENODEV ? ERR_GONE : ERR_SUBMIT);
            stop_urbs(s);
            break;
        }
    }
    if (pthread_create(&s->thread, NULL, reap_loop, s) != 0) {
        // No reader thread: discard and collect the submitted transfers here, then free everything.
        stop_urbs(s);
        reap_loop(s);
        destroy(s);
        atomic_store(&last_start_problem, START_NO_THREAD);
        return 0;
    }
    s->thread_started = 1;
    atomic_store(&last_start_problem, START_OK);
    return (jlong) (intptr_t) s;
}

JNIEXPORT void JNICALL
Java_app_inairos_toolkit_UvcStream_setSurface(JNIEnv *env, jclass type, jlong handle, jobject surface) {
    (void) type;
    Stream *s = (Stream *) (intptr_t) handle;
    if (s != NULL) set_window(s, env, surface);
}

/** The part of each frame recordings keep (the screen's zoom); the full frame when out of range. */
JNIEXPORT void JNICALL
Java_app_inairos_toolkit_UvcStream_zoom(JNIEnv *env, jclass type, jlong handle, jint x, jint y,
        jint width, jint height) {
    (void) env; (void) type;
    Stream *s = (Stream *) (intptr_t) handle;
    if (s == NULL) return;
    int valid = x >= 0 && y >= 0 && width >= 2 && height >= 2
            && x <= s->width - width && y <= s->height - height;
    pthread_mutex_lock(&s->frame_lock);
    s->crop[0] = valid ? x : 0; s->crop[1] = valid ? y : 0;
    s->crop[2] = valid ? width : s->width; s->crop[3] = valid ? height : s->height;
    pthread_mutex_unlock(&s->frame_lock);
}

/** {frames delivered, error, video layer failed, errno of the failure}. */
JNIEXPORT jintArray JNICALL
Java_app_inairos_toolkit_UvcStream_stats(JNIEnv *env, jclass type, jlong handle) {
    (void) type;
    Stream *s = (Stream *) (intptr_t) handle;
    jint values[4] = {0, ERR_SUBMIT, 1, 0};
    if (s != NULL) {
        values[0] = atomic_load(&s->frames);
        values[1] = atomic_load(&s->error);
        values[2] = atomic_load(&s->window_failed);
        values[3] = atomic_load(&s->sys_errno);
    }
    jintArray result = (*env)->NewIntArray(env, 4);
    if (result != NULL) (*env)->SetIntArrayRegion(env, result, 0, 4, values);
    return result;
}

/** Why the last start returned 0 (the START_ values). */
JNIEXPORT jint JNICALL
Java_app_inairos_toolkit_UvcStream_lastStartProblem(JNIEnv *env, jclass type) {
    (void) env; (void) type;
    return atomic_load(&last_start_problem);
}

/** Copies the latest complete frame into an RGBA_8888 bitmap of the stream's size. */
JNIEXPORT jboolean JNICALL
Java_app_inairos_toolkit_UvcStream_snapshot(JNIEnv *env, jclass type, jlong handle, jobject bitmap) {
    (void) type;
    Stream *s = (Stream *) (intptr_t) handle;
    if (s == NULL || bitmap == NULL) return JNI_FALSE;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS
            || info.format != ANDROID_BITMAP_FORMAT_RGBA_8888
            || (int) info.width != s->width || (int) info.height != s->height || info.stride % 4 != 0) return JNI_FALSE;
    void *pixels = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
    jboolean copied = JNI_FALSE;
    pthread_mutex_lock(&s->frame_lock);
    if (s->have_last) {
        convert(s->last, (unsigned char *) pixels, (int) (info.stride / 4), s->width, s->height);
        copied = JNI_TRUE;
    }
    pthread_mutex_unlock(&s->frame_lock);
    AndroidBitmap_unlockPixels(env, bitmap);
    return copied;
}

JNIEXPORT void JNICALL
Java_app_inairos_toolkit_UvcStream_stop(JNIEnv *env, jclass type, jlong handle) {
    (void) env; (void) type;
    Stream *s = (Stream *) (intptr_t) handle;
    if (s == NULL) return;
    stop_urbs(s);
    if (s->thread_started) pthread_join(s->thread, NULL);
    destroy(s);
}

// Planar 4:2:0 for the video encoder: luma as is, chroma averaged over each pair of rows.
static void to_yuv420(const unsigned char *yuyv, int width, int height, unsigned char *y_plane, int y_row,
        unsigned char *u_plane, unsigned char *v_plane, int uv_row, int uv_pixel) {
    for (int row = 0; row < height; row++) {
        const unsigned char *in = yuyv + (size_t) row * width * 2;
        unsigned char *out = y_plane + (size_t) row * y_row;
        for (int x = 0; x < width; x++) out[x] = in[2 * x];
    }
    for (int row = 0; row < height / 2; row++) {
        const unsigned char *a = yuyv + (size_t) (2 * row) * width * 2, *b = a + (size_t) width * 2;
        unsigned char *u = u_plane + (size_t) row * uv_row, *v = v_plane + (size_t) row * uv_row;
        for (int x = 0; x < width / 2; x++) {
            u[(size_t) x * uv_pixel] = (unsigned char) ((a[4 * x + 1] + b[4 * x + 1] + 1) >> 1);
            v[(size_t) x * uv_pixel] = (unsigned char) ((a[4 * x + 3] + b[4 * x + 3] + 1) >> 1);
        }
    }
}

// Source position (1/256 px) of output sample i when [start, start + size) fills [0, out).
static int source_at(int i, int start, int size, int out, int limit) {
    long long v = ((long long) (2 * i + 1) * size * 128) / out - 128 + (long long) start * 256;
    if (v < 0) v = 0;
    if (v > (long long) (limit - 1) * 256) v = (long long) (limit - 1) * 256;
    return (int) v;
}

// to_yuv420 for a zoomed or round recording: the crop scaled to out_width x out_height, luma
// bilinear, chroma from the nearest pair.
static int to_yuv420_crop(const unsigned char *yuyv, int width, int height, const int *crop,
        int out_width, int out_height,
        unsigned char *y_plane, int y_row, unsigned char *u_plane, unsigned char *v_plane, int uv_row, int uv_pixel) {
    int *columns = (int *) malloc(sizeof(int) * (size_t) out_width);
    if (columns == NULL) return 0;
    for (int x = 0; x < out_width; x++) columns[x] = source_at(x, crop[0], crop[2], out_width, width);
    for (int row = 0; row < out_height; row++) {
        int sy = source_at(row, crop[1], crop[3], out_height, height), y0 = sy >> 8, fy = sy & 255;
        int y1 = y0 + 1 < height ? y0 + 1 : y0;
        const unsigned char *a = yuyv + (size_t) y0 * width * 2, *b = yuyv + (size_t) y1 * width * 2;
        unsigned char *out = y_plane + (size_t) row * y_row;
        for (int x = 0; x < out_width; x++) {
            int sx = columns[x], x0 = sx >> 8, fx = sx & 255, x1 = x0 + 1 < width ? x0 + 1 : x0;
            int top = a[2 * x0] * (256 - fx) + a[2 * x1] * fx, bottom = b[2 * x0] * (256 - fx) + b[2 * x1] * fx;
            out[x] = (unsigned char) ((top * (256 - fy) + bottom * fy + 32768) >> 16);
        }
    }
    for (int row = 0; row < out_height / 2; row++) {
        int sy = (source_at(2 * row, crop[1], crop[3], out_height, height) + 128) >> 8;
        const unsigned char *in = yuyv + (size_t) sy * width * 2;
        unsigned char *u = u_plane + (size_t) row * uv_row, *v = v_plane + (size_t) row * uv_row;
        for (int x = 0; x < out_width / 2; x++) {
            int pair = ((columns[2 * x] + 128) >> 8) / 2;
            u[(size_t) x * uv_pixel] = in[4 * pair + 1];
            v[(size_t) x * uv_pixel] = in[4 * pair + 3];
        }
    }
    free(columns);
    return 1;
}

// Blacks out everything outside the circle that fills a side x side picture, with a soft one-pixel
// edge: luma fades to 16 and chroma to 128 (black in the encoder's video range). Distances are in
// half pixels so the sums stay whole numbers: a pixel centre is 2x + 1, the circle's centre side.
static void mask_round(int side, unsigned char *y_plane, int y_row, unsigned char *u_plane, unsigned char *v_plane,
        int uv_row, int uv_pixel) {
    long long inner = (long long) (side - 1) * (side - 1), outer = (long long) (side + 1) * (side + 1);
    long long band = outer - inner;
    for (int row = 0; row < side; row++) {
        long long dy = 2LL * row + 1 - side;
        unsigned char *out = y_plane + (size_t) row * y_row;
        for (int x = 0; x < side; x++) {
            long long dx = 2LL * x + 1 - side, d = dx * dx + dy * dy;
            if (d <= inner) continue;
            out[x] = d >= outer ? 16 : (unsigned char) (16 + (out[x] - 16) * (outer - d) / band);
        }
    }
    // A chroma sample covers 2 x 2 luma pixels, so its edge band is twice as wide.
    int half = side / 2;
    inner = (long long) (side - 2) * (side - 2);
    outer = (long long) (side + 2) * (side + 2);
    band = outer - inner;
    for (int row = 0; row < half; row++) {
        long long dy = 4LL * row + 2 - side;
        unsigned char *u = u_plane + (size_t) row * uv_row, *v = v_plane + (size_t) row * uv_row;
        for (int x = 0; x < half; x++) {
            long long dx = 4LL * x + 2 - side, d = dx * dx + dy * dy;
            if (d <= inner) continue;
            unsigned char *pu = u + (size_t) x * uv_pixel, *pv = v + (size_t) x * uv_pixel;
            if (d >= outer) { *pu = 128; *pv = 128; continue; }
            *pu = (unsigned char) (128 + (*pu - 128) * (outer - d) / band);
            *pv = (unsigned char) (128 + (*pv - 128) * (outer - d) / band);
        }
    }
}

/**
 * Starts copying frames for a recording; 0 if one is already attached, memory is short or the
 * size is wrong. Without round the size must be the frame's; with it, an even square of at least
 * 16 no bigger than the frame's shorter side.
 */
JNIEXPORT jlong JNICALL
Java_app_inairos_toolkit_UvcStream_tapAttach(JNIEnv *env, jclass type, jlong handle, jint out_width, jint out_height,
        jboolean round) {
    (void) env; (void) type;
    Stream *s = (Stream *) (intptr_t) handle;
    if (s == NULL || (s->width & 1) || (s->height & 1)) return 0;
    if (round) {
        int shorter = s->width < s->height ? s->width : s->height;
        if (out_width != out_height || (out_width & 1) || out_width < 16 || out_width > shorter) return 0;
    } else if (out_width != s->width || out_height != s->height) {
        return 0;
    }
    Tap *t = (Tap *) calloc(1, sizeof(Tap));
    if (t == NULL) return 0;
    t->bytes = s->frame_bytes;
    t->width = s->width;
    t->height = s->height;
    t->out_width = out_width;
    t->out_height = out_height;
    t->round = round ? 1 : 0;
    t->front_crop[2] = t->back_crop[2] = s->width;
    t->front_crop[3] = t->back_crop[3] = s->height;
    t->refs = 2;
    t->front = (unsigned char *) malloc(t->bytes);
    t->back = (unsigned char *) malloc(t->bytes);
    pthread_mutex_init(&t->lock, NULL);
    pthread_condattr_t attributes;
    pthread_condattr_init(&attributes);
    pthread_condattr_setclock(&attributes, CLOCK_MONOTONIC);
    pthread_cond_init(&t->ready, &attributes);
    pthread_condattr_destroy(&attributes);
    if (t->front == NULL || t->back == NULL) { t->refs = 1; tap_unref(t); return 0; }
    pthread_mutex_lock(&s->frame_lock);
    if (s->tap != NULL) {
        pthread_mutex_lock(&s->tap->lock);
        int abandoned = s->tap->abandoned;
        pthread_mutex_unlock(&s->tap->lock);
        if (abandoned) detach_tap(s);
    }
    int attached = s->tap == NULL;
    if (attached) s->tap = t;
    pthread_mutex_unlock(&s->frame_lock);
    if (!attached) { t->refs = 1; tap_unref(t); return 0; }
    return (jlong) (intptr_t) t;
}

/**
 * Waits up to timeout_ms for a frame newer than {@code last} and writes it into the encoder's
 * planes. Returns the new frame number, 0 on timeout, -1 once the camera stream has ended, -2 for
 * bad arguments. One reader only (the recorder thread, which holds the tap).
 */
JNIEXPORT jint JNICALL
Java_app_inairos_toolkit_UvcStream_tapCopy(JNIEnv *env, jclass type, jlong handle, jint last, jint timeout_ms,
        jobject y_buffer, jint y_row, jobject u_buffer, jobject v_buffer, jint uv_row, jint uv_pixel) {
    (void) type;
    Tap *t = (Tap *) (intptr_t) handle;
    if (t == NULL || y_buffer == NULL || u_buffer == NULL || v_buffer == NULL) return -2;
    int width = t->width, height = t->height, out_width = t->out_width, out_height = t->out_height;
    if (y_row < out_width || uv_row < out_width / 2 || (uv_pixel != 1 && uv_pixel != 2)) return -2;
    unsigned char *y = (unsigned char *) (*env)->GetDirectBufferAddress(env, y_buffer);
    unsigned char *u = (unsigned char *) (*env)->GetDirectBufferAddress(env, u_buffer);
    unsigned char *v = (unsigned char *) (*env)->GetDirectBufferAddress(env, v_buffer);
    jlong y_room = (*env)->GetDirectBufferCapacity(env, y_buffer);
    jlong u_room = (*env)->GetDirectBufferCapacity(env, u_buffer);
    jlong v_room = (*env)->GetDirectBufferCapacity(env, v_buffer);
    long long y_need = (long long) (out_height - 1) * y_row + out_width;
    long long uv_need = (long long) (out_height / 2 - 1) * uv_row + (long long) (out_width / 2 - 1) * uv_pixel + 1;
    if (y == NULL || u == NULL || v == NULL || y_room < y_need || u_room < uv_need || v_room < uv_need) return -2;
    if (timeout_ms < 0) timeout_ms = 0;
    if (timeout_ms > 1000) timeout_ms = 1000;
    struct timespec deadline;
    clock_gettime(CLOCK_MONOTONIC, &deadline);
    deadline.tv_sec += timeout_ms / 1000;
    deadline.tv_nsec += (long) (timeout_ms % 1000) * 1000000L;
    if (deadline.tv_nsec >= 1000000000L) { deadline.tv_sec++; deadline.tv_nsec -= 1000000000L; }
    pthread_mutex_lock(&t->lock);
    while (t->count == last && !t->closed) {
        if (pthread_cond_timedwait(&t->ready, &t->lock, &deadline) == ETIMEDOUT) break;
    }
    int result;
    if (t->count != last) {
        unsigned char *frame = t->front;
        t->front = t->back;
        t->back = frame;
        int crop[4];
        memcpy(crop, t->front_crop, sizeof(crop));
        memcpy(t->front_crop, t->back_crop, sizeof(crop));
        memcpy(t->back_crop, crop, sizeof(crop));
        result = t->count;
    } else {
        result = t->closed ? -1 : 0;
    }
    pthread_mutex_unlock(&t->lock);
    if (result > 0 && t->round) {
        // The round screen shows the middle square of the zoom crop.
        const int *crop = t->back_crop;
        int side = crop[2] < crop[3] ? crop[2] : crop[3];
        int square[4] = {crop[0] + (crop[2] - side) / 2, crop[1] + (crop[3] - side) / 2, side, side};
        if (!to_yuv420_crop(t->back, width, height, square, out_width, out_height, y, y_row, u, v, uv_row, uv_pixel))
            return 0;
        mask_round(out_width, y, y_row, u, v, uv_row, uv_pixel);
    } else if (result > 0) {
        const int *crop = t->back_crop;
        int full = crop[0] == 0 && crop[1] == 0 && crop[2] == width && crop[3] == height;
        if (full || !to_yuv420_crop(t->back, width, height, crop, width, height, y, y_row, u, v, uv_row, uv_pixel))
            to_yuv420(t->back, width, height, y, y_row, u, v, uv_row, uv_pixel);
    }
    return result;
}

/** The recorder is done with its tap; the stream stops copying at its next frame. */
JNIEXPORT void JNICALL
Java_app_inairos_toolkit_UvcStream_tapRelease(JNIEnv *env, jclass type, jlong handle) {
    (void) env; (void) type;
    Tap *t = (Tap *) (intptr_t) handle;
    if (t == NULL) return;
    pthread_mutex_lock(&t->lock);
    t->abandoned = 1;
    pthread_mutex_unlock(&t->lock);
    tap_unref(t);
}

/** Resets the USB device on an open connection, as if it were replugged (without a power cycle). */
JNIEXPORT jint JNICALL
Java_app_inairos_toolkit_UvcStream_resetDevice(JNIEnv *env, jclass type, jint fd) {
    (void) env; (void) type;
    if (fd < 0) return -1;
    return ioctl(fd, USBDEVFS_RESET, 0) == 0 ? 0 : errno;
}

/** Lets the kernel's own video driver bind the interface again after Toolkit released it. */
JNIEXPORT void JNICALL
Java_app_inairos_toolkit_UvcStream_reattach(JNIEnv *env, jclass type, jint fd, jint interface_number) {
    (void) env; (void) type;
    if (fd < 0 || interface_number < 0) return;
    struct usbdevfs_ioctl command;
    memset(&command, 0, sizeof(command));
    command.ifno = interface_number;
    command.ioctl_code = USBDEVFS_CONNECT;
    command.data = NULL;
    ioctl(fd, USBDEVFS_IOCTL, &command);
}
