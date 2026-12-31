// The JNI side of CatLlama.kt: greedy decoding with llama.cpp, from token ids to token ids.
// The app tokenizes itself, because the GGUF conversion of CAT-Translate has a broken tokenizer.
#include <android/log.h>
#include <jni.h>
#include <sys/auxv.h>

#include <atomic>
#include <vector>

#include "llama.h"

#if defined(__aarch64__)
#include <asm/hwcap.h>
#endif

#define NATIVE(type, name) \
    extern "C" JNIEXPORT type JNICALL Java_io_github_igarashitm_shadowcast_ai_CatLlamaNative_##name

namespace {

struct Cat {
    llama_model *model;
    llama_context *context;
    llama_batch_ext *batch;
    int vocab;
    // Set from another thread to end `generate` early.
    std::atomic<bool> stopped;
};

void release(Cat *cat) {
    if (cat->batch) llama_batch_ext_free(cat->batch);
    if (cat->context) llama_free(cat->context);
    if (cat->model) llama_model_free(cat->model);
    delete cat;
}

// Adds ids to the context from `position` on, with the logits of the last one. False if it can't.
bool decode(Cat *cat, const llama_token *ids, int count, llama_pos position) {
    llama_batch_ext_clear(cat->batch);
    for (int i = 0; i < count; i++) {
        const int32_t at = llama_batch_ext_add_token(cat->batch, 0, ids[i]);
        if (at < 0) return false;
        const llama_pos pos = position + i;
        llama_batch_ext_set_pos(cat->batch, at, &pos);
        llama_batch_ext_set_output_logits(cat->batch, at, i == count - 1);
    }
    return llama_process(cat->context, LLAMA_PROCESS_TYPE_DECODE, cat->batch) == 0;
}

}  // namespace

// Whether the CPU has the instructions the library is compiled for; without them it would crash.
NATIVE(jboolean, supported)(JNIEnv *, jobject) {
#if defined(__aarch64__)
    const unsigned long needed = HWCAP_ASIMDDP | HWCAP_FPHP | HWCAP_ASIMDHP;
    return (getauxval(AT_HWCAP) & needed) == needed;
#else
    return true;
#endif
}

// A handle for the other functions, or 0 if the file can't be loaded (the reason is in logcat).
NATIVE(jlong, load)(JNIEnv *env, jobject, jstring path, jint threads, jint tokens) {
    llama_log_set([](ggml_log_level level, const char *text, void *) {
        if (level == GGML_LOG_LEVEL_WARN || level == GGML_LOG_LEVEL_ERROR) {
            __android_log_write(ANDROID_LOG_WARN, "llama.cpp", text);
        }
    }, nullptr);
    Cat *cat = new Cat{};
    const char *file = env->GetStringUTFChars(path, nullptr);
    cat->model = llama_model_load_from_file(file, llama_model_default_params());
    env->ReleaseStringUTFChars(path, file);
    if (cat->model) {
        llama_context_params params = llama_context_default_params();
        params.n_ctx = tokens;
        params.n_batch = tokens;
        params.n_threads = threads;
        params.n_threads_batch = threads;
        params.abort_callback = [](void *data) { return static_cast<Cat *>(data)->stopped.load(); };
        params.abort_callback_data = cat;
        cat->context = llama_init_from_model(cat->model, params);
        cat->vocab = llama_vocab_n_tokens(llama_model_get_vocab(cat->model));
    }
    if (cat->context) cat->batch = llama_batch_ext_init(cat->context);
    if (cat->batch) return reinterpret_cast<jlong>(cat);
    release(cat);
    return 0;
}

// The ids after `prompt`, each the most likely one, until `end` or `max`; null if decoding fails or is stopped.
NATIVE(jintArray, generate)(JNIEnv *env, jobject, jlong handle, jintArray prompt, jint max, jint end) {
    Cat *cat = reinterpret_cast<Cat *>(handle);
    std::vector<llama_token> ids(env->GetArrayLength(prompt));
    env->GetIntArrayRegion(prompt, 0, static_cast<jsize>(ids.size()), ids.data());
    std::vector<llama_token> out;
    llama_memory_clear(llama_get_memory(cat->context), true);
    llama_pos position = 0;
    while (static_cast<int>(out.size()) < max) {
        if (cat->stopped) return nullptr;
        if (!decode(cat, ids.data(), static_cast<int>(ids.size()), position)) return nullptr;
        position += static_cast<llama_pos>(ids.size());
        const float *logits = llama_get_logits_ith(cat->context, -1);
        if (!logits) return nullptr;
        llama_token best = 0;
        for (llama_token i = 1; i < cat->vocab; i++) {
            if (logits[i] > logits[best]) best = i;
        }
        if (best == end) break;
        out.push_back(best);
        ids.assign(1, best);
    }
    jintArray result = env->NewIntArray(static_cast<jsize>(out.size()));
    if (result) env->SetIntArrayRegion(result, 0, static_cast<jsize>(out.size()), out.data());
    return result;
}

// Stops the generation that runs now, within a few milliseconds, or with false lets the next one run.
NATIVE(void, stop)(JNIEnv *, jobject, jlong handle, jboolean stopped) {
    reinterpret_cast<Cat *>(handle)->stopped = stopped;
}

NATIVE(void, free)(JNIEnv *, jobject, jlong handle) { release(reinterpret_cast<Cat *>(handle)); }
