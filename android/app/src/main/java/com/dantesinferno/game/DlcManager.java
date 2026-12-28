package com.dantesinferno.game;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Manages Xbox 360 DLC packages (STFS LIVE/PIRS/CON files, .zip archives, and
 * pre-extracted Xenia content trees) for Dante's Inferno (Title ID 0x454108CF).
 *
 * Supported content includes:
 *   - Trials of St. Lucia (requires TU2; offline content only without an Xbox Live server emulator)
 *   - The Dark Forest (requires TU2)
 *   - Costumes, Relics, Soul Packs, and other marketplace extras (Base 1.0 & TU2)
 */
public final class DlcManager {

    private static final String TAG = "DlcManager";

    public static final int DANTE_TITLE_ID = 0x454108CF;
    public static final String TITLE_ID_HEX = "454108CF";
    public static final String CONTENT_TYPE_DLC_HEX = "00000002";
    public static final String COMMON_XUID_HEX = "0000000000000000";

    public static final int CONTENT_TYPE_SAVED_GAME = 0x00000001;
    public static final int CONTENT_TYPE_MARKETPLACE = 0x00000002;
    public static final int CONTENT_TYPE_TITLE_UPDATE = 0x000B0000;

    public static final int STFS_MIN_HEADER_BYTES = 0x491;
    private static final int OFFSET_CONTENT_ID = 0x32C;
    private static final int CONTENT_ID_BYTES = 20;
    private static final int OFFSET_CONTENT_TYPE = 0x344;
    private static final int OFFSET_TITLE_ID = 0x360;
    private static final int OFFSET_DISPLAY_NAME = 0x411;
    private static final int DISPLAY_NAME_BYTES = 0x80;
    private static final int XCONTENT_AGGREGATE_SIZE = 0x148;
    private static final int MAX_SCAN_DEPTH = 6;
    private static final int MAX_ZIP_ENTRIES = 4096;

    public enum ValidationStatus {
        OK,
        NOT_STFS,
        WRONG_TITLE_ID,
        IS_SAVE_GAME,
        IS_TITLE_UPDATE,
        UNSUPPORTED_TYPE,
        IO_ERROR
    }

    public static final class StfsInfo {
        public final ValidationStatus status;
        public final String magic;
        public final String contentId;
        public final int contentType;
        public final int titleId;
        public final String displayName;
        public final long fileSize;
        public final boolean isExpansion;
        public final String errorDetail;

        StfsInfo(ValidationStatus status, String magic, String contentId, int contentType,
                 int titleId, String displayName, long fileSize, boolean isExpansion,
                 String errorDetail) {
            this.status = status;
            this.magic = magic;
            this.contentId = contentId;
            this.contentType = contentType;
            this.titleId = titleId;
            this.displayName = displayName;
            this.fileSize = fileSize;
            this.isExpansion = isExpansion;
            this.errorDetail = errorDetail;
        }

        public boolean isValidDlc() {
            return status == ValidationStatus.OK;
        }
    }

    public static final class InstalledDlc {
        public final String contentId;
        public final String displayName;
        public final long sizeBytes;
        public final boolean isExpansion;
        public final boolean isPreExtracted;
        public final String sourcePath;

        InstalledDlc(String contentId, String displayName, long sizeBytes,
                     boolean isExpansion, boolean isPreExtracted, String sourcePath) {
            this.contentId = contentId;
            this.displayName = displayName;
            this.sizeBytes = sizeBytes;
            this.isExpansion = isExpansion;
            this.isPreExtracted = isPreExtracted;
            this.sourcePath = sourcePath;
        }
    }

    public static final class ImportResult {
        public int installedCount;
        public int updatedCount;
        public int skippedCount;
        public boolean hasExpansion;
        public final List<String> installedNames = new ArrayList<>();
        public final List<String> errors = new ArrayList<>();

        public int totalSuccess() {
            return installedCount + updatedCount;
        }

        public void merge(ImportResult other) {
            if (other == null) return;
            installedCount += other.installedCount;
            updatedCount += other.updatedCount;
            skippedCount += other.skippedCount;
            hasExpansion |= other.hasExpansion;
            for (String name : other.installedNames) {
                if (!installedNames.contains(name)) installedNames.add(name);
            }
            for (String err : other.errors) {
                if (errors.size() < 8 && !errors.contains(err)) errors.add(err);
            }
        }
    }

    private DlcManager() {}

    public static File getDlcRoot(File storageDir) {
        return new File(storageDir, "dlc");
    }

    public static File getDlcPackageRoot(File storageDir) {
        return new File(new File(new File(storageDir, "dlc"), TITLE_ID_HEX), CONTENT_TYPE_DLC_HEX);
    }

    public static File getExtractedDlcRoot(File storageDir) {
        return new File(new File(new File(storageDir, "dlc"), COMMON_XUID_HEX), TITLE_ID_HEX);
    }

