#include "container_metadata.hpp"

#include <cstring>

namespace nexotool {
namespace {

void AppendBigEndian32(std::vector<uint8_t>& out, uint32_t value) {
    out.push_back(static_cast<uint8_t>((value >> 24) & 0xFFu));
    out.push_back(static_cast<uint8_t>((value >> 16) & 0xFFu));
    out.push_back(static_cast<uint8_t>((value >> 8) & 0xFFu));
    out.push_back(static_cast<uint8_t>(value & 0xFFu));
}

void AppendSyncSafe32(std::vector<uint8_t>& out, uint32_t value) {
    out.push_back(static_cast<uint8_t>((value >> 21) & 0x7Fu));
    out.push_back(static_cast<uint8_t>((value >> 14) & 0x7Fu));
    out.push_back(static_cast<uint8_t>((value >> 7) & 0x7Fu));
    out.push_back(static_cast<uint8_t>(value & 0x7Fu));
}

void AppendTextFrame(std::vector<uint8_t>& body, const char frameId[4], const std::string& text) {
    if (text.empty()) return;
    const uint32_t frameSize = static_cast<uint32_t>(1 + text.size());
    body.insert(body.end(), frameId, frameId + 4);
    AppendBigEndian32(body, frameSize);
    body.push_back(0x00);
    body.push_back(0x00);
    body.push_back(0x03);  // UTF-8 encoding marker for widest compatibility
    body.insert(body.end(), text.begin(), text.end());
}

void AppendApicFrame(std::vector<uint8_t>& body, const std::string& mime, const std::vector<uint8_t>& imageBytes) {
    if (imageBytes.empty() || mime.empty()) return;
    // encoding (1) + mime + NUL (1) + picture type front cover 0x03 (1) + empty description NUL (1) + data
    const uint32_t frameSize = static_cast<uint32_t>(1 + mime.size() + 1 + 1 + 1 + imageBytes.size());
    const char frameId[4] = {'A', 'P', 'I', 'C'};
    body.insert(body.end(), frameId, frameId + 4);
    AppendBigEndian32(body, frameSize);
    body.push_back(0x00);
    body.push_back(0x00);
    body.push_back(0x00);  // ISO-8859-1 for MIME & description
    body.insert(body.end(), mime.begin(), mime.end());
    body.push_back(0x00);
    body.push_back(0x03);  // Cover (front)
    body.push_back(0x00);
    body.insert(body.end(), imageBytes.begin(), imageBytes.end());
}

}  // namespace

std::vector<uint8_t> BuildId3v23Tag(const Id3TagPayload& payload) {
    std::vector<uint8_t> body;
    AppendTextFrame(body, "TIT2", payload.title);
    AppendTextFrame(body, "TPE1", payload.artist);
    AppendTextFrame(body, "TALB", payload.album);
    AppendApicFrame(body, payload.coverMimeType, payload.coverBytes);

    std::vector<uint8_t> tag;
    tag.reserve(10 + body.size());
    tag.push_back('I');
    tag.push_back('D');
    tag.push_back('3');
    tag.push_back(0x03);  // ID3v2.3
    tag.push_back(0x00);
    tag.push_back(0x00);
    AppendSyncSafe32(tag, static_cast<uint32_t>(body.size()));
    tag.insert(tag.end(), body.begin(), body.end());
    return tag;
}

std::vector<uint8_t> BuildMp4UdtaCoverBox(
    const std::string& coverMimeType,
    const std::vector<uint8_t>& coverBytes
) {
    if (coverBytes.empty()) return {};

    const bool isPng = coverMimeType.find("png") != std::string::npos ||
                       coverMimeType.find("PNG") != std::string::npos;
    const uint32_t dataType = isPng ? 14u : 13u;  // 13 = JPEG, 14 = PNG

    const uint32_t dataSize = static_cast<uint32_t>(16 + coverBytes.size());
    const uint32_t covrSize = 8u + dataSize;
    const uint32_t ilstSize = 8u + covrSize;
    const uint32_t hdlrSize = 33u;
    const uint32_t metaSize = 12u + hdlrSize + ilstSize;
    const uint32_t udtaSize = 8u + metaSize;

    std::vector<uint8_t> out;
    out.reserve(udtaSize);

    auto appendTag = [&out](const char tag[4]) {
        out.insert(out.end(), tag, tag + 4);
    };

    // udta box
    AppendBigEndian32(out, udtaSize);
    appendTag("udta");

    // meta FullBox
    AppendBigEndian32(out, metaSize);
    appendTag("meta");
    AppendBigEndian32(out, 0u);  // version + flags

    // hdlr FullBox (33 bytes)
    AppendBigEndian32(out, hdlrSize);
    appendTag("hdlr");
    AppendBigEndian32(out, 0u);  // version + flags
    AppendBigEndian32(out, 0u);  // pre_defined
    appendTag("mdir");
    appendTag("appl");
    AppendBigEndian32(out, 0u);
    AppendBigEndian32(out, 0u);
    out.push_back(0x00);         // empty C-string name

    // ilst -> covr -> data
    AppendBigEndian32(out, ilstSize);
    appendTag("ilst");
    AppendBigEndian32(out, covrSize);
    appendTag("covr");
    AppendBigEndian32(out, dataSize);
    appendTag("data");
    AppendBigEndian32(out, dataType);
    AppendBigEndian32(out, 0u);  // locale
    out.insert(out.end(), coverBytes.begin(), coverBytes.end());

    return out;
}

}  // namespace nexotool
