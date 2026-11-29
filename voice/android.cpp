#include <jni.h>
#include <algorithm>
#include <cstdint>
#include <string>
#include <vector>
std::string recognize(const char *, const int16_t *, size_t, int);

extern "C" JNIEXPORT jbyteArray JNICALL Java_online_evectum_ebook_Voice_decode(
        JNIEnv *env, jclass, jstring model, jshortArray audio, jint threads) {
    const auto count = env->GetArrayLength(audio);
    if (count < 4000 || count > 45 * 16000) return nullptr;
    const char *chars = env->GetStringUTFChars(model, nullptr);
    if (!chars) return nullptr;
    std::string path(chars);
    env->ReleaseStringUTFChars(model, chars);
    try {
        std::vector<int16_t> pcm(count);
        env->GetShortArrayRegion(audio, 0, count, pcm.data());
        if (env->ExceptionCheck()) return nullptr;
        auto result = recognize(path.c_str(), pcm.data(), count, std::clamp(int(threads), 1, 4));
        if (result.empty()) return nullptr;
        jbyteArray out = env->NewByteArray(result.size());
        if (out) env->SetByteArrayRegion(out, 0, result.size(), reinterpret_cast<const jbyte *>(result.data()));
        return out;
    } catch (...) { return nullptr; }
}
