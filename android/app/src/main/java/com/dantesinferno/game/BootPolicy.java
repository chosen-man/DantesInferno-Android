package com.dantesinferno.game;

import java.io.File;
import java.util.Locale;

/**
 * Pure-Java boot, driver selection, and game-folder validation policy.
 * Select a Vulkan entry library, never an arbitrary dependency in the zip.
 */
final class BootPolicy {
    static final String[] REQUIRED_GAME_FILES = new String[] {
            "default.xex", "bigfile0.viv", "bigfile1.viv"
    };

    private BootPolicy() {}

    static boolean adreno6(String raw) {
        if (raw == null) return false;
        String name = raw.toLowerCase(Locale.ROOT);
        return name.contains("ad06") || name.contains("a6xx") || name.contains("adreno6");
    }

    static boolean adreno7(String raw) {
        if (raw == null) return false;
        String name = raw.toLowerCase(Locale.ROOT);
        return name.contains("ad07") || name.contains("a7xx") || name.contains("adreno7");
    }

    static boolean panfrost(String raw) {
        if (raw == null) return false;
        String name = raw.toLowerCase(Locale.ROOT);
        return name.contains("panfrost") || name.contains("panvk");
    }

    static boolean suitable(String name, boolean a6, boolean mediatek) {
        if (name == null || name.contains("/") || name.contains("\\") || !name.endsWith(".so")) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        if (mediatek) {
            return !adreno6(lower) && !adreno7(lower) && !lower.contains("adreno")
                    && !lower.contains("turnip") && !lower.contains("freedreno")
                    && !lower.contains("purple");
        }
        return !(a6 && (adreno7(lower) || panfrost(lower)));
    }

    static String select(File[] files, String preferred, boolean a6, boolean mediatek) {
        String result = null;
        int best = -1;
        if (files == null) return null;
        for (File file : files) {
            String name = file.getName();
            if (!suitable(name, a6, mediatek) || !file.isFile() || file.length() == 0) continue;
            String lower = name.toLowerCase(Locale.ROOT);
            int score;
            if (name.equals(preferred)) score = 5;
            else if (mediatek && panfrost(lower)) score = 4;
            else if (!mediatek && (a6 ? adreno6(lower) : adreno7(lower))) score = 4;
            else if (lower.contains("freedreno") || lower.contains("turnip")
                    || lower.contains("purple") || panfrost(lower)) score = 3;
            else if (lower.startsWith("vulkan.") || lower.startsWith("libvulkan")) score = 2;
            else continue;
            if (score > best || (score == best && name.compareTo(result) < 0)) {
                result = name;
                best = score;
            }
        }
        return result;
    }

    // Never transfer a previous crash from one engine or renderer to another.
    static boolean retryXenos(String previous, String engine, boolean custom, boolean nativeMode) {
        return !custom && !nativeMode && engine != null && engine.equals(previous);
    }

    static boolean allowAdrenoTurbo(boolean useCustomDriver, String driverName, boolean mediatek) {
        return useCustomDriver && !mediatek && !panfrost(driverName);
    }

    static File findFileCaseInsensitive(File dir, String expectedName) {
        if (dir == null || expectedName == null || !dir.isDirectory()) return null;
        File exact = new File(dir, expectedName);
        if (exact.isFile() && exact.canRead() && exact.length() >= 16L) return exact;
        File[] entries = dir.listFiles();
        if (entries != null) {
            for (File f : entries) {
                if (f.isFile() && f.canRead()
                        && expectedName.equalsIgnoreCase(f.getName())
                        && f.length() >= 16L) {
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * Returns the first missing or unreadable required game file
     * (default.xex, bigfile0.viv, bigfile1.viv), or null if all are present.
     */
    static String findMissingGameFile(File dir) {
        if (dir == null || !dir.isDirectory()) return REQUIRED_GAME_FILES[0];
        for (String required : REQUIRED_GAME_FILES) {
            if (findFileCaseInsensitive(dir, required) == null) {
                return required;
            }
        }
        return null;
    }
}
