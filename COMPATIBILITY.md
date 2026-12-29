# Android device reports · v1.0.30

[English](README.md) · [Español](docs/README.es.md) · [Português](docs/README.pt.md) · [Русский](docs/README.ru.md)

## System requirements & choosing a starting point

> [!WARNING]
> **Low-end GPU notice:** This is an **Xbox 360** static recompilation. Low-end chips (such as **Helio G99 / Mali-G57 MC2**) have only reached around **~7 FPS** in community testing even when they boot, and entry-level devices should not be expected to play smoothly. Meeting minimum requirements does not guarantee 30 or 60 FPS.

| Requirement | Minimum (Experimental / Boot Test) | Recommended (Playable 720p–1080p) |
|---|---|---|
| **OS** | Android 8.0+ (API 26) | Android 12–15+ (API 31+, ADPF support) |
| **Architecture** | 64-bit ARM (`arm64-v8a`) + Touchscreen | ARMv8.2-A / ARMv9 (Big + Prime cores) |
| **SoC / CPU** | Mid-range 64-bit (Dimensity 7300 / Snapdragon 7+ Gen 2 / 860 class) | Snapdragon 8+ Gen 1 / 8 Gen 2+ or Dimensity 8350+ |
| **GPU** | Vulkan 1.1+ (Adreno 6xx / Mali-G68 / Mali-G615 MC2) | Adreno 7xx+ or Mali-G615 MC6+ (System Vulkan or Turnip) |
| **RAM** | 6–8 GB | **8 GB or higher** |
| **Storage** | ~8 GB for game data + cache & extraction space | Internal UFS 3.0+ |

- Keep your current settings for the first test after updating. Starting with the updated `v1.0.30` build, installing a new APK or receiving an Android OS update automatically retires old generated GPU shader/pipeline caches on first launch without touching saves, user data, DLC packages, custom drivers, or settings. Use the same save, camera path and cutscene, let the phone return to a similar temperature, and repeat once with warm caches.
- For a first launch, try system Vulkan at 720p. On slower devices try 540p first. Move up to 1080p after testing a demanding scene. If 540p is already selected, try the other renderer before changing the driver.
- On Mali, use system Vulkan first. In Native, try the optional lighter effects setting, restart and check both image quality and smoothness. It can change filtering, large compressed textures and some particle draws. It does not disable every depth-of-field or smoke effect.
- On Adreno, try a compatible Turnip build only as a separate comparison. Keep a driver that already works. Changing resolution cannot repair an early startup crash.

## Device evidence & pending v1.0.30 retests

Results below come only from our developer device (`POCO F5 Pro`) and prior community reports on earlier builds. External devices have **not** been tested on `v1.0.30` yet, and no frame rate is promised on untested hardware. “System” describes the Vulkan driver; Native and Xenos are renderers.

| Device · GPU | Conditions | Observed result | Retest on v1.0.30 (`r3` · `versionCode 32`) |
|---|---|---|---|
| POCO F5 Pro · Adreno 730 | Developer baseline: 1.0.29 Native 720p (system) + v1.0.30 r3 (Base 1.0) | 1.0.29: Avarice rendered correctly; one 249 s run averaged 56.1 FPS (min 42.4, 0.0 audio underruns/s). v1.0.30 r3: verified in-place update without data loss, Base 1.0 DLC costumes at Beatrice Statues, exclusive renderer selector, and expanded `SmokeGuard` r3 transition filter. | Keep [#6](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/6) open until external reporters confirm; TU2 expansion testing pending |
| POCO F5 · Adreno 725 | 1.0.28–29, Turnip | Frame pacing, a black screen and lingering menu smoke were reported in different circumstances. | [#1](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/1) · [#6](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/6) · three cold loads per renderer on `1.0.30 r3` |
| Adreno 725 · translated data | TU2, Native and custom driver reported | Stopped at TU2 `sub_82412530` (`0xD02`). Changing the launcher language does not install a translation. | [#4](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/4) · retest TU2 `0xD02` fix on `1.0.30 r3` |
| REDMAGIC 9 Pro · Adreno 750 | Snapdragon 8 Gen 3, v1.0.30 | Booted with system driver; intermittent black screen, skill-upgrade freeze and 18–19 FPS drop reported. | [#18](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/18) · keep system Vulkan 720p and test one-shot recovery |
| Xiaomi Pad 7 · Adreno 732 | 1.0.29 | System driver stutter. Reporter estimated 60 FPS most of the time with Mr Purple T31v1, with drops. | [#7](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/7) · keep Mr Purple T31v1 at 720p and check area entry on `1.0.30 r3` |
| Samsung M55 · Adreno 644 | Android 16, 1.0.28 | Crash with system and custom drivers. | [#5](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/5) · try Automatic with system driver first, note whether EA logo appears |
| POCO X3 Pro · Adreno 640 | Android 12, 1.0.29 | Stopped while committing thread stack memory; separate custom-driver black screen. | [#12](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/12) · retest system driver at 540p on `1.0.30 r3` |
| Odin 2 Portal · Adreno 740 | Android 13, 1.0.29, 720p | Opening movie crash reported after earlier startup issues. | [#10](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/10) · test 720p with system driver on `1.0.30 r3` |
| Xiaomi 23113RKC6G · SM8550 | Android 15, Recompa 0.6.4 | Profile prompt blocked saving. Different app build. | [#9](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/9) · verify save and reload in standalone app |
| Samsung M35 5G · Mali-G68 | Earlier build | Reporter confirmed startup after a fix. Sustained FPS unknown. | [#3](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/3) · check gameplay |
| Xiaomi 2510DRA23L · MT6789 | 8 GB, Recompa 0.6.3 | Exit on Play. Different app build. | [#3](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/3) · verify standalone launch |
| Helio G99 · Mali-G57 MC2 | Separate community report | About 7 FPS. Experimental even if it boots. | [#3](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/3) · 540p, system, lighter effects |
| Tecno Pova 7 Ultra · Mali-G615 MC6 | Dimensity 8350, Android 16, 8 GB | Reporter confirmed 60 FPS and *The Dark Forest* DLC working (`v1.0.30`). | [#8](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/8) · keep working setup; optional `Install default.xexp` in `1.0.30 r3` |
| POCO X7 Pro · Mali-G720 MC7 | Dimensity 8400 Ultra, TU2, 1.0.29 | Stopped at TU2 `sub_82412530` (`0xD02`) across both graphics modes. | [#11](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/11) · retest same TU2 copy at 720p system driver on `1.0.30 r3` |
| Motorola Edge 60 Fusion · Mali-G615 MC2 | Dimensity 7300, 8 GB, Native 720p, system, 30 FPS cap | Stable combat at 30 FPS (Light Effects OFF preferred). Beatrice close-up dropped to 7–8 FPS; save-load smoke also observed on `r2`. | [#15](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/15) · [#16](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/16) · test 720p/30 FPS with Light Effects OFF on `1.0.30 r3` |

## Reporting a result

[Open an issue](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/new/choose) or reply to the original thread. Include the app and version, device, OS, RAM, GPU/driver, game revision (Base or TU2), renderer, resolution, cap, scene, average/minimum FPS and audio behavior. Mention whether the second pass improves. For a crash, save the relevant lines of `last_boot.log` immediately and check the session marker and timestamp of `last_abnormal_exit.log`. Redact private paths and identifiers. Please keep game files, saves, account details and DLC packages private.

For [optional content](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/14), report the package type and whether import, detection and offline play each succeeded. A package listed by the launcher still needs compatible game data and valid metadata.
