#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include <pthread.h>
#include "monocypher.h"

/* Per-thread scratch only: no keys, nonce or cipher state survive a call. Large frames are temporary. */
#define MAX_RETAINED_SCRATCH (1024u * 1024u)
#define CRYPTO_MAX_INPUT (32 * 1024 * 1024)
typedef struct { uint8_t *bytes; size_t capacity; } CryptoScratch;
static pthread_key_t scratch_key;
static pthread_once_t scratch_once = PTHREAD_ONCE_INIT;
static int scratch_key_error;

static void scratch_destroy(void *value) {
    CryptoScratch *scratch = value;
    if (!scratch) return;
    if (scratch->bytes) { crypto_wipe(scratch->bytes, scratch->capacity); free(scratch->bytes); }
    free(scratch);
}
static void scratch_initialize(void) { scratch_key_error = pthread_key_create(&scratch_key, scratch_destroy); }

static uint8_t *scratch_acquire(size_t needed, int *temporary) {
    *temporary = 1;
    if (needed > MAX_RETAINED_SCRATCH || pthread_once(&scratch_once, scratch_initialize) || scratch_key_error)
        return malloc(needed);
    CryptoScratch *scratch = pthread_getspecific(scratch_key);
    if (!scratch) {
        scratch = calloc(1, sizeof(*scratch));
        if (!scratch) return NULL;
        if (pthread_setspecific(scratch_key, scratch)) { free(scratch); return malloc(needed); }
    }
    if (scratch->capacity < needed) {
        size_t capacity = scratch->capacity ? scratch->capacity : 4096;
        while (capacity < needed) capacity *= 2;
        uint8_t *bytes = calloc(1, capacity);
        if (!bytes) return NULL;
        if (scratch->bytes) { crypto_wipe(scratch->bytes, scratch->capacity); free(scratch->bytes); }
        scratch->bytes = bytes;
        scratch->capacity = capacity;
    }
    *temporary = 0;
    return scratch->bytes;
}

static void throw_error(JNIEnv *env, const char *type, const char *message) {
    jclass cls = (*env)->FindClass(env, type);
    if (cls) (*env)->ThrowNew(env, cls, message);
}

static jbyteArray transform(JNIEnv *env, jboolean seal, jbyteArray key, jbyteArray nonce,
                            jbyteArray input, jbyteArray aad, jint offset, jint n) {
    if (!key || !nonce || !input || !aad) {
        throw_error(env, "java/lang/IllegalArgumentException", "Null ChaCha20-Poly1305 input");
        return NULL;
    }
    jsize input_size = (*env)->GetArrayLength(env, input), an = (*env)->GetArrayLength(env, aad);
    if ((*env)->GetArrayLength(env, key) != 32 || (*env)->GetArrayLength(env, nonce) != 12 ||
        offset < 0 || n < 0 || n > input_size || offset > input_size - n ||
        (!seal && n < 16) || n > CRYPTO_MAX_INPUT || an > CRYPTO_MAX_INPUT) {
        throw_error(env, "java/lang/IllegalArgumentException", "Invalid ChaCha20-Poly1305 input size");
        return NULL;
    }
    jsize text = seal ? n : n - 16, outn = seal ? n + 16 : n - 16;
    size_t needed = (size_t)n + (size_t)an + (size_t)outn;
    int temporary;
    uint8_t *bytes = scratch_acquire(needed, &temporary);
    if (!bytes) { throw_error(env, "java/lang/OutOfMemoryError", "native AEAD allocation"); return NULL; }
    uint8_t *src = bytes, *ad = src + n, *out = ad + an;
    uint8_t k[32] = {0}, iv[12] = {0};
    crypto_aead_ctx ctx = {0};
    jbyteArray output = NULL;
    (*env)->GetByteArrayRegion(env, key, 0, 32, (jbyte *)k);
    if ((*env)->ExceptionCheck(env)) goto cleanup;
    (*env)->GetByteArrayRegion(env, nonce, 0, 12, (jbyte *)iv);
    if ((*env)->ExceptionCheck(env)) goto cleanup;
    (*env)->GetByteArrayRegion(env, input, offset, n, (jbyte *)src);
    if ((*env)->ExceptionCheck(env)) goto cleanup;
    (*env)->GetByteArrayRegion(env, aad, 0, an, (jbyte *)ad);
    if ((*env)->ExceptionCheck(env)) goto cleanup;
    // A fresh context for every AirPlay nonce preserves RFC8439 semantics (no streaming ratchet).
    crypto_aead_init_ietf(&ctx, k, iv);
    if (seal) crypto_aead_write(&ctx, out, out + text, ad, an, src, text);
    else if (crypto_aead_read(&ctx, out, src + text, ad, an, src, text)) {
        throw_error(env, "javax/crypto/AEADBadTagException", "ChaCha20-Poly1305 authentication failed");
        goto cleanup;
    }
    output = (*env)->NewByteArray(env, outn);
    if (output) (*env)->SetByteArrayRegion(env, output, 0, outn, (jbyte *)out);
cleanup:
    crypto_wipe(&ctx, sizeof(ctx)); crypto_wipe(k, sizeof(k)); crypto_wipe(iv, sizeof(iv));
    crypto_wipe(bytes, needed);
    if (temporary) free(bytes);
    return output;
}

JNIEXPORT jbyteArray JNICALL Java_com_shilapi_xcertplay_pioneer_PioneerNativeCrypto_transform(
    JNIEnv *env, jobject self, jboolean seal, jbyteArray key, jbyteArray nonce, jbyteArray input, jbyteArray aad) {
    (void)self;
    return transform(env, seal, key, nonce, input, aad, 0, input ? (*env)->GetArrayLength(env, input) : 0);
}

JNIEXPORT jbyteArray JNICALL Java_com_shilapi_xcertplay_pioneer_PioneerNativeCrypto_transformSlice(
    JNIEnv *env, jobject self, jboolean seal, jbyteArray key, jbyteArray nonce, jbyteArray input, jbyteArray aad,
    jint offset, jint length) {
    (void)self;
    return transform(env, seal, key, nonce, input, aad, offset, length);
}
