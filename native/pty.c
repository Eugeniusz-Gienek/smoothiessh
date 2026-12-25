// Starts a program in a terminal of its own, and that's all of it.
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

#define NAME(what) Java_io_github_eugeniusz_1gienek_smoothiessh_Pty_##what

static void size(int fd, int rows, int columns, int width, int height) {
    struct winsize size = {.ws_row = rows, .ws_col = columns, .ws_xpixel = width, .ws_ypixel = height};
    ioctl(fd, TIOCSWINSZ, &size);
}

// A list of texts as C wants it, with a NULL at the end
static char **texts(JNIEnv *env, jobjectArray from) {
    int count = (*env)->GetArrayLength(env, from);
    char **all = calloc(count + 1, sizeof(char *));
    for (int i = 0; all != NULL && i < count; i++) {
        jstring one = (*env)->GetObjectArrayElement(env, from, i);
        const char *text = (*env)->GetStringUTFChars(env, one, NULL);
        all[i] = strdup(text);
        (*env)->ReleaseStringUTFChars(env, one, text);
        (*env)->DeleteLocalRef(env, one);
    }
    return all;
}

static void forget(char **all) {
    for (int i = 0; all != NULL && all[i] != NULL; i++) free(all[i]);
    free(all);
}

static jint fail(JNIEnv *env, const char *what) {
    char text[128];
    snprintf(text, sizeof(text), "%s: %s", what, strerror(errno));
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/io/IOException"), text);
    return -1;
}

// What's going on in the new process, up to the point where the program itself takes over
static _Noreturn void child(const char *name, const char *folder, char **arguments, char **environment, int rows, int columns, int width, int height) {
    sigset_t none;
    sigemptyset(&none);
    sigprocmask(SIG_SETMASK, &none, NULL);
    for (int i = 1; i < NSIG; i++) signal(i, SIG_DFL);

    setsid();
    int terminal = open(name, O_RDWR);
    if (terminal < 0) _exit(126);
    ioctl(terminal, TIOCSCTTY, 0);
    struct termios how;
    if (tcgetattr(terminal, &how) == 0) {
        // Backspace takes a whole letter away. And Ctrl+S is "save" in nano, not "stop"
        how.c_iflag |= IUTF8;
        how.c_iflag &= ~(IXON | IXOFF);
        tcsetattr(terminal, TCSANOW, &how);
    }
    size(terminal, rows, columns, width, height);
    dup2(terminal, 0);
    dup2(terminal, 1);
    dup2(terminal, 2);

    // The app has files and connections open, and they're nobody else's business
    DIR *open_ones = opendir("/proc/self/fd");
    if (open_ones != NULL) {
        int own = dirfd(open_ones);
        struct dirent *one;
        while ((one = readdir(open_ones)) != NULL) {
            int fd = atoi(one->d_name);
            if (fd > 2 && fd != own) close(fd);
        }
        closedir(open_ones);
    }

    if (chdir(folder) != 0 && chdir("/") != 0) _exit(126);
    execve(arguments[0], arguments + 1, environment);
    dprintf(2, "%s: %s\r\n", arguments[0], strerror(errno));
    _exit(127);
}

// arguments: the program, then the name it should believe it has, then what it's told
JNIEXPORT jint JNICALL NAME(start)(JNIEnv *env, jclass type, jobjectArray arguments, jobjectArray environment, jstring folder, jint rows, jint columns, jint width, jint height, jintArray process) {
    int own = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (own < 0) return fail(env, "/dev/ptmx");
    char name[64];
    if (grantpt(own) != 0 || unlockpt(own) != 0 || ptsname_r(own, name, sizeof(name)) != 0) {
        fail(env, "pts");
        close(own);
        return -1;
    }
    char **what = texts(env, arguments);
    char **with = texts(env, environment);
    const char *where = (*env)->GetStringUTFChars(env, folder, NULL);

    pid_t new = fork();
    if (new == 0) child(name, where, what, with, rows, columns, width, height);
    int error = errno;

    (*env)->ReleaseStringUTFChars(env, folder, where);
    forget(what);
    forget(with);
    if (new < 0) {
        close(own);
        errno = error;
        return fail(env, "fork");
    }
    jint id = new;
    (*env)->SetIntArrayRegion(env, process, 0, 1, &id);
    return own;
}

JNIEXPORT void JNICALL NAME(resize)(JNIEnv *env, jclass type, jint fd, jint rows, jint columns, jint width, jint height) {
    size(fd, rows, columns, width, height);
}

// The program in the foreground, -1 if there's none
JNIEXPORT jint JNICALL NAME(foreground)(JNIEnv *env, jclass type, jint fd) { return tcgetpgrp(fd); }

// Waits until it's over. How it ended, or minus the signal that ended it
JNIEXPORT jint JNICALL NAME(await)(JNIEnv *env, jclass type, jint process) {
    int status = 0;
    while (waitpid(process, &status, 0) < 0) {
        if (errno != EINTR) return -1;
    }
    return WIFSIGNALED(status) ? -WTERMSIG(status) : WEXITSTATUS(status);
}
