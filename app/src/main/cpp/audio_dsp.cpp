#include "audio_dsp.hpp"

#include <algorithm>
#include <cmath>

#if defined(__aarch64__) && (defined(__ARM_NEON) || defined(__ARM_NEON__))
#include <arm_neon.h>
#define NEXOTOOL_HAS_NEON 1
#else
#define NEXOTOOL_HAS_NEON 0
#endif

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
    size_t i = 0;
#if NEXOTOOL_HAS_NEON
    int16x8_t maxVec = vdupq_n_s16(0);
    for (; i + 8 <= samples.size(); i += 8) {
        const int16x8_t v = vld1q_s16(samples.data() + i);
        maxVec = vmaxq_s16(maxVec, vqabsq_s16(v));
    }
    maxAbs = vmaxvq_s16(maxVec);
#endif
    for (; i < samples.size(); ++i) {
        const int32_t absVal = std::abs(static_cast<int32_t>(samples[i]));
        if (absVal > maxAbs) maxAbs = absVal;
    }
    if (maxAbs <= 0) return 1.0f;
    constexpr float kTargetPeak = 0.95f * 32767.0f;
    const float rawGain = kTargetPeak / static_cast<float>(maxAbs);
    return std::clamp(rawGain, 1.0f, 8.0f);
}

namespace {

void ScaleConstantGainInPlace(int16_t* samples, size_t count, float gain) {
    if (std::fabs(gain - 1.0f) < 1e-6f) return;
    size_t i = 0;
#if NEXOTOOL_HAS_NEON
    const float32x4_t gainVec = vdupq_n_f32(gain);
    for (; i + 8 <= count; i += 8) {
        const int16x8_t in16 = vld1q_s16(samples + i);
        const float32x4_t loF = vmulq_f32(vcvtq_f32_s32(vmovl_s16(vget_low_s16(in16))), gainVec);
        const float32x4_t hiF = vmulq_f32(vcvtq_f32_s32(vmovl_s16(vget_high_s16(in16))), gainVec);
        const int32x4_t loI = vcvtaq_s32_f32(loF);
        const int32x4_t hiI = vcvtaq_s32_f32(hiF);
        const int16x8_t out16 = vcombine_s16(vqmovn_s32(loI), vqmovn_s32(hiI));
        vst1q_s16(samples + i, out16);
    }
#endif
    for (; i < count; ++i) {
        const float scaled = std::round(static_cast<float>(samples[i]) * gain);
        samples[i] = static_cast<int16_t>(std::clamp(scaled, -32768.0f, 32767.0f));
    }
}

}  // namespace

void ApplyFadeEnvelopePcm16Chunk(
    int16_t* samples,
    size_t sampleCount,
    int64_t startFrameOffset,
    int64_t totalFrames,
    int32_t sampleRateHz,
    int32_t channels,
    int64_t fadeInMs,
    int64_t fadeOutMs,
    float normGain
) {
    if (samples == nullptr || sampleCount == 0 || sampleRateHz <= 0 || channels <= 0 || totalFrames <= 0) {
        return;
    }
    const int64_t frameCount = static_cast<int64_t>(sampleCount / static_cast<size_t>(channels));
    if (frameCount <= 0) return;

    const int64_t clipDurationMs = (totalFrames * 1000LL) / static_cast<int64_t>(sampleRateHz);
    const int64_t chunkStartMs = (startFrameOffset * 1000LL) / static_cast<int64_t>(sampleRateHz);
    const int64_t chunkEndMs = ((startFrameOffset + frameCount) * 1000LL) / static_cast<int64_t>(sampleRateHz);

    const bool touchesFadeIn = fadeInMs > 0 && chunkStartMs < fadeInMs;
    const bool touchesFadeOut = fadeOutMs > 0 && (clipDurationMs - chunkEndMs) < fadeOutMs;
    if (!touchesFadeIn && !touchesFadeOut) {
        ScaleConstantGainInPlace(samples, static_cast<size_t>(frameCount) * static_cast<size_t>(channels), normGain);
        return;
    }

    for (int64_t f = 0; f < frameCount; ++f) {
        const int64_t globalFrame = startFrameOffset + f;
        const int64_t posMs = (globalFrame * 1000LL) / static_cast<int64_t>(sampleRateHz);
        const float gain = normGain * ComputeFadeGain(posMs, clipDurationMs, fadeInMs, fadeOutMs);
        const size_t base = static_cast<size_t>(f) * static_cast<size_t>(channels);
        for (int32_t ch = 0; ch < channels; ++ch) {
            const float scaled = std::round(static_cast<float>(samples[base + ch]) * gain);
            samples[base + ch] = static_cast<int16_t>(std::clamp(scaled, -32768.0f, 32767.0f));
        }
    }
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
    const int64_t totalFrames = static_cast<int64_t>(samples.size() / static_cast<size_t>(channels));
    if (totalFrames <= 0) return;

    const float normGain = normalizePeak ? ComputePeakNormalizationGain(samples) : 1.0f;
    ApplyFadeEnvelopePcm16Chunk(
        samples.data(),
        samples.size(),
        0,
        totalFrames,
        sampleRateHz,
        channels,
        fadeInMs,
        fadeOutMs,
        normGain
    );
}

}  // namespace nexotool
