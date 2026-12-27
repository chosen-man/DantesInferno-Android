#pragma once

#include <atomic>
#include <cstdint>

namespace dantes::menu {
inline std::atomic<uint32_t> decoder{0};
inline std::atomic<uint32_t> session{0};
inline std::atomic<uint32_t> loadSession{0};

struct Video {
  uint64_t shader{};
  uint32_t addresses[3]{};
  uint32_t sizes[3]{};
  uint64_t content[3]{};

  bool valid() const noexcept {
    return shader && addresses[0] && addresses[1] && addresses[2] &&
           addresses[0] != addresses[1] && addresses[0] != addresses[2] &&
           addresses[1] != addresses[2] && content[0] && content[1] && content[2];
  }
  bool sameStream(const Video& other) const noexcept {
    if (shader != other.shader) return false;
    for (int i = 0; i < 3; ++i) {
      if (addresses[i] != other.addresses[i] || sizes[i] != other.sizes[i]) return false;
    }
    return true;
  }
  bool operator==(const Video&) const = default;
};

// Render-thread only. Learn the menu's rotating YUV buffers before the load.
// A draw may be omitted only if the very same image has persisted over 3D.
// Never issue game input, stop the decoder, or modify guest memory.
struct Backdrop {
  enum class Event { None, Armed, Filtered, Unmatched, Restored };
  uint32_t epoch{}, movie{}, age{}, streak{}, count{}, next{}, seen{}, heavy{};
  Video pool[6]{}, last{}, current{};
  bool closed{}, frozen{};

  bool observe(const Video& v, uint32_t generation, uint32_t player) noexcept {
    if (!generation || closed || epoch != generation || movie != player) return false;
    ++count;
    current = v;
    return frozen && count == 1 && v.valid() && v == last;
  }

  Event finish(uint32_t generation, uint32_t player, uint32_t loading,
               uint32_t draws, uint32_t resolves) noexcept {
    if (!generation) return Event::None;
    if (generation != epoch || player != movie) {
      const bool cancel = generation == epoch && loading == generation;
      const bool restore = frozen;
      *this = {};
      epoch = generation;
      movie = player;
      closed = cancel;
      return restore ? Event::Restored : Event::None;
    }
    if (closed) return Event::None;
    const bool single = count == 1 && current.valid();
    count = 0;
    const bool scene = draws >= 100 && resolves >= 6;
    if (loading != generation) {
      if (single && !scene) {
        bool known = false;
        for (auto& item : pool) {
          if (item.sameStream(current)) { item = current; known = true; break; }
        }
        if (!known) pool[next++ % 6] = current;
      }
      return Event::None;
    }

    bool matched = false;
    if (single) {
      for (auto& item : pool) {
        if (!item.sameStream(current)) continue;
        // The last frame may change in the load dialog before 3D starts.
        if (!scene && !heavy) item = current;
        matched = item == current;
        break;
      }
    }
    if (frozen) {
      if (scene && matched && current == last) return Event::None;
      closed = true;
      frozen = false;
      return Event::Restored;
    }
    if (scene) ++heavy;
    if (++age > 3600 || heavy > 180) {
      closed = true;
      return Event::Unmatched;
    }
    if (scene && matched) {
      streak = current == last ? streak + 1 : 1;
      last = current;
      if (streak >= 30) {
        frozen = true;
        return Event::Filtered;
      }
    } else {
      streak = 0;
    }
    return age == 1 ? Event::Armed : Event::None;
  }
};
}  // namespace dantes::menu

