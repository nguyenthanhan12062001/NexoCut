#include "audio_dsp.hpp"

#include <algorithm>
#include <cmath>

namespace nexotool {

float ComputeFadeGain(
    int64_t positionMs,
    int64_t clipDurationMs,
    int64_t fadeInMs,
    int64_t fadeOutMs
) {
    if (clipDurationMs <= 0) return 0.0f;
    const int64_t pos = std::clamp<int64_t>(positionMs, 0, clipDurationMs);
    float gain = 1.0f;

    if (fadeInMs > 0 && pos < fadeInMs) {
        gain = std::min(gain, static_cast<float>(pos) / static_cast<float>(fadeInMs));
    }
    const int64_t remaining = clipDurationMs - pos;
    if (fadeOutMs > 0 && remaining < fadeOutMs) {
        gain = std::min(gain, static_cast<float>(remaining) / static_cast<float>(fadeOutMs));
    }
    return std::clamp(gain, 0.0f, 1.0f);
}

float ComputePeakNormalizationGain(const std::vector<int16_t>& samples) {
    if (samples.empty()) return 1.0f;
    int32_t maxAbs = 0;
    for (int16_t s : samples) {
        const int32_t absVal = std::abs(static_cast<int32_t>(s));
        if (absVal > maxAbs) maxAbs = absVal;
    }
    if (maxAbs <= 0) return 1.0f;
    constexpr float kTargetPeak = 0.95f * 32767.0f;
    const float rawGain = kTargetPeak / static_cast<float>(maxAbs);
    return std::clamp(rawGain, 1.0f, 8.0f);
}

void ApplyFadeEnvelopePcm16(
    std::vector<int16_t>& samples,
    int32_t sampleRateHz,
    int32_t channels,
    int64_t fadeInMs,
    int64_t fadeOutMs,
    bool normalizePeak
) {
    if (sampleRateHz <= 0 || channels <= 0 || samples.empty()) return;
    const size_t totalFrames = samples.size() / static_cast<size_t>(channels);
    if (totalFrames == 0) return;

    const float normGain = normalizePeak ? ComputePeakNormalizationGain(samples) : 1.0f;
    const int64_t clipDurationMs = static_cast<int64_t>((totalFrames * 1000ULL) / static_cast<uint64_t>(sampleRateHz));
    for (size_t frame = 0; frame < totalFrames; ++frame) {
        const int64_t posMs = static_cast<int64_t>((frame * 1000ULL) / static_cast<uint64_t>(sampleRateHz));
        const float gain = normGain * ComputeFadeGain(posMs, clipDurationMs, fadeInMs, fadeOutMs);
        const size_t base = frame * static_cast<size_t>(channels);
        for (int32_t ch = 0; ch < channels; ++ch) {
            const float scaled = std::round(static_cast<float>(samples[base + ch]) * gain);
            samples[base + ch] = static_cast<int16_t>(std::clamp(scaled, -32768.0f, 32767.0f));
        }
    }
}

}  // namespace nexotool
