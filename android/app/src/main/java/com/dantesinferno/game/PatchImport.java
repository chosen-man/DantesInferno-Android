package com.dantesinferno.game;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;

/** Accept an already extracted update only. No changes to default.xex, DLC or saves. */
final class PatchImport {
    enum Result { INSTALLED, EXISTS, MISMATCH }
    private static final int LIMIT = 64 * 1024 * 1024;

    static synchronized Result install(File dir, InputStream input) throws IOException {
        if (input == null || dir == null || GameConfigManager.findMissingGameFile(dir) != null)
            return Result.MISMATCH;
        File dest = new File(dir, "default.xexp");
        if (dest.exists() || XexInspector.findDefaultXexpInDir(dir) != null) return Result.EXISTS;
        File tmp = File.createTempFile("tu2-", ".part", dir);
        try {
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int size = 0, n;
                while ((n = input.read(buf)) != -1) {
                    if (n == 0 || n > LIMIT - size) return Result.MISMATCH;
                    out.write(buf, 0, n);
                    size += n;
                }
                out.getFD().sync();
            }
            try {
                if (!XexInspector.matchesForImport(dir, tmp)) return Result.MISMATCH;
            } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException malformed) {
                return Result.MISMATCH;
            }
            if (XexInspector.findDefaultXexpInDir(dir) != null) return Result.EXISTS;
            // Same-directory move without REPLACE_EXISTING. Never publish a partial copy.
            Files.move(tmp.toPath(), dest.toPath());
            return Result.INSTALLED;
        } catch (java.nio.file.FileAlreadyExistsException existing) {
            return Result.EXISTS;
        } finally {
            Files.deleteIfExists(tmp.toPath());
        }
    }
}
