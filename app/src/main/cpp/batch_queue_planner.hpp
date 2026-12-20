#pragma once

#include <cstdint>
#include <string>

namespace nexotool {

enum class BatchJobState {
    kQueued = 0,
    kRunning = 1,
    kPaused = 2,
    kCompleted = 3,
    kFailed = 4,
    kCancelled = 5
};

struct ArtifactPairNames {
    std::string mediaFileName;
    std::string coverFileName;
};

ArtifactPairNames BuildSegmentArtifactNames(
    const std::string& baseName,
    int32_t partIndex,
    const std::string& mediaExtension,
    const std::string& coverExtension
);

bool CanTransitionJobState(BatchJobState from, BatchJobState to);

}  // namespace nexotool