    public static File getUserDataTitleRoot(File userDataDir) {
        return new File(new File(userDataDir, COMMON_XUID_HEX), TITLE_ID_HEX);
    }

    public static boolean isZipHeader(byte[] header, int len) {
        return header != null && len >= 4
                && header[0] == 'P' && header[1] == 'K'
                && ((header[2] == 0x03 && header[3] == 0x04)
                    || (header[2] == 0x05 && header[3] == 0x06));
    }

    public static boolean isStfsMagic(byte[] header, int len) {
        if (header == null || len < 4) return false;
        return (header[0] == 'L' && header[1] == 'I' && header[2] == 'V' && header[3] == 'E')
            || (header[0] == 'P' && header[1] == 'I' && header[2] == 'R' && header[3] == 'S')
            || (header[0] == 'C' && header[1] == 'O' && header[2] == 'N' && header[3] == ' ');
    }

    public static boolean isExpansionName(String name) {
        if (name == null || name.isEmpty()) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("lucia")
            || lower.contains("luc\u00eda")
            || lower.contains("st.")
            || lower.contains("trials")
            || lower.contains("juicios")
            || lower.contains("dark forest")
            || lower.contains("bosque")
            || lower.contains("floresta")
            || lower.contains("for\u00eat")
            || lower.contains("foresta")
            || lower.contains("dunkler wald")
            || lower.contains("\u0438\u0441\u043f\u044b\u0442\u0430\u043d\u0438\u044f")
            || lower.contains("\u043b\u0435\u0441");
    }

    /**
     * Parses and validates an Xbox 360 STFS header buffer (first >= 0x491 bytes).
     */
    public static StfsInfo parseStfsHeader(byte[] header, long totalSize, String fallbackName) {
        if (header == null || header.length < STFS_MIN_HEADER_BYTES || !isStfsMagic(header, header.length)) {
            return new StfsInfo(ValidationStatus.NOT_STFS, "", "", 0, 0,
                    sanitizeName(fallbackName), totalSize, false, "Not an Xbox 360 STFS package (LIVE/PIRS/CON)");
        }
        String magic = new String(header, 0, 4, StandardCharsets.US_ASCII);
        ByteBuffer bb = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN);
        int contentType = bb.getInt(OFFSET_CONTENT_TYPE);
        int titleId = bb.getInt(OFFSET_TITLE_ID);

        String displayName = decodeUtf16BeNullTerminated(header, OFFSET_DISPLAY_NAME, DISPLAY_NAME_BYTES);
        if (displayName.isEmpty()) {
            displayName = sanitizeName(fallbackName);
        }

        String contentId = bytesToUpperHex(header, OFFSET_CONTENT_ID, CONTENT_ID_BYTES);
        if (isAllZerosHex(contentId)) {
            contentId = deriveStableContentId(header, fallbackName);
        }

        if (contentType == CONTENT_TYPE_SAVED_GAME) {
            return new StfsInfo(ValidationStatus.IS_SAVE_GAME, magic, contentId, contentType, titleId,
                    displayName, totalSize, false,
                    "Saved game package (type 0x00000001), not DLC");
        }
        if (contentType == CONTENT_TYPE_TITLE_UPDATE) {
            return new StfsInfo(ValidationStatus.IS_TITLE_UPDATE, magic, contentId, contentType, titleId,
                    displayName, totalSize, false,
                    "Title Update package (type 0x000B0000); extract default.xexp into the game folder instead");
        }
        if (contentType != CONTENT_TYPE_MARKETPLACE) {
            return new StfsInfo(ValidationStatus.UNSUPPORTED_TYPE, magic, contentId, contentType, titleId,
                    displayName, totalSize, false,
                    String.format(Locale.US, "Unsupported STFS content type 0x%08X (expected DLC 0x00000002)", contentType));
        }
        if (titleId != DANTE_TITLE_ID) {
            return new StfsInfo(ValidationStatus.WRONG_TITLE_ID, magic, contentId, contentType, titleId,
                    displayName, totalSize, false,
                    String.format(Locale.US, "Wrong Title ID 0x%08X (expected Dante's Inferno 0x%08X)", titleId, DANTE_TITLE_ID));
        }

