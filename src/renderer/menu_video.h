#pragma once

#include "../menu_transition.h"
#include "../guest_memory.h"
#include <rex/graphics/pipeline/texture/util.h>
#include <rex/graphics/xenos.h>
#include <android/log.h>

namespace dantes::menu {
namespace gpu = rex::graphics;

// Take a read-only sample of the *bound* luma surface, not of a cached
// texture view. VP6 uses 8-bit planes. Ignore color/depth targets, mip chains
// and unrelated sizes. The host layout (720p / 1080p) does not affect this.
inline bool IsLuma(const gpu::xenos::xe_gpu_texture_fetch_t& f) noexcept {
  using namespace gpu::xenos;
  return f.type == FetchConstantType::kTexture &&
         (f.format == TextureFormat::k_8 || f.format == TextureFormat::k_8_A ||
          f.format == TextureFormat::k_8_B) &&
         f.dimension == DataDimension::k2DOrStacked && !f.stacked &&
         f.size_2d.width == 1279 && f.size_2d.height >= 719 && f.size_2d.height <= 767 &&
         f.pitch >= 40 && f.pitch <= 64 && !f.mip_min_level && f.base_address;
}

// A larger batch or a recycled resolve address alone is not a video.
// Require a chroma plane bound by the same pixel shader for these cases.
inline bool IsChroma(const gpu::xenos::xe_gpu_texture_fetch_t& f) noexcept {
  using namespace gpu::xenos;
  return f.type == FetchConstantType::kTexture && f.base_address &&
         (f.format == TextureFormat::k_8 || f.format == TextureFormat::k_8_A ||
          f.format == TextureFormat::k_8_B || f.format == TextureFormat::k_8_8) &&
         f.dimension == DataDimension::k2DOrStacked && !f.stacked &&
         f.size_2d.width == 639 && f.size_2d.height >= 359 && f.size_2d.height <= 383;
}

inline bool ShouldOmit(SmokeGuard& guard, const gpu::xenos::xe_gpu_texture_fetch_t& f,
                       const uint8_t* physical) noexcept {
  if (!physical || !IsLuma(f)) return false;
  const uint32_t address = (uint32_t(f.base_address) & 0x1ffffu) << 12;
  uint32_t pitch = f.pitch << 5;
  if (!f.tiled) pitch = (pitch + 255u) & ~255u;
  const uint32_t span = pitch * (f.tiled ? 736u : 720u);
  if (address < 65536 || !guest::IsPhysicalRange(address, span) ||
      address + span > guest::kPhysicalMemorySize - 65536u) return false;
  constexpr uint32_t swap[4] = {0, 1, 3, 2};
  const uint32_t byte_xor = swap[uint32_t(f.endianness)];
  const auto at = [&](uint32_t x, uint32_t y) {
    uint32_t pos = f.tiled ? uint32_t(gpu::texture_util::GetTiledOffset2D(x,y,pitch,0))
                           : y * pitch + x;
    return physical[address + (pos ^ byte_xor)];
  };
  auto sample = SampleSmoke(at);
  // Some movies are stored bottom-up. Only try the reverse orientation
  // for a dark top and bright lower left. Require the stricter fingerprint.
  if (!sample.matches && at(420, 20) < 48 && at(420, 699) > 80) {
    const auto reversed = SampleSmoke([&](uint32_t x, uint32_t y) { return at(x, 719 - y); });
    if (reversed.backdrop) sample = reversed;
  }
  return guard.observe(sample, decoder.load(std::memory_order_relaxed));
}

inline std::atomic<uint32_t> seen_events{0}, filtered_events{0}, released_events{0};

inline void Finish(SmokeGuard& guard, const char* backend, uint32_t draws,
                   uint32_t resolves) noexcept {
  const auto event = guard.finish(draws, resolves, decoder.load(std::memory_order_relaxed));
  using Event = SmokeGuard::Event;
  if (event == Event::None) return;
  if (event == Event::Seen) seen_events.fetch_add(1, std::memory_order_relaxed);
  if (event == Event::Filtered) filtered_events.fetch_add(1, std::memory_order_relaxed);
  if (event == Event::Released) released_events.fetch_add(1, std::memory_order_relaxed);
  // A sparse background may repeatedly enter/leave the guard. Do not flood
  // logcat or issue a file write from either render thread.
  static std::atomic<uint32_t> logged{0};
  if (logged.load(std::memory_order_relaxed) >= 32) return;
  logged.fetch_add(1, std::memory_order_relaxed);
  const char* action = event == Event::Seen ? "matched" :
                       event == Event::Filtered ? "filtered" :
                       event == Event::Released ? "released" : "3d";
  __android_log_print(ANDROID_LOG_INFO, "DantesSmoke", "%s %s draws=%u copies=%u",
                      backend, action, draws, resolves);
}
}  // namespace dantes::menu

