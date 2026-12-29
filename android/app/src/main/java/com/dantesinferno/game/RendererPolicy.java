package com.dantesinferno.game;

import java.util.Locale;

/** Values also define the order of renderer_modes in all launcher languages. */
final class RendererPolicy {
    static final int AUTO = 0, NATIVE = 1, XENOS = 2;
    final int recommended, edge;
    final boolean experimental;
    final String gpu;

    static int migrate(boolean hadSettings, boolean nativeOn) {
        return nativeOn ? NATIVE : hadSettings ? XENOS : AUTO;
    }

    RendererPolicy(String chip, String detected, long memoryMb, boolean oldVulkan) {
        String s = chip.toLowerCase(Locale.ROOT);
        String hint = "";
        if (s.contains("sm8475") || s.contains("8+ gen 1") || s.contains("poco f5 pro")
                || s.contains("mondrian") || s.contains("sm8450")) hint = "Adreno 730";
        else if (s.contains("sm7475") || s.contains("poco f5") || s.contains("7+ gen 2")) hint = "Adreno 725";
        else if (s.contains("sm7675") || s.contains("7+ gen 3")) hint = "Adreno 732";
        else if (s.contains("sm8550") || s.contains("8 gen 2")) hint = "Adreno 740";
        else if (s.contains("sm8650") || s.contains("8 gen 3")) hint = "Adreno 750";
        else if (s.contains("sm8150") || s.contains("m2102j20s") || s.contains("vayu")
                || s.contains("bhima") || s.contains("poco x3 pro")) hint = "Adreno 640";
        else if (s.contains("sm7450") || s.contains("sm-m556")) hint = "Adreno 644";
        else if (s.contains("mt6789") || s.contains("helio g99")) hint = "Mali-G57";
        else if (s.contains("mt6878") || s.contains("dimensity 7300") || s.contains("edge 60 fusion")
                || s.contains("mt6897") || s.contains("dimensity 8350")) hint = "Mali-G615";
        else if (s.contains("mt6899") || s.contains("dimensity 8400") || s.contains("poco x7 pro")) hint = "Mali-G720";
        else if (s.contains("sm-m356") || s.contains("exynos 1380")) hint = "Mali-G68";
        gpu = detected.isEmpty() ? hint : detected;
        String id = gpu.toLowerCase(Locale.ROOT).replace("(tm)", "").replace(" ", "").replace("-", "");
        boolean adreno7 = id.contains("adreno7") || id.contains("adreno8");
        boolean mali = id.contains("malig615") || id.contains("malig720");
        boolean limited = id.contains("malig57") || id.contains("adreno640")
                || (memoryMb > 0 && memoryMb < 5000) || oldVulkan;
        recommended = !limited && (adreno7 || mali) ? NATIVE : XENOS;
        edge = limited ? 540 : 720;
        experimental = limited || !adreno7 || id.contains("adreno725") || id.contains("adreno750")
                || s.contains("odin");
    }

    int resolve(int mode) {
        return mode == NATIVE || mode == XENOS ? mode : recommended;
    }

    static int failures(String previous, String key, int count) {
        return key.equals(previous) ? Math.max(0, Math.min(2, count)) : 0;
    }

    static int forAttempt(int selected, int failures) {
        return failures < 2 ? selected : selected == NATIVE ? XENOS : NATIVE;
    }
}