        if (displayName.isEmpty()) {
            displayName = "DLC " + contentId.substring(0, Math.min(8, contentId.length()));
        }
        boolean expansion = isExpansionName(displayName) || isExpansionName(fallbackName);
        return new StfsInfo(ValidationStatus.OK, magic, contentId, contentType, titleId,
                displayName, totalSize, expansion, null);
    }

    public static StfsInfo inspectStfsFile(File file) {
        if (file == null || !file.isFile()) {
            return new StfsInfo(ValidationStatus.IO_ERROR, "", "", 0, 0, "", 0L, false, "File not found");
        }
        long size = file.length();
        if (size < STFS_MIN_HEADER_BYTES) {
            return new StfsInfo(ValidationStatus.NOT_STFS, "", "", 0, 0,
                    sanitizeName(file.getName()), size, false, "File too small to be an STFS package");
        }
        byte[] hdr = new byte[STFS_MIN_HEADER_BYTES];
        try (FileInputStream fis = new FileInputStream(file)) {
            int off = 0;
            while (off < hdr.length) {
                int n = fis.read(hdr, off, hdr.length - off);
                if (n <= 0) break;
                off += n;
            }
            if (off < hdr.length) {
                return new StfsInfo(ValidationStatus.NOT_STFS, "", "", 0, 0,
                        sanitizeName(file.getName()), size, false, "Incomplete STFS header");
            }
            return parseStfsHeader(hdr, size, file.getName());
        } catch (IOException e) {
            return new StfsInfo(ValidationStatus.IO_ERROR, "", "", 0, 0,
                    sanitizeName(file.getName()), size, false, e.getMessage());
        }
    }

    /**
     * Imports a single file (either an STFS DLC package or a .zip archive containing
     * one or more STFS packages / pre-extracted Xenia content trees) into storageDir/dlc.
     */
    public static ImportResult importFile(File storageDir, File inputFile, String displayHint) {
        ImportResult result = new ImportResult();
        if (storageDir == null || inputFile == null || !inputFile.isFile()) {
            result.errors.add("Invalid source file");
            return result;
        }
        byte[] probe = new byte[4];
        int readLen = 0;
        try (FileInputStream fis = new FileInputStream(inputFile)) {
            readLen = fis.read(probe);
        } catch (IOException e) {
            result.errors.add("Read error: " + e.getMessage());
            return result;
        }

        if (isZipHeader(probe, readLen)) {
            importZipArchive(storageDir, inputFile, result);
            return result;
        }

        StfsInfo info = inspectStfsFile(inputFile);
        if (!info.isValidDlc()) {
            String label = (displayHint != null && !displayHint.isEmpty()) ? displayHint : inputFile.getName();
            result.errors.add(label + ": " + info.errorDetail);
            return result;
        }
        installValidatedStfsFile(storageDir, inputFile, info, result);
        return result;
    }

    /**
     * Recursively imports valid STFS DLC packages, .zip archives, and pre-extracted
     * Xenia content trees from a directory.
     */
    public static ImportResult importFolder(File storageDir, File sourceFolder) {
        ImportResult result = new ImportResult();
        if (storageDir == null || sourceFolder == null || !sourceFolder.isDirectory()) {
            result.errors.add("Selected folder does not exist");
            return result;
        }
        scanFolderRecursive(storageDir, sourceFolder, 0, result);
        return result;
    }

    private static void scanFolderRecursive(File storageDir, File dir, int depth, ImportResult result) {
        if (depth > MAX_SCAN_DEPTH || dir == null || !dir.isDirectory()) return;

        // Detect pre-extracted Xenia title folder: <dir>/00000002/<pkg>/... + optional <dir>/Headers/00000002/<pkg>.header
        if (TITLE_ID_HEX.equalsIgnoreCase(dir.getName())) {
            File contentSub = findChildIgnoreCase(dir, CONTENT_TYPE_DLC_HEX);
            File headersSub = findChildIgnoreCase(dir, "Headers");
            if (contentSub != null && contentSub.isDirectory()) {
                boolean importedPreExtracted = importPreExtractedTitleDir(storageDir, contentSub, headersSub, result);
                if (importedPreExtracted) {
                    return;
                }
            }
        }

        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                scanFolderRecursive(storageDir, child, depth + 1, result);
            } else if (child.isFile() && child.length() >= 4) {
                byte[] magic = readFirst4(child);
                if (isStfsMagic(magic, magic.length)) {
                    StfsInfo info = inspectStfsFile(child);
                    if (info.isValidDlc()) {
                        installValidatedStfsFile(storageDir, child, info, result);
                    } else if (info.status == ValidationStatus.WRONG_TITLE_ID
                            || info.status == ValidationStatus.IS_TITLE_UPDATE
                            || info.status == ValidationStatus.IS_SAVE_GAME) {
                        result.skippedCount++;
                        if (result.errors.size() < 8) {
                            result.errors.add(child.getName() + ": " + info.errorDetail);
                        }
                    }
                } else if (isZipHeader(magic, magic.length)) {
                    importZipArchive(storageDir, child, result);
                }
            }
        }
    }

    private static boolean importPreExtractedTitleDir(File storageDir, File contentSub, File headersSub,
                                                      ImportResult result) {
        File[] pkgs = contentSub.listFiles();
        if (pkgs == null) return false;
        boolean handledAnySubdir = false;
        File dstTitleRoot = getExtractedDlcRoot(storageDir);
        File dstContentRoot = new File(dstTitleRoot, CONTENT_TYPE_DLC_HEX);
        File dstHeadersRoot = new File(new File(dstTitleRoot, "Headers"), CONTENT_TYPE_DLC_HEX);
        File srcHeadersDlc = (headersSub != null && headersSub.isDirectory())
                ? findChildIgnoreCase(headersSub, CONTENT_TYPE_DLC_HEX) : null;

        for (File pkg : pkgs) {
            if (pkg.isDirectory()) {
                String pkgName = sanitizeIdSegment(pkg.getName());
                if (pkgName.isEmpty()) continue;
                File dstPkgDir = new File(dstContentRoot, pkgName);
                boolean existed = dstPkgDir.isDirectory();
                try {
                    copyDirectoryRecursive(pkg, dstPkgDir, 0);
                    String displayName = pkgName;
                    if (srcHeadersDlc != null && srcHeadersDlc.isDirectory()) {
                        File srcHdr = findChildIgnoreCase(srcHeadersDlc, pkg.getName() + ".header");
                        if (srcHdr != null && srcHdr.isFile()) {
                            dstHeadersRoot.mkdirs();
                            File dstHdr = new File(dstHeadersRoot, pkgName + ".header");
                            copyFile(srcHdr, dstHdr);
                            String parsed = readDisplayNameFromHeaderFile(dstHdr);
                            if (!parsed.isEmpty()) displayName = parsed;
                        }
                    }
                    if (existed) result.updatedCount++;
                    else result.installedCount++;
                    if (isExpansionName(displayName)) result.hasExpansion = true;
                    if (!result.installedNames.contains(displayName)) {
                        result.installedNames.add(displayName);
                    }
                    handledAnySubdir = true;
                } catch (IOException e) {
                    result.errors.add(pkg.getName() + ": " + e.getMessage());
                }
            } else if (pkg.isFile()) {
                // Standard STFS file sitting directly inside 454108CF/00000002/
                StfsInfo info = inspectStfsFile(pkg);
                if (info.isValidDlc()) {
                    installValidatedStfsFile(storageDir, pkg, info, result);
                    handledAnySubdir = true;
                }
            }
        }
        return handledAnySubdir;
    }

    private static void importZipArchive(File storageDir, File zipFile, ImportResult result) {
        File staging = new File(getDlcRoot(storageDir), ".zip_staging_" + System.nanoTime());
        staging.mkdirs();
        int entriesProcessed = 0;
        boolean foundAny = false;
        try (FileInputStream fis = new FileInputStream(zipFile);
             BufferedInputStream bis = new BufferedInputStream(fis, 64 * 1024);
             ZipInputStream zis = new ZipInputStream(bis)) {
            ZipEntry entry;
            byte[] buf = new byte[64 * 1024];
            while ((entry = zis.getNextEntry()) != null) {
                if (++entriesProcessed > MAX_ZIP_ENTRIES) {
                    result.errors.add("ZIP contains too many entries (limit " + MAX_ZIP_ENTRIES + ")");
                    break;
                }
                String rawName = entry.getName();
                if (entry.isDirectory() || !isSafeZipEntryPath(rawName)) {
                    zis.closeEntry();
                    continue;
                }
                String normalized = rawName.replace('\\', '/');
                while (normalized.startsWith("/")) normalized = normalized.substring(1);

                // Extract entry safely into staging while checking magic bytes
                File stagedFile = new File(staging, normalized);
                String canonStaging = staging.getCanonicalPath();
                String canonOut = stagedFile.getCanonicalPath();
                if (!canonOut.startsWith(canonStaging + File.separator)) {
                    zis.closeEntry();
                    continue;
                }
                File parent = stagedFile.getParentFile();
                if (parent != null) parent.mkdirs();

                byte[] headerProbe = new byte[4];
                int probeFilled = 0;
                long totalWritten = 0;
                try (FileOutputStream fos = new FileOutputStream(stagedFile)) {
                    int n;
                    while ((n = zis.read(buf)) > 0) {
                        if (probeFilled < 4) {
                            int copy = Math.min(4 - probeFilled, n);
                            System.arraycopy(buf, 0, headerProbe, probeFilled, copy);
                            probeFilled += copy;
                        }
                        fos.write(buf, 0, n);
                        totalWritten += n;
                    }
                }
                zis.closeEntry();

                if (totalWritten >= STFS_MIN_HEADER_BYTES && isStfsMagic(headerProbe, probeFilled)) {
                    StfsInfo info = inspectStfsFile(stagedFile);
                    if (info.isValidDlc()) {
                        installValidatedStfsFile(storageDir, stagedFile, info, result);
                        foundAny = true;
                    } else if (info.status != ValidationStatus.NOT_STFS) {
                        result.skippedCount++;
                        if (result.errors.size() < 8) {
                            result.errors.add(stagedFile.getName() + ": " + info.errorDetail);
                        }
                    }
                    // Delete processed STFS from staging immediately to save disk space
                    //noinspection ResultOfMethodCallIgnored
                    stagedFile.delete();
                }
            }

            // If the ZIP contained a pre-extracted 454108CF/00000002 tree, import it from staging
            ImportResult treeResult = new ImportResult();
            scanPreExtractedOnly(storageDir, staging, 0, treeResult);
            if (treeResult.totalSuccess() > 0) {
                result.merge(treeResult);
                foundAny = true;
            }
            if (!foundAny && result.errors.isEmpty()) {
                result.errors.add(zipFile.getName() + ": No valid Dante's Inferno DLC packages found in ZIP");
            }
        } catch (IOException e) {
            result.errors.add(zipFile.getName() + ": ZIP error: " + e.getMessage());
        } finally {
            deleteRecursive(staging);
        }
    }

    private static void scanPreExtractedOnly(File storageDir, File dir, int depth, ImportResult result) {
        if (depth > MAX_SCAN_DEPTH || dir == null || !dir.isDirectory()) return;
        if (TITLE_ID_HEX.equalsIgnoreCase(dir.getName())) {
            File contentSub = findChildIgnoreCase(dir, CONTENT_TYPE_DLC_HEX);
            File headersSub = findChildIgnoreCase(dir, "Headers");
            if (contentSub != null && contentSub.isDirectory()) {
                importPreExtractedTitleDir(storageDir, contentSub, headersSub, result);
                return;
            }
        }
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) {
                scanPreExtractedOnly(storageDir, child, depth + 1, result);
            }
        }
    }

    private static void installValidatedStfsFile(File storageDir, File sourceFile, StfsInfo info,
                                                 ImportResult result) {
        File pkgRoot = getDlcPackageRoot(storageDir);
        if (!pkgRoot.exists() && !pkgRoot.mkdirs()) {
            result.errors.add("Cannot create DLC folder: " + pkgRoot.getAbsolutePath());
            return;
        }
        String fileId = sanitizeIdSegment(info.contentId);
        if (fileId.isEmpty() || fileId.length() > 42) {
            fileId = deriveStableContentId(readHeaderPrefix(sourceFile), sourceFile.getName());
        }
        File dest = new File(pkgRoot, fileId);
        boolean existed = dest.isFile();
        File tmp = new File(pkgRoot, fileId + ".tmp");
        try {
            copyFile(sourceFile, tmp);
            if (dest.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dest.delete();
            }
            if (!tmp.renameTo(dest)) {
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            if (existed) result.updatedCount++;
            else result.installedCount++;
            if (info.isExpansion) result.hasExpansion = true;
            if (!result.installedNames.contains(info.displayName)) {
                result.installedNames.add(info.displayName);
            }
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            result.errors.add(info.displayName + ": " + e.getMessage());
        }
    }

    /**
     * Lists all installed DLCs across both the launcher's dlc/ directory and
     * extracted user_data/0000000000000000/454108CF/00000002/ packages.
     */
    public static List<InstalledDlc> listInstalledDlcs(File storageDir, File userDataDir) {
        Map<String, InstalledDlc> byId = new LinkedHashMap<>();

        if (storageDir != null) {
            // 1. Validated STFS packages under <storageDir>/dlc/454108CF/00000002/
            File pkgRoot = getDlcPackageRoot(storageDir);
            scanStfsDirIntoMap(pkgRoot, byId);

            // 2. Any manually placed STFS files directly under <storageDir>/dlc/
            File dlcRoot = getDlcRoot(storageDir);
            scanStfsDirIntoMap(dlcRoot, byId);

            // 3. Pre-extracted Xenia trees staged under <storageDir>/dlc/0000000000000000/454108CF/
            File extTitleRoot = getExtractedDlcRoot(storageDir);
            scanExtractedTitleIntoMap(extTitleRoot, byId);
        }

        if (userDataDir != null) {
            // 4. Already extracted packages inside <userDataDir>/0000000000000000/454108CF/
            File udTitleRoot = getUserDataTitleRoot(userDataDir);
            scanExtractedTitleIntoMap(udTitleRoot, byId);
        }

        List<InstalledDlc> list = new ArrayList<>(byId.values());
        Collections.sort(list, new Comparator<InstalledDlc>() {
            @Override
            public int compare(InstalledDlc a, InstalledDlc b) {
                if (a.isExpansion != b.isExpansion) return a.isExpansion ? -1 : 1;
                return a.displayName.compareToIgnoreCase(b.displayName);
            }
        });
        return list;
    }

    public static boolean hasInstalledDlcs(File storageDir, File userDataDir) {
        return !listInstalledDlcs(storageDir, userDataDir).isEmpty();
    }

    private static void scanStfsDirIntoMap(File dir, Map<String, InstalledDlc> byId) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!f.isFile() || f.getName().endsWith(".tmp") || f.getName().startsWith(".")) continue;
            StfsInfo info = inspectStfsFile(f);
            if (!info.isValidDlc()) continue;
            String key = f.getName().toUpperCase(Locale.ROOT);
            if (!byId.containsKey(key)) {
                byId.put(key, new InstalledDlc(f.getName(), info.displayName, f.length(),
                        info.isExpansion, false, f.getAbsolutePath()));
            }
        }
    }

    private static void scanExtractedTitleIntoMap(File titleRoot, Map<String, InstalledDlc> byId) {
        if (titleRoot == null || !titleRoot.isDirectory()) return;
        File contentDir = new File(titleRoot, CONTENT_TYPE_DLC_HEX);
        File headersDir = new File(new File(titleRoot, "Headers"), CONTENT_TYPE_DLC_HEX);
        if (!contentDir.isDirectory()) return;
        File[] entries = contentDir.listFiles();
        if (entries == null) return;
        for (File entry : entries) {
            if (!entry.isDirectory()) continue;
            String id = entry.getName();
            String key = id.toUpperCase(Locale.ROOT);
            if (byId.containsKey(key)) continue;
            String displayName = id;
            File hdr = new File(headersDir, id + ".header");
            if (hdr.isFile()) {
                String parsed = readDisplayNameFromHeaderFile(hdr);
                if (!parsed.isEmpty()) displayName = parsed;
            }
            long sz = directorySize(entry);
            byId.put(key, new InstalledDlc(id, displayName, sz, isExpansionName(displayName),
                    true, entry.getAbsolutePath()));
        }
    }

    /**
     * Removes a single DLC cleanly from both the staging dlc/ folder and extracted user_data/.
     */
    public static boolean removeDlc(File storageDir, File userDataDir, String contentId) {
        if (contentId == null || contentId.isEmpty()) return false;
        boolean removed = false;
        if (storageDir != null) {
            File pkg = findChildIgnoreCase(getDlcPackageRoot(storageDir), contentId);
            if (pkg != null && pkg.exists()) removed |= deleteRecursive(pkg);

            File rootPkg = findChildIgnoreCase(getDlcRoot(storageDir), contentId);
            if (rootPkg != null && rootPkg.isFile()) removed |= rootPkg.delete();

            File extTitle = getExtractedDlcRoot(storageDir);
            File extContent = findChildIgnoreCase(new File(extTitle, CONTENT_TYPE_DLC_HEX), contentId);
            if (extContent != null && extContent.exists()) removed |= deleteRecursive(extContent);
            File extHdr = findChildIgnoreCase(new File(new File(extTitle, "Headers"), CONTENT_TYPE_DLC_HEX),
                    contentId + ".header");
            if (extHdr != null && extHdr.exists()) removed |= extHdr.delete();

            removeLineFromMarker(new File(getDlcRoot(storageDir), ".installed"), contentId);
        }
        if (userDataDir != null) {
            File udTitle = getUserDataTitleRoot(userDataDir);
            File udContent = findChildIgnoreCase(new File(udTitle, CONTENT_TYPE_DLC_HEX), contentId);
            if (udContent != null && udContent.exists()) removed |= deleteRecursive(udContent);
            File udHdr = findChildIgnoreCase(new File(new File(udTitle, "Headers"), CONTENT_TYPE_DLC_HEX),
                    contentId + ".header");
            if (udHdr != null && udHdr.exists()) removed |= udHdr.delete();

            removeLineFromMarker(new File(userDataDir, ".dlc_installed"), contentId);
        }
        return removed;
    }

    public static int removeAllDlcs(File storageDir, File userDataDir) {
        List<InstalledDlc> all = listInstalledDlcs(storageDir, userDataDir);
        int count = 0;
        for (InstalledDlc item : all) {
            if (removeDlc(storageDir, userDataDir, item.contentId)) {
                count++;
            }
        }
        return count;
    }

    public static String readDisplayNameFromHeaderFile(File headerFile) {
        if (headerFile == null || !headerFile.isFile() || headerFile.length() < XCONTENT_AGGREGATE_SIZE) {
            return "";
        }
        // XCONTENT_AGGREGATE_DATA layout:
        //   0x000: device_id (4)
        //   0x004: content_type (4)
        //   0x008: display_name_raw (256 bytes = 128 UTF-16BE chars)
        byte[] buf = new byte[0x108];
        try (FileInputStream fis = new FileInputStream(headerFile)) {
            int off = 0;
            while (off < buf.length) {
                int n = fis.read(buf, off, buf.length - off);
                if (n <= 0) break;
                off += n;
            }
            if (off < buf.length) return "";
            return decodeUtf16BeNullTerminated(buf, 0x08, 256);
        } catch (IOException e) {
            return "";
        }
    }

    // -------------------------------------------------------------------------
    // Android Context / SAF Uri Wrappers
    // -------------------------------------------------------------------------

    public static ImportResult importFromUri(Context context, Uri uri) {
        ImportResult result = new ImportResult();
        if (context == null || uri == null) {
            result.errors.add("Invalid URI");
            return result;
        }
        File storageDir = GameConfigManager.getStorageDir(context);
        String displayName = queryUriDisplayName(context, uri);
        File tmpFile = new File(context.getCacheDir(), "dlc_import_" + System.nanoTime() + ".tmp");
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                result.errors.add("Cannot open selected file");
                return result;
            }
            copyStreamToFile(in, tmpFile);
            return importFile(storageDir, tmpFile, displayName);
        } catch (Throwable t) {
            Log.w(TAG, "importFromUri failed: " + t.getMessage(), t);
            result.errors.add((displayName != null ? displayName + ": " : "") + t.getMessage());
            return result;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmpFile.delete();
        }
    }

    public static ImportResult importFromTreeUri(Context context, Uri treeUri) {
        ImportResult result = new ImportResult();
        if (context == null || treeUri == null) {
            result.errors.add("Invalid folder URI");
            return result;
        }
        File storageDir = GameConfigManager.getStorageDir(context);

        // Fast path: direct filesystem scan when the SAF tree maps to a readable path
        File directDir = resolveTreeUriToRawDir(treeUri);
        if (directDir != null && directDir.isDirectory() && directDir.canRead()) {
            File[] probe = directDir.listFiles();
            if (probe != null) {
                return importFolder(storageDir, directDir);
            }
        }

        // Scoped-storage fallback: traverse DocumentsContract tree via ContentResolver
        try {
            String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
            if (rootDocId == null) {
                result.errors.add("Cannot access selected folder");
                return result;
            }
            scanSafTreeRecursive(context, storageDir, treeUri, rootDocId, 0, result);
        } catch (Throwable t) {
            Log.w(TAG, "importFromTreeUri failed: " + t.getMessage(), t);
            result.errors.add("Folder read error: " + t.getMessage());
        }
        return result;
    }

    private static void scanSafTreeRecursive(Context context, File storageDir, Uri treeUri,
                                             String docId, int depth, ImportResult result) {
        if (depth > MAX_SCAN_DEPTH) return;
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId);
        String[] projection = new String[]{
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        try (Cursor c = context.getContentResolver().query(childrenUri, projection, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String childId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    scanSafTreeRecursive(context, storageDir, treeUri, childId, depth + 1, result);
                } else {
                    Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId);
                    ImportResult sub = importFromUriIfDlcOrZip(context, storageDir, docUri, name);
                    result.merge(sub);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "scanSafTreeRecursive failed at depth " + depth + ": " + t.getMessage());
        }
    }

    private static ImportResult importFromUriIfDlcOrZip(Context context, File storageDir, Uri uri, String name) {
        ImportResult res = new ImportResult();
        byte[] head = new byte[4];
        int n = 0;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) return res;
            n = in.read(head);
        } catch (Throwable ignored) {
            return res;
        }
        if (!isStfsMagic(head, n) && !isZipHeader(head, n)) {
            return res;
        }
        return importFromUri(context, uri);
    }

    private static File resolveTreeUriToRawDir(Uri treeUri) {
        try {
            if ("file".equalsIgnoreCase(treeUri.getScheme())) {
                return new File(treeUri.getPath());
            }
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            if (docId == null) return null;
            String[] split = docId.split(":", 2);
            String type = split[0];
            String rel = split.length > 1 ? split[1] : "";
            String base = null;
            if ("primary".equalsIgnoreCase(type)) {
                base = Environment.getExternalStorageDirectory().getAbsolutePath();
            } else if (!type.isEmpty()) {
                File ext = new File("/storage/" + type);
                if (ext.exists()) base = ext.getAbsolutePath();
            }
            if (base != null) {
                return new File(rel.isEmpty() ? base : (base + "/" + rel));
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String queryUriDisplayName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String n = c.getString(0);
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Throwable ignored) {}
        String seg = uri.getLastPathSegment();
        return (seg != null) ? new File(seg).getName() : "dlc";
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    static boolean isSafeZipEntryPath(String name) {
        if (name == null || name.isEmpty() || name.indexOf('\0') >= 0) return false;
        String norm = name.replace('\\', '/');
        if (norm.startsWith("/") || (norm.length() >= 2 && norm.charAt(1) == ':')) return false;
        String[] parts = norm.split("/");
        for (String p : parts) {
            if ("..".equals(p)) return false;
        }
        return true;
    }

    private static String decodeUtf16BeNullTerminated(byte[] data, int offset, int maxBytes) {
        if (data == null || offset < 0 || offset >= data.length) return "";
        int end = Math.min(data.length, offset + maxBytes);
        StringBuilder sb = new StringBuilder();
        for (int i = offset; i + 1 < end; i += 2) {
            int ch = ((data[i] & 0xFF) << 8) | (data[i + 1] & 0xFF);
            if (ch == 0) break;
            if (ch >= 0x20 && ch != 0x7F) {
                sb.append((char) ch);
            }
        }
        return sb.toString().trim();
    }

    private static String bytesToUpperHex(byte[] data, int offset, int length) {
        char[] hex = "0123456789ABCDEF".toCharArray();
        char[] out = new char[length * 2];
        for (int i = 0; i < length; i++) {
            int v = data[offset + i] & 0xFF;
            out[i * 2] = hex[v >>> 4];
            out[i * 2 + 1] = hex[v & 0x0F];
        }
        return new String(out);
    }

    private static boolean isAllZerosHex(String hex) {
        if (hex == null || hex.isEmpty()) return true;
        for (int i = 0; i < hex.length(); i++) {
            if (hex.charAt(i) != '0') return false;
        }
        return true;
    }

    private static String deriveStableContentId(byte[] header, String fallbackName) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            if (header != null && header.length > 0) md.update(header);
            if (fallbackName != null) md.update(fallbackName.getBytes(StandardCharsets.UTF_8));
            byte[] d = md.digest();
            return bytesToUpperHex(d, 0, d.length);
        } catch (Throwable t) {
            String clean = sanitizeIdSegment(fallbackName);
            return clean.isEmpty() ? "DLC00000001" : clean.substring(0, Math.min(40, clean.length()));
        }
    }

    private static String sanitizeName(String raw) {
        if (raw == null) return "";
        String base = new File(raw).getName();
        return base.replaceAll("[\\r\\n\\t]", " ").trim();
    }

    private static String sanitizeIdSegment(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length() && sb.length() < 42; i++) {
            char c = raw.charAt(i);
            if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || c == '_' || c == '-' || c == '.') {
                sb.append(c);
            }
        }
        String res = sb.toString();
        if (".".equals(res) || "..".equals(res)) return "";
        return res;
    }

    private static byte[] readFirst4(File f) {
        byte[] b = new byte[4];
        try (FileInputStream fis = new FileInputStream(f)) {
            int n = fis.read(b);
            if (n < 4) return new byte[0];
            return b;
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private static byte[] readHeaderPrefix(File f) {
        byte[] b = new byte[STFS_MIN_HEADER_BYTES];
        try (FileInputStream fis = new FileInputStream(f)) {
            int n = fis.read(b);
            if (n <= 0) return new byte[0];
            if (n == b.length) return b;
            byte[] trimmed = new byte[n];
            System.arraycopy(b, 0, trimmed, 0, n);
            return trimmed;
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private static File findChildIgnoreCase(File dir, String name) {
        if (dir == null || !dir.isDirectory() || name == null) return null;
        File exact = new File(dir, name);
        if (exact.exists()) return exact;
        File[] list = dir.listFiles();
        if (list == null) return null;
        for (File f : list) {
            if (name.equalsIgnoreCase(f.getName())) return f;
        }
        return null;
    }

    private static void copyFile(File src, File dst) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileInputStream fis = new FileInputStream(src);
             FileOutputStream fos = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = fis.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
        }
    }

    private static void copyStreamToFile(InputStream in, File dst) throws IOException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream fos = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                fos.write(buf, 0, n);
            }
        }
    }

    private static void copyDirectoryRecursive(File srcDir, File dstDir, int depth) throws IOException {
        if (depth > MAX_SCAN_DEPTH + 4) return;
        if (!dstDir.exists() && !dstDir.mkdirs()) {
            throw new IOException("Cannot create dir: " + dstDir.getAbsolutePath());
        }
        File[] children = srcDir.listFiles();
        if (children == null) return;
        for (File child : children) {
            File out = new File(dstDir, child.getName());
            if (child.isDirectory()) {
                copyDirectoryRecursive(child, out, depth + 1);
            } else if (child.isFile()) {
                copyFile(child, out);
            }
        }
    }

    private static long directorySize(File f) {
        if (f == null || !f.exists()) return 0L;
        if (f.isFile()) return f.length();
        long total = 0L;
        File[] children = f.listFiles();
        if (children != null) {
            for (File c : children) total += directorySize(c);
        }
        return total;
    }

    private static boolean deleteRecursive(File f) {
        if (f == null || !f.exists()) return false;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        return f.delete();
    }

    private static void removeLineFromMarker(File marker, String contentId) {
        if (marker == null || !marker.isFile()) return;
        try {
            List<String> lines = Files.readAllLines(marker.toPath(), StandardCharsets.UTF_8);
            List<String> kept = new ArrayList<>();
            boolean changed = false;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.equalsIgnoreCase(contentId)
                        || trimmed.toLowerCase(Locale.ROOT).endsWith("/" + contentId.toLowerCase(Locale.ROOT))) {
                    changed = true;
                } else if (!trimmed.isEmpty()) {
                    kept.add(line);
                }
            }
            if (changed) {
                Files.write(marker.toPath(), kept, StandardCharsets.UTF_8);
            }
        } catch (IOException ignored) {}
    }

    public static String formatSizeMb(long bytes) {
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 100.0) return String.format(Locale.US, "%.0f MB", mb);
        if (mb >= 1.0) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.0f KB", Math.max(1.0, bytes / 1024.0));
    }
}
