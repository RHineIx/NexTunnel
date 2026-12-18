#include <jni.h>
#include <stdint.h>
#include <string.h>

#include "generated/shares.h"

/* .nex key shares. No key material lives in this repository: the
 * shares are generated at build time from the NEXFILE_MASTER_KEY
 * secret by tools/gen-nexfile-key.py into generated/ (gitignored) and
 * compiled in scattered across several translation units. The key is
 * split into 8 XOR shares; Kotlin fetches them one by one and combines
 * them in memory, so no single call or table holds the key. The last
 * share is unmasked with the app signing-certificate hash, binding
 * release builds to the official signature. */

JNIEXPORT jbyteArray JNICALL
Java_app_nextunnel_engine_NexFile_nativeShare(JNIEnv *env, jobject thiz,
                                              jint index, jbyteArray cert) {
    (void)thiz;
    uint8_t out[32];
    uint8_t cert_bytes[32];
    memset(cert_bytes, 0, sizeof(cert_bytes));
    if (cert != NULL && (*env)->GetArrayLength(env, cert) >= 32) {
        (*env)->GetByteArrayRegion(env, cert, 0, 32, (jbyte *)cert_bytes);
    }
    switch (index) {
        case 0: nex_share_0(out); break;
        case 1: nex_share_1(out); break;
        case 2: nex_share_2(out); break;
        case 3: nex_share_3(out); break;
        case 4: nex_share_4(out); break;
        case 5: nex_share_5(out); break;
        case 6: nex_share_6(out); break;
        case 7: nex_share_7(cert_bytes, out); break;
        default: memset(out, 0, sizeof(out)); break;
    }
    jbyteArray arr = (*env)->NewByteArray(env, 32);
    if (arr != NULL) {
        (*env)->SetByteArrayRegion(env, arr, 0, 32, (const jbyte *)out);
    }
    /* Best-effort wipe that the compiler may not elide. */
    volatile uint8_t *p = out;
    for (int i = 0; i < 32; i++) p[i] = 0;
    volatile uint8_t *q = cert_bytes;
    for (int i = 0; i < 32; i++) q[i] = 0;
    return arr;
}
