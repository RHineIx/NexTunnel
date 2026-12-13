#include <jni.h>
#include <stdint.h>
#include <string.h>

/* Key material is stored split and XOR-masked; assembled only at runtime.
   This raises the cost of extraction from the APK/dex substantially,
   though no offline scheme can be mathematically unbreakable. */
***REMOVED***
***REMOVED***
***REMOVED***

static void assemble(uint8_t out[32]) {
***REMOVED***
***REMOVED***
    /* rotate left by 5 bytes */
    uint8_t tmp[32];
    for (int i = 0; i < 32; i++) tmp[i] = out[(i + 5) % 32];
    memcpy(out, tmp, 32);
}

JNIEXPORT jbyteArray JNICALL
Java_app_nextunnel_engine_NexFile_nativeKey(JNIEnv *env, jobject thiz) {
    uint8_t key[32];
    assemble(key);
    jbyteArray arr = (*env)->NewByteArray(env, 32);
    (*env)->SetByteArrayRegion(env, arr, 0, 32, (const jbyte *)key);
    memset(key, 0, sizeof(key));
    return arr;
}
