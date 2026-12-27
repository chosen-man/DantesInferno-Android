#pragma once

// Hooks & guest runtime helpers for the Title Update 2 (TU2, 0xD70000)
// recompiled module (libdantes_inferno_tu2.so).
//
// Keeps src/dantes_inferno_hooks.h (Base 1.0 / TU0, 0xBA0000) completely
// untouched so the Base 1.0 binary and its PCH cache remain bit-for-bit stable.

#include "guest_memory.h"

#include <rex/logging/macros.h>
#include <rex/ppc.h>
#include <rex/runtime.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <csetjmp>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <thread>

#if defined(__ANDROID__)
#include <android/log.h>
#include "android_audio_policy.h"
#include "android_frame_policy.h"
#include <sched.h>
#include <time.h>
namespace dantes {
void ObserveMixedBlock(bool silent) noexcept;
}
#endif

// =============================================================================
// Shared guest engine statistics & FPS pacing (identical contract to Base 1.0)
// =============================================================================
inline std::atomic<float> g_guest_fps{0.0f};
inline std::atomic<float> g_guest_frametime_ms{0.0f};
inline std::atomic<uint64_t> g_guest_frame_count{0};
#if defined(__ANDROID__)
inline std::atomic<uint32_t> g_long_guest_frames{0}, g_peak_guest_us{0};
#endif
inline std::atomic<uint64_t> g_fast_guest_frames{0};
inline std::atomic<uint64_t> g_audio_submit_count{0};
inline std::atomic<int> g_target_fps_limit{40};
inline std::atomic<int64_t> g_last_swap_ns{0};
inline std::chrono::steady_clock::time_point g_next_frame_deadline{};
inline int g_last_pacing_fps_cap = 0;
inline std::atomic<int64_t> g_last_watchdog_log_sec{0};
inline double g_smoothed_guest_fps = 0.0;
inline double g_smoothed_guest_ft = 0.0;

inline void OnGuestVdSwap() {
  const int fps_cap = g_target_fps_limit.load(std::memory_order_relaxed);
  if (fps_cap != g_last_pacing_fps_cap) {
    g_last_pacing_fps_cap = fps_cap;
    g_next_frame_deadline = std::chrono::steady_clock::time_point{};
  }
  if (fps_cap > 0 && fps_cap < 60) {
    const auto frame_dur = std::chrono::nanoseconds(1000000000LL / fps_cap);
    const auto pre_now = std::chrono::steady_clock::now();
    if (fps_cap == 40) {
      const int64_t previous = g_last_swap_ns.load(std::memory_order_relaxed);
      const int64_t work_ns =
          std::chrono::duration_cast<std::chrono::nanoseconds>(pre_now.time_since_epoch()).count() - previous;
      if (previous > 0 && work_ns > 0 && work_ns <= 16666667LL) {
        g_fast_guest_frames.fetch_add(1, std::memory_order_relaxed);
      }
    }
    if (g_next_frame_deadline.time_since_epoch().count() > 0 && pre_now < g_next_frame_deadline) {
      std::this_thread::sleep_until(g_next_frame_deadline);
    }
    const auto after_sleep = std::chrono::steady_clock::now();
#if defined(__ANDROID__)
    using Ns = std::chrono::nanoseconds;
    const auto due = std::chrono::duration_cast<Ns>(g_next_frame_deadline.time_since_epoch()).count();
    const auto actual = std::chrono::duration_cast<Ns>(after_sleep.time_since_epoch()).count();
    g_next_frame_deadline = std::chrono::steady_clock::time_point(
        Ns(dantes::timing::NextDeadlineNs(due, actual, frame_dur.count())));
#else
    g_next_frame_deadline = g_next_frame_deadline.time_since_epoch().count() == 0 ||
        after_sleep > g_next_frame_deadline + frame_dur * 3
        ? after_sleep + frame_dur
        : std::max(g_next_frame_deadline + frame_dur, after_sleep);
#endif
  }

  const auto now = std::chrono::steady_clock::now();
  const int64_t now_ns =
      std::chrono::duration_cast<std::chrono::nanoseconds>(now.time_since_epoch()).count();
  g_guest_frame_count.fetch_add(1, std::memory_order_relaxed);

  const int64_t prev_ns = g_last_swap_ns.load(std::memory_order_relaxed);
  if (prev_ns > 0) {
#if defined(__ANDROID__)
    if (now_ns > prev_ns) {
      const uint32_t us = static_cast<uint32_t>(std::min<int64_t>((now_ns - prev_ns) / 1000, UINT32_MAX));
      if (us >= 50000) g_long_guest_frames.fetch_add(1, std::memory_order_relaxed);
      auto peak = g_peak_guest_us.load(std::memory_order_relaxed);
      while (us > peak && !g_peak_guest_us.compare_exchange_weak(peak, us, std::memory_order_relaxed)) {}
    }
#endif
    const double delta_ms = static_cast<double>(now_ns - prev_ns) * 1e-6;
    if (delta_ms > 0.0) {
      const double instant_fps = 1000.0 / delta_ms;
      if (g_smoothed_guest_fps <= 0.0) {
        g_smoothed_guest_fps = instant_fps;
        g_smoothed_guest_ft = delta_ms;
      } else {
        g_smoothed_guest_fps = g_smoothed_guest_fps * 0.80 + instant_fps * 0.20;
        g_smoothed_guest_ft = g_smoothed_guest_ft * 0.80 + delta_ms * 0.20;
      }
      g_guest_fps.store(static_cast<float>(g_smoothed_guest_fps), std::memory_order_relaxed);
      g_guest_frametime_ms.store(static_cast<float>(g_smoothed_guest_ft), std::memory_order_relaxed);
    }
  }
  g_last_swap_ns.store(now_ns, std::memory_order_relaxed);
}

