#include "audio_dsp.hpp"
#include "batch_queue_planner.hpp"
#include "container_metadata.hpp"
#include "timeline_planner.hpp"

#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>

namespace {

int gFailureCount = 0;

void ExpectTrue(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "[FAIL] line " << line << ": expected true for (" << expr << ")\n";
        ++gFailureCount;
    }
}

void ExpectFalse(bool condition, const char* expr, int line) {
    if (condition) {
        std::cerr << "[FAIL] line " << line << ": expected false for (" << expr << ")\n";
        ++gFailureCount;
    }
}

template <typename A, typename B>
void ExpectEq(const A& expected, const B& actual, const char* label, int line) {
    if (!(expected == actual)) {
        std::cerr << "[FAIL] line " << line << " (" << label << "): expected=" << expected
                  << ", actual=" << actual << "\n";
        ++gFailureCount;
    }
}

void ExpectNear(float expected, float actual, float eps, const char* label, int line) {
    if (std::fabs(expected - actual) > eps) {
        std::cerr << "[FAIL] line " << line << " (" << label << "): expected=" << expected
                  << ", actual=" << actual << "\n";
        ++gFailureCount;
    }
}

#define EXPECT_TRUE(x) ExpectTrue((x), #x, __LINE__)
#define EXPECT_FALSE(x) ExpectFalse((x), #x, __LINE__)
#define EXPECT_EQ(exp, act) ExpectEq((exp), (act), #act, __LINE__)
#define EXPECT_NEAR(exp, act, eps) ExpectNear((exp), (act), (eps), #act, __LINE__)

void TestUniformSplitTypeB() {
    const auto res = nexotool::PlanUniformSplitTypeB(
        180000LL, 60000LL, 3000LL, false, 10000LL
    );
    EXPECT_EQ(static_cast<int>(nexotool::EngineErrorCode::kNone), static_cast<int>(res.error));
    EXPECT_EQ(static_cast<size_t>(3), res.segments.size());

    EXPECT_EQ(0LL, res.segments[0].exportStartMs);
    EXPECT_EQ(60000LL, res.segments[0].exportEndMs);
    EXPECT_EQ(0LL, res.segments[0].appliedOverlapMs);

    EXPECT_EQ(57000LL, res.segments[1].exportStartMs);
    EXPECT_EQ(120000LL, res.segments[1].exportEndMs);
    EXPECT_EQ(3000LL, res.segments[1].appliedOverlapMs);

    EXPECT_EQ(117000LL, res.segments[2].exportStartMs);
    EXPECT_EQ(180000LL, res.segments[2].exportEndMs);
    EXPECT_EQ(3000LL, res.segments[2].appliedOverlapMs);
}

void TestUniformSplitMergeTailAndErrors() {
    const auto merged = nexotool::PlanUniformSplitTypeB(
        125000LL, 60000LL, 2000LL, true, 10000LL
    );
    EXPECT_EQ(static_cast<size_t>(2), merged.segments.size());
    EXPECT_EQ(58000LL, merged.segments[1].exportStartMs);
    EXPECT_EQ(125000LL, merged.segments[1].exportEndMs);

    const auto badDuration = nexotool::PlanUniformSplitTypeB(0LL, 60000LL, 3000LL, false, 5000LL);
    EXPECT_EQ(static_cast<int>(nexotool::EngineErrorCode::kInvalidDuration), static_cast<int>(badDuration.error));

    const auto badOverlap = nexotool::PlanUniformSplitTypeB(120000LL, 60000LL, -1LL, false, 5000LL);
    EXPECT_EQ(static_cast<int>(nexotool::EngineErrorCode::kInvalidOverlap), static_cast<int>(badOverlap.error));
}

