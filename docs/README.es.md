# Dante's Inferno — Port Nativo para Android (ARM64 / Vulkan)

<p align="center">
  <strong>🌐 Language / Idioma / Язык:</strong><br/>
  <a href="../README.md">🇺🇸 English</a> ·
  <strong>🇪🇸 Español</strong> ·
  <a href="README.pt.md">🇧🇷 Português</a> ·
  <a href="README.ru.md">🇷🇺 Русский</a>
</p>

<p align="center">
  <img src="cover_banner.png" alt="Dante's Inferno Port Nativo Android ARM64" width="860" />
</p>

<p align="center">
  <a href="https://github.com/moralesrenzo31-dot/DantesInferno-Android/releases/latest">
    <img src="https://img.shields.io/badge/⬇️_Descargar_Último_APK-v1.0.30_(ARM64)-B92C20?style=for-the-badge" alt="Descargar APK" />
  </a>
  <a href="https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/new/choose">
    <img src="https://img.shields.io/badge/🧪_Reportar_Tus_FPS-GitHub-D4A762?style=for-the-badge" alt="Reportar FPS" />
  </a>
  <a href="https://github.com/moralesrenzo31-dot/DantesInferno-Android/discussions">
    <img src="https://img.shields.io/badge/💬_Comunidad_y_Pruebas-Unirse-2F6F4E?style=for-the-badge" alt="Comunidad" />
  </a>
</p>

<p align="center">
  <a href="FAQ.md"><strong>❓ Guía Rápida, FAQ y Turnip</strong></a> ·
  <a href="../COMPATIBILITY.md"><strong>📱 Lista de Compatibilidad</strong></a> ·
  <a href="../CHANGELOG.md"><strong>📋 Historial de Cambios</strong></a>
</p>

Port nativo para **Android (ARM64-v8a)** mediante recompilación estática de **Dante's Inferno** (Xbox 360), impulsado por [ReXGlue SDK](https://github.com/rexglue/rexglue-sdk), SDL3, Vulkan y soporte opcional de drivers personalizados Turnip/Mesa vía AdrenoTools.

A diferencia de los emuladores tradicionales o JIT, la recompilación estática traduce el código PowerPC de Xbox 360 de forma anticipada a código nativo AArch64 (`-O3` + NEON + ThinLTO).

> [!IMPORTANT]
> **Este repositorio y el APK NO incluyen los archivos del juego.**
> Aquí se distribuye **únicamente el launcher y el motor nativo para Android**. Debes aportar tu propia copia legal de **Dante's Inferno (Xbox 360)** aparte (en formato `.iso` o carpeta extraída con `default.xex` y `bigfile*.viv`).

---

## 📸 Capturas Reales en Juego (`v1.0.29` · Vulkan Nativo en POCO F5 Pro)

