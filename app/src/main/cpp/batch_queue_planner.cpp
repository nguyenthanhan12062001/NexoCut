#include "batch_queue_planner.hpp"

#include <algorithm>
#include <cctype>
#include <iomanip>
#include <sstream>

namespace nexotool {
namespace {

std::string SanitizeBaseName(const std::string& raw) {
    std::string out;
    out.reserve(raw.size());
    for (unsigned char ch : raw) {
        if (std::isalnum(ch) || ch == '_' || ch == '-') {
            out.push_back(static_cast<char>(ch));
        } else if (ch == ' ' || ch == '.') {
            if (!out.empty() && out.back() != '_') {
                out.push_back('_');
            }
        }
    }
    while (!out.empty() && out.back() == '_') {
        out.pop_back();
    }
    return out.empty() ? "nexotool_output" : out;
}

}  // namespace

ArtifactPairNames BuildSegmentArtifactNames(
    const std::string& baseName,
    int32_t partIndex,
    const std::string& mediaExtension,
    const std::string& coverExtension
) {
    std::ostringstream part;
    part << SanitizeBaseName(baseName) << "_part" << std::setw(2) << std::setfill('0') << std::max(1, partIndex);
    const std::string stem = part.str();
    return ArtifactPairNames{
        stem + "." + mediaExtension,
        stem + "_cover." + coverExtension
    };
}

bool CanTransitionJobState(BatchJobState from, BatchJobState to) {
    if (from == to) return false;
    switch (from) {
        case BatchJobState::kQueued:
            return to == BatchJobState::kRunning || to == BatchJobState::kPaused || to == BatchJobState::kCancelled;
        case BatchJobState::kRunning:
            return to == BatchJobState::kPaused || to == BatchJobState::kCompleted ||
                   to == BatchJobState::kFailed || to == BatchJobState::kCancelled;
        case BatchJobState::kPaused:
            return to == BatchJobState::kQueued || to == BatchJobState::kRunning || to == BatchJobState::kCancelled;
        case BatchJobState::kFailed:
            return to == BatchJobState::kQueued;
        case BatchJobState::kCompleted:
        case BatchJobState::kCancelled:
            return false;
    }
    return false;
}

}  // namespace nexotool