void TestCustomSplitTypeB() {
    const auto res = nexotool::PlanCustomSplitTypeB(
        150000LL,
        {90000LL, 45000LL, 45000LL, -100LL, 200000LL},
        2000LL
    );
    EXPECT_EQ(static_cast<int>(nexotool::EngineErrorCode::kNone), static_cast<int>(res.error));
    EXPECT_EQ(static_cast<size_t>(3), res.segments.size());
    EXPECT_EQ(0LL, res.segments[0].exportStartMs);
    EXPECT_EQ(45000LL, res.segments[0].exportEndMs);
    EXPECT_EQ(43000LL, res.segments[1].exportStartMs);
    EXPECT_EQ(90000LL, res.segments[1].exportEndMs);
    EXPECT_EQ(88000LL, res.segments[2].exportStartMs);
    EXPECT_EQ(150000LL, res.segments[2].exportEndMs);
}

void TestBatchQueuePlanner() {
    const auto pair = nexotool::BuildSegmentArtifactNames("my.vlog clip", 2, "mp4", "jpg");
    EXPECT_EQ(std::string("my_vlog_clip_part02.mp4"), pair.mediaFileName);
    EXPECT_EQ(std::string("my_vlog_clip_part02_cover.jpg"), pair.coverFileName);

    EXPECT_TRUE(nexotool::CanTransitionJobState(nexotool::BatchJobState::kQueued, nexotool::BatchJobState::kRunning));
    EXPECT_TRUE(nexotool::CanTransitionJobState(nexotool::BatchJobState::kRunning, nexotool::BatchJobState::kCompleted));
    EXPECT_TRUE(nexotool::CanTransitionJobState(nexotool::BatchJobState::kFailed, nexotool::BatchJobState::kQueued));
    EXPECT_FALSE(nexotool::CanTransitionJobState(nexotool::BatchJobState::kCompleted, nexotool::BatchJobState::kRunning));
    EXPECT_FALSE(nexotool::CanTransitionJobState(nexotool::BatchJobState::kCancelled, nexotool::BatchJobState::kQueued));
}

void TestAudioDsp() {
    EXPECT_NEAR(0.0f, nexotool::ComputeFadeGain(0LL, 10000LL, 2000LL, 2000LL), 0.001f);
    EXPECT_NEAR(0.5f, nexotool::ComputeFadeGain(1000LL, 10000LL, 2000LL, 2000LL), 0.001f);
    EXPECT_NEAR(1.0f, nexotool::ComputeFadeGain(5000LL, 10000LL, 2000LL, 2000LL), 0.001f);
    EXPECT_NEAR(0.5f, nexotool::ComputeFadeGain(9000LL, 10000LL, 2000LL, 2000LL), 0.001f);

    // Silence normalization returns 1.0f safely
    std::vector<int16_t> silence(100, 0);
    EXPECT_NEAR(1.0f, nexotool::ComputePeakNormalizationGain(silence), 0.001f);

    // 1000 Hz sample rate stereo, 1000ms clip = 1000 frames (2000 samples)
    // Quiet signal amplitude = 4000 (~ -18 dBFS) -> target 0.95*32767 ~= 31128 -> gain ~= 7.782x
    std::vector<int16_t> samples(2000, 4000);
    const float normGain = nexotool::ComputePeakNormalizationGain(samples);
    EXPECT_NEAR((0.95f * 32767.0f) / 4000.0f, normGain, 0.05f);

    // Apply 200ms fade-in + 200ms fade-out + peak normalization
    nexotool::ApplyFadeEnvelopePcm16(samples, 1000, 2, 200LL, 200LL, true);
    EXPECT_EQ(static_cast<int16_t>(0), samples[0]);
    EXPECT_EQ(static_cast<int16_t>(0), samples[1]);
    // Middle frame (frame 500) is full normalized amplitude (~31129)
    EXPECT_TRUE(samples[1000] > 30500 && samples[1000] <= 32767);
    // Tail fades down cleanly
    EXPECT_TRUE(samples[1998] < 1000);

    // Chunked in-place DSP matches full-buffer output bit-for-bit
    std::vector<int16_t> fullRef(2000, 4000);
    std::vector<int16_t> chunked(2000, 4000);
    const float refGain = nexotool::ComputePeakNormalizationGain(fullRef);
    nexotool::ApplyFadeEnvelopePcm16(fullRef, 1000, 2, 200LL, 200LL, true);
    nexotool::ApplyFadeEnvelopePcm16Chunk(chunked.data(), 600, 0, 1000, 1000, 2, 200LL, 200LL, refGain);
    nexotool::ApplyFadeEnvelopePcm16Chunk(chunked.data() + 600, 800, 300, 1000, 1000, 2, 200LL, 200LL, refGain);
    nexotool::ApplyFadeEnvelopePcm16Chunk(chunked.data() + 1400, 600, 700, 1000, 1000, 2, 200LL, 200LL, refGain);
    for (size_t idx = 0; idx < fullRef.size(); ++idx) {
        EXPECT_EQ(fullRef[idx], chunked[idx]);
    }
}

