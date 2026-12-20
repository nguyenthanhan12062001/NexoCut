#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace nexotool {

struct Id3TagPayload {
    std::string title;
    std::string artist;
    std::string album;
    std::string coverMimeType;  // e.g. "image/jpeg"
    std::vector<uint8_t> coverBytes;
};

/**
 * Serializes a valid ID3v2.3 tag header + TIT2/TPE1/TALB text frames + optional APIC cover art frame.
 */
std::vector<uint8_t> BuildId3v23Tag(const Id3TagPayload& payload);

/**
 * Builds an ISO-BMFF / QuickTime `udta -> meta -> hdlr + ilst -> covr -> data` box for MP4 cover art.
 */
std::vector<uint8_t> BuildMp4UdtaCoverBox(
    const std::string& coverMimeType,
    const std::vector<uint8_t>& coverBytes
);

}  // namespace nexotool
