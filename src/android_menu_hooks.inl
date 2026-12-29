// Android only. The 360 front end builds nine 128-byte descriptors. State
// 2 collapses a row, state 1 leaves a disabled row, state 0 is selectable.
// Snapshot only during a main-list callback. JNI never dereferences game memory.
#include "guest_memory.h"
#include "menu_transition.h"
#include <rex/hook.h>
#include <chrono>

namespace dantes::menu {
#if defined(DANTES_TU2_BUILD)
constexpr uint32_t kTable = 0x821631C8, kActive = 88, kChild = 100,
                   kCount = 628, kCursor = 648, kItems = 688;
constexpr auto Move = sub_823CF388;
constexpr auto Accept = sub_82597DB8;
constexpr auto Cancel = sub_82597E08;
constexpr auto Busy = sub_82634F90;
#else
constexpr uint32_t kTable = 0x821196F8, kActive = 76, kChild = 88,
                   kCount = 356, kCursor = 376, kItems = 412;
constexpr auto Move = sub_821D2BD0;
constexpr auto Accept = sub_824BF4D8;
constexpr auto Cancel = sub_824BF528;
constexpr auto Busy = sub_82419B58;
#endif

struct Rows {
  uint32_t n{}, enabled{}, selected{}, index[9]{};
  uint32_t bits() const { return n | (enabled << 4) | (selected << 13); }
};
static Rows Read(const uint8_t* base, uint32_t screen) {
  if (!guest::IsPlausibleAddress(screen) || guest::Load32(base, screen) != kTable ||
      guest::Load32(base, screen + kChild)) return {};
  const uint32_t ptr = guest::Load32(base, screen + kItems);
  const uint32_t count = guest::Load32(base, screen + kItems + 4);
  const uint32_t cur = guest::Load32(base, screen + kCursor);
  if (count != 9 || guest::Load32(base, screen + kCount) != count ||
      cur >= count || !guest::IsPlausibleAddress(ptr) || (ptr & 3)) return {};
  Rows rows{};
  for (uint32_t i = 0; i < count; ++i) {
    const uint32_t state = guest::Load32(base, ptr + 128*i + 88);
    if (state > 2 || (i == cur && state != 0)) return {};
    if (state == 2) continue;
    if (!state) rows.enabled |= 1u << rows.n;
    if (i == cur) rows.selected = rows.n;
    rows.index[rows.n++] = i;
  }
  return rows;
}

static std::atomic<uint64_t> visible{}, pending{};
static std::atomic<int64_t> deadline{};
static int64_t Now() {
  return std::chrono::duration_cast<std::chrono::milliseconds>(
      std::chrono::steady_clock::now().time_since_epoch()).count();
}
static void Hide() {
  visible.store(0);
  pending.store(0);
}
static void Show(const uint8_t* base, uint32_t screen) {
  Hide();
  const uint32_t id = session.fetch_add(1) + 1;
  const Rows rows = Read(base, screen);
  if (rows.n >= 5) visible.store((uint64_t(id) << 24) | rows.bits());
  MAIN_LOGI("FrontEnd show session=%u rows=%u enabled=%x selected=%u",
            id, rows.n, rows.enabled, rows.selected);
}
static void Refresh(const uint8_t* base, uint32_t screen) {
  const Rows rows = Read(base, screen);
  if (rows.n < 5) { Hide(); return; }
  if (!visible.load()) { Show(base, screen); return; }
  visible.store((uint64_t(session.load()) << 24) | rows.bits());
}

// The only event sent by Android is a short navigation impulse. Resolve it
// inside the actual main-menu handler, never send an unguarded global Accept.
static bool Prepare(PPCContext& ctx, uint8_t* base) {
  const uint32_t screen = ctx.r3.u32;
  const auto request = pending.exchange(0);
  const auto token = visible.load();
  const Rows rows = Read(base, screen);
  if (!rows.n || !*guest::Ptr(base, screen + kActive)) {
    if (!rows.n) Hide();
    return !request || ctx.r4.u32 != 9;
  }
  if (!request && ctx.r4.u32 >= 6 && ctx.r4.u32 <= 9) return true;
  PPCContext local = ctx;
  if (request && ctx.r4.u32 == 9) {
    const uint32_t row = request & 15;
    if (!token || (request >> 4) != token || (token & 0xFFFFFF) != rows.bits() ||
        row >= rows.n || !(rows.enabled & (1u << row)) || Now() > deadline.load()) return false;
    Busy(local, base);
    if (local.r3.u8) return false;
    if (row != rows.selected) {
      local = ctx;
      local.r4.s64 = int32_t(rows.index[row]) - int32_t(rows.index[rows.selected]);
      Move(local, base);
      const Rows moved = Read(base, screen);
      if (moved.selected != row || moved.n != rows.n || moved.enabled != rows.enabled ||
          moved.index[row] != rows.index[row] || !*guest::Ptr(base, screen + kActive)) return false;
    }
    local = ctx;
    Accept(local, base);
    ctx.r4.u64 = local.r3.u32;
    MAIN_LOGI("FrontEnd touch session=%u row=%u item=%u", session.load(), row, rows.index[row]);
    Hide();
  } else if (ctx.r4.u32 < 6 || ctx.r4.u32 > 9) {
    Accept(local, base);
    if (ctx.r4.u32 == local.r3.u32) {
      Hide();
    } else {
      local = ctx;
      Cancel(local, base);
      if (ctx.r4.u32 == local.r3.u32) Hide();
    }
  }
  return true;
}
}  // namespace dantes::menu

