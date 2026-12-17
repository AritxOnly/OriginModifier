package com.aritxonly.myhypermodifier;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ModuleArchivesTest {
    @Rule public final TemporaryFolder files = new TemporaryFolder();
    private final ModuleArchives archives = new ModuleArchives();

    static void writeArchive(File file, String entry) throws IOException {
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            out.putNextEntry(new ZipEntry(entry));
            out.write(1);
            out.closeEntry();
        }
    }

    @Test public void detectsLegacyJavaAndNativeMarkersInBaseOrSplits() throws IOException {
        File base = files.newFile(), split = files.newFile();
        writeArchive(base, "classes.dex");
        assertFalse(archives.containsModule(base.getPath(), null));
        for (String entry : new String[]{"assets/xposed_init", "META-INF/xposed/java_init.list", "META-INF/xposed/native_init.list"}) {
            writeArchive(split, entry);
            assertTrue(archives.containsModule(split.getPath(), null));
            assertTrue(archives.containsModule(base.getPath(), new String[]{null, files.getRoot().getPath(), split.getPath()}));
        }
        writeArchive(split, "assets/java_init.list");
        assertFalse(archives.containsModule(base.getPath(), new String[]{split.getPath()}));
    }

    @Test public void unreadableOrCorruptFilesAreRetriedAfterRepair() throws IOException {
        File apk = files.newFile();
        assertFalse(archives.containsModule(apk.getPath(), null));
        writeArchive(apk, "META-INF/xposed/java_init.list");
        assertTrue(archives.containsModule(apk.getPath(), null));
    }
}
