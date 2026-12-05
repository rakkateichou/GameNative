// A USB mouse made with uinput, for on-device tests of GameNative's mouse handling (tools/test-mouse-capture.sh).
// Run as root. Reads commands from stdin, one per line, and removes the mouse at EOF:
//   m DX DY      move (no button held: Android sends hover events)
//   b N 0|1      release / press button N (1 left, 2 right, 3 middle)
//   s MS         sleep
// Android takes a moment to add a new device, so the first command waits until it has (about a second).
#include <fcntl.h>
#include <linux/uinput.h>
#include <stdio.h>
#include <string.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

static int fd;

static void emit(int type, int code, int value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    if (write(fd, &ev, sizeof(ev)) != sizeof(ev)) perror("write");
}

static void sleep_ms(int ms) {
    struct timespec ts = {ms / 1000, (long)(ms % 1000) * 1000000L};
    nanosleep(&ts, NULL);
}

int main(void) {
    fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) { perror("/dev/uinput"); return 1; }
    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_KEYBIT, BTN_LEFT);
    ioctl(fd, UI_SET_KEYBIT, BTN_RIGHT);
    ioctl(fd, UI_SET_KEYBIT, BTN_MIDDLE);
    ioctl(fd, UI_SET_EVBIT, EV_REL);
    ioctl(fd, UI_SET_RELBIT, REL_X);
    ioctl(fd, UI_SET_RELBIT, REL_Y);
    ioctl(fd, UI_SET_RELBIT, REL_WHEEL);
    struct uinput_setup setup;
    memset(&setup, 0, sizeof(setup));
    setup.id.bustype = BUS_USB;          // an external mouse, like a companion app's touchpad mouse
    setup.id.vendor = 0x1234;
    setup.id.product = 0x7e57;
    strcpy(setup.name, "GameNative test mouse");
    if (ioctl(fd, UI_DEV_SETUP, &setup) < 0 || ioctl(fd, UI_DEV_CREATE) < 0) { perror("uinput setup"); return 1; }
    sleep_ms(1500);

    char line[128];
    while (fgets(line, sizeof(line), stdin)) {
        int a, b;
        if (sscanf(line, "m %d %d", &a, &b) == 2) {
            emit(EV_REL, REL_X, a);
            emit(EV_REL, REL_Y, b);
            emit(EV_SYN, SYN_REPORT, 0);
        } else if (sscanf(line, "b %d %d", &a, &b) == 2) {
            int code = a == 2 ? BTN_RIGHT : a == 3 ? BTN_MIDDLE : BTN_LEFT;
            emit(EV_KEY, code, b);
            emit(EV_SYN, SYN_REPORT, 0);
        } else if (sscanf(line, "s %d", &a) == 1) {
            sleep_ms(a);
        }
    }
    sleep_ms(200);
    ioctl(fd, UI_DEV_DESTROY);
    close(fd);
    return 0;
}
