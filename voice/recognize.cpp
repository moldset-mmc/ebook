#include "whisper.h"
#include <algorithm>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

// Each recording gets a fresh language decision. UI locale is never an input.
std::string recognize(const char *path, const int16_t *samples, size_t count, int threads) {
    if (!path || count < 4000 || count > 16000 * 45) return {};
    auto config = whisper_context_default_params();
    config.use_gpu = false;
    using Context = std::unique_ptr<whisper_context, decltype(&whisper_free)>;
    Context ctx(whisper_init_from_file_with_params(path, config), &whisper_free);
    if (!ctx) return {};
    std::vector<float> pcm(count);
    std::transform(samples, samples + count, pcm.begin(), [](int16_t x){ return x / 32768.0f; });
    if (whisper_pcm_to_mel(ctx.get(), pcm.data(), int(count), threads) != 0) return {};
    std::vector<float> probabilities(whisper_lang_max_id() + 1);
    if (whisper_lang_auto_detect(ctx.get(), 0, threads, probabilities.data()) < 0) return {};
    const char *best = "en";
    for (const char *lang : {"ru", "ro", "en", "fr", "es", "de"}) {
        if (probabilities[whisper_lang_id(lang)] > probabilities[whisper_lang_id(best)]) best = lang;
    }
    auto params = whisper_full_default_params(WHISPER_SAMPLING_BEAM_SEARCH);
    params.beam_search.beam_size = 4;
    params.language = best;
    params.translate = false;
    params.no_context = true;
    params.no_timestamps = true;
    params.n_threads = threads;
    params.print_realtime = params.print_progress = params.print_timestamps = params.print_special = false;
    params.temperature_inc = 0.0f;
    if (whisper_full(ctx.get(), params, pcm.data(), int(count)) != 0) return {};
    std::string result;
    for (int i = 0; i < whisper_full_n_segments(ctx.get()); ++i) result += whisper_full_get_segment_text(ctx.get(), i);
    if (result.find_first_not_of(" \r\t\n") == std::string::npos) return {};
    return std::string(best) + "\n" + result;
}
