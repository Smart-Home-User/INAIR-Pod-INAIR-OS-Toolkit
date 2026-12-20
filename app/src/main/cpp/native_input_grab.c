#include <errno.h>
#include <jni.h>
#include <linux/input.h>
#include <sys/ioctl.h>

static int get_descriptor(JNIEnv *env, jobject descriptor) {
    jclass descriptor_class = (*env)->GetObjectClass(env, descriptor);
    if (descriptor_class == NULL) return -1;

    jfieldID field = (*env)->GetFieldID(env, descriptor_class, "descriptor", "I");
    if (field == NULL) {
        (*env)->ExceptionClear(env);
        field = (*env)->GetFieldID(env, descriptor_class, "fd", "I");
    }
    if (field == NULL) {
        (*env)->ExceptionClear(env);
        return -1;
    }
    return (*env)->GetIntField(env, descriptor, field);
}

JNIEXPORT jint JNICALL
Java_app_inairos_toolkit_NativeInputGrab_setExclusiveNative(
        JNIEnv *env, jclass clazz, jobject descriptor, jboolean exclusive) {
    (void) clazz;
    int fd = get_descriptor(env, descriptor);
    if (fd < 0) return EBADF;
    if (ioctl(fd, EVIOCGRAB, exclusive == JNI_TRUE ? 1 : 0) == 0) return 0;
    return errno;
}
