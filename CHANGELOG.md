# 📋 Changelog

All notable releases of the **Dante's Inferno Native Android ARM64 Port** (Launcher & Native Runtime).

---

## `v1.0.30` (`r3` · `versionCode 32`) · Renderer recovery, `SmokeGuard` r3, TU2 `0xD02`, `default.xexp` & Android compatibility

- **APK SHA-256 (`dantes_inferno_arm64.apk` · `1.0.30 r3`):** `3e2c5df3e98d1dbd3ca3d8df0bd973fa6348a8d7fbbbcb31b7f072e48bad219d` (`versionName = 1.0.30`, `versionCode = 32`, `40,657,724` bytes, 16 KiB ELF `LOAD` alignment on Base & TU2, matching `v1.0.29`/`v1.0.30` v2 signing certificate for in-place upgrade).
- **Exclusive Renderer Selector & Non-Destructive Safe Recovery (`RendererPolicy`, `RendererSession`):** replace the ambiguous native toggle with **Automatic / Native / Emulated (Xenos)** (preserving prior user selection on upgrade), confirm and display the actual active renderer in the Pause summary via `nativePresentedState`, filter incompatible Panfrost drivers on Adreno hardware, and add manual **Next-Launch Recovery** plus automatic 1-shot safe rescue (`540p / 30 FPS / System Vulkan / alternate renderer`, no command batching) after two consecutive interrupted launches without overwriting saved preferences.
- **Expanded Save-Load Menu Smoke Filter (`SmokeGuard` r3 · [#6](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/6), [#16](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/16)):** extend per-swapchain backdrop detection across both Native and Xenos to handle advancing menu videos behind 3D gameplay, vertically inverted luma planes, split overlay passes, and draw batches up to 384 indices with `640x360` chroma verification, plus off-render-thread `SMOKE` and `NATIVE-SLOW` diagnostics in `last_boot.log`. Verified on POCO F5 Pro; remains open pending confirmation on external devices (`START` → `B` remains available if needed).
- **TU2 `0xD02` Startup Fix & POCO X3 Pro Memory Guard ([#4](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/4), [#11](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/11), [#12](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/12)):** restore TU2 call path `0x8282E980` and replay TU2 allocator initializer `sub_8295BDB8` when `0x82B64998` arrives uninitialized at `sub_82412530`; recommit recycled guest thread-stack pages in `[0x70000000, 0x7F000000)` and repair/reject shifted fixed `mmap` results on older Android 12 kernels.
- **Mali Texture Staging & 6+2 CPU Topology ([#7](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/7), [#15](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/15), [#16](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/16)):** batch native tiled texture conversion, skip `mip 0` CPU untiling/staging up front on `>=512x512` mipped SW-decoded BC textures when *Light Effects* is enabled (preserving execution button glyph hashes), reuse up to 4 MiB of BC decode staging memory, shorten resource-read cache locks, and include CPUs `6..7` for audio/worker threads on true `6+2` SoCs.
- **Automatic GPU Cache Isolation (`GraphicsCacheEpoch`), Local DLC Manager & Direct `default.xexp` Importer ([#8](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/8), [#14](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/14), [#17](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/17)):** isolate generated Vulkan shader/pipeline caches across APK/OS updates without touching saves (`user_data`), DLCs, game data, drivers, or settings; import/manage compatible Xbox 360 DLC packages (Base 1.0 costumes verified on POCO F5 Pro; *The Dark Forest* confirmed by community; *Trials of St. Lucia* is offline-only and may prompt for Xbox Live); and add **Install default.xexp** (`PatchImport`) with exact SHA-1 validation against the installed `default.xex` RSA signature.
- See [device reports](COMPATIBILITY.md) for verified baseline observations and pending community retests (`DI30` / `compat30-r3`).

---

## `v1.0.29` — Optional Native DiligentCore Vulkan Renderer, Multi-Language UI & Community Compatibility Fixes (#1, #3)
- **APK SHA-256 (`dantes_inferno_arm64.apk`):** `7621c0088be3392a49dd4db008b5c0fa32599deee99b0aa65d85d37dc5f7ab17` (versionCode `29`, matching `v1.0.28` signing certificate for in-place upgrade).
- **Optional Native Vulkan Renderer (DiligentCore)** *(Settings → Graphics → Native Renderer, requires restart; Xenos remains default)*:
  - Direct D3D-to-DiligentCore Vulkan translation path with `sub_826769A0` (`D3DDevice_Clear`) hook, partial-rect `Clear`/`Resolve` handling, `Resolve` stencil preservation, and `D24FS8`/`D24S8` depth scale/rounding fixes (visually verified intact in Greed on POCO F5 Pro).
  - Deferred swapchain image acquisition + overlapped async presentation (max 1 in-flight) with `VK_SUBOPTIMAL_KHR` acceptance on `IDENTITY` surfaces (`100%` deferred/async, `0` errors on Adreno 730).
  - Off-render-thread pipeline storage & periodic Vulkan PSO cache persistence, direct register capture, per-material SRB caching, texture layout reuse, `FirstIndexLocation` index ring binding, and `PACE`/`WSI`/`PSO slow` telemetry.
  - **Live 249 s gameplay benchmark on POCO F5 Pro (720p Native, Qualcomm OEM Vulkan):** **56.10 FPS weighted avg** (56.73 median, 42.44 min), **0 stutters > 100 ms** (worst frame 56.75 ms), **0 PSO slow stalls**, **0.0 audio underruns/s**, battery 36.5 → 39.0 °C.
- **Multi-Language Launcher (4 Languages):** added full **English, Español, Português, and Русский** localization with in-app language switching (`LocaleHelper`).
- **Community Compatibility Fixes (Pending Confirmation on Affected Devices):**
  - **Issue #1 (POCO F5 / Turnip v27.0.0-R3):** added optional Native Vulkan renderer, **Turnip/Adreno Safe Mode (`noubwc,nolrz`)** toggle in *Settings → Graphics*, and system fallback if hardware volume control fails.
  - **Issue #3 (Xiaomi 2510DRA23L / MT6789 / Mali-G57):** relaxed Vulkan startup so `geometryShader` and `fillModeNonSolid` are optional instead of hard requirements, and added CPU BC1/BC2/BC3/BC5 → RGBA8 decoding in the native renderer when hardware BC is absent.
  - **Issue #3 (Odin 2 Portal / Android 13):** requests surface dimensions prior to first layout, avoids re-applying size inside `surfaceCreated`, and ignores transient `0×0` sizes to prevent black-screen startup.

---

## `v1.0.28` — Adreno TBDR Batcher v2, Full ARM64 Audio DSP, Lifecycle & Multitouch HUD Overhaul
- **Vulkan GPU (`VkCmdBatcher` v2):** coalesces split `VkRenderPass` chains across mid-pass compute bindings and resident texture uploads (`LoadTextureDataFromResidentMemoryImpl`) with fail-closed `ImageView`/`Framebuffer`/`DescriptorSet` hazard tracking to cut Adreno GMEM tile flushes.
- **Hardware GPU Profiler:** adds non-blocking `VK_QUERY_TYPE_TIMESTAMP` GPU timing (`gpu_hw`) to live telemetry.
- **Complete Native ARM64 Audio DSP (`RwAudioCore Dac`):** accelerates all 12 hot PowerPC audio DSP kernels (PCM16/F32 channel mixers + Chamberlin SVF filters) using native AArch64 FMA fast paths, paired with `audio_maxqframes = 48` (~256 ms buffer reserve) and `lock`/`dac` latency diagnostics.
- **App-Switch Freeze Fixed:** replaced `AudioSystem::Pause()`/`XmaDecoder::Pause()` races with smooth anti-click soft mute (`SetAudioUserMuted`) + async `VkPipelineCache` flush, and eliminated redundant live-config mutations on ordinary app resume.
- **Volume Keys Lag/Crash Fixed:** stopped `SDLActivity.onWindowFocusChanged(false)` from tearing down the Vulkan swapchain on transient HyperOS/Android volume overlays and routed `VOLUME_UP`/`DOWN`/`MUTE` directly to `AudioManager.STREAM_MUSIC`.
- **Fullscreen Edge-to-Edge:** removed Xbox 360 10% CRT safe-area black margins (`present_safe_area = 100`).
- **Touch HUD & Ergonomics:**
  - Unified 4-way **Sliding Ability Button (`LB`)** with floating radial wheel (`AbilityWheelOverlayView`), circular Xbox key badges on every button, always-visible HUD hide/show eye toggle, and reliable Pause → Launcher → Resume flow.
  - Per-control `activePointerId` tracking + vanished-pointer safety release + global `releaseAllInputs()` on pause/focus loss eliminates stuck buttons and joysticks.
  - Corrected Z-order (`stick_left`/`stick_right` behind `LT`/`LB`), added forgiving invisible touch halos without bloating visuals, and raised HUD editor scale range to **60%–220%**.

---

## `v1.0.18` — Native ADPF, Direct `futex` Sync, 2 Curated Profiles & Etched Sigil HUD
- Added native Android **ADPF (`APerformanceHintSession`)** and `GameManager.setGameState` thread registration (`Presentation`, `GPU Commands`, `Main XThread`, `SDLThread`).
- Replaced blind microsecond spin-sleep polling between `Presentation` and `GPU Commands` with direct Linux `futex` (~5 µs) wakeups.
- Applied `clear_memory_page_state = false`, `vulkan_submit_on_primary_buffer_end = false`, `VK_SUBOPTIMAL_KHR` landscape swapchain suppression, persistent disk `VkPipelineCache`, async shader compilation on LITTLE cores, and event-driven `RexTimerQueue`.
- Consolidated settings into 2 tuned profiles (**Balanced · 720p** and **Quality · 1080p**) with redesigned full-bleed launcher, minimalist **Etched Sigil** touch HUD, and Android 15 **16 KB (`0x4000`) ELF page alignment**.
