# 📋 Changelog

All notable releases of the **Dante's Inferno Native Android ARM64 Port** (Launcher & Native Runtime).

---

## `v1.0.30` · Resource loading, TU2 and Android compatibility

- Batch native tiled texture conversion and reuse a bounded CPU decoding buffer for BC textures. Existing image settings remain in effect. Native Light Effects is optional and trades some detail for lower workload on supported draws.
- Shorten the asset read cache lock and move buffer allocation outside it for both renderers. Retry interrupted reads and handle incomplete archives.
- Restore the TU2 call path at `0x8282E980`, add guards for invalid waits and animation data, and record additional startup checkpoints. The launcher checks for both game archives and can retry a failed system Xenos startup with safer settings.
- Update the stale menu-smoke filter (`SmokeGuard`) to use a per-swapchain/windowed content history across both Native and Xenos. **Known issue ([#6](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/6)):** in real-device testing on POCO F5 Pro, the stuck menu/white smoke screen after loading a save **still persists intermittently**; pressing `START` (pause/upgrades menu) and backing out clears it as a temporary workaround while deeper root-cause investigation continues.
- Automatically isolate and retire generated internal GPU shader/pipeline caches (`GraphicsCacheEpoch`) on APK reinstall/upgrade or Android OS fingerprint changes before SDL/Vulkan starts, preventing post-upgrade stale-cache black screens while leaving saves (`user_data`), DLC packages, custom drivers, game files, and settings intact.
- Sample per-draw native diagnostic clocks on 1 in 16 frames (`sample16`) without altering rendering or frame pacing.
- Add optional content import and removal. Preserve supplied headers and report missing metadata. Base 1.0 DLC costumes were verified on POCO F5 Pro (Beatrice Statues); offline TU2 expansions (*Trials of St. Lucia*, *The Dark Forest*) require TU2 game data and remain pending on-device validation.
- Consolidate first-launch configuration writes and identify new abnormal-exit logs with `DI30`. Previous `DI29` records remain readable.
- See [device reports](COMPATIBILITY.md) for verified baseline observations and pending tests. External device reports, the intermittent save-load smoke ([#6](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/6)), translated copies, cinematic frame rates and TU2 expansions remain under investigation or pending device confirmation.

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
