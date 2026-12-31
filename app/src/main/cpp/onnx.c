#include <dlfcn.h>
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#define FN(name) Java_dev_omalauncher_reading_OnnxNative_##name

// ONNX Runtime's OrtApi is a table of functions that only ever grows at its end, so these places in it hold for every
// release: https://github.com/microsoft/onnxruntime/blob/main/include/onnxruntime/core/session/onnxruntime_c_api.h
enum {
    CREATE_ENV = 3,
    CREATE_SESSION_FROM_ARRAY = 8,
    RUN = 9,
    CREATE_SESSION_OPTIONS = 10,
    SET_INTRA_OP_THREADS = 24,
    CREATE_TENSOR_WITH_DATA = 49,
    GET_TENSOR_DATA = 51,
    GET_DIMENSIONS_COUNT = 61,
    GET_DIMENSIONS = 62,
    GET_TENSOR_SHAPE = 65,
    CREATE_CPU_MEMORY_INFO = 69,
    RELEASE_STATUS = 93,
    RELEASE_MEMORY_INFO = 94,
    RELEASE_SESSION = 95,
    RELEASE_VALUE = 96,
    RELEASE_TENSOR_SHAPE = 99,
    RELEASE_SESSION_OPTIONS = 100,
    ADD_SESSION_CONFIG = 130,
};

#define API_VERSION 17
#define WARNINGS_OFF 4
#define FLOATS 1
#define ARENA 0
#define DEFAULT_MEMORY 0
#define MOST_DIMENSIONS 8

typedef struct {
    const void *const *(*get_api)(uint32_t);
    const char *(*version)(void);
} api_base;

static const void *const *api;
static void *env, *memory;

static int ok(void *status) {
    if (!status) return 1;
    ((void (*)(void *))api[RELEASE_STATUS])(status);
    return 0;
}

static void release(int with, void *what) {
    if (what) ((void (*)(void *))api[with])(what);
}

JNIEXPORT jboolean JNICALL FN(start)(JNIEnv *jni, jclass cls, jstring jpath) {
    if (memory) return JNI_TRUE;
    const char *path = (*jni)->GetStringUTFChars(jni, jpath, NULL);
    if (!path) return JNI_FALSE;
    void *lib = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    (*jni)->ReleaseStringUTFChars(jni, jpath, path);
    if (!lib) return JNI_FALSE;
    const api_base *(*base)(void) = (const api_base *(*)(void))dlsym(lib, "OrtGetApiBase");
    if (!base || !(api = base()->get_api(API_VERSION))) return JNI_FALSE;
    if (!ok(((void *(*)(int, const char *, void **))api[CREATE_ENV])(WARNINGS_OFF, "omalauncher", &env))) return JNI_FALSE;
    return ok(((void *(*)(int, int, void **))api[CREATE_CPU_MEMORY_INFO])(ARENA, DEFAULT_MEMORY, &memory)) && memory ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL FN(open)(JNIEnv *jni, jclass cls, jbyteArray jmodel, jint threads) {
    if (!memory) return 0;
    void *options = NULL, *session = NULL;
    if (!ok(((void *(*)(void **))api[CREATE_SESSION_OPTIONS])(&options))) return 0;
    jsize size = (*jni)->GetArrayLength(jni, jmodel);
    jbyte *model = (*jni)->GetByteArrayElements(jni, jmodel, NULL);
    if (model && ok(((void *(*)(void *, int))api[SET_INTRA_OP_THREADS])(options, threads)) &&
        ok(((void *(*)(void *, const char *, const char *))api[ADD_SESSION_CONFIG])(options, "session.intra_op.allow_spinning", "0")) &&
        !ok(((void *(*)(void *, const void *, size_t, const void *, void **))api[CREATE_SESSION_FROM_ARRAY])(env, model, (size_t)size, options, &session)))
        session = NULL;
    if (model) (*jni)->ReleaseByteArrayElements(jni, jmodel, model, JNI_ABORT);
    release(RELEASE_SESSION_OPTIONS, options);
    return (jlong)(intptr_t)session;
}

JNIEXPORT jfloatArray JNICALL FN(run)(JNIEnv *jni, jclass cls, jlong session, jfloatArray jinput, jint count, jint height, jint width, jintArray jshape) {
    int64_t dims[4] = {count, 3, height, width};
    if (!session || count <= 0 || height <= 0 || width <= 0) return NULL;
    size_t floats = (size_t)count * 3 * (size_t)height * (size_t)width;
    if (floats > (size_t)(*jni)->GetArrayLength(jni, jinput)) return NULL;
    jfloat *input = malloc(floats * sizeof(jfloat));
    if (!input) return NULL;
    (*jni)->GetFloatArrayRegion(jni, jinput, 0, (jsize)floats, input);
    void *in = NULL, *out = NULL, *shape = NULL;
    jfloatArray result = NULL;
    const char *takes[] = {"x"}, *gives[] = {"y"};
    if (ok(((void *(*)(const void *, void *, size_t, const int64_t *, size_t, int, void **))api[CREATE_TENSOR_WITH_DATA])(memory, input, floats * sizeof(jfloat), dims, 4, FLOATS, &in)) &&
        ok(((void *(*)(void *, const void *, const char *const *, const void *const *, size_t, const char *const *, size_t, void **))api[RUN])((void *)(intptr_t)session, NULL, takes, (const void *const *)&in, 1, gives, 1, &out)) &&
        ok(((void *(*)(const void *, void **))api[GET_TENSOR_SHAPE])(out, &shape))) {
        size_t n = 0;
        int64_t got[MOST_DIMENSIONS];
        float *data = NULL;
        if (ok(((void *(*)(const void *, size_t *))api[GET_DIMENSIONS_COUNT])(shape, &n)) && n > 0 && n <= MOST_DIMENSIONS && n <= (size_t)(*jni)->GetArrayLength(jni, jshape) &&
            ok(((void *(*)(const void *, int64_t *, size_t))api[GET_DIMENSIONS])(shape, got, n)) && ok(((void *(*)(void *, void **))api[GET_TENSOR_DATA])(out, (void **)&data)) && data) {
            int64_t all = 1;
            jint said[MOST_DIMENSIONS];
            for (size_t i = 0; i < n; i++) {
                all = got[i] >= 0 && all <= INT32_MAX ? all * got[i] : INT64_MAX;
                said[i] = (jint)got[i];
            }
            if (all <= INT32_MAX && (result = (*jni)->NewFloatArray(jni, (jsize)all))) {
                (*jni)->SetFloatArrayRegion(jni, result, 0, (jsize)all, data);
                (*jni)->SetIntArrayRegion(jni, jshape, 0, (jsize)n, said);
            }
        }
    }
    release(RELEASE_TENSOR_SHAPE, shape);
    release(RELEASE_VALUE, out);
    release(RELEASE_VALUE, in);
    free(input);
    return result;
}

JNIEXPORT void JNICALL FN(close)(JNIEnv *jni, jclass cls, jlong session) {
    if (session) release(RELEASE_SESSION, (void *)(intptr_t)session);
}
