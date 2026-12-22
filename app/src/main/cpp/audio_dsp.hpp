#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace nexotool {

/**
 * Computes normalized linear gain in [0.0f, 1.0f] at positionMs inside a trimmed clip
 * of length clipDurationMs with independent Fade In and Fade Out durations.
 */
float ComputeFadeGain(
    int64_t positionMs,
    int64_t clipDurationMs,
    int64_t fadeInMs,
    int64_t fadeOutMs
);

/**
 * Computes safe peak normalization multiplier targeting ~ -0.45 dBFS (0.95 * 32767)
 * capped at [1.0f, 8.0f] so quiet audio scales cleanly without clipping or noise explosion.
 */
float ComputePeakNormalizationGain(const std::vector<int16_t>& samples);

/**
 * Applies trim fade envelope and peak normalization in-place on a streaming chunk of
 * interleaved 16-bit PCM samples starting at startFrameOffset. Uses ARM NEON SIMD
 * on arm64-v8a for constant-gain interior spans.
 */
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
);

/**
 * Applies trim fade envelope (and optional peak normalization) in-place on 16-bit interleaved PCM samples.
 */
void ApplyFadeEnvelopePcm16(
    std::vector<int16_t>& samples,
    int32_t sampleRateHz,
    int32_t channels,
    int64_t fadeInMs,
    int64_t fadeOutMs,
    bool normalizePeak = false
);

}  // namespace nexotool
