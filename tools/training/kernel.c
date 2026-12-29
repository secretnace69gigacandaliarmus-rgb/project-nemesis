#include <jni.h>
#include "cblas.h"
#define P(x) ((*e)->GetPrimitiveArrayCritical(e, x, 0))
#define R(x, p, m) ((*e)->ReleasePrimitiveArrayCritical(e, x, p, m))
JNIEXPORT void JNICALL Java_com_projectnemesis_training_NativeKernel_forward(JNIEnv *e, jobject o, jfloatArray a, jint ao, jfloatArray w, jfloatArray y, jint yo, jint m, jint k, jint n) {
    float *pa = P(a), *pw = P(w), *py = P(y);
    scipy_cblas_sgemm(CblasRowMajor, CblasNoTrans, CblasNoTrans, m, n, k, 1, pa + ao, k, pw, n, 0, py + yo, n);
    R(y, py, 0); R(w, pw, JNI_ABORT); R(a, pa, JNI_ABORT);
}
JNIEXPORT void JNICALL Java_com_projectnemesis_training_NativeKernel_gradient(JNIEnv *e, jobject o, jfloatArray a, jint ao, jfloatArray d, jfloatArray g, jint m, jint k, jint n) {
    float *pa = P(a), *pd = P(d), *pg = P(g);
    scipy_cblas_sgemm(CblasRowMajor, CblasTrans, CblasNoTrans, k, n, m, 1, pa + ao, k, pd, n, 1, pg, n);
    R(g, pg, 0); R(d, pd, JNI_ABORT); R(a, pa, JNI_ABORT);
}
JNIEXPORT void JNICALL Java_com_projectnemesis_training_NativeKernel_backward(JNIEnv *e, jobject o, jfloatArray d, jfloatArray w, jfloatArray y, jint m, jint k, jint n) {
    float *pd = P(d), *pw = P(w), *py = P(y);
    scipy_cblas_sgemm(CblasRowMajor, CblasNoTrans, CblasTrans, m, k, n, 1, pd, n, pw, n, 0, py, k);
    R(y, py, 0); R(w, pw, JNI_ABORT); R(d, pd, JNI_ABORT);
}
