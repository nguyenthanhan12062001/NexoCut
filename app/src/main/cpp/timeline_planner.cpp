#include "timeline_planner.hpp"

#include <algorithm>

namespace nexotool {
namespace {

TimelinePlanResult BuildFromBoundaries(
    const std::vector<int64_t>& boundaries,
    int64_t overlapMs
) {
    TimelinePlanResult result;
    if (boundaries.size() < 2) {
        result.error = EngineErrorCode::kInvalidCustomCuts;
        result.errorMessage = "At least two timeline boundaries are required.";
        return result;
    }
    if (overlapMs < 0) {
        result.error = EngineErrorCode::kInvalidOverlap;
        result.errorMessage = "Overlap duration must be >= 0 ms.";
        return result;
    }

    result.segments.reserve(boundaries.size() - 1);
    for (size_t i = 0; i + 1 < boundaries.size(); ++i) {
        const int64_t coreStart = boundaries[i];
        const int64_t coreEnd = boundaries[i + 1];
        if (coreEnd <= coreStart) {
            result.error = EngineErrorCode::kInvalidCustomCuts;
            result.errorMessage = "Timeline boundaries must be strictly increasing.";
            result.segments.clear();
            return result;
        }
        const int64_t exportStart = (i == 0) ? coreStart : std::max<int64_t>(0, coreStart - overlapMs);
        const int64_t appliedOverlap = coreStart - exportStart;

        result.segments.push_back(PlannedSegment{
            static_cast<int32_t>(i + 1),
            coreStart,
            coreEnd,
            exportStart,
            coreEnd,
            appliedOverlap
        });
    }
    return result;
}

}  // namespace

TimelinePlanResult PlanUniformSplitTypeB(
    int64_t totalDurationMs,
    int64_t segmentDurationMs,
    int64_t overlapMs,
    bool mergeShortTail,
    int64_t minTailDurationMs
) {
    TimelinePlanResult errorResult;
    if (totalDurationMs <= 0) {
        errorResult.error = EngineErrorCode::kInvalidDuration;
        errorResult.errorMessage = "Total video duration must be > 0 ms.";
        return errorResult;
    }
    if (segmentDurationMs <= 0) {
        errorResult.error = EngineErrorCode::kInvalidSegmentDuration;
        errorResult.errorMessage = "Segment duration must be > 0 ms.";
        return errorResult;
    }
    if (overlapMs < 0) {
        errorResult.error = EngineErrorCode::kInvalidOverlap;
        errorResult.errorMessage = "Overlap duration must be >= 0 ms.";
        return errorResult;
    }

    std::vector<int64_t> boundaries;
    boundaries.push_back(0);
    int64_t cursor = segmentDurationMs;
    while (cursor < totalDurationMs) {
        boundaries.push_back(cursor);
        cursor += segmentDurationMs;
    }
    boundaries.push_back(totalDurationMs);

    if (mergeShortTail && boundaries.size() >= 3) {
        const int64_t tailLength = boundaries.back() - boundaries[boundaries.size() - 2];
        if (tailLength < minTailDurationMs) {
            boundaries.erase(boundaries.end() - 2);
        }
    }

    return BuildFromBoundaries(boundaries, overlapMs);
}

TimelinePlanResult PlanCustomSplitTypeB(
    int64_t totalDurationMs,
    const std::vector<int64_t>& cutPointsMs,
    int64_t overlapMs
) {
    TimelinePlanResult errorResult;
    if (totalDurationMs <= 0) {
        errorResult.error = EngineErrorCode::kInvalidDuration;
        errorResult.errorMessage = "Total video duration must be > 0 ms.";
        return errorResult;
    }
    if (overlapMs < 0) {
        errorResult.error = EngineErrorCode::kInvalidOverlap;
        errorResult.errorMessage = "Overlap duration must be >= 0 ms.";
        return errorResult;
    }

    std::vector<int64_t> filtered;
    filtered.reserve(cutPointsMs.size());
    for (int64_t cut : cutPointsMs) {
        if (cut > 0 && cut < totalDurationMs) {
            filtered.push_back(cut);
        }
    }
    std::sort(filtered.begin(), filtered.end());
    filtered.erase(std::unique(filtered.begin(), filtered.end()), filtered.end());

    std::vector<int64_t> boundaries;
    boundaries.reserve(filtered.size() + 2);
    boundaries.push_back(0);
    for (int64_t cut : filtered) {
        boundaries.push_back(cut);
    }
    boundaries.push_back(totalDurationMs);

    return BuildFromBoundaries(boundaries, overlapMs);
}

}  // namespace nexotool