void TestContainerMetadataId3() {
    const nexotool::Id3TagPayload payload{
        "Sunset",
        "NexoCut",
        "Studio",
        "image/jpeg",
        {0xFF, 0xD8, 0xFF, 0xD9}
    };
    const auto tag = nexotool::BuildId3v23Tag(payload);
    EXPECT_TRUE(tag.size() > 10);
    EXPECT_EQ('I', static_cast<char>(tag[0]));
    EXPECT_EQ('D', static_cast<char>(tag[1]));
    EXPECT_EQ('3', static_cast<char>(tag[2]));
    EXPECT_EQ(3, static_cast<int>(tag[3]));

    const std::string raw(tag.begin(), tag.end());
    EXPECT_TRUE(raw.find("TIT2") != std::string::npos);
    EXPECT_TRUE(raw.find("TPE1") != std::string::npos);
    EXPECT_TRUE(raw.find("TALB") != std::string::npos);
    EXPECT_TRUE(raw.find("APIC") != std::string::npos);
}

void TestContainerMetadataMp4Cover() {
    EXPECT_TRUE(nexotool::BuildMp4UdtaCoverBox("image/jpeg", {}).empty());

    const std::vector<uint8_t> jpegStub{0xFF, 0xD8, 0xFF, 0xE0, 0xFF, 0xD9};
    const auto udtaJpeg = nexotool::BuildMp4UdtaCoverBox("image/jpeg", jpegStub);
    EXPECT_EQ(static_cast<size_t>(85 + jpegStub.size()), udtaJpeg.size());
    const std::string rawJpeg(udtaJpeg.begin(), udtaJpeg.end());
    EXPECT_TRUE(rawJpeg.find("udta") != std::string::npos);
    EXPECT_TRUE(rawJpeg.find("meta") != std::string::npos);
    EXPECT_TRUE(rawJpeg.find("hdlr") != std::string::npos);
    EXPECT_TRUE(rawJpeg.find("ilst") != std::string::npos);
    EXPECT_TRUE(rawJpeg.find("covr") != std::string::npos);
    EXPECT_TRUE(rawJpeg.find("data") != std::string::npos);
    // Data box starts at offset 69; type indicator at 69 + 8..11 => byte 80 is 13 (JPEG)
    EXPECT_EQ(static_cast<uint8_t>(13), udtaJpeg[80]);

    const auto udtaPng = nexotool::BuildMp4UdtaCoverBox("image/png", jpegStub);
    EXPECT_EQ(static_cast<uint8_t>(14), udtaPng[80]);
}

}  // namespace

int main() {
    TestUniformSplitTypeB();
    TestUniformSplitMergeTailAndErrors();
    TestCustomSplitTypeB();
    TestBatchQueuePlanner();
    TestAudioDsp();
    TestContainerMetadataId3();
    TestContainerMetadataMp4Cover();

    if (gFailureCount != 0) {
        std::cerr << gFailureCount << " test assertion(s) failed.\n";
        return EXIT_FAILURE;
    }
    std::cout << "All nexotool_core C++17 tests passed.\n";
    return EXIT_SUCCESS;
}
