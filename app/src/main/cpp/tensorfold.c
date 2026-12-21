#include <dlfcn.h>
#include <jni.h>
#include <stddef.h>
#include <stdint.h>

typedef void (*tf_callback)(void *, const uint8_t *, size_t);
typedef int (*tf_generate_fn)(const char *, const uint8_t *, size_t, tf_callback, void *);
typedef void (*tf_stop_fn)(void);

static void *engine;
static tf_generate_fn generate;
static tf_stop_fn stop;

struct stream {
    JNIEnv *env;
    jobject sink;
    jmethodID on_text;
};

static int load(void) {
    if (generate && stop) return 1;
    if (!engine) engine = dlopen("libtensorfold_vulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!engine) return 0;
    generate = (tf_generate_fn)dlsym(engine, "tf_vk_chat_generate_messages");
    stop = (tf_stop_fn)dlsym(engine, "tf_vk_chat_stop");
    return generate && stop;
}

static void on_text(void *opaque, const uint8_t *bytes, size_t n) {
    struct stream *s = opaque;
    JNIEnv *env = s->env;
    if ((*env)->ExceptionCheck(env)) return;
    jbyteArray text = (*env)->NewByteArray(env, (jsize)n);
    if (!text) return;
    (*env)->SetByteArrayRegion(env, text, 0, (jsize)n, (const jbyte *)bytes);
    (*env)->CallVoidMethod(env, s->sink, s->on_text, text);
    (*env)->DeleteLocalRef(env, text);
}

JNIEXPORT jboolean JNICALL Java_dev_omalauncher_llm_TensorFoldNative_load(JNIEnv *env, jclass cls) {
    return load() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_dev_omalauncher_llm_TensorFoldNative_generate(JNIEnv *env, jclass cls, jstring model, jbyteArray messages, jobject sink) {
    if (!load()) return -100;
    const char *dir = (*env)->GetStringUTFChars(env, model, NULL);
    if (!dir) return -101;
    jsize len = (*env)->GetArrayLength(env, messages);
    jbyte *json = (*env)->GetByteArrayElements(env, messages, NULL);
    if (!json) {
        (*env)->ReleaseStringUTFChars(env, model, dir);
        return -101;
    }
    jclass sink_class = (*env)->GetObjectClass(env, sink);
    struct stream s = {env, sink, (*env)->GetMethodID(env, sink_class, "onText", "([B)V")};
    int rc = s.on_text ? generate(dir, (const uint8_t *)json, (size_t)len, on_text, &s) : -102;
    (*env)->ReleaseByteArrayElements(env, messages, json, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, model, dir);
    return rc;
}

JNIEXPORT void JNICALL Java_dev_omalauncher_llm_TensorFoldNative_stop(JNIEnv *env, jclass cls) {
    if (load()) stop();
}
