#pragma once

#include <cstddef>
#include <cstdint>
#include <cstring>

namespace dantes::boot {

// A driver version number alone does not identify a Vulkan pipeline cache.
// Compare the entire standard version-one header before calling the driver.
inline bool AcceptBlob(const void* data, size_t size, uint32_t vendor, uint32_t device,
                       const uint8_t* uuid) noexcept {
  if (!data || size <= 32 || size > (128u << 20) || !uuid) return false;
  uint32_t header[4];
  std::memcpy(header, data, sizeof(header));
  return header[0] == 32 && header[1] == 1 && header[2] == vendor && header[3] == device &&
         std::memcmp(static_cast<const uint8_t*>(data) + sizeof(header), uuid, 16) == 0;
}

// A checkpoint is a counter sample, not proof that the image contains game pixels.
struct Progress {
  uint64_t guest = 0, present = 0;
  int64_t start_ms = -1, last_change = 0, last_present = 0;
  unsigned emitted = 0;
  bool reported = false;
  const char* check(int64_t now, bool foreground, uint64_t frames, uint64_t shown) {
    if (emitted >= 8) return nullptr;
    if (!foreground) {
      last_change = last_present = now;
      return nullptr;
    }
    if (start_ms < 0) start_ms = last_change = last_present = now;
    const bool first_guest = frames && !guest;
    const bool first_present = shown && !present;
    const bool advanced = guest != frames;
    if (advanced) last_change = now;
    if (present != shown) last_present = now;
    guest = frames;
    present = shown;
    const char* event = nullptr;
    if (first_guest || first_present) {
      event = frames && shown ? "guest+present" : frames ? "first-guest" : "first-present";
    } else if (now - last_change >= 8000) {
      if (!reported) event = frames ? "guest-stall" : "no-guest-swap";
    } else if (frames && now - last_present >= 8000) {
      if (!reported) event = "present-stall";
    } else if (reported) {
      event = "resumed";
    }
    if (event) {
      reported = now - last_change >= 8000 || (frames && now - last_present >= 8000);
      ++emitted;
    }
    return event;
  }
};

}  // namespace dantes::boot
