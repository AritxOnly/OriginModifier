package com.aritxonly.myhypermodifier;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipFile;

/** PackageManager does not expose modern Xposed entry points in application metadata. */
final class ModuleArchives {
    private record Check(long modified, long length, boolean module) {}
    private final Map<String, Check> checked = new LinkedHashMap<>(128, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Check> eldest) {
            return size() > 2048;
        }
    };

    boolean containsModule(String base, String[] splits) {
        if (hasEntry(base)) return true;
        if (splits != null) for (String split : splits) if (hasEntry(split)) return true;
        return false;
    }

    // All scans use the same serial executor.
    private boolean hasEntry(String path) {
        if (path == null) return false;
        try {
            File file = new File(path);
            long stamp = file.lastModified(), length = file.length();
            Check old = checked.get(path);
            if (old != null && old.modified == stamp && old.length == length) return old.module;
            try (ZipFile apk = new ZipFile(file)) {
                boolean found = apk.getEntry("assets/xposed_init") != null
                        || apk.getEntry("META-INF/xposed/java_init.list") != null
                        || apk.getEntry("META-INF/xposed/native_init.list") != null;
                checked.put(path, new Check(stamp, length, found));
                return found;
            }
        } catch (IOException | SecurityException unreadable) {
            return false;
        }
    }
}
