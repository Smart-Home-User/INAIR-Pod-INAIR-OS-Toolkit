#define _GNU_SOURCE
#include <jni.h>
#include <fcntl.h>
#include <linux/memfd.h>
#include <sys/syscall.h>
#include <unistd.h>

JNIEXPORT jint JNICALL Java_app_inairos_toolkit_ShizukuPackageInstall_createAnonymous(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return (jint)syscall(__NR_memfd_create, "toolkit-apk", MFD_CLOEXEC | MFD_ALLOW_SEALING);
}

JNIEXPORT jboolean JNICALL Java_app_inairos_toolkit_ShizukuPackageInstall_seal(JNIEnv *env, jclass cls, jint fd) {
    (void)env;
    (void)cls;
    const int seals = F_SEAL_WRITE | F_SEAL_GROW | F_SEAL_SHRINK | F_SEAL_SEAL;
    return fcntl(fd, F_ADD_SEALS, seals) == 0 ? JNI_TRUE : JNI_FALSE;
}