// Only count images on the active presentation path. Positive = native,
// negative = Xenos, zero = neither path has shown a frame yet.
extern "C" JNIEXPORT jlong JNICALL
Java_com_dantesinferno_game_MainActivity_nativePresentedState(JNIEnv*, jclass) {
  const bool native = dantes::IsXenosHostRenderingDisabled();
  const jlong frames = static_cast<jlong>(dantes::PresentedFrames());
  if (native != dantes::IsXenosHostRenderingDisabled()) return 0;
  return native ? frames : -frames;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_dantesinferno_game_MainActivity_nativeMenuSnapshot(JNIEnv*, jclass) {
  return static_cast<jlong>(dantes::menu::visible.load());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_dantesinferno_game_MainActivity_nativeMenuRequest(JNIEnv*, jclass, jlong stamp, jint row) {
  using namespace dantes::menu;
  if (row < 0) { pending.store(0); return JNI_FALSE; }
  const uint64_t token = static_cast<uint64_t>(stamp);
  if (!token || visible.load() != token || uint32_t(row) >= (token & 15) ||
      !(token & (16ull << row))) return JNI_FALSE;
  deadline.store(Now() + 180);
  pending.store((token << 4) | uint32_t(row));
  return JNI_TRUE;
}

#define ANDROID_FRONT_HOOKS(show, key, hide, refresh, destroy) \
  REX_EXTERN(__imp__sub_##show); \
  REX_HOOK_RAW(sub_##show) { \
    const auto obj = ctx.r3.u32; \
    __imp__sub_##show(ctx, base); \
    dantes::menu::Show(base, obj); \
  } \
  REX_EXTERN(__imp__sub_##key); \
  REX_HOOK_RAW(sub_##key) { \
    const uint32_t obj = ctx.r3.u32; \
    if (!dantes::menu::Prepare(ctx, base)) { ctx.r3.u64 = 0; return; } \
    const bool nav = ctx.r4.u32 >= 6 && ctx.r4.u32 <= 9; \
    __imp__sub_##key(ctx, base); \
    if (nav) dantes::menu::Refresh(base, obj); \
  } \
  REX_EXTERN(__imp__sub_##hide); \
  REX_HOOK_RAW(sub_##hide) { \
    dantes::menu::Hide(); \
    __imp__sub_##hide(ctx, base); \
  } \
  REX_EXTERN(__imp__sub_##refresh); \
  REX_HOOK_RAW(sub_##refresh) { \
    const auto obj = ctx.r3.u32; \
    __imp__sub_##refresh(ctx, base); \
    dantes::menu::Refresh(base, obj); \
  } \
  REX_EXTERN(__imp__sub_##destroy); \
  REX_HOOK_RAW(sub_##destroy) { \
    dantes::menu::Hide(); \
    __imp__sub_##destroy(ctx, base); \
  }
#if defined(DANTES_TU2_BUILD)
ANDROID_FRONT_HOOKS(823DAD20, 823DAF78, 823DAFE8, 823DB038, 823DA508)
#else
ANDROID_FRONT_HOOKS(821DC790, 821DC838, 821DC8A8, 821DC910, 821DC008)
#endif
#undef ANDROID_FRONT_HOOKS

