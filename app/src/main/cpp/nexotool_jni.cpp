#include <jni.h>

#include <cstdint>
#include <vector>

#include "audio_dsp.hpp"
#include "batch_queue_planner.hpp"
#include "container_metadata.hpp"
#include "timeline_planner.hpp"

namespace {

// Packed output per segment: [index, coreStartMs, coreEndMs, exportStartMs, exportEndMs, appliedOverlapMs]
jlongArray PackSegments(JNIEnv* env, const nexotool::TimelinePlanResult& result) {
    if (result.error != nexotool::EngineErrorCode::kNone) {
        return nullptr;
    }
    const jsize stride = 6;
    const jsize totalLen = static_cast<jsize>(result.segments.size()) * stride;
    jlongArray out = env->NewLongArray(totalLen);
    if (out == nullptr) return nullptr;

    std::vector<jlong> buffer;
    buffer.reserve(static_cast<size_t>(totalLen));
    for (const auto& seg : result.segments) {
        buffer.push_back(static_cast<jlong>(seg.index));
        buffer.push_back(static_cast<jlong>(seg.coreStartMs));
        buffer.push_back(static_cast<jlong>(seg.coreEndMs));
        buffer.push_back(static_cast<jlong>(seg.exportStartMs));
        buffer.push_back(static_cast<jlong>(seg.exportEndMs));
        buffer.push_back(static_cast<jlong>(seg.appliedOverlapMs));
    }
    if (totalLen > 0) {
        env->SetLongArrayRegion(out, 0, totalLen, buffer.data());
    }
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jlongArray JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativePlanUniformTypeB(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong totalDurationMs,
    jlong segmentDurationMs,
    jlong overlapMs,
    jboolean mergeShortTail,
    jlong minTailDurationMs
) {
    const auto res = nexotool::PlanUniformSplitTypeB(
        static_cast<int64_t>(totalDurationMs),
        static_cast<int64_t>(segmentDurationMs),
        static_cast<int64_t>(overlapMs),
        mergeShortTail == JNI_TRUE,
        static_cast<int64_t>(minTailDurationMs)
    );
    return PackSegments(env, res);
}

JNIEXPORT jlongArray JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativePlanCustomTypeB(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong totalDurationMs,
    jlongArray cutPointsMs,
    jlong overlapMs
) {
    std::vector<int64_t> cuts;
    if (cutPointsMs != nullptr) {
        const jsize len = env->GetArrayLength(cutPointsMs);
        if (len > 0) {
            std::vector<jlong> tmp(static_cast<size_t>(len));
            env->GetLongArrayRegion(cutPointsMs, 0, len, tmp.data());
            cuts.reserve(tmp.size());
            for (jlong v : tmp) cuts.push_back(static_cast<int64_t>(v));
        }
    }
    const auto res = nexotool::PlanCustomSplitTypeB(
        static_cast<int64_t>(totalDurationMs),
        cuts,
        static_cast<int64_t>(overlapMs)
    );
    return PackSegments(env, res);
}

JNIEXPORT jfloat JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativeComputeFadeGain(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong positionMs,
    jlong clipDurationMs,
    jlong fadeInMs,
    jlong fadeOutMs
) {
    return nexotool::ComputeFadeGain(
        static_cast<int64_t>(positionMs),
        static_cast<int64_t>(clipDurationMs),
        static_cast<int64_t>(fadeInMs),
        static_cast<int64_t>(fadeOutMs)
    );
}

JNIEXPORT jshortArray JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativeApplyFadeEnvelopePcm16(
    JNIEnv* env,
    jobject /*thiz*/,
    jshortArray pcmSamples,
    jint sampleRateHz,
    jint channels,
    jlong fadeInMs,
    jlong fadeOutMs,
    jboolean normalizePeak
) {
    if (pcmSamples == nullptr) return nullptr;
    const jsize len = env->GetArrayLength(pcmSamples);
    std::vector<int16_t> samples(static_cast<size_t>(len));
    if (len > 0) {
        env->GetShortArrayRegion(
            pcmSamples,
            0,
            len,
            reinterpret_cast<jshort*>(samples.data())
        );
    }
    nexotool::ApplyFadeEnvelopePcm16(
        samples,
        static_cast<int32_t>(sampleRateHz),
        static_cast<int32_t>(channels),
        static_cast<int64_t>(fadeInMs),
        static_cast<int64_t>(fadeOutMs),
        normalizePeak == JNI_TRUE
    );
    jshortArray out = env->NewShortArray(len);
    if (out != nullptr && len > 0) {
        env->SetShortArrayRegion(out, 0, len, reinterpret_cast<const jshort*>(samples.data()));
    }
    return out;
}

JNIEXPORT jboolean JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativeApplyFadeEnvelopePcm16InPlace(
    JNIEnv* env,
    jobject /*thiz*/,
    jobject directBuffer,
    jint sampleCount,
    jlong startFrameOffset,
    jlong totalFrames,
    jint sampleRateHz,
    jint channels,
    jlong fadeInMs,
    jlong fadeOutMs,
    jfloat normGain
) {
    if (directBuffer == nullptr || sampleCount < 0) return JNI_FALSE;
    void* ptr = env->GetDirectBufferAddress(directBuffer);
    const jlong capacityBytes = env->GetDirectBufferCapacity(directBuffer);
    if (ptr == nullptr || capacityBytes < static_cast<jlong>(sampleCount) * 2LL) {
        return JNI_FALSE;
    }
    nexotool::ApplyFadeEnvelopePcm16Chunk(
        reinterpret_cast<int16_t*>(ptr),
        static_cast<size_t>(sampleCount),
        static_cast<int64_t>(startFrameOffset),
        static_cast<int64_t>(totalFrames),
        static_cast<int32_t>(sampleRateHz),
        static_cast<int32_t>(channels),
        static_cast<int64_t>(fadeInMs),
        static_cast<int64_t>(fadeOutMs),
        static_cast<float>(normGain)
    );
    return JNI_TRUE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativeBuildId3v23Tag(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring title,
    jstring artist,
    jstring album,
    jstring coverMime,
    jbyteArray coverBytes
) {
    auto toStdString = [env](jstring str) -> std::string {
        if (str == nullptr) return "";
        const char* chars = env->GetStringUTFChars(str, nullptr);
        if (chars == nullptr) return "";
        std::string copy(chars);
        env->ReleaseStringUTFChars(str, chars);
        return copy;
    };

    nexotool::Id3TagPayload payload;
    payload.title = toStdString(title);
    payload.artist = toStdString(artist);
    payload.album = toStdString(album);
    payload.coverMimeType = toStdString(coverMime);

    if (coverBytes != nullptr) {
        const jsize len = env->GetArrayLength(coverBytes);
        if (len > 0) {
            payload.coverBytes.resize(static_cast<size_t>(len));
            env->GetByteArrayRegion(
                coverBytes,
                0,
                len,
                reinterpret_cast<jbyte*>(payload.coverBytes.data())
            );
        }
    }

    const auto tag = nexotool::BuildId3v23Tag(payload);
    jbyteArray out = env->NewByteArray(static_cast<jsize>(tag.size()));
    if (out != nullptr && !tag.empty()) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(tag.size()), reinterpret_cast<const jbyte*>(tag.data()));
    }
    return out;
}

JNIEXPORT jobjectArray JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativeBuildSegmentArtifactNames(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring baseName,
    jint partIndex,
    jstring mediaExtension,
    jstring coverExtension
) {
    auto toStdString = [env](jstring str) -> std::string {
        if (str == nullptr) return "";
        const char* chars = env->GetStringUTFChars(str, nullptr);
        if (chars == nullptr) return "";
        std::string copy(chars);
        env->ReleaseStringUTFChars(str, chars);
        return copy;
    };

    const auto pair = nexotool::BuildSegmentArtifactNames(
        toStdString(baseName),
        static_cast<int32_t>(partIndex),
        toStdString(mediaExtension),
        toStdString(coverExtension)
    );

    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) return nullptr;
    jobjectArray result = env->NewObjectArray(2, stringClass, nullptr);
    if (result == nullptr) return nullptr;
    env->SetObjectArrayElement(result, 0, env->NewStringUTF(pair.mediaFileName.c_str()));
    env->SetObjectArrayElement(result, 1, env->NewStringUTF(pair.coverFileName.c_str()));
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativeCanTransitionJobState(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jint fromOrdinal,
    jint toOrdinal
) {
    if (fromOrdinal < 0 || fromOrdinal > 5 || toOrdinal < 0 || toOrdinal > 5) {
        return JNI_FALSE;
    }
    const auto fromState = static_cast<nexotool::BatchJobState>(fromOrdinal);
    const auto toState = static_cast<nexotool::BatchJobState>(toOrdinal);
    return nexotool::CanTransitionJobState(fromState, toState) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_nexo_tool_core_nativeengine_JniNativeBridge_nativeBuildMp4UdtaCoverBox(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring coverMime,
    jbyteArray coverBytes
) {
    std::string mime;
    if (coverMime != nullptr) {
        const char* chars = env->GetStringUTFChars(coverMime, nullptr);
        if (chars != nullptr) {
            mime.assign(chars);
            env->ReleaseStringUTFChars(coverMime, chars);
        }
    }

    std::vector<uint8_t> bytes;
    if (coverBytes != nullptr) {
        const jsize len = env->GetArrayLength(coverBytes);
        if (len > 0) {
            bytes.resize(static_cast<size_t>(len));
            env->GetByteArrayRegion(coverBytes, 0, len, reinterpret_cast<jbyte*>(bytes.data()));
        }
    }

    const auto box = nexotool::BuildMp4UdtaCoverBox(mime, bytes);
    jbyteArray out = env->NewByteArray(static_cast<jsize>(box.size()));
    if (out != nullptr && !box.empty()) {
        env->SetByteArrayRegion(out, 0, static_cast<jsize>(box.size()), reinterpret_cast<const jbyte*>(box.data()));
    }
    return out;
}

}  // extern "C"
