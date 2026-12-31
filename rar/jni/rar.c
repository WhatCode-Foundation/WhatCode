/*
 * The bridge between the app (com.whatcode.apk.RarNative) and libarchive's RAR readers. Read only.
 * A handle is used by one thread at a time.
 */
#include <jni.h>
#include <locale.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#include "archive.h"
#include "archive_entry.h"

typedef struct {
    struct archive *a;
    locale_t utf8;
} rar_t;

static void throw_io(JNIEnv *env, const char *message) {
    jclass cls = (*env)->FindClass(env, "java/io/IOException");
    if (cls != NULL) (*env)->ThrowNew(env, cls, message != NULL ? message : "Could not read the RAR archive.");
}

static void release(rar_t *r) {
    if (r->a != NULL) archive_read_free(r->a);
    if (r->utf8 != (locale_t)0) freelocale(r->utf8);
    free(r);
}

JNIEXPORT jlong JNICALL Java_com_whatcode_apk_RarNative_open(JNIEnv *env, jobject self, jbyteArray path) {
    (void)self;
    jsize n = (*env)->GetArrayLength(env, path);
    char *name = calloc((size_t)n + 1, 1);
    rar_t *r = calloc(1, sizeof(*r));
    if (name == NULL || r == NULL) {
        free(name);
        free(r);
        throw_io(env, "Not enough memory.");
        return 0;
    }
    (*env)->GetByteArrayRegion(env, path, 0, n, (jbyte *)name);
    /* Names stored as Unicode are converted to the locale's characters, so those have to be UTF-8. */
    r->utf8 = newlocale(LC_CTYPE_MASK, "C.UTF-8", (locale_t)0);
    r->a = archive_read_new();
    if (r->a == NULL || archive_read_support_format_rar(r->a) != ARCHIVE_OK
            || archive_read_support_format_rar5(r->a) != ARCHIVE_OK
            || archive_read_open_filename(r->a, name, 128 * 1024) != ARCHIVE_OK) {
        throw_io(env, r->a != NULL ? archive_error_string(r->a) : NULL);
        free(name);
        release(r);
        return 0;
    }
    free(name);
    return (jlong)(intptr_t)r;
}

/*
 * Moves to the next entry and returns its name in UTF-8 (as stored when it cannot be converted), or null at the end.
 * info gets the size (-1 when unknown), the time in seconds (0 when unknown) and flags: 1 folder, 2 encrypted,
 * 4 neither a folder nor a plain file.
 */
JNIEXPORT jbyteArray JNICALL Java_com_whatcode_apk_RarNative_next(JNIEnv *env, jobject self, jlong handle, jlongArray info) {
    (void)self;
    rar_t *r = (rar_t *)(intptr_t)handle;
    locale_t old = r->utf8 != (locale_t)0 ? uselocale(r->utf8) : (locale_t)0;
    struct archive_entry *e = NULL;
    int status = archive_read_next_header(r->a, &e);
    jbyteArray out = NULL;
    if (status == ARCHIVE_OK || status == ARCHIVE_WARN) {
        const char *name = archive_entry_pathname_utf8(e);
        if (name == NULL) name = archive_entry_pathname(e);
        if (name == NULL) name = "";
        mode_t type = archive_entry_filetype(e);
        jlong v[3];
        v[0] = archive_entry_size_is_set(e) ? (jlong)archive_entry_size(e) : -1;
        v[1] = archive_entry_mtime_is_set(e) ? (jlong)archive_entry_mtime(e) : 0;
        v[2] = (type == AE_IFDIR ? 1 : 0) | (archive_entry_is_encrypted(e) ? 2 : 0)
            | (type != AE_IFDIR && (type != AE_IFREG || archive_entry_symlink(e) != NULL) ? 4 : 0);
        (*env)->SetLongArrayRegion(env, info, 0, 3, v);
        jsize len = (jsize)strlen(name);
        out = (*env)->NewByteArray(env, len);
        if (out != NULL) (*env)->SetByteArrayRegion(env, out, 0, len, (const jbyte *)name);
    } else if (status != ARCHIVE_EOF) {
        throw_io(env, archive_error_string(r->a));
    }
    if (old != (locale_t)0) uselocale(old);
    return out;
}

/* Reads from the current entry into buffer; -1 at its end. */
JNIEXPORT jint JNICALL Java_com_whatcode_apk_RarNative_read(JNIEnv *env, jobject self, jlong handle, jbyteArray buffer, jint off, jint len) {
    (void)self;
    rar_t *r = (rar_t *)(intptr_t)handle;
    if (off < 0 || len < 0 || len > (*env)->GetArrayLength(env, buffer) - off) {
        throw_io(env, "Read outside the buffer.");
        return -1;
    }
    if (len == 0) return 0;
    jbyte chunk[16 * 1024];
    size_t want = (size_t)len < sizeof(chunk) ? (size_t)len : sizeof(chunk);
    la_ssize_t got = archive_read_data(r->a, chunk, want);
    if (got < 0) {
        throw_io(env, archive_error_string(r->a));
        return -1;
    }
    if (got == 0) return -1;
    (*env)->SetByteArrayRegion(env, buffer, off, (jsize)got, chunk);
    return (jint)got;
}

JNIEXPORT void JNICALL Java_com_whatcode_apk_RarNative_close(JNIEnv *env, jobject self, jlong handle) {
    (void)env;
    (void)self;
    if (handle != 0) release((rar_t *)(intptr_t)handle);
}
