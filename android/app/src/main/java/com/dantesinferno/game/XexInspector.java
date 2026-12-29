package com.dantesinferno.game;

import android.util.Log;

import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Inspects Xbox 360 XEX2 executables (and optional default.xexp Title Update 2
 * patches, both in extracted folders and inside XDVDFS .iso images) so Android
 * can automatically select the matching recompiled native engine:
 *   - Base 1.0 (image_size == 0x00BA0000) -> libdantes_inferno.so
 *   - Title Update 2 standalone / patched (image_size == 0x00D70000, including
 *     decrypted RGH PT-BR translation releases) -> libdantes_inferno_tu2.so
 */
public final class XexInspector {

    private static final String TAG = "XexInspector";

    public static final int XEX2_MAGIC = 0x58455832;          // "XEX2"
    public static final int DANTE_TITLE_ID = 0x454108CF;      // EA Dante's Inferno
    public static final int BASE_IMAGE_SIZE = 0x00BA0000;     // Base 1.0 (TU0)
    public static final int TU2_IMAGE_SIZE = 0x00D70000;      // Title Update 2 (TU2)
    private static final int TU2_MARKER_FILE_OFFSET = 0x879110;
    private static final int TU2_MARKER_INSTRUCTION = 0x3C8082CE;

    public static final String LIB_BASE = "dantes_inferno";
    public static final String LIB_TU2 = "dantes_inferno_tu2";

    private static final int XDVDFS_SECTOR_SIZE = 2048;
    private static final byte[] XDVDFS_MAGIC = "MICROSOFT*XBOX*MEDIA".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final long[] XDVDFS_PARTITION_BASES = new long[] { 0x0L, 0xFD90000L, 0x2080000L };

    public enum EngineMode {
        BASE_TU0,
        TU2_STANDALONE,
        BASE_WITH_TU2_PATCH,
        INVALID
    }

    public static final class Result {
        public final EngineMode mode;
        public final int imageSize;
        public final int titleId;
        public final boolean hasPatchFile;
        public final boolean patchMatchesBase;
        public final boolean tu2MarkerMatched;
        public final String summary;

        Result(EngineMode mode, int imageSize, int titleId, boolean hasPatchFile,
               boolean patchMatchesBase, boolean tu2MarkerMatched, String summary) {
            this.mode = mode;
            this.imageSize = imageSize;
            this.titleId = titleId;
            this.hasPatchFile = hasPatchFile;
            this.patchMatchesBase = patchMatchesBase;
            this.tu2MarkerMatched = tu2MarkerMatched;
            this.summary = summary;
        }

        public boolean useTu2Engine() {
            return mode == EngineMode.TU2_STANDALONE || mode == EngineMode.BASE_WITH_TU2_PATCH;
        }

        public String nativeLibraryName() {
            return useTu2Engine() ? LIB_TU2 : LIB_BASE;
        }
    }

    private static final class ParsedXex {
        int headerSize;
        int securityOffset;
        int imageSize;
        int titleId;
        int encryptionType = -1;
        int compressionType = -1;
        int firstBasicBlockDataSize = -1;
        byte[] rsaSignature;
        byte[] deltaDigestSource;
        boolean tu2MarkerMatched;
    }

    private XexInspector() {}

