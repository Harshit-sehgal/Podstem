// Runs RNNoise, 10 ms of 48 kHz mono at a time.
#include <jni.h>
#include <memory>
#include <vector>
#include "rnnoise.h"

static constexpr int FRAME = 480;

// the state points into the model, which points into the weights
struct Isolation {
    std::vector<char> weights;
    RNNModel *model = nullptr;
    DenoiseState *state = nullptr;

    ~Isolation() {
        if (state) rnnoise_destroy(state);
        if (model) rnnoise_model_free(model);
    }
};

extern "C" {

JNIEXPORT jlong JNICALL
Java_me_kavishdevar_librepods_audio_VoiceIsolation_create(JNIEnv *env, jobject, jbyteArray weights) {
    auto isolation = std::make_unique<Isolation>();
    isolation->weights.resize(env->GetArrayLength(weights));
    env->GetByteArrayRegion(weights, 0, static_cast<jsize>(isolation->weights.size()), reinterpret_cast<jbyte *>(isolation->weights.data()));
    isolation->model = rnnoise_model_from_buffer(isolation->weights.data(), static_cast<int>(isolation->weights.size()));
    if (!isolation->model) return 0;
    isolation->state = rnnoise_create(isolation->model);
    if (!isolation->state) return 0;
    return reinterpret_cast<jlong>(isolation.release());
}

JNIEXPORT void JNICALL
Java_me_kavishdevar_librepods_audio_VoiceIsolation_process(JNIEnv *env, jobject, jlong state, jshortArray samples, jint offset) {
    jshort pcm[FRAME];
    float frame[FRAME];
    env->GetShortArrayRegion(samples, offset, FRAME, pcm);
    if (env->ExceptionCheck()) return;
    for (int i = 0; i < FRAME; i++) frame[i] = pcm[i];
    rnnoise_process_frame(reinterpret_cast<Isolation *>(state)->state, frame, frame);
    for (int i = 0; i < FRAME; i++) {
        const float value = frame[i];
        pcm[i] = static_cast<jshort>(value > 32767.f ? 32767.f : value < -32768.f ? -32768.f : value);
    }
    env->SetShortArrayRegion(samples, offset, FRAME, pcm);
}

JNIEXPORT void JNICALL
Java_me_kavishdevar_librepods_audio_VoiceIsolation_destroy(JNIEnv *, jobject, jlong state) {
    delete reinterpret_cast<Isolation *>(state);
}

}
