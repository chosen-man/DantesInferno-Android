#pragma once
#include <atomic>
#include <cstdint>

namespace dantes::menu {
// Menu input and movie playback have independent lifetimes. Only the input
// hooks use session. A decoder restart invalidates a pending video match.
inline std::atomic<uint32_t> session{0};
inline std::atomic<uint32_t> decoder{0};

struct SmokeSample {
  uint64_t signature{};
  bool matches{};
};

// Sample only the luma of the title's 1280x720 VP6 background. The seven
// region means separate its dark floor, upper left light and two smoke bands.
// Coordinates are in the unscaled movie, never in Android screen pixels.
template <typename Pixel>
SmokeSample SampleSmoke(Pixel pixel) noexcept {
  uint32_t top=0, middle=0, bottom=0, right=0, left=0, band=0, floor=0;
  uint64_t signature = 14695981039346656037ull;
  for (unsigned y = 0; y < 18; ++y) {
    for (unsigned x = 0; x < 32; ++x) {
      const uint32_t v = pixel(x * 40 + 20, y * 40 + 20);
      signature = (signature ^ v) * 1099511628211ull;
      if (y < 6 && x < 9) top += v;
      if (y >= 6 && y < 11 && x >= 12 && x < 27) middle += v;
      if (y >= 12 && x < 17) bottom += v;
      if (y < 5 && x >= 21) right += v;
      if (y >= 6 && y < 10 && x < 8) left += v;
      if (y >= 6 && y < 12 && x >= 25) band += v;
      if (y >= 13 && x >= 19) floor += v;
    }
  }
  const bool full = bottom < 11 * 102;
  const auto mean = [full](uint32_t sum, uint32_t n) {
    return full ? 16 + (219 * sum + 127 * n) / (255 * n) : (sum + n/2) / n;
  };
  const uint32_t t = mean(top,54), m = mean(middle,75), b = mean(bottom,102);
  const uint32_t r = mean(right,55), l = mean(left,32), s = mean(band,42);
  const uint32_t f = mean(floor,65);
  return {signature, t >= 98 && t <= 136 && m >= 53 && m <= 98 &&
                     b <= 25 && r <= 35 && l <= 42 && s >= 43 && s <= 99 && f <= 26};
}

// The EARS movie decoder and renderer run asynchronously. The same backdrop
// can recur on alternating buffers and need not be submitted on every swap.
// Remember content, never guest addresses. A changing clip is shown immediately.
class SmokeGuard {
 public:
  enum class Event { None, Seen, Filtered, Released, Scene };

  bool observe(SmokeSample sample, uint32_t player) noexcept {
    if (!sample.matches) return false;
    if (player != movie_ || epoch_ != session.load(std::memory_order_relaxed)) {
      reset(player);
    }
    // Count each signature at most once per swap, even for multiple passes.
    for (unsigned i = 0; i < pending_count_; ++i) {
      if (pending_[i] == sample.signature) return decisions_[i];
    }
    if (pending_count_ == kPlanes) return false;
    const unsigned slot = pending_count_++;
    pending_[slot] = sample.signature;
    bool omit = false;
    if (world_ >= 3) {
      // A frame actually seen on the menu is stronger evidence than the
      // region means alone. Wait for the world to be present in both cases.
      bool known = false;
      for (unsigned i = 0; i < menu_count_; ++i)
        known |= menu_[i] == sample.signature;
      unsigned hits = 0;
      for (unsigned i = 0; i < kWindow; ++i) {
        for (unsigned j = 0; j < history_[i].size; ++j) {
          if (history_[i].values[j] == sample.signature) { ++hits; break; }
        }
      }
      omit = hits >= (known ? 3u : 6u);
    }
    skipped_ |= omit;
    decisions_[slot] = omit;
    return omit;
  }

  Event finish(uint32_t draws, uint32_t resolves, uint32_t player) noexcept {
    if (movie_ != player || epoch_ != session.load(std::memory_order_relaxed)) reset(player);
    const bool scene = (draws >= 80 && resolves >= 5) || draws >= 180;
    if (scene) {
      if (world_ < kWindow) ++world_;
      History& row = history_[cursor_];
      row.size = pending_count_;
      for (unsigned j = 0; j < pending_count_; ++j) row.values[j] = pending_[j];
      cursor_ = (cursor_ + 1) % kWindow;
      gap_ = 0;
    } else {
      // A real menu or movie must win immediately. A short empty swap
      // (pipeline warmup, temporary missing draw) needn't lose the history.
      if (pending_count_ || ++gap_ >= 3) clearWorld();
      if (draws < 40 && resolves <= 7) {
        for (unsigned j = 0; j < pending_count_; ++j) {
          menu_[menu_cursor_] = pending_[j];
          menu_cursor_ = (menu_cursor_ + 1) % kMenu;
          if (menu_count_ < kMenu) ++menu_count_;
        }
      }
    }
    Event event = Event::None;
    if (skipped_ && !filtering_) event = Event::Filtered;
    else if (filtering_ && !skipped_ && (!world_ || pending_count_)) event = Event::Released;
    else if (pending_count_ && !seen_) { seen_ = true; event = Event::Seen; }
    else if (scene && !reported_scene_) { reported_scene_ = true; event = Event::Scene; }
    if (skipped_ || !world_ || pending_count_) filtering_ = skipped_;
    pending_count_ = 0;
    skipped_ = false;
    return event;
  }

 private:
  static constexpr unsigned kPlanes = 4, kWindow = 24, kMenu = 32;
  struct History { uint64_t values[kPlanes]{}; unsigned size{}; };
  void clearWorld() noexcept {
    if (world_) for (auto& row : history_) row.size = 0;
    world_ = gap_ = cursor_ = 0;
  }
  void reset(uint32_t player) noexcept {
    clearWorld();
    epoch_ = session.load(std::memory_order_relaxed);
    movie_ = player;
    menu_count_ = menu_cursor_ = pending_count_ = 0;
    seen_ = reported_scene_ = skipped_ = filtering_ = false;
  }
  History history_[kWindow]{};
  uint64_t pending_[kPlanes]{}, menu_[kMenu]{};
  bool decisions_[kPlanes]{};
  unsigned pending_count_{}, menu_count_{}, menu_cursor_{}, world_{}, gap_{}, cursor_{};
  uint32_t movie_{}, epoch_{};
  bool skipped_{}, filtering_{}, seen_{}, reported_scene_{};
};


}  // namespace dantes::menu

