#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace nexotool {

enum class EngineErrorCode {
    kNone = 0,
    kInvalidDuration = 1,
    kInvalidSegmentDuration = 2,
    kInvalidOverlap = 3,
    kInvalidCustomCuts = 4,
    kInvalidRange = 5
};

struct PlannedSegment {
    int32_t index;              // 1-based display index
    int64_t coreStartMs;        // Logical content boundary start (b_i)
    int64_t coreEndMs;          // Logical content boundary end (b_{i+1})
    int64_t exportStartMs;      // Actual export start (max(0, b_i - overlapMs) for i >= 1)
    int64_t exportEndMs;        // Actual export end (b_{i+1})
    int64_t appliedOverlapMs;   // Actual pre-roll overlap added to this segment
};

struct TimelinePlanResult {
    EngineErrorCode error = EngineErrorCode::kNone;
    std::string errorMessage;
    std::vector<PlannedSegment> segments;
};

/**
 * Type-B overlap formula:
 *  - Core boundaries b_0 = 0 < b_1 < ... < b_n = totalDurationMs
 *  - Segment 0: export = [b_0, b_1], appliedOverlap = 0
 *  - Segment i >= 1: exportStart = max(0, b_i - overlapMs), exportEnd = b_{i+1}
 */
TimelinePlanResult PlanUniformSplitTypeB(
    int64_t totalDurationMs,
    int64_t segmentDurationMs,
    int64_t overlapMs,
    bool mergeShortTail,
    int64_t minTailDurationMs
);

TimelinePlanResult PlanCustomSplitTypeB(
    int64_t totalDurationMs,
    const std::vector<int64_t>& cutPointsMs,
    int64_t overlapMs
);

}  // namespace nexotool
