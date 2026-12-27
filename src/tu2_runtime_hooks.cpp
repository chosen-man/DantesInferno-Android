// Runtime stability & performance hooks for Title Update 2 (TU2, 0xD70000):
//   - Audio voice null-guard recovery (prevents crash on corrupt/modified streams)
//   - GPU fence spin pause (prevents CPU core burn & thermal throttling on Android)
//   - Aligned 128-byte fast memmove

#include "guest_memory.h"

#include <rex/hook.h>
#include <rex/logging/macros.h>
#include <rex/ppc/context.h>

#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <thread>

namespace {

inline bool InOneRegion(uint32_t address, uint32_t size) noexcept {
  const uint64_t end = uint64_t(address) + size;
  return end <= 0x100000000ull && (address >= 0xE0000000u) == (end - 1 >= 0xE0000000u);
}

void PauseFenceSpin(bool waiting) noexcept {
  thread_local uint32_t streak = 0;
#if defined(__ANDROID__)
  thread_local std::chrono::steady_clock::time_point started;
#endif
  if (!waiting) {
    streak = 0;
    return;
  }
#if defined(__ANDROID__)
  if (streak++ == 0) started = std::chrono::steady_clock::now();
  if (std::chrono::steady_clock::now() - started < std::chrono::milliseconds(1)) {
    std::this_thread::yield();
    return;
  }
  std::this_thread::sleep_for(std::chrono::microseconds(200));
#else
  if (++streak < 32) {
    std::this_thread::yield();
    return;
  }
  std::this_thread::sleep_for(std::chrono::microseconds(250));
#endif
}

}  // namespace

// Audio stream corruption guards (upstream hells-gate-recomp audio_hooks.cpp)
REX_EXTERN(__imp__sub_824364F0);
REX_HOOK_RAW(sub_824364F0) {
  if (ctx.r3.u32 != 0) {
    __imp__sub_824364F0(ctx, base);
    return;
  }
  static std::atomic<uint32_t> count{0};
  const uint32_t n = ++count;
  if (n <= 20) {
    REXLOG_WARN("AUDIO(TU2): voice requested with no decoder (lr {:08X}), skipped ({})",
                uint32_t(ctx.lr), n);
  }
  ctx.r3.u64 = 0;
}

REX_EXTERN(__imp__sub_8243FF98);
REX_HOOK_RAW(sub_8243FF98) {
  if (ctx.r3.u32 != 0) {
    __imp__sub_8243FF98(ctx, base);
    return;
  }
  static std::atomic<uint32_t> count{0};
  const uint32_t n = ++count;
  if (n <= 20) {
    REXLOG_WARN("AUDIO(TU2): voice started with no sound entry (lr {:08X}), skipped ({})",
                uint32_t(ctx.lr), n);
  }
  ctx.r3.u64 = 0;
}

// GPU fence polling spin helper (TU2 0x827D5650)
REX_EXTERN(__imp__sub_827D5650);
REX_HOOK_RAW(sub_827D5650) {
  __imp__sub_827D5650(ctx, base);
  PauseFenceSpin(ctx.r3.u32 != 0);
}

// Aligned bulk copy fast path (TU2 0x82820E50)
REX_EXTERN(__imp__sub_82820E50);
REX_HOOK_RAW(sub_82820E50) {
  const uint32_t dst = ctx.r3.u32;
  const uint32_t src = ctx.r4.u32;
  const uint32_t size = ctx.r5.u32;
  if (!size || (size & 127u) || (dst & 127u) || (src & 15u) ||
      !InOneRegion(dst, size) || !InOneRegion(src, size)) {
    __imp__sub_82820E50(ctx, base);
    return;
  }
  std::memmove(guest::Ptr(base, dst), guest::Ptr(base, src), size);
  ctx.r3.u64 = dst + size;
  ctx.r4.u64 = src + size;
  ctx.r5.u64 = 0;
  ctx.r6.u64 = 16;
  ctx.r7.u64 = 32;
  ctx.r8.u64 = 48;
  ctx.r9.u64 = 64;
  ctx.r10.u64 = 80;
  ctx.r11.u64 = 96;
  ctx.r12.u64 = 112;
}
