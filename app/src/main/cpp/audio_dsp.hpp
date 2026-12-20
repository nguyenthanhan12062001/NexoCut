#pragma once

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
 * Applies trim fade envelope in-place on 16-bit interleaved PCM samples.
 */
void ApplyFadeEnvelopePcm16(
    std::vector<int16_t>& samples,
    int32_t sampleRateHz,
    int32_t channels,
    int64_t fadeInMs,
    int64_t fadeOutMs
);

}  // namespace nexotool