// =============================================================================
// Nested, Key-Matched Guest setjmp / longjmp Stack for TU2 (sub_82879110 / sub_82878CD0)
// Matches Base 1.0's verified FiberJmpGuard so nested save/load fibers never
// overwrite an outer jmp_buf or longjmp back into a returned stack frame.
// =============================================================================
struct FiberJmpEntry {
  uint32_t ctx_addr = 0;
  jmp_buf env{};
  uint32_t saved_r1 = 0;
  uint32_t saved_r31 = 0;
};

inline constexpr size_t kMaxFiberJmpDepth = 32;
inline thread_local FiberJmpEntry g_fiber_jmp_stack[kMaxFiberJmpDepth];
inline thread_local size_t g_fiber_jmp_depth = 0;
inline thread_local uint32_t g_longjmp_target_ctx = 0;
inline thread_local uint64_t g_longjmp_return_value = 0;

inline jmp_buf* FiberPushJmpBuf(uint32_t ctx_addr, const PPCContext& ctx) noexcept {
  if (g_fiber_jmp_depth >= kMaxFiberJmpDepth) {
    REXLOG_ERROR("FIBER(TU2): jmp_buf stack overflow (depth={}), overwriting top slot for ctx=0x{:08X}",
                 g_fiber_jmp_depth, ctx_addr);
    FiberJmpEntry& top = g_fiber_jmp_stack[kMaxFiberJmpDepth - 1];
    top.ctx_addr = ctx_addr;
    top.saved_r1 = ctx.r1.u32;
    top.saved_r31 = ctx.r31.u32;
    return &top.env;
  }
  FiberJmpEntry& entry = g_fiber_jmp_stack[g_fiber_jmp_depth++];
  entry.ctx_addr = ctx_addr;
  entry.saved_r1 = ctx.r1.u32;
  entry.saved_r31 = ctx.r31.u32;
  return &entry.env;
}

inline void FiberPopJmpBuf(uint32_t ctx_addr) noexcept {
  for (size_t i = g_fiber_jmp_depth; i > 0; --i) {
    if (g_fiber_jmp_stack[i - 1].ctx_addr == ctx_addr) {
      g_fiber_jmp_depth = i - 1;
      return;
    }
  }
}

struct FiberJmpGuard {
  volatile size_t saved_depth = 0;
  volatile bool armed = false;

  FiberJmpGuard() noexcept = default;

  jmp_buf* arm(uint32_t ctx_addr, const PPCContext& ctx) noexcept {
    if (armed) {
      const size_t idx = saved_depth;
      if (idx < kMaxFiberJmpDepth) {
        g_fiber_jmp_depth = idx + 1;
        FiberJmpEntry& entry = g_fiber_jmp_stack[idx];
        entry.ctx_addr = ctx_addr;
        entry.saved_r1 = ctx.r1.u32;
        entry.saved_r31 = ctx.r31.u32;
        return &entry.env;
      }
    }
    saved_depth = g_fiber_jmp_depth;
    armed = true;
    return FiberPushJmpBuf(ctx_addr, ctx);
  }

