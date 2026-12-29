/*
 * The matrix products of the brain with OpenBLAS. Java keeps every row of the weights in an array of its own, OpenBLAS wants
 * them in one piece, so they are copied together here. For the large batches of the training that hardly matters.
 */
#include <jni.h>
#include <stdlib.h>
#include "cblas.h"

#define P(x) ((*e)->GetPrimitiveArrayCritical(e, x, 0))
#define R(x, p, m) ((*e)->ReleasePrimitiveArrayCritical(e, x, p, m))

static __thread float *space;
static __thread size_t room;

static float *reserve(size_t values) {
    if (values > room) {
        free(space);
        if (posix_memalign((void **) &space, 64, values * sizeof(float))) {
            abort();
        }
        room = values;
    }
    return space;
}

static float *collect(JNIEnv *e, jobjectArray rows, jint k, jint n) {
    float *all = reserve((size_t) k * n);
    for (jint i = 0; i < k; i++) {
        jfloatArray row = (jfloatArray) (*e)->GetObjectArrayElement(e, rows, i);
        (*e)->GetFloatArrayRegion(e, row, 0, n, all + (size_t) i * n);
        (*e)->DeleteLocalRef(e, row);
    }
    return all;
}

JNIEXPORT void JNICALL Java_com_projectnemesis_training_NativeKernel_forward(JNIEnv *e, jobject o, jfloatArray a, jint ao, jobjectArray w, jfloatArray y, jint yo, jint m, jint k, jint n) {
    float *pw = collect(e, w, k, n);
    float *pa = P(a), *py = P(y);
    scipy_cblas_sgemm(CblasRowMajor, CblasNoTrans, CblasNoTrans, m, n, k, 1, pa + ao, k, pw, n, 0, py + yo, n);
    R(y, py, 0); R(a, pa, JNI_ABORT);
}

JNIEXPORT void JNICALL Java_com_projectnemesis_training_NativeKernel_gradient(JNIEnv *e, jobject o, jfloatArray a, jint ao, jfloatArray d, jobjectArray g, jint m, jint k, jint n) {
    float *pg = collect(e, g, k, n);
    float *pa = P(a), *pd = P(d);
    scipy_cblas_sgemm(CblasRowMajor, CblasTrans, CblasNoTrans, k, n, m, 1, pa + ao, k, pd, n, 1, pg, n);
    R(d, pd, JNI_ABORT); R(a, pa, JNI_ABORT);
    for (jint i = 0; i < k; i++) {
        jfloatArray row = (jfloatArray) (*e)->GetObjectArrayElement(e, g, i);
        (*e)->SetFloatArrayRegion(e, row, 0, n, pg + (size_t) i * n);
        (*e)->DeleteLocalRef(e, row);
    }
}

JNIEXPORT void JNICALL Java_com_projectnemesis_training_NativeKernel_backward(JNIEnv *e, jobject o, jfloatArray d, jobjectArray w, jfloatArray y, jint m, jint k, jint n) {
    float *pw = collect(e, w, k, n);
    float *pd = P(d), *py = P(y);
    scipy_cblas_sgemm(CblasRowMajor, CblasNoTrans, CblasTrans, m, k, n, 1, pd, n, pw, n, 0, py, k);
    R(y, py, 0); R(d, pd, JNI_ABORT);
}