    public static File findDefaultXexpInDir(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory()) return null;
        File exact = new File(dir, "default.xexp");
        if (exact.isFile() && exact.length() > 0) return exact;
        File[] entries = dir.listFiles();
        if (entries != null) {
            for (File f : entries) {
                if (f.isFile() && "default.xexp".equalsIgnoreCase(f.getName()) && f.length() > 0) {
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * Inspects an extracted game directory without modifying any files.
     */
    public static Result inspectDirectory(File gameDir) {
        File xex = GameConfigManager.findDefaultXexInDir(gameDir);
        if (xex == null) {
            return new Result(EngineMode.INVALID, 0, 0, false, false, false, "default.xex not found");
        }
        File xexp = findDefaultXexpInDir(gameDir);
        try {
            ParsedXex base = parseXexFile(xex);
            ParsedXex patch = (xexp != null) ? parseXexFileSafe(xexp) : null;
            return classify(base, patch);
        } catch (Throwable t) {
            Log.w(TAG, "inspectDirectory failed for " + xex.getAbsolutePath() + ": " + t.getMessage());
            return new Result(EngineMode.BASE_TU0, 0, 0, xexp != null, false, false,
                    "fallback Base 1.0 (" + t.getMessage() + ")");
        }
    }

    /**
     * Inspects an extracted game directory and safely disables any redundant or
     * mismatched default.xexp (renaming it to default.xexp.disabled) so that
     * ReXGlue never crashes trying to apply TU2 onto an already-patched RGH XEX
     * or an incompatible Base 1.0 executable.
     */
    public static Result prepareDirectoryForLaunch(File gameDir) {
        Result res = inspectDirectory(gameDir);
        if (gameDir == null) return res;
        File xexp = findDefaultXexpInDir(gameDir);
        if (xexp != null && (res.mode == EngineMode.TU2_STANDALONE ||
                (res.mode == EngineMode.BASE_TU0 && !res.patchMatchesBase))) {
            File disabled = new File(gameDir, "default.xexp.disabled");
            if (disabled.exists()) {
                disabled = new File(gameDir, "default.xexp.disabled." + System.currentTimeMillis());
            }
            if (xexp.renameTo(disabled)) {
                Log.i(TAG, "Moved redundant/mismatched default.xexp -> " + disabled.getName()
                        + " (mode=" + res.mode + ")");
            } else {
                Log.w(TAG, "Could not rename redundant default.xexp in " + gameDir.getAbsolutePath());
            }
        }
        return res;
    }

    /**
     * Inspects default.xex (and optional default.xexp) directly inside an Xbox 360
     * XDVDFS .iso file (including detached /proc/self/fd/<fd> paths).
     */
    public static Result inspectIsoPath(String isoPath) {
        if (isoPath == null || isoPath.isEmpty()) {
            return new Result(EngineMode.INVALID, 0, 0, false, false, false, "empty iso path");
        }
        try (FileInputStream fis = new FileInputStream(isoPath)) {
            FileChannel ch = fis.getChannel();
            long partBase = findXdvdfsPartition(ch);
            if (partBase < 0) {
                return new Result(EngineMode.BASE_TU0, 0, 0, false, false, false,
                        "non-XDVDFS or unreadable ISO; defaulting to Base 1.0");
            }
            ByteBuffer desc = readExact(ch, partBase + 32L * XDVDFS_SECTOR_SIZE + XDVDFS_MAGIC.length, 8);
            desc.order(ByteOrder.LITTLE_ENDIAN);
            long rootSector = desc.getInt(0) & 0xFFFFFFFFL;
            int rootSize = desc.getInt(4);
            if (rootSize <= 0 || rootSize > 8 * 1024 * 1024) {
                return new Result(EngineMode.BASE_TU0, 0, 0, false, false, false, "invalid root table");
            }

            long xexOffset = -1, xexSize = 0;
            long xexpOffset = -1, xexpSize = 0;

            ByteBuffer table = readExact(ch, partBase + rootSector * XDVDFS_SECTOR_SIZE, rootSize);
            table.order(ByteOrder.LITTLE_ENDIAN);
            ArrayDeque<Integer> stack = new ArrayDeque<>();
            Set<Integer> visited = new HashSet<>();
            stack.push(0);
            while (!stack.isEmpty()) {
                int off = stack.pop();
                if (off < 0 || off + 14 > rootSize || !visited.add(off)) continue;
                int left = table.getShort(off) & 0xFFFF;
                int right = table.getShort(off + 2) & 0xFFFF;
                long sector = table.getInt(off + 4) & 0xFFFFFFFFL;
                long size = table.getInt(off + 8) & 0xFFFFFFFFL;
                int attrs = table.get(off + 12) & 0xFF;
                int nameLen = table.get(off + 13) & 0xFF;
                if (off + 14 + nameLen > rootSize) continue;
                if (left != 0 && left != 0xFFFF) stack.push(left * 4);
                if (right != 0 && right != 0xFFFF) stack.push(right * 4);
                if ((attrs & 0x10) == 0 && nameLen > 0) {
                    byte[] nb = new byte[nameLen];
                    table.position(off + 14);
                    table.get(nb);
                    String name = new String(nb, java.nio.charset.StandardCharsets.ISO_8859_1);
                    if ("default.xex".equalsIgnoreCase(name)) {
                        xexOffset = partBase + sector * XDVDFS_SECTOR_SIZE;
                        xexSize = size;
                    } else if ("default.xexp".equalsIgnoreCase(name)) {
                        xexpOffset = partBase + sector * XDVDFS_SECTOR_SIZE;
                        xexpSize = size;
                    }
                }
            }
            if (xexOffset < 0 || xexSize < 24) {
                return new Result(EngineMode.BASE_TU0, 0, 0, false, false, false, "default.xex not in ISO root");
            }
            ParsedXex base = parseXexFromChannel(ch, xexOffset, xexSize);
            ParsedXex patch = (xexpOffset >= 0 && xexpSize >= 24)
                    ? parseXexFromChannelSafe(ch, xexpOffset, xexpSize) : null;
            return classify(base, patch);
        } catch (Throwable t) {
            Log.w(TAG, "inspectIsoPath failed for " + isoPath + ": " + t.getMessage());
            return new Result(EngineMode.BASE_TU0, 0, 0, false, false, false,
                    "ISO inspect fallback Base 1.0 (" + t.getMessage() + ")");
        }
    }

    private static Result classify(ParsedXex base, ParsedXex patch) {
        if (base == null) {
            return new Result(EngineMode.INVALID, 0, 0, patch != null, false, false, "invalid XEX2 header");
        }
        if (base.titleId != 0 && base.titleId != DANTE_TITLE_ID) {
            return new Result(EngineMode.INVALID, base.imageSize, base.titleId, patch != null, false, false,
                    String.format("unexpected titleId=0x%08X", base.titleId));
        }

        boolean hasValidPatchHeader = (patch != null && patch.deltaDigestSource != null);
        boolean patchMatches = false;
        if (hasValidPatchHeader && base.rsaSignature != null) {
            try {
                byte[] actualSha1 = MessageDigest.getInstance("SHA-1").digest(base.rsaSignature);
                patchMatches = Arrays.equals(actualSha1, patch.deltaDigestSource);
            } catch (Throwable ignored) {}
        }

        if (base.imageSize == TU2_IMAGE_SIZE || base.tu2MarkerMatched) {
            String summary = String.format("TU2 standalone XEX (image=0x%08X, enc=%d, comp=%d, marker=%b)",
                    base.imageSize, base.encryptionType, base.compressionType, base.tu2MarkerMatched);
            return new Result(EngineMode.TU2_STANDALONE, base.imageSize, base.titleId,
                    patch != null, patchMatches, base.tu2MarkerMatched, summary);
        }

        // Retail encrypted Base 1.0 (imageSize == 0xBA0000, enc == 1: both NTSC-U and PAL SKUs
        // share the same decrypted layout and retail AES key, verified via rexglue codegen) can
        // apply TU2 default.xexp cleanly; unencrypted/modified Base 1.0 XEXs require an exact
        // SHA-1 RSA signature match before patching (otherwise default.xexp is moved aside to
        // .disabled so Base 1.0 boots cleanly, and OnPreLaunchModule fails closed if mismatched).
        boolean canApplyPatch = hasValidPatchHeader &&
                (patchMatches || (base.encryptionType == 1 && base.imageSize == BASE_IMAGE_SIZE));
        if (canApplyPatch) {
            String summary = String.format(
                    "Base 1.0 XEX + matching TU2 default.xexp (image=0x%08X, enc=%d, sigExact=%b -> TU2)",
                    base.imageSize, base.encryptionType, patchMatches);
            return new Result(EngineMode.BASE_WITH_TU2_PATCH, base.imageSize, base.titleId,
                    true, true, false, summary);
        }

        String summary = String.format("Base 1.0 XEX (image=0x%08X, enc=%d, comp=%d, patch=%b, patchMatches=%b)",
                base.imageSize, base.encryptionType, base.compressionType, patch != null, patchMatches);
        return new Result(EngineMode.BASE_TU0, base.imageSize, base.titleId,
                patch != null, patchMatches, false, summary);
    }

    // A new import needs an exact match. Do not extend the legacy retail
    // compatibility exception to files selected from the document picker.
    static boolean matchesForImport(File gameDir, File candidate) throws IOException {
        File xex = GameConfigManager.findDefaultXexInDir(gameDir);
        if (xex == null) return false;
        ParsedXex base = parseXexFile(xex);
        ParsedXex patch = parseXexFile(candidate);
        if (base.titleId != DANTE_TITLE_ID || base.imageSize != BASE_IMAGE_SIZE ||
                base.rsaSignature == null || patch.deltaDigestSource == null ||
                (patch.titleId != 0 && patch.titleId != DANTE_TITLE_ID) ||
                patch.compressionType != 3 || candidate.length() <= patch.headerSize ||
                base.tu2MarkerMatched) return false;
        try {
            return MessageDigest.isEqual(MessageDigest.getInstance("SHA-1").digest(base.rsaSignature),
                    patch.deltaDigestSource);
        } catch (java.security.NoSuchAlgorithmException unavailable) {
            throw new IOException(unavailable);
        }
    }

    private static ParsedXex parseXexFileSafe(File f) {
        try {
            return parseXexFile(f);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ParsedXex parseXexFile(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            return parseXexFromChannel(fis.getChannel(), 0L, f.length());
        }
    }

    private static ParsedXex parseXexFromChannelSafe(FileChannel ch, long offset, long length) {
        try {
            return parseXexFromChannel(ch, offset, length);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ParsedXex parseXexFromChannel(FileChannel ch, long baseOffset, long fileLength) throws IOException {
        if (fileLength < 24) throw new EOFException("XEX smaller than 24 bytes");
        ByteBuffer pre = readExact(ch, baseOffset, 24);
        pre.order(ByteOrder.BIG_ENDIAN);
        int magic = pre.getInt(0);
        if (magic != XEX2_MAGIC) throw new IOException("Not XEX2 magic: 0x" + Integer.toHexString(magic));
        int headerSize = pre.getInt(8);
        int secOffset = pre.getInt(16);
        int optCount = pre.getInt(20);
        if (headerSize < 24 || headerSize > fileLength || headerSize > 4 * 1024 * 1024) {
            throw new IOException("Invalid XEX2 headerSize=" + headerSize);
        }
        ByteBuffer hdr = readExact(ch, baseOffset, headerSize);
        hdr.order(ByteOrder.BIG_ENDIAN);

        ParsedXex p = new ParsedXex();
        p.headerSize = headerSize;
        p.securityOffset = secOffset;
        if (secOffset >= 24 && secOffset + 264 <= headerSize) {
            p.imageSize = hdr.getInt(secOffset + 4);
            p.rsaSignature = new byte[256];
            hdr.position(secOffset + 8);
            hdr.get(p.rsaSignature);
        }
        int safeCount = Math.min(Math.max(optCount, 0), (headerSize - 24) / 8);
        for (int i = 0; i < safeCount; i++) {
            int key = hdr.getInt(24 + i * 8);
            int val = hdr.getInt(28 + i * 8);
            if (key == 0x00040006 && val >= 24 && val + 16 <= headerSize) {
                p.titleId = hdr.getInt(val + 12);
            } else if (key == 0x000003FF && val >= 24 && val + 12 <= headerSize) {
                p.encryptionType = hdr.getShort(val + 4) & 0xFFFF;
                p.compressionType = hdr.getShort(val + 6) & 0xFFFF;
                p.firstBasicBlockDataSize = hdr.getInt(val + 8);
            } else if (key == 0x000005FF && val >= 24 && val + 32 <= headerSize) {
                p.deltaDigestSource = new byte[20];
                hdr.position(val + 12);
                hdr.get(p.deltaDigestSource);
            }
        }
        // Standalone unencrypted basic XEX2 check (matches srRodry/Dante-s- BootPair.standalone):
        // verifies first basic block covers 0x879113, MZ PE header, and TU2 instruction
        // 0x3C8082CE at virtual 0x82879110.
        if (p.encryptionType == 0 && p.compressionType == 1
                && p.firstBasicBlockDataSize > TU2_MARKER_FILE_OFFSET + 3
                && (long) headerSize + TU2_MARKER_FILE_OFFSET + 4L <= fileLength) {
            ByteBuffer mz = readExact(ch, baseOffset + headerSize, 2);
            if ((mz.get(0) & 0xFF) == 'M' && (mz.get(1) & 0xFF) == 'Z') {
                ByteBuffer insn = readExact(ch, baseOffset + headerSize + TU2_MARKER_FILE_OFFSET, 4);
                insn.order(ByteOrder.BIG_ENDIAN);
                if (insn.getInt(0) == TU2_MARKER_INSTRUCTION) {
                    p.tu2MarkerMatched = true;
                }
            }
        }
        return p;
    }

    private static long findXdvdfsPartition(FileChannel ch) throws IOException {
        long size = ch.size();
        for (long base : XDVDFS_PARTITION_BASES) {
            long pos = base + 32L * XDVDFS_SECTOR_SIZE;
            if (pos + XDVDFS_MAGIC.length > size) continue;
            ByteBuffer magic = readExact(ch, pos, XDVDFS_MAGIC.length);
            byte[] got = new byte[XDVDFS_MAGIC.length];
            magic.get(got);
            if (Arrays.equals(got, XDVDFS_MAGIC)) {
                return base;
            }
        }
        return -1L;
    }

    private static ByteBuffer readExact(FileChannel ch, long pos, int len) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(len);
        long cur = pos;
        while (buf.hasRemaining()) {
            int n = ch.read(buf, cur);
            if (n <= 0) throw new EOFException("Unexpected EOF at " + cur);
            cur += n;
        }
        buf.flip();
        return buf;
    }
}
