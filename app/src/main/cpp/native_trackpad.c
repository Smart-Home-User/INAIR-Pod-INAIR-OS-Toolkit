#include <jni.h>
#include <linux/uhid.h>
#include <linux/input.h>
#include <fcntl.h>
#include <unistd.h>
#include <errno.h>
#include <stdint.h>
#include <string.h>

enum { TRACKPAD_REPORT_SIZE = 7, POINTER_COUNT_LIMIT = 512, HELD_COUNT_LIMIT = 768 };

static int write_event(int fd, struct uhid_event *event) {
    ssize_t result;
    do { result=write(fd,event,sizeof(*event)); } while(result<0 && errno==EINTR);
    return result==(ssize_t)sizeof(*event)?0:-1;
}
JNIEXPORT jint JNICALL Java_app_inairos_toolkit_NativeTrackpad_openNative(JNIEnv *env,jclass cls) {
    (void)env; (void)cls;
    int fd=open("/dev/uhid",O_RDWR|O_NONBLOCK|O_CLOEXEC);
    if(fd<0) return -1;
    static const uint8_t desc[]={5,1,9,2,0xa1,1,9,1,0xa1,0,5,9,0x19,1,0x29,3,
        0x15,0,0x25,1,0x95,3,0x75,1,0x81,2,0x95,1,0x75,5,0x81,3,5,1,9,0x30,
        // Signed 16-bit relative X/Y: one coherent report even for fast diagonals.
        9,0x31,0x16,0x01,0x80,0x26,0xff,0x7f,0x75,16,0x95,2,0x81,6,
        // Vertical wheel, then Consumer AC Pan for horizontal scrolling.
        9,0x38,0x15,0x81,0x25,0x7f,0x75,8,0x95,1,0x81,6,
        5,0x0c,0x0a,0x38,0x02,0x95,1,0x81,6,0xc0,0xc0};
    struct uhid_event event={0}; event.type=UHID_CREATE2;
    strcpy((char*)event.u.create2.name,"INAIR Toolkit Trackpad");
    event.u.create2.bus=BUS_USB; event.u.create2.rd_size=sizeof(desc);
    memcpy(event.u.create2.rd_data,desc,sizeof(desc));
    if(write_event(fd,&event)) {close(fd);return -1;}
    return fd;
}
JNIEXPORT jint JNICALL Java_app_inairos_toolkit_NativeTrackpad_pollNative(JNIEnv *env,jclass cls,jint fd) {
    (void)env; (void)cls; int opened=0;
    for(int i=0;i<32;i++) {
        struct uhid_event event={0}; ssize_t n=read(fd,&event,sizeof(event));
        if(n<0 && errno==EAGAIN) return opened;
        if(n<0 && errno==EINTR) continue;
        if(n<4) return -1;
        if(event.type==UHID_OPEN) opened=1;
        if(event.type==UHID_CLOSE || event.type==UHID_STOP) return -1;
        if(event.type==UHID_GET_REPORT) {
            struct uhid_event reply={0}; reply.type=UHID_GET_REPORT_REPLY;
            reply.u.get_report_reply.id=event.u.get_report.id; reply.u.get_report_reply.err=EIO;
            if(write_event(fd,&reply)) return -1;
        }
        if(event.type==UHID_SET_REPORT) {
            struct uhid_event reply={0}; reply.type=UHID_SET_REPORT_REPLY;
            reply.u.set_report_reply.id=event.u.set_report.id; reply.u.set_report_reply.err=EIO;
            if(write_event(fd,&reply)) return -1;
        }
    }
    return opened;
}
JNIEXPORT jint JNICALL Java_app_inairos_toolkit_NativeTrackpad_reportNative(JNIEnv *env,jclass cls,jint fd,jint buttons,jint dx,jint dy) {
    (void)env; (void)cls;
    // Held-drag gain can legitimately exceed512; retain the ordinary pointer bound.
    const int limit=buttons==1?HELD_COUNT_LIMIT:POINTER_COUNT_LIMIT;
    if(dx>limit || dx< -limit || dy>limit || dy< -limit) return -1;
    uint16_t x=(uint16_t)dx, y=(uint16_t)dy;
    struct uhid_event event={0}; event.type=UHID_INPUT2;
    event.u.input2.size=TRACKPAD_REPORT_SIZE;
    event.u.input2.data[0]=buttons&3;
    event.u.input2.data[1]=(uint8_t)x; event.u.input2.data[2]=(uint8_t)(x>>8);
    event.u.input2.data[3]=(uint8_t)y; event.u.input2.data[4]=(uint8_t)(y>>8);
    return write_event(fd,&event);
}
JNIEXPORT jint JNICALL Java_app_inairos_toolkit_NativeTrackpad_scrollNative(JNIEnv *env,jclass cls,jint fd,jint horizontal,jint vertical) {
    (void)env; (void)cls;
    if(horizontal>127 || horizontal< -127 || vertical>127 || vertical< -127) return -1;
    struct uhid_event event={0}; event.type=UHID_INPUT2; event.u.input2.size=TRACKPAD_REPORT_SIZE;
    event.u.input2.data[5]=(uint8_t)(int8_t)vertical;
    event.u.input2.data[6]=(uint8_t)(int8_t)horizontal;
    return write_event(fd,&event);
}
JNIEXPORT void JNICALL Java_app_inairos_toolkit_NativeTrackpad_closeNative(JNIEnv *env,jclass cls,jint fd) {
    (void)env; (void)cls;
    struct uhid_event event={0}; event.type=UHID_INPUT2; event.u.input2.size=TRACKPAD_REPORT_SIZE;
    write_event(fd,&event); event.type=UHID_DESTROY; write_event(fd,&event); close(fd);
}