<p align="center">
  <table>
    <tr>
      <td align="center"><img src="screenshots/v1.0.29_intro_ea_60fps.jpg" alt="Dante's Inferno Android v1.0.29 Intro 60 FPS Pantalla Completa" width="290" /><br/><sub><b>60 FPS (17 ms)</b> — Intro a pantalla completa sin bordes negros</sub></td>
      <td align="center"><img src="screenshots/v1.0.29_title_screen_60fps.jpg" alt="Dante's Inferno Android v1.0.29 Pantalla de Título 60 FPS" width="290" /><br/><sub><b>60 FPS (17 ms)</b> — Pantalla de título borde a borde 20:9</sub></td>
      <td align="center"><img src="screenshots/v1.0.29_main_menu_60fps.jpg" alt="Dante's Inferno Android v1.0.29 Menú Principal 60 FPS" width="290" /><br/><sub><b>60 FPS (17 ms)</b> — Menú principal con HUD táctil completo</sub></td>
    </tr>
  </table>
  <table>
    <tr>
      <td align="center"><img src="screenshots/v1.0.29_native_combat_cross_60fps.png" alt="Dante's Inferno Android v1.0.29 Vulkan Nativo 60 FPS Combate Cruz" width="440" /><br/><sub><b>60 FPS (17 ms)</b> — Combate en Avaricia con efectos de Cruz (Vulkan nativo)</sub></td>
      <td align="center"><img src="screenshots/v1.0.29_native_combat_boss_60fps.png" alt="Dante's Inferno Android v1.0.29 Vulkan Nativo 60 FPS Combate Intenso" width="440" /><br/><sub><b>60 FPS (17 ms)</b> — Combate con múltiples enemigos en 20:9 Ultrawide Hor+</sub></td>
    </tr>
    <tr>
      <td align="center"><img src="screenshots/v1.0.29_native_greed_arena_60fps.png" alt="Dante's Inferno Android v1.0.29 Vulkan Nativo 60 FPS Arena Avaricia" width="440" /><br/><sub><b>60 FPS (17 ms)</b> — Rueda dorada de Avaricia y HUD Sigilo Grabado</sub></td>
      <td align="center"><img src="screenshots/v1.0.29_native_greed_door.png" alt="Dante's Inferno Android v1.0.29 Vulkan Nativo Puerta Demoníaca" width="440" /><br/><sub><b>Vulkan Nativo (`estabilidad`)</b> — Pantalla completa borde a borde e iluminación íntegra</sub></td>
    </tr>
  </table>
</p>

---

## ✨ Novedades de la 1.0.30