  ~FiberJmpGuard() noexcept {
    if (armed) {
      const size_t target = saved_depth;
      if (g_fiber_jmp_depth > target) {
        g_fiber_jmp_depth = target;
      }
    }
  }
};

[[noreturn]] inline void FiberLongjmp(uint32_t ctx_addr, uint64_t return_value) {
  if (g_fiber_jmp_depth == 0) {
    REXLOG_ERROR("FIBER(TU2): longjmp(ctx=0x{:08X}, ret={}) with empty jmp_buf stack!",
                 ctx_addr, static_cast<int64_t>(return_value));
    std::abort();
  }
  size_t match_idx = g_fiber_jmp_depth - 1;
  bool matched = false;
  for (size_t i = g_fiber_jmp_depth; i > 0; --i) {
    if (g_fiber_jmp_stack[i - 1].ctx_addr == ctx_addr) {
      match_idx = i - 1;
      matched = true;
      break;
    }
  }
  if (!matched) {
    REXLOG_WARN("FIBER(TU2): longjmp ctx=0x{:08X} not found in stack (depth={}), falling back to top ctx=0x{:08X}",
                ctx_addr, g_fiber_jmp_depth, g_fiber_jmp_stack[match_idx].ctx_addr);
  }
  g_fiber_jmp_depth = match_idx + 1;
  g_longjmp_target_ctx = g_fiber_jmp_stack[match_idx].ctx_addr;
  g_longjmp_return_value = return_value;
  REXLOG_INFO("FIBER(TU2): longjmp ctx=0x{:08X} -> slot={} (depth={}), ret={}",
              ctx_addr, match_idx, g_fiber_jmp_depth, static_cast<int64_t>(return_value));
  longjmp(g_fiber_jmp_stack[match_idx].env, 1);
}

inline void FiberRestoreContext(PPCContext& ctx, uint8_t* base) noexcept {
  const uint32_t addr = g_longjmp_target_ctx;
  if (addr == 0) return;
  const uint8_t* ptr = guest::Ptr(base, addr);
  auto load64 = [ptr](uint32_t off) noexcept -> uint64_t {
    uint64_t raw = 0;
    std::memcpy(&raw, ptr + off, sizeof(raw));
    return __builtin_bswap64(raw);
  };
  auto load32 = [ptr](uint32_t off) noexcept -> uint32_t {
    uint32_t raw = 0;
    std::memcpy(&raw, ptr + off, sizeof(raw));
    return __builtin_bswap32(raw);
  };

  ctx.f14.u64 = load64(0);
  ctx.f15.u64 = load64(8);
  ctx.f16.u64 = load64(16);
  ctx.f17.u64 = load64(24);
  ctx.f18.u64 = load64(32);
  ctx.f19.u64 = load64(40);
  ctx.f20.u64 = load64(48);
  ctx.f21.u64 = load64(56);
  ctx.f22.u64 = load64(64);
  ctx.f23.u64 = load64(72);
  ctx.f24.u64 = load64(80);
  ctx.f25.u64 = load64(88);
  ctx.f26.u64 = load64(96);
  ctx.f27.u64 = load64(104);
  ctx.f28.u64 = load64(112);
  ctx.f29.u64 = load64(120);
  ctx.f30.u64 = load64(128);
  ctx.f31.u64 = load64(136);

  ctx.r1.u64  = load64(144);
  ctx.r13.u64 = load64(152);
  ctx.r14.u64 = load64(160);
  ctx.r15.u64 = load64(168);
  ctx.r16.u64 = load64(176);
  ctx.r17.u64 = load64(184);
  ctx.r18.u64 = load64(192);
  ctx.r19.u64 = load64(200);
  ctx.r20.u64 = load64(208);
  ctx.r21.u64 = load64(216);
  ctx.r22.u64 = load64(224);
  ctx.r23.u64 = load64(232);
  ctx.r24.u64 = load64(240);
  ctx.r25.u64 = load64(248);
  ctx.r26.u64 = load64(256);
  ctx.r27.u64 = load64(264);
  ctx.r28.u64 = load64(272);
  ctx.r29.u64 = load64(280);
  ctx.r30.u64 = load64(288);
  ctx.r31.u64 = load64(296);

  const uint32_t cr = load32(304);
  ctx.cr0.lt = (cr & 0x80000000u) != 0; ctx.cr0.gt = (cr & 0x40000000u) != 0;
  ctx.cr0.eq = (cr & 0x20000000u) != 0; ctx.cr0.so = (cr & 0x10000000u) != 0;
  ctx.cr1.lt = (cr & 0x08000000u) != 0; ctx.cr1.gt = (cr & 0x04000000u) != 0;
  ctx.cr1.eq = (cr & 0x02000000u) != 0; ctx.cr1.so = (cr & 0x01000000u) != 0;
  ctx.cr2.lt = (cr & 0x00800000u) != 0; ctx.cr2.gt = (cr & 0x00400000u) != 0;
  ctx.cr2.eq = (cr & 0x00200000u) != 0; ctx.cr2.so = (cr & 0x00100000u) != 0;
  ctx.cr3.lt = (cr & 0x00080000u) != 0; ctx.cr3.gt = (cr & 0x00040000u) != 0;
  ctx.cr3.eq = (cr & 0x00020000u) != 0; ctx.cr3.so = (cr & 0x00010000u) != 0;
  ctx.cr4.lt = (cr & 0x00008000u) != 0; ctx.cr4.gt = (cr & 0x00004000u) != 0;
  ctx.cr4.eq = (cr & 0x00002000u) != 0; ctx.cr4.so = (cr & 0x00001000u) != 0;
  ctx.cr5.lt = (cr & 0x00000800u) != 0; ctx.cr5.gt = (cr & 0x00000400u) != 0;
  ctx.cr5.eq = (cr & 0x00000200u) != 0; ctx.cr5.so = (cr & 0x00000100u) != 0;
  ctx.cr6.lt = (cr & 0x00000080u) != 0; ctx.cr6.gt = (cr & 0x00000040u) != 0;
  ctx.cr6.eq = (cr & 0x00000020u) != 0; ctx.cr6.so = (cr & 0x00000010u) != 0;
  ctx.cr7.lt = (cr & 0x00000008u) != 0; ctx.cr7.gt = (cr & 0x00000004u) != 0;
  ctx.cr7.eq = (cr & 0x00000002u) != 0; ctx.cr7.so = (cr & 0x00000001u) != 0;

  ctx.lr = load32(308);
  for (int i = 64; i <= 127; ++i) {
    const uint8_t* src = ptr + 320 + (i - 64) * 16;
    auto* dst = (&ctx.v0)[i].u8;
    for (int b = 0; b < 16; ++b) {
      dst[b] = src[15 - b];
    }
  }
  ctx.r3.u64 = g_longjmp_return_value;
  REXLOG_INFO("FIBER(TU2): restored ctx=0x{:08X} r1=0x{:08X} r31=0x{:08X} lr=0x{:08X} r3={}",
              addr, ctx.r1.u32, ctx.r31.u32, static_cast<uint32_t>(ctx.lr), ctx.r3.s32);
}

