// Runtime stability & performance hooks for Title Update 2 (TU2, 0xD70000):
//   - Audio voice null-guard recovery (prevents crash on corrupt/modified streams)
//   - Asset package lookup guard (upstream asset_hooks.cpp - modified/translated .viv safety)
//   - Movie torn-down object guard (upstream movie_hooks.cpp)
//   - Animation blend-graph readability guard (upstream animation_hooks.cpp, Android-safe)
//   - GPU fence spin pause (prevents CPU core burn & thermal throttling on Android)
//   - Aligned 128-byte fast memmove

#include "guest_memory.h"
#include "dantes_iso_installer.h"

#include <rex/hook.h>
#include <rex/logging/macros.h>
#include <rex/memory/utils.h>
#include <rex/ppc/context.h>
#include <rex/ppc/func.h>
#include <rex/system/kernel_state.h>
#include <rex/system/xmemory.h>

#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <thread>

namespace {

inline bool InOneRegion(uint32_t address, uint32_t size) noexcept {
  const uint64_t end = uint64_t(address) + size;
  return end <= 0x100000000ull && (address >= 0xE0000000u) == (end - 1 >= 0xE0000000u);
}

inline bool GuestRangeReadable(uint32_t address, uint32_t size, bool write = false) noexcept {
  if (!address || !size || size - 1u > UINT32_MAX - address) return false;
  auto* mem = rex::system::kernel_memory();
  if (!mem) return false;
  auto* heap = mem->LookupHeap(address);
  if (!heap) return false;
  auto access = heap->QueryRangeAccess(address, address + size - 1u);
  if (write) return access == rex::memory::PageAccess::kReadWrite ||
                    access == rex::memory::PageAccess::kExecuteReadWrite;
  return (static_cast<uint32_t>(access) &
          static_cast<uint32_t>(rex::memory::PageAccess::kReadOnly)) != 0;
}

void LogAssetSkipped(const char* what, uint32_t address, uint32_t lr) {
  static std::atomic<uint32_t> count{0};
  const uint32_t n = ++count;
  if (n <= 20) {
    REXLOG_WARN("ASSET(TU2): skipped package with unreadable {} {:08X} (lr {:08X}, {} so far)",
                what, address, lr, n);
  }
#if defined(__ANDROID__)
  if (n == 1u) {
    char buf[160];
    std::snprintf(buf, sizeof(buf), "ASSET(TU2): first skipped %s addr=0x%08X lr=0x%08X",
                  what ? what : "?", address, lr);
    dantes::WriteBootDiagnosticLine(buf);
  }
#endif
}

constexpr uint32_t kAnimLayerAnimation = 20;
constexpr uint32_t kAnimLayerRoot = 96;
constexpr uint32_t kAnimNodeData = 4;
constexpr uint32_t kAnimNodeChildren = 12;
constexpr uint32_t kAnimNodeTypeCount = 37;
constexpr uint32_t kAnimBlendNodeType = 35;
constexpr uint32_t kAnimBlendDataSize = 28;
constexpr int kAnimMaxDepth = 64;
constexpr int kAnimMaxNodes = 4096;

bool WalkAnimNodeSafe(const uint8_t* base, uint32_t node, int depth, int& visited,
                      uint32_t& failed_node, bool& unreadable) noexcept {
  failed_node = node;
  if (depth > kAnimMaxDepth) return false;
  if (++visited > kAnimMaxNodes) return true;
  if (!GuestRangeReadable(node, kAnimNodeChildren)) {
    unreadable = true;
    return false;
  }
  const uint32_t type = *guest::Ptr(base, node);
  const uint32_t count = *guest::Ptr(base, node + 1u);
  if (type >= kAnimNodeTypeCount) return false;
  if (type == kAnimBlendNodeType) {
    const uint32_t data = guest::Load32(base, node + kAnimNodeData);
    if (!GuestRangeReadable(data, kAnimBlendDataSize)) {
      unreadable = true;
      return false;
    }
  }
  if (count && node > UINT32_MAX - kAnimNodeChildren) return false;
  if (count && !GuestRangeReadable(node + kAnimNodeChildren, count * 4u)) {
    unreadable = true;
    return false;
  }
  for (uint32_t i = 0; i < count; ++i) {
    const uint32_t child = guest::Load32(base, node + kAnimNodeChildren + i * 4u);
    if (!WalkAnimNodeSafe(base, child, depth + 1, visited, failed_node, unreadable)) {
      return false;
    }
    failed_node = node;
  }
  return true;
}

void CheckAnimLayerSafe(uint8_t* base, uint32_t layer, const char* where) noexcept {
  if (!GuestRangeReadable(layer, kAnimLayerRoot + 4u)) return;
  const uint32_t root = guest::Load32(base, layer + kAnimLayerRoot);
  if (!root) return;
  int visited = 0;
  uint32_t failed_node = root;
  bool unreadable = false;
  if (WalkAnimNodeSafe(base, root, 0, visited, failed_node, unreadable)) return;
  if (!GuestRangeReadable(layer + kAnimLayerRoot, 4u, true)) return;
  guest::Store32(base, layer + kAnimLayerRoot, 0);
  static std::atomic<int> warnings{0};
  if (warnings.fetch_add(1, std::memory_order_relaxed) < 32) {
    REXLOG_WARN("ANIM(TU2): layer {:08X} anim {:08X} root {:08X} detached: {} node {:08X} ({})",
                layer, guest::Load32(base, layer + kAnimLayerAnimation), root,
                unreadable ? "unreadable" : "invalid type in", failed_node, where);
  }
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

// Asset lookup readability guard (upstream hells-gate-recomp asset_hooks.cpp)
REX_HOOK_RAW(sub_825BA100) {
  const uint32_t manager = ctx.r3.u32;
  const uint32_t key = ctx.r4.u32;
  const uint32_t lr = uint32_t(ctx.lr);
  ctx.r3.u64 = 0;
  if (!GuestRangeReadable(manager, 20u) || guest::Load16(base, manager + 18u) == 0) return;

  // Brent cycle detection without a second guest-memory traversal or a heap
  // allocation. A broken list in a repacked resource must not hang the guest.
  uint32_t checkpoint = 0, span = 1, distance = 0;
  for (uint32_t node = guest::Load32(base, manager + 8u); node;) {
    if (node == checkpoint || span > 65536u) {
      LogAssetSkipped("cyclic or oversized list", node, lr);
      return;
    }
    if (++distance == span) {
      checkpoint = node;
      span *= 2;
      distance = 0;
    }
    if (!GuestRangeReadable(node, 16u)) {
      LogAssetSkipped("list node", node, lr);
      return;
    }
    const uint32_t package = guest::Load32(base, node + 12u);
    if (package) {
      if (!GuestRangeReadable(package, 52u)) {
        LogAssetSkipped("package", package, lr);
      } else {
        const uint32_t count = guest::Load32(base, package + 48u);
        uint32_t entry = guest::Load32(base, package + 40u);
        if (count && (count > 0x100000u || !GuestRangeReadable(entry, count * 24u))) {
          LogAssetSkipped("entry table", entry, lr);
        } else {
          for (uint32_t i = 0; i < count; ++i, entry += 24u) {
            if (guest::Load32(base, entry + 20u) != key) continue;
            const uint32_t index = guest::Load32(base, entry + 4u);
            const uint64_t location = uint64_t(package) + (uint64_t(index) + 20u) * 4u;
            if (location > UINT32_MAX || !GuestRangeReadable(uint32_t(location), 4u)) {
              LogAssetSkipped("invalid slot", package, lr);
              break;
            }
            if (!GuestRangeReadable(ctx.r7.u32, 4u, true) ||
                !GuestRangeReadable(ctx.r6.u32, 4u, true) ||
                !GuestRangeReadable(ctx.r5.u32, 1u, true)) {
              LogAssetSkipped("invalid result destination", node, lr);
              return;
            }
            const uint32_t slot = uint32_t(location);
            guest::Store32(base, ctx.r7.u32, node);
            guest::Store32(base, ctx.r6.u32, index);
            guest::Store8(base, ctx.r5.u32, uint8_t(guest::Load32(base, package + 4u)));
            const uint32_t result = guest::Load32(base, slot);
            ctx.r3.u64 = result;
            if (result) return;
            break;
          }
        }
      }
    }
    node = guest::Load32(base, node + 4u);
  }
}

// Movie torn-down vtable guard (upstream hells-gate-recomp movie_hooks.cpp)
REX_EXTERN(__imp__sub_82836AD0);
REX_HOOK_RAW(sub_82836AD0) {
  if (!ctx.r3.u32 || ctx.r3.u32 > UINT32_MAX - 68u ||
      !GuestRangeReadable(ctx.r3.u32 + 68u, 4u)) return;
  const uint32_t object = guest::Load32(base, ctx.r3.u32 + 68u);
  if (object == 0 || (GuestRangeReadable(object, 4u) && guest::Load32(base, object) != 0)) {
    __imp__sub_82836AD0(ctx, base);
    return;
  }
  static std::atomic<uint32_t> count{0};
  const uint32_t n = ++count;
  if (n <= 20) {
    REXLOG_WARN("MOVIE(TU2): call on torn-down object {:08X} (owner {:08X}, lr {:08X}) skipped ({})",
                object, ctx.r3.u32, uint32_t(ctx.lr), n);
  }
}

// Animation blend-graph readability guards (upstream hells-gate-recomp animation_hooks.cpp)
REX_EXTERN(__imp__sub_824EF168);
REX_HOOK_RAW(sub_824EF168) {
  CheckAnimLayerSafe(base, ctx.r3.u32, "layer update");
  __imp__sub_824EF168(ctx, base);
}

REX_EXTERN(__imp__sub_824EEC78);
REX_HOOK_RAW(sub_824EEC78) {
  CheckAnimLayerSafe(base, ctx.r3.u32, "set animation");
  __imp__sub_824EEC78(ctx, base);
}

// TU2 0xD70000. Verified by regenerating the missing 0x8282E978 entry in
// isolation. E980 subtracts 8 from r3 and E978 adds 8 back, then tail-calls
// 8282D2E8. The adjustments cancel modulo 2^64. Preserve r3 and LR exactly.
REX_EXTERN(sub_8282D2E8);
REX_HOOK_RAW(sub_8282E980) {
  sub_8282D2E8(ctx, base);
}

// In the two TU2 startup traces the virtual call at 82412768 dereferenced
// 00000D02. The compiled initializer 8295BDB8 installs this object's two
// fields. Only replay it for that signature and a matching TU2 vtable.
REX_EXTERN(sub_8295BDB8);
REX_EXTERN(__imp__sub_82412530);
REX_HOOK_RAW(sub_82412530) {
  constexpr uint32_t object = 0x82B64998u;
  constexpr uint32_t table = 0x821479A4u;
  constexpr uint32_t bad = 0xD02u;
  // Publish the two fields together to other callers. A valid allocator
  // takes only an acquire load after initialization.
  static std::atomic<bool> ready{false};
  if (!ready.load(std::memory_order_acquire)) {
    static std::mutex repair;
    std::lock_guard lock(repair);
    if (!GuestRangeReadable(object, 4)) {
      ctx.r3.u64 = 0;
      return;
    }
    if (guest::Load32(base, object) == bad) {
      if (!GuestRangeReadable(object, 8, true) || !GuestRangeReadable(table, 4) ||
          !GuestRangeReadable(0x82169C38u, 4)) {
        dantes::WriteBootDiagnosticLine("TU2 allocator: incompatible mapping");
        ctx.r3.u64 = 0;
        return;
      }
      const uint32_t target = guest::Load32(base, table);
      if ((target & 3u) || target < 0x821B0000u || target >= 0x82970000u ||
          !GuestRangeReadable(target, 4)) {
        dantes::WriteBootDiagnosticLine("TU2 allocator: unexpected virtual method");
        ctx.r3.u64 = 0;
        return;
      }
      PPCContext init{};
      sub_8295BDB8(init, base);
      if (guest::Load32(base, object) != table ||
          guest::Load32(base, object + 4) != 0x82169C38u) {
        ctx.r3.u64 = 0;
        return;
      }
      dantes::WriteBootDiagnosticLine("TU2 allocator: restored via 8295BDB8");
    }
    if (guest::Load32(base, object) == table) ready.store(true, std::memory_order_release);
  }
  __imp__sub_82412530(ctx, base);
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
