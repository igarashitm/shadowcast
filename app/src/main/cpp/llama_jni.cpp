// The JNI side of LlamaCpp.kt: greedy decoding with llama.cpp.
// `generate` goes from token ids to token ids, as the GGUF conversion of CAT-Translate has a broken
// tokenizer. For a model whose tokenizer is right there are `tokenize`, `keep`, `start` and `next`.
#include <android/log.h>
#include <jni.h>
#include <sys/auxv.h>

#include <algorithm>
#include <atomic>
#include <vector>

#include "llama.h"

#if defined(__aarch64__)
#include <asm/hwcap.h>
#endif

#define NATIVE(type, name) \
    extern "C" JNIEXPORT type JNICALL Java_io_github_igarashitm_shadowcast_ai_LlamaNative_##name

namespace {

struct Llama {
    llama_model *model;
    llama_context *context;
    llama_batch_ext *batch;
    int vocab;
    // Set from another thread to end `generate`, `keep`, `start` or `next` early.
    std::atomic<bool> stopped;
    // The start that prompts share, and the context's state after it.
    std::vector<llama_token> kept;
    std::vector<uint8_t> state;
    // The answer being written: how it's sampled, where it is, and its last token, not decoded yet.
    llama_sampler *sampler;
    llama_pos position;
    llama_token last;
};

void release(Llama *llama) {
    if (llama->sampler) llama_sampler_free(llama->sampler);
    if (llama->batch) llama_batch_ext_free(llama->batch);
    if (llama->context) llama_free(llama->context);
    if (llama->model) llama_model_free(llama->model);
    delete llama;
}

// Adds ids to the context from `position` on, with the logits of the last one. False if it can't.
bool decode(Llama *llama, const llama_token *ids, int count, llama_pos position) {
    llama_batch_ext_clear(llama->batch);
    for (int i = 0; i < count; i++) {
        const int32_t at = llama_batch_ext_add_token(llama->batch, 0, ids[i]);
        if (at < 0) return false;
        const llama_pos pos = position + i;
        llama_batch_ext_set_pos(llama->batch, at, &pos);
        llama_batch_ext_set_output_logits(llama->batch, at, i == count - 1);
    }
    return llama_process(llama->context, LLAMA_PROCESS_TYPE_DECODE, llama->batch) == 0;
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
    Llama *llama = new Llama{};
    const char *file = env->GetStringUTFChars(path, nullptr);
    llama->model = llama_model_load_from_file(file, llama_model_default_params());
    env->ReleaseStringUTFChars(path, file);
    if (llama->model) {
        llama_context_params params = llama_context_default_params();
        params.n_ctx = tokens;
        params.n_batch = tokens;
        params.n_threads = threads;
        params.n_threads_batch = threads;
        params.abort_callback = [](void *data) { return static_cast<Llama *>(data)->stopped.load(); };
        params.abort_callback_data = llama;
        llama->context = llama_init_from_model(llama->model, params);
        llama->vocab = llama_vocab_n_tokens(llama_model_get_vocab(llama->model));
    }
    if (llama->context) llama->batch = llama_batch_ext_init(llama->context);
    if (llama->batch) return reinterpret_cast<jlong>(llama);
    release(llama);
    return 0;
}

// The ids after `prompt`, each the most likely one, until `end` or `max`; null if decoding fails or is stopped.
NATIVE(jintArray, generate)(JNIEnv *env, jobject, jlong handle, jintArray prompt, jint max, jint end) {
    Llama *llama = reinterpret_cast<Llama *>(handle);
    std::vector<llama_token> ids(env->GetArrayLength(prompt));
    env->GetIntArrayRegion(prompt, 0, static_cast<jsize>(ids.size()), ids.data());
    std::vector<llama_token> out;
    llama_memory_clear(llama_get_memory(llama->context), true);
    llama_pos position = 0;
    while (static_cast<int>(out.size()) < max) {
        if (llama->stopped) return nullptr;
        if (!decode(llama, ids.data(), static_cast<int>(ids.size()), position)) return nullptr;
        position += static_cast<llama_pos>(ids.size());
        const float *logits = llama_get_logits_ith(llama->context, -1);
        if (!logits) return nullptr;
        llama_token best = 0;
        for (llama_token i = 1; i < llama->vocab; i++) {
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

// The ids of UTF-8 `text` by the file's own tokenizer, with its special tokens and the one it starts with.
NATIVE(jintArray, tokenize)(JNIEnv *env, jobject, jlong handle, jbyteArray text) {
    Llama *llama = reinterpret_cast<Llama *>(handle);
    std::vector<char> bytes(env->GetArrayLength(text));
    env->GetByteArrayRegion(text, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<jbyte *>(bytes.data()));
    std::vector<llama_token> ids(bytes.size() + 8);
    const int count = llama_tokenize(llama_model_get_vocab(llama->model), bytes.data(), static_cast<int>(bytes.size()),
                                     ids.data(), static_cast<int>(ids.size()), true, true);
    if (count < 0) return nullptr;
    jintArray result = env->NewIntArray(count);
    if (result) env->SetIntArrayRegion(result, 0, count, ids.data());
    return result;
}

// Decodes `ids`, the start that prompts share, and keeps the state after them for `start`. The state
// is saved whole, since a hybrid model such as LFM2 can't go back to an earlier position. False if it fails.
NATIVE(jboolean, keep)(JNIEnv *env, jobject, jlong handle, jintArray ids) {
    Llama *llama = reinterpret_cast<Llama *>(handle);
    std::vector<llama_token> kept(env->GetArrayLength(ids));
    env->GetIntArrayRegion(ids, 0, static_cast<jsize>(kept.size()), kept.data());
    llama->kept.clear();
    llama_memory_clear(llama_get_memory(llama->context), true);
    if (!decode(llama, kept.data(), static_cast<int>(kept.size()), 0)) return false;
    llama->state.resize(llama_state_seq_get_size(llama->context, 0));
    if (llama_state_seq_get_data(llama->context, llama->state.data(), llama->state.size(), 0) != llama->state.size()) return false;
    llama->kept = std::move(kept);
    return true;
}

// Reads the prompt `ids`, from the kept state if they start with what was kept, and gets ready for
// `next`, with `penalty` on the last 64 tokens, the prompt's included, as llama-server does. False if it fails.
NATIVE(jboolean, start)(JNIEnv *env, jobject, jlong handle, jintArray prompt, jfloat penalty) {
    Llama *llama = reinterpret_cast<Llama *>(handle);
    std::vector<llama_token> ids(env->GetArrayLength(prompt));
    env->GetIntArrayRegion(prompt, 0, static_cast<jsize>(ids.size()), ids.data());
    llama_memory_clear(llama_get_memory(llama->context), true);
    size_t done = 0;
    if (!llama->kept.empty() && ids.size() > llama->kept.size() &&
        std::equal(llama->kept.begin(), llama->kept.end(), ids.begin())) {
        if (llama_state_seq_set_data(llama->context, llama->state.data(), llama->state.size(), 0) == 0) return false;
        done = llama->kept.size();
    }
    if (!decode(llama, ids.data() + done, static_cast<int>(ids.size() - done), static_cast<llama_pos>(done))) return false;
    if (llama->sampler) llama_sampler_free(llama->sampler);
    llama->sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(llama->sampler, llama_sampler_init_penalties(llama->vocab, 64, penalty, 0, 0));
    llama_sampler_chain_add(llama->sampler, llama_sampler_init_greedy());
    for (llama_token id : ids) llama_sampler_accept(llama->sampler, id);
    llama->position = static_cast<llama_pos>(ids.size());
    llama->last = LLAMA_TOKEN_NULL;
    return true;
}

// The answer's next piece in UTF-8, which may end within a character; empty at its end, null if it
// fails or is stopped. The token before is only decoded here, so each piece is out as soon as it's known.
NATIVE(jbyteArray, next)(JNIEnv *env, jobject, jlong handle) {
    Llama *llama = reinterpret_cast<Llama *>(handle);
    if (llama->stopped) return nullptr;
    if (llama->last != LLAMA_TOKEN_NULL && !decode(llama, &llama->last, 1, llama->position++)) return nullptr;
    const llama_vocab *vocab = llama_model_get_vocab(llama->model);
    llama->last = llama_sampler_sample(llama->sampler, llama->context, -1);
    char piece[256];
    int length = 0;
    if (!llama_vocab_is_eog(vocab, llama->last)) {
        length = llama_token_to_piece(vocab, llama->last, piece, sizeof(piece), 0, false);
        if (length < 0) return nullptr;
    }
    jbyteArray result = env->NewByteArray(length);
    if (result) env->SetByteArrayRegion(result, 0, length, reinterpret_cast<jbyte *>(piece));
    return result;
}

// Stops the generation that runs now, within a few milliseconds, or with false lets the next one run.
NATIVE(void, stop)(JNIEnv *, jobject, jlong handle, jboolean stopped) {
    reinterpret_cast<Llama *>(handle)->stopped = stopped;
}

NATIVE(void, free)(JNIEnv *, jobject, jlong handle) { release(reinterpret_cast<Llama *>(handle)); }