El renderizador nativo convierte bloques de textura contiguos en una sola operación y reutiliza hasta 4 MiB cuando la CPU descodifica texturas BC. Ambos modos reducen las esperas al leer recursos. Se añadieron mejoras de arranque para TU2, aislamiento automático de cachés GPU al actualizar el APK o Android (sin tocar partidas, DLC ni ajustes), recuperación tras inicios interrumpidos y gestor local de DLC (trajes Base 1.0 verificados en POCO F5 Pro en Estatuas de Beatrice; expansiones TU2 requieren TU2 y solo funcionan sin conexión). **Fallo conocido ([#6](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/6)):** el humo blanco/pantalla de menú atascada al cargar partida aún persiste de forma intermitente; pulsar `START` y volver atrás lo limpia de forma temporal mientras seguimos investigando la causa raíz.

---

## ✨ Novedades de `v1.0.29`

### ⚡ Renderizador Nativo Vulkan (DiligentCore) y Estabilidad de Fotogramas
- **Nuevo Renderizador Nativo opcional (DiligentCore Vulkan)** *(Ajustes → Gráficos → Renderizador nativo, requiere reiniciar; Xenos sigue activo por defecto)*: reemplaza la emulación Xenos con renderizado directo a Vulkan, adquisición diferida + presentación asíncrona (100% activa en Adreno), manejo de `VK_SUBOPTIMAL_KHR` (`IDENTITY`), borrados parciales `Clear`/`Resolve`, esténcil y profundidad `D24`, persistencia de caché fuera del hilo de dibujo y reutilización de SRBs/texturas.
- **Medido en POCO F5 Pro (720p Nativo, Vulkan Qualcomm, 249 s):** **56,10 FPS de media** (mediana 56,73, mín 42,44), **0 tirones > 100 ms** (peor frame 56,75 ms), **0 errores Vulkan** y **audio limpio (`0,0 underruns/s`)**.

### 🌐 Launcher Multi-Idioma y Correcciones para la Comunidad (Issues #1 y #3)
- **Launcher en 4 idiomas:** **Español, English, Português y Русский** seleccionables desde Ajustes.
- **Modo Seguro Turnip / Adreno (`noubwc,nolrz`):** opción en *Ajustes → Gráficos* para mitigar pantallas negras en Adreno 6xx o Turnip v27 (Issue #1).
- **Compatibilidad Mali / GPUs sin compresión BC (Issue #3):** Vulkan ya no exige `geometryShader` ni `fillModeNonSolid` al arrancar, y el renderizador nativo decodifica texturas BC1/BC2/BC3/BC5 por CPU a RGBA8 cuando falta soporte por hardware (p. ej. Mali-G57 / MT6789).
- **Arranque de superficie en Android 13 y teclas de volumen (Issues #1 y #3):** solicita las dimensiones antes del primer layout, ignora tamaños transitorios `0×0` en `surfaceCreated` (dirigido a Odin 2 Portal en Android 13) y devuelve la pulsación de volumen al sistema si falla el control interno.

---

## ✨ Novedades heredadas de `v1.0.28`

### 🚀 Optimizaciones Profundas de Motor, GPU Vulkan y Audio
- **`VkCmdBatcher` v2 para Adreno TBDR + Telemetría GPU por Hardware**: fusiona `VkRenderPass` divididos por enlaces `COMPUTE` y subidas de texturas (`LoadTextureDataFromResidentMemoryImpl`) con seguimiento estricto de `ImageView`/`Framebuffer`/`DescriptorSet`, reduciendo flushes GMEM en Adreno y midiendo tiempos reales de GPU con `VK_QUERY_TYPE_TIMESTAMP`.
- **Aceleración ARM64 Nativa de Todo `RwAudioCore Dac`**: reemplaza los 12 kernels DSP de audio más pesados (mezcladores PCM16/F32 y filtros Chamberlin SVF) por rutas nativas AArch64 FMA, junto con reserva de `48` bloques (~256 ms) y OpenSL ES de `512` frames para mantener el audio estable en combates y cinemáticas.
- **Android ADPF nativo (`APerformanceHintSession`) + `GameManager.setGameState` + `futex` directo**: desbloquea frecuencias Big/Prime y elimina esperas ciegas entre `Presentation` y `GPU Commands`.
- **Estabilidad Vulkan Xenos y Pantalla Completa**: `clear_memory_page_state = false`, `vulkan_submit_on_primary_buffer_end = false`, supresión de `VK_SUBOPTIMAL_KHR`, pantalla completa borde a borde (`present_safe_area = 100`), `VkPipelineCache` persistente, shaders asíncronos en núcleos LITTLE y `RexTimerQueue` por eventos.

### 🛡️ Estabilidad al Cambiar de App y Botones de Volumen
- **Sin congelamientos al cambiar de app o volver del launcher**: sustituye las pausas forzadas de `AudioSystem`/`XmaDecoder` por silencio suave con fade (`SetAudioUserMuted`) y guardado asíncrono del caché de pipelines, manteniendo los hilos del juego sincronizados y reconectando la superficie Vulkan de forma limpia.
- **Botones de volumen sin lag ni crashes**: evita que el panel flotante de volumen de HyperOS/Android active `SDLActivity.nativePause()` y destruya el swapchain Vulkan, gestionando `VOLUME_UP`/`DOWN`/`MUTE` directamente sobre `AudioManager.STREAM_MUSIC`.

### 🎮 2 Perfiles Curados (Gama Media-Alta y Alta)
Cambia en **1 toque** desde el launcher:
1. **Equilibrado · 720p (Gama Media-Alta)**: máxima fluidez y margen térmico (`512/768 MB` caché de texturas, `0x` anisotrópico, Auto 60 FPS con paso a 30 FPS nativo solo ante calor severo).
2. **Calidad · 1080p (Gama Alta)**: máxima nitidez a 1080p con caché ampliada de `768/1024 MB` y cadencia de pantalla de 120 Hz.

### ⚔️ Launcher Rediseñado y HUD Minimalista "Sigilo Grabado"
- **Botón Deslizante de Habilidades (`LB`)**: mantén pulsado para abrir el HUD de magia o desliza en 4 direcciones (`Y`/`B`/`A`/`X`) para lanzar magias en un solo movimiento limpio del pulgar.
- **Insignias de Tecla Xbox y Botón de Ocultar HUD**: indicador circular de tecla Xbox en cada botón, acceso rápido superior izquierdo para mostrar/ocultar controles y reanudación limpia desde el menú del launcher.
- **Multitouch Blindado y Escala hasta 220%**: rastreo de `activePointerId` por botón/joystick y liberación automática `releaseAllInputs()` para eliminar controles pegados, áreas táctiles más cómodas sin agrandar visualmente los íconos, orden Z corregido para que los sticks no tapen `LT`/`LB` y editor de HUD con escala de **60% a 220%**.

---

## 📱 Requisitos y configuración inicial

Android 8.0 o superior (API 26), ARM de 64 bits, pantalla táctil y Vulkan 1.1 o superior. Reserva unos 8 GB para el juego y espacio adicional para la caché y la extracción. Recomendamos 8 GB de RAM o más. Cumplir estos requisitos por sí solo no garantiza una tasa de FPS.

Empieza a 720p con Vulkan del sistema. En equipos modestos prueba 540p. Sube a 1080p si una zona exigente va bien. En Mali, prueba Efectos ligeros en nativo y reinicia para comparar. En Adreno puedes comparar por separado un controlador Turnip compatible.

---

## 🕹️ Cómo Instalar y Jugar

1. **Descarga el APK del launcher** (`dantes_inferno_arm64.apk`) desde la pestaña [Releases](https://github.com/moralesrenzo31-dot/DantesInferno-Android/releases).
2. **Instala el APK** en tu Android ARM64 y concede permiso de almacenamiento cuando se solicite.
3. **Consigue y carga tu propia copia legal** de *Dante's Inferno (Xbox 360)* aparte:
   - Selecciona tu archivo `.iso` directamente desde el launcher (montaje instantáneo sin duplicar / extractor integrado), **o**
   - Copia tu carpeta extraída del juego (con `default.xex`, `bigfile0.viv` y `bigfile1.viv`) en `/sdcard/DantesInferno/game`.
4. **Elige tu perfil** (`Equilibrado · 720p` o `Calidad · 1080p`) en el launcher y pulsa **INICIAR JUEGO**.
5. **Controles**: HUD táctil personalizable (`Pausa → Editar HUD`), cámara táctil en la mitad derecha y soporte completo de mandos Bluetooth/USB.

---

## 💬 Pruebas de la comunidad

En versiones anteriores un usuario con Helio G99 comunicó unos 7 FPS y otro con Pova 7 Ultra informó de 60 FPS. En el Edge 60 Fusion, los 30 FPS en combate cayeron a 7–8 en algunas cinemáticas. Hubo fallos de arranque en el POCO X7 Pro y el X3 Pro. Faltan pruebas de la 1.0.30 en estos equipos.

[Ver dispositivos, configuraciones y reportes](../COMPATIBILITY.md) · [Compartir resultados](https://github.com/moralesrenzo31-dot/DantesInferno-Android/issues/new/choose)

Indica modelo, Android, controlador, Base o TU2, renderizador, resolución, límite de FPS y escena. Compara la primera carga con la segunda.

---

## 🛠️ Compilar desde el Código Fuente

```bash
git clone https://github.com/moralesrenzo31-dot/DantesInferno-Android.git
cd DantesInferno-Android/android
./gradlew :app:assembleRelease
```
Requisitos: Android SDK 34, Android NDK `26.1.10909125`, CMake `3.22.1+` y JDK 17.

---

## 🙏 Créditos y Aviso Legal
- Basado en [ReXGlue SDK](https://github.com/rexglue/rexglue-sdk), SDL3 y [libadrenotools](https://github.com/bylaws/libadrenotools).
- Fork optimizado a partir de [vladector/Dantes-inferno-Android](https://github.com/vladector/Dantes-inferno-Android) y el trabajo previo de la comunidad (`florinp93`).
- *Dante's Inferno* es marca registrada de Electronic Arts / Visceral Games. Este repositorio **no contiene archivos ni binarios protegidos por derechos de autor del juego**.
