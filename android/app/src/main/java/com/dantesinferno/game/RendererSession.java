package com.dantesinferno.game;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;

/** Launch decisions are scoped to the game engine, requested mode and driver. */
final class RendererSession {
    static final String MODE = "renderer_mode_30r3";
    static final String RESCUE = "renderer_once_30r3";
    private static final String PENDING = "renderer_pending_30r3";
    private static final String ATTEMPTS = "renderer_attempts_30r3";
    private static final String LAST = "last_presented_30r3";
    private static final String GPU = "vulkan_gpu_30r3";
    private final SharedPreferences prefs;
    private final String key;
    private final int previous;
    final boolean safe, nativeMode;
    private boolean armed;
    private final boolean tracked;
    private final String learned;
    private final boolean auto;
    int actual = -1;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(GameConfigManager.PREF_NAME, Context.MODE_PRIVATE);
    }
    static String soc() {
        String name = Build.VERSION.SDK_INT >= 31 ? Build.SOC_MODEL : null;
        return name == null || name.isEmpty() || name.equalsIgnoreCase("unknown") ? Build.HARDWARE : name;
    }
    static RendererPolicy hardware(Context c) {
        ActivityManager am = c.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        if (am != null) am.getMemoryInfo(info);
        boolean old = c.getPackageManager().hasSystemFeature("android.hardware.vulkan.version")
                && !c.getPackageManager().hasSystemFeature("android.hardware.vulkan.version", 0x00401000);
        String chip = soc() + " " + Build.MODEL + " " + Build.BOARD + " " + Build.DEVICE;
        return new RendererPolicy(chip, prefs(c).getString(GPU, ""), info.totalMem >> 20, old);
    }

    static int mode(Context c) {
        int mode = prefs(c).getInt(MODE, RendererPolicy.AUTO);
        return mode == RendererPolicy.NATIVE || mode == RendererPolicy.XENOS ? mode : RendererPolicy.AUTO;
    }
    static String label(Context c, int mode) {
        return c.getResources().getStringArray(R.array.renderer_modes)[mode];
    }
    static int last(Context c) {
        return prefs(c).getInt(LAST, -1);
    }
    static void clearAttempts(SharedPreferences.Editor edit) {
        edit.remove(PENDING).remove(ATTEMPTS);
    }

    RendererSession(Context c, String engine, boolean iso) {
        prefs = prefs(c);
        final int mode = mode(c);
        auto = mode == RendererPolicy.AUTO;
        final String driver = GameConfigManager.isTurnipEnabled(c)
                ? "custom-" + GameConfigManager.getDriverName(c) : "system";
        learned = "auto_working_" + engine + "/" + driver;
        int selected = auto ? prefs.getInt(learned, RendererPolicy.AUTO) : mode;
        if (selected != RendererPolicy.NATIVE && selected != RendererPolicy.XENOS)
            selected = hardware(c).recommended;
        key = engine + "/" + mode + "/" + selected + "/" + driver;
        tracked = !iso;
        previous = tracked ? RendererPolicy.failures(prefs.getString(PENDING, null),
                key, prefs.getInt(ATTEMPTS, 0)) : 0;
        boolean manual = tracked && prefs.getBoolean(RESCUE, false);
        safe = manual || previous >= 2;
        if (manual) prefs.edit().remove(RESCUE).apply();
        nativeMode = RendererPolicy.forAttempt(selected, safe ? 2 : previous) == RendererPolicy.NATIVE;
    }

    // A marker is only armed during foreground startup, never during ISO extraction.
    void arm() {
        if (!tracked || armed) return;
        prefs.edit().putString(PENDING, key).putInt(ATTEMPTS, safe ? 0 : previous + 1).apply();
        armed = true;
    }
    void disarm() {
        if (!armed) return;
        if (key.equals(prefs.getString(PENDING, null)))
            prefs.edit().remove(PENDING).remove(ATTEMPTS).apply();
        armed = false;
    }
    void confirmed() {
        disarm();
        if (auto && tracked && actual > 0 && (previous >= 2 || (!safe && (actual == RendererPolicy.NATIVE) != nativeMode)))
            prefs.edit().putInt(learned, actual).apply();
    }
    void presented(Context c, boolean nativeActive) {
        actual = nativeActive ? RendererPolicy.NATIVE : RendererPolicy.XENOS;
        prefs.edit().putInt(LAST, actual).apply();
        // Read the device chosen by Vulkan instead of opening a second graphics context.
        rememberGpu(c.getApplicationContext());
    }
    static void rememberGpu(Context app) {
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            File root = GameConfigManager.getStorageDir(app);
            if (root == null) return;
            File log = new File(root, "logs/last_boot.log");
            if (!log.isFile() || log.length() > 1024 * 1024) return;
            try (BufferedReader r = new BufferedReader(new FileReader(log))) {
                for (int n = 0; n < 160; n++) {
                    String line = r.readLine();
                    if (line == null) break;
                    if (!line.startsWith("GPU: '")) continue;
                    int end = line.indexOf("' vendor=", 6);
                    if (end > 6 && end <= 96) {
                        String name = line.substring(6, end);
                        if (name.matches("[A-Za-z0-9 ._()+/-]+")) prefs(app).edit().putString(GPU, name).apply();
                    }
                    break;
                }
            } catch (java.io.IOException | SecurityException ignored) {}
        }, "ReadVulkanName").start();
    }
}