// =============================================================================
// Ultrawide & RenderSize midasm hooks (TU2 0x824D6B90 / 0x824D6B94)
// =============================================================================
inline float g_ultrawide_target_aspect = 0.0f;
inline uint8_t* g_guest_membase = nullptr;
inline uint32_t g_render_width = 0;
inline uint32_t g_render_height = 0;

inline void UltrawideAspectHook(rex::ppc::Register& f0) {
  if (g_ultrawide_target_aspect > 0.0f) {
    REXLOG_INFO("ULTRAWIDE(TU2): aspect store override {:.4f} -> {:.4f}",
                f0.f64, g_ultrawide_target_aspect);
    f0.f64 = g_ultrawide_target_aspect;
  }
}

inline void RenderSizeHook(rex::ppc::Register& r29, rex::ppc::Register& r30) {
  if (!g_render_width || !g_render_height || !g_guest_membase) return;
  if ((r30.u32 & 0xFFFF) != 1280 || (r29.u32 & 0xFFFF) != 720) return;
  const uint32_t width = std::clamp<uint32_t>(g_render_width, 320, 1280);
  const uint32_t height = std::clamp<uint32_t>(g_render_height, 180, 720);
  if (width == 1280 && height == 720) return;
  auto store16 = [](uint32_t address, uint32_t value) {
    uint16_t be = __builtin_bswap16(static_cast<uint16_t>(value));
    std::memcpy(g_guest_membase + address, &be, sizeof(be));
  };
  REXLOG_INFO("RENDER SIZE(TU2): {}x{} -> {}x{}", r30.u32 & 0xFFFF, r29.u32 & 0xFFFF, width, height);
  r30.u64 = width;
  r29.u64 = height;
  store16(0x82C98740, width);
  store16(0x82C98744, height);
  store16(0x82C9875C, width);
  store16(0x82C98760, height);
}
